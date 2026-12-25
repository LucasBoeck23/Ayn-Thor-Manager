package com.aynthor.tvsender.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.view.Display
import com.aynthor.core.LinkReport
import com.aynthor.core.StreamEndpoint
import com.aynthor.tvsender.capture.BitratePolicy
import com.aynthor.tvsender.capture.PcmAudioStreamer
import com.aynthor.tvsender.capture.ScreenEncoder
import com.aynthor.tvsender.net.StreamServer
import com.aynthor.tvsender.net.ViewerReport
import com.aynthor.tvsender.remote.HotspotSettings
import com.aynthor.tvsender.remote.PlayOnTv
import com.aynthor.tvsender.remote.SystemHotspot
import com.aynthor.tvsender.remote.ThorPlayOnTvSteps
import com.aynthor.tvsender.state.MirrorSnapshot
import com.aynthor.tvsender.state.MirrorState
import com.aynthor.tvsender.ui.MainActivity
import com.aynthor.tvsender.video.VideoSize
import kotlin.concurrent.thread

class MirrorService : Service(), StreamServer.Listener, ScreenEncoder.Sink, PcmAudioStreamer.Sink {
    private val state = MirrorState.shared
    private val server = StreamServer(StreamEndpoint.PORT, this, prepareWriter = { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY) })
    private var serverRunning = false
    private val mainThread = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null
    private val lid by lazy { LidBehavior(this) }

    private var hotspot: SystemHotspot? = null
    private var tvSetup: Thread? = null

    @Volatile
    private var tvFrequencyMhz: Int? = null

    @Volatile
    private var session: CaptureSession? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_CAPTURE -> startCapture(intent)
            ACTION_PLAY_ON_TV -> playOnTv()
            ACTION_STOP -> shutDown()
            else -> arm()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseResources()
        super.onDestroy()
    }

    override fun onClientsChanged(count: Int) {
        if (count == 0) tvFrequencyMhz = null
        val warning = wifiWarning(count)
        state.update { it.copy(clients = count, wifiWarning = warning) }
        refreshNotification()
    }

    override fun onViewerReport(report: ViewerReport) {
        tvFrequencyMhz = LinkReport.parse(report.details)?.frequencyMhz
        session?.changeBitrate(BitratePolicy.bitrateFor(tvFrequencyMhz))
        val warning = wifiWarning(server.clientCount)
        state.update { it.copy(wifiWarning = warning) }
    }

    private fun wifiWarning(viewers: Int): String? =
        if (viewers > 0 && SystemHotspot.isOn()) {
            WifiAdvice.warning(WifiClientCheck.homeWifi(this), tvFrequencyMhz)
        } else {
            null
        }

    override fun senderDiagnostics(): String = buildString {
        val current = session
        if (current == null) {
            append("sem captura")
        } else {
            append("video ${current.size.width}x${current.size.height} ${ScreenEncoder.DEFAULT_FRAME_RATE} fps, bitrate ${current.bitrate / 1000} kbps")
            append("\n${current.audioStatus}")
        }
        wifiWarning(server.clientCount)?.let { append("\nAVISO: $it") }
    }

    override fun onKeyFrameRequested() {
        session?.requestKeyFrame()
    }

    override fun onConfig(message: ByteArray) {
        server.publishConfig(message)
    }

    override fun onFrame(message: ByteArray, isKeyFrame: Boolean) {
        server.publishFrame(message, isKeyFrame)
    }

    override fun onStopped(reason: String?) {
        mainThread.post { endCapture(reason) }
    }

    private fun endCapture(reason: String?) {
        val ended = session ?: return
        session = null
        lid.restore()
        ended.close()
        server.clearAudio()
        runCatching { ended.projection.stop() }
        state.update { it.copy(capturing = false, error = reason) }
        refreshNotification()
    }

    override fun onAudioConfig(message: ByteArray) {
        server.publishAudioConfig(message)
    }

    override fun onAudio(message: ByteArray) {
        server.publishAudio(message)
    }

    private fun arm() {
        enterForeground(capturing = false)
        acquireWakeLock()
        if (session == null) lid.restore()
        if (serverRunning) return
        try {
            server.start()
            serverRunning = true
            state.update { it.copy(listening = true, error = null) }
        } catch (error: Exception) {
            state.update { it.copy(listening = false, error = "Nao foi possivel abrir a porta ${StreamEndpoint.PORT}: ${error.message}") }
        }
        refreshNotification()
    }

    private fun playOnTv() {
        arm()
        if (!serverRunning || tvSetup != null) return
        val credentials = HotspotSettings(this).load() ?: return
        val ownHotspot = hotspot ?: SystemHotspot(this).also { hotspot = it }
        val steps = ThorPlayOnTvSteps(this, ownHotspot, credentials, hasViewer = { state.snapshot.clients > 0 })
        state.update { it.copy(error = null, tvSetup = "Preparando...") }
        tvSetup = thread(name = "play-on-tv", isDaemon = true) {
            val failure = try {
                PlayOnTv(steps) { progress -> state.update { it.copy(tvSetup = progress) } }.run()
                null
            } catch (_: InterruptedException) {
                return@thread
            } catch (error: Exception) {
                "Nao deu para jogar na TV: ${error.message}"
            }
            mainThread.post { finishTvSetup(ownHotspot, failure) }
        }
    }

    private fun finishTvSetup(ownHotspot: SystemHotspot, failure: String?) {
        if (hotspot !== ownHotspot) return
        tvSetup = null
        state.update { it.copy(tvSetup = null, error = failure) }
    }

    private fun startCapture(intent: Intent) {
        arm()
        if (!serverRunning) return
        enterForeground(capturing = true)
        endCapture(null)

        val data = intent.getParcelableExtraCompat<Intent>(EXTRA_PROJECTION_DATA)
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        if (data == null) {
            state.update { it.copy(error = "Permissao de captura ausente.") }
            return
        }

        var projection: MediaProjection? = null
        try {
            val manager = getSystemService(MediaProjectionManager::class.java)
            val granted = manager.getMediaProjection(resultCode, data)
                ?: throw IllegalStateException("o sistema recusou a permissao de captura")
            projection = granted
            val (screenWidth, screenHeight) = physicalScreenSize()
            val size = VideoSize.landscape(screenWidth, screenHeight)
            granted.registerCallback(
                object : MediaProjection.Callback() {
                    override fun onStop() {
                        mainThread.post { endCapture("A captura de tela foi encerrada pelo sistema.") }
                    }
                },
                mainThread,
            )
            session = CaptureSession.start(granted, size, resources.displayMetrics.densityDpi, BitratePolicy.bitrateFor(tvFrequencyMhz), this, this)
            lid.keepAwakeWhenClosed()
            state.update { it.copy(capturing = true, error = null) }
        } catch (error: Exception) {
            projection?.let { runCatching { it.stop() } }
            state.update { it.copy(capturing = false, error = "Falha ao iniciar a captura: ${error.message}") }
        }
        refreshNotification()
    }

    private fun physicalScreenSize(): Pair<Int, Int> {
        val mode = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)?.mode
        if (mode != null && mode.physicalWidth > 0 && mode.physicalHeight > 0) {
            return mode.physicalWidth to mode.physicalHeight
        }
        val metrics = resources.displayMetrics
        return metrics.widthPixels to metrics.heightPixels
    }

    private fun shutDown() {
        releaseResources()
        state.update { MirrorSnapshot() }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun releaseResources() {
        endCapture(null)
        tvSetup?.interrupt()
        tvSetup = null
        hotspot?.close()
        hotspot = null
        server.stop()
        serverRunning = false
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val power = getSystemService(PowerManager::class.java)
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ThorTvSender:stream").apply { acquire() }
    }

    private fun enterForeground(capturing: Boolean) {
        val notification = buildNotification(state.snapshot)
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> {
                val type = if (capturing) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                }
                startForeground(NOTIFICATION_ID, notification, type)
            }
            capturing -> startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            else -> startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun refreshNotification() {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(state.snapshot))
    }

    private fun buildNotification(snapshot: MirrorSnapshot): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Transmissao para a TV", NotificationManager.IMPORTANCE_LOW)
        )
        val text = when {
            snapshot.capturing -> "Transmitindo para a TV"
            snapshot.tvWaitingForStream -> "TV conectada. Toque para transmitir."
            else -> "Aguardando a TV"
        }
        val open = Intent(this, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_AUTO_START, snapshot.tvWaitingForStream)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Thor TV Sender")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentIntent(pending)
            .setOngoing(true)
            .build()
    }

    companion object {
        const val ACTION_ARM = "com.aynthor.tvsender.ARM"
        const val ACTION_START_CAPTURE = "com.aynthor.tvsender.START_CAPTURE"
        const val ACTION_PLAY_ON_TV = "com.aynthor.tvsender.PLAY_ON_TV"
        const val ACTION_STOP = "com.aynthor.tvsender.STOP"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_PROJECTION_DATA = "projection_data"
        private const val CHANNEL_ID = "mirror"
        private const val NOTIFICATION_ID = 1

        fun arm(context: Context) = start(context, intentFor(context, ACTION_ARM))

        fun playOnTv(context: Context) = start(context, intentFor(context, ACTION_PLAY_ON_TV))

        fun stop(context: Context) = start(context, intentFor(context, ACTION_STOP))

        fun startCapture(context: Context, resultCode: Int, data: Intent) = start(
            context,
            intentFor(context, ACTION_START_CAPTURE)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_PROJECTION_DATA, data),
        )

        private fun intentFor(context: Context, action: String): Intent =
            Intent(context, MirrorService::class.java).setAction(action)

        private fun start(context: Context, intent: Intent) {
            context.startForegroundService(intent)
        }
    }
}

@Suppress("DEPRECATION")
private inline fun <reified T : android.os.Parcelable> Intent.getParcelableExtraCompat(name: String): T? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) getParcelableExtra(name, T::class.java) else getParcelableExtra(name)

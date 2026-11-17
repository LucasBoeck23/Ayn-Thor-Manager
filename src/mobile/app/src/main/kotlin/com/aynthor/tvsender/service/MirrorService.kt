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
import android.view.Display
import com.aynthor.tvsender.capture.GameAudioCapture
import com.aynthor.tvsender.capture.PcmAudioStreamer
import com.aynthor.tvsender.capture.ScreenEncoder
import com.aynthor.tvsender.net.StreamServer
import com.aynthor.tvsender.net.TvControl
import com.aynthor.tvsender.net.ViewerReport
import com.aynthor.tvsender.state.MirrorSnapshot
import com.aynthor.tvsender.state.MirrorState
import com.aynthor.tvsender.ui.MainActivity
import com.aynthor.tvsender.video.VideoSize
import kotlin.concurrent.thread

class MirrorService : Service(), StreamServer.Listener, ScreenEncoder.Sink, PcmAudioStreamer.Sink {
    private val state = MirrorState.shared
    private var server: StreamServer? = null
    private var encoder: ScreenEncoder? = null
    private val mainThread = Handler(Looper.getMainLooper())
    private var capture: Capture? = null
    private var pcmAudio: PcmAudioStreamer? = null

    @Volatile
    private var audioStatus: String? = null

    private class Capture(
        val projection: MediaProjection,
        val size: VideoSize,
        val densityDpi: Int,
    )
    private var wakeLock: PowerManager.WakeLock? = null

    @Volatile
    private var videoSize: VideoSize? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_CAPTURE -> startCapture(intent)
            ACTION_TOGGLE_TV_STATS -> toggleTvStats()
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
        state.update { it.copy(clients = count) }
        refreshNotification()
    }

    override fun onViewerReport(report: ViewerReport) {
        val warning = WifiClientCheck.warning(this)
        state.update { it.copy(wifiWarning = warning) }
    }

    override fun senderDiagnostics(): String = buildString {
        val size = videoSize
        if (size == null) {
            append("sem captura")
        } else {
            append("video ${size.width}x${size.height} ${ScreenEncoder.DEFAULT_FRAME_RATE} fps, bitrate ${ScreenEncoder.DEFAULT_BITRATE / 1000} kbps")
            if (encoder != null) audioStatus?.let { append("\n$it") }
        }
        WifiClientCheck.warning(this@MirrorService)?.let { append("\nAVISO: $it") }
    }

    override fun onKeyFrameRequested() {
        encoder?.requestKeyFrame()
    }

    override fun onConfig(message: ByteArray) {
        server?.publishConfig(message)
    }

    override fun onFrame(message: ByteArray, isKeyFrame: Boolean) {
        server?.publishFrame(message, isKeyFrame)
    }

    override fun onStopped(reason: String?) {
        mainThread.post { endCapture(reason) }
    }

    private fun endCapture(reason: String?) {
        val ended = capture ?: return
        capture = null
        closeEncoder()
        videoSize = null
        runCatching { ended.projection.stop() }
        state.update { it.copy(capturing = false, error = reason) }
        refreshNotification()
    }

    private fun closeEncoder() {
        encoder?.close()
        encoder = null
        pcmAudio?.stop()
        pcmAudio = null
        server?.clearAudio()
    }

    private fun startPcmAudio(current: Capture) {
        val streamer = PcmAudioStreamer(current.projection, this)
        audioStatus = try {
            streamer.start()
            pcmAudio = streamer
            "audio PCM ${GameAudioCapture.SAMPLE_RATE / 1000} kHz estereo"
        } catch (error: Exception) {
            "sem audio: ${error.message}"
        }
    }

    override fun onAudioConfig(message: ByteArray) {
        server?.publishAudioConfig(message)
    }

    override fun onAudio(message: ByteArray) {
        server?.publishAudio(message)
    }

    private fun startEncoder(current: Capture) {
        startPcmAudio(current)
        val newEncoder = ScreenEncoder(
            current.projection,
            current.size,
            current.densityDpi,
            ScreenEncoder.EncoderSettings(),
            this,
        )
        newEncoder.start()
        encoder = newEncoder
    }

    private fun arm() {
        enterForeground(capturing = false)
        acquireWakeLock()
        val warning = WifiClientCheck.warning(this)
        state.update { it.copy(wifiWarning = warning) }
        if (server != null) return
        val newServer = StreamServer(StreamServer.DEFAULT_PORT, this)
        try {
            newServer.start()
            server = newServer
            state.update { it.copy(listening = true, error = null) }
        } catch (error: Exception) {
            state.update { it.copy(listening = false, error = "Nao foi possivel abrir a porta ${StreamServer.DEFAULT_PORT}: ${error.message}") }
        }
        refreshNotification()
    }

    private fun startCapture(intent: Intent) {
        arm()
        if (server == null) return
        enterForeground(capturing = true)
        endCapture(null)

        val data = intent.getParcelableExtraCompat<Intent>(EXTRA_PROJECTION_DATA)
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        if (data == null) {
            state.update { it.copy(error = "Permissao de captura ausente.") }
            return
        }

        try {
            val manager = getSystemService(MediaProjectionManager::class.java)
            val projection = manager.getMediaProjection(resultCode, data)
                ?: throw IllegalStateException("o sistema recusou a permissao de captura")
            val metrics = resources.displayMetrics
            val (screenWidth, screenHeight) = physicalScreenSize()
            val size = VideoSize.landscape(screenWidth, screenHeight)
            projection.registerCallback(
                object : MediaProjection.Callback() {
                    override fun onStop() {
                        mainThread.post { endCapture("A captura de tela foi encerrada pelo sistema.") }
                    }
                },
                mainThread,
            )
            val started = Capture(projection, size, metrics.densityDpi)
            capture = started
            videoSize = size
            startEncoder(started)
            state.update { it.copy(capturing = true, error = null) }
        } catch (error: Exception) {
            state.update { it.copy(capturing = false, error = "Falha ao iniciar a captura: ${error.message}") }
        }
        refreshNotification()
    }

    private fun toggleTvStats() {
        val activeServer = server ?: return
        val visible = !state.snapshot.tvStatsVisible
        state.update { it.copy(tvStatsVisible = visible) }
        thread(name = "tv-control", isDaemon = true) {
            activeServer.sendControl(TvControl.KIND_STATS, TvControl.showStats(visible))
        }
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
        server?.stop()
        server = null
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
        const val ACTION_STOP = "com.aynthor.tvsender.STOP"
        const val ACTION_TOGGLE_TV_STATS = "com.aynthor.tvsender.TOGGLE_TV_STATS"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_PROJECTION_DATA = "projection_data"
        private const val CHANNEL_ID = "mirror"
        private const val NOTIFICATION_ID = 1

        fun arm(context: Context) = start(context, intentFor(context, ACTION_ARM))

        fun stop(context: Context) = start(context, intentFor(context, ACTION_STOP))

        fun toggleTvStats(context: Context) =
            start(context, intentFor(context, ACTION_TOGGLE_TV_STATS))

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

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
import com.aynthor.tvsender.net.AssetManagerSource
import com.aynthor.tvsender.net.StreamServer
import com.aynthor.tvsender.net.TvControl
import com.aynthor.tvsender.net.ViewerReport
import com.aynthor.tvsender.rtc.SignalMessages
import com.aynthor.tvsender.rtc.WebRtcStreamer
import com.aynthor.tvsender.state.DiagnosticsLog
import com.aynthor.tvsender.state.MirrorSnapshot
import com.aynthor.tvsender.state.MirrorState
import com.aynthor.tvsender.ui.MainActivity
import com.aynthor.tvsender.video.BitrateController
import com.aynthor.tvsender.video.ThroughputMeter
import com.aynthor.tvsender.video.VideoSize
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class MirrorService : Service(), StreamServer.Listener, ScreenEncoder.Sink, PcmAudioStreamer.Sink {
    private val state = MirrorState.shared
    private var server: StreamServer? = null
    private var encoder: ScreenEncoder? = null
    private var bitrate = BitrateController()
    private val throughput = ThroughputMeter()
    private var webRtc: WebRtcStreamer? = null
    private val mainThread = Handler(Looper.getMainLooper())
    private var capture: Capture? = null
    private var rtcActive = false
    private var pcmAudio: PcmAudioStreamer? = null
    private var diagnosticsLog: DiagnosticsLog? = null
    private var diagnosticsTimer: ScheduledExecutorService? = null

    @Volatile
    private var audioStatus: String? = null

    private class Capture(
        val projection: MediaProjection,
        val size: VideoSize,
        val densityDpi: Int,
        val screenWidth: Int,
        val screenHeight: Int,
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
        logEvent("TVs conectadas: $count")
        state.update { it.copy(clients = count, tvReport = if (count == 0) null else it.tvReport) }
        refreshNotification()
        mainThread.post { selectVideoPath() }
    }

    override fun onViewerReport(report: ViewerReport) {
        val warning = WifiClientCheck.warning(this)
        state.update { it.copy(tvReport = report.summary, sender = senderDiagnostics(), wifiWarning = warning) }
        if (report.isBehind()) applyBitrate(bitrate.onCongestion(System.currentTimeMillis()))
    }

    override fun senderDiagnostics(): String = buildString {
        val size = videoSize
        if (size == null) {
            append("sem captura")
        } else {
            val sentKbps = throughput.bitsPerSecond(System.currentTimeMillis()) / 1000
            append("video ${size.width}x${size.height} ${ScreenEncoder.DEFAULT_FRAME_RATE} fps, bitrate ${bitrate.currentBps / 1000} kbps (saindo $sentKbps kbps)")
            encoder?.encodeLatency?.describe()?.let { append("\ncodificacao: $it") }
            if (encoder != null) audioStatus?.let { append("\n$it") }
        }
        webRtc?.describe()?.let { append("\n$it") }
        WifiClientCheck.warning(this@MirrorService)?.let { append("\nAVISO: $it") }
    }

    override fun onRtcPeerOpened(peer: StreamServer.RtcChannel) {
        val streamer = webRtc
        if (streamer == null) {
            peer.send(SignalMessages.unavailable("WebRTC nao carregou no Thor"))
            return
        }
        streamer.onPeerOpened(peer)
    }

    override fun onRtcSignal(peerId: Int, text: String) {
        webRtc?.onSignal(peerId, text)
    }

    override fun onTune(settings: Map<String, String>): String {
        val streamer = webRtc ?: return "WebRTC nao carregou"
        return "aplicado: " + streamer.applyProfile(settings).describe()
    }

    override fun onRtcPeerClosed(peerId: Int) {
        webRtc?.onPeerClosed(peerId)
    }

    override fun onKeyFrameRequested() {
        encoder?.requestKeyFrame()
    }

    override fun onConfig(message: ByteArray) {
        server?.publishConfig(message)
    }

    override fun onFrame(message: ByteArray, isKeyFrame: Boolean) {
        val activeServer = server ?: return
        val now = System.currentTimeMillis()
        throughput.record(message.size, now)
        if (isKeyFrame) bitrate.onKeyFrame(now)
        activeServer.publishFrame(message, isKeyFrame)
        val backlog = activeServer.maxBacklogMicros() ?: return
        applyBitrate(bitrate.onBacklog(backlog, now, throughput.bitsPerSecond(now)))
    }

    override fun onCongestion() {
        applyBitrate(bitrate.onCongestion(System.currentTimeMillis()))
    }

    private fun applyBitrate(bitsPerSecond: Int?) {
        if (bitsPerSecond != null) encoder?.setBitrate(bitsPerSecond)
    }

    override fun onStopped(reason: String?) {
        mainThread.post { endCapture(reason) }
    }

    private fun endCapture(reason: String?) {
        val ended = capture ?: return
        capture = null
        logEvent("captura encerrada: ${reason ?: "normal"}")
        if (rtcActive) webRtc?.stopCapture()
        rtcActive = false
        closeMseEncoder()
        videoSize = null
        runCatching { ended.projection.stop() }
        state.update { it.copy(capturing = false, error = reason) }
        refreshNotification()
    }

    private fun selectVideoPath() {
        val current = capture ?: return
        val activeServer = server ?: return
        val streamer = webRtc
        val wantsRtc = streamer != null && activeServer.rtcPeerCount > 0
        try {
            if (wantsRtc) {
                if (rtcActive) return
                closeMseEncoder()
                streamer?.startCapture(current.projection, current.screenWidth, current.screenHeight, current.densityDpi)
                rtcActive = true
            } else {
                if (rtcActive) streamer?.stopCapture()
                rtcActive = false
                if (encoder == null) startMseEncoder(current)
            }
        } catch (error: Exception) {
            state.update { it.copy(error = "Falha ao trocar o caminho do video: ${error.message}") }
        }
    }

    private fun closeMseEncoder() {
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
        logEvent(audioStatus ?: "audio sem estado")
    }

    override fun onAudioConfig(message: ByteArray) {
        server?.publishAudioConfig(message)
    }

    override fun onAudio(message: ByteArray) {
        server?.publishAudio(message)
    }

    private fun startMseEncoder(current: Capture) {
        startPcmAudio(current)
        val newEncoder = ScreenEncoder(
            current.projection,
            current.size,
            current.densityDpi,
            ScreenEncoder.EncoderSettings(bitrate = startBitrate()),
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
        if (webRtc == null) webRtc = runCatching { WebRtcStreamer(this) }.getOrNull()
        val newServer = StreamServer(
            StreamServer.DEFAULT_PORT,
            AssetManagerSource(assets),
            this,
            pageVersion = installedVersion(),
        )
        try {
            newServer.start()
            server = newServer
            startDiagnosticsLog()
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
            val size = VideoSize.landscape(screenWidth, screenHeight, VideoSize.TV_MAX_LONG_SIDE)
            projection.registerCallback(
                object : MediaProjection.Callback() {
                    override fun onStop() {
                        mainThread.post { endCapture("A captura de tela foi encerrada pelo sistema.") }
                    }
                },
                mainThread,
            )
            capture = Capture(projection, size, metrics.densityDpi, screenWidth, screenHeight)
            videoSize = size
            logEvent("captura iniciada ${size.width}x${size.height}")
            selectVideoPath()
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

    private fun installedVersion(): String =
        runCatching { packageManager.getPackageInfo(packageName, 0).lastUpdateTime.toString() }.getOrDefault("")

    private fun physicalScreenSize(): Pair<Int, Int> {
        val mode = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)?.mode
        if (mode != null && mode.physicalWidth > 0 && mode.physicalHeight > 0) {
            return mode.physicalWidth to mode.physicalHeight
        }
        val metrics = resources.displayMetrics
        return metrics.widthPixels to metrics.heightPixels
    }

    private fun startBitrate(): Int {
        bitrate = BitrateController(startBps = ScreenEncoder.DEFAULT_BITRATE)
        return bitrate.currentBps
    }

    private fun shutDown() {
        releaseResources()
        state.update { MirrorSnapshot() }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun releaseResources() {
        endCapture(null)
        webRtc?.release()
        webRtc = null
        closeMseEncoder()
        stopDiagnosticsLog()
        server?.stop()
        server = null
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
    }

    private fun startDiagnosticsLog() {
        if (diagnosticsTimer != null) return
        val directory = getExternalFilesDir(null) ?: filesDir
        diagnosticsLog = DiagnosticsLog(File(directory, DiagnosticsLog.FILE_NAME)).also { it.append("evento: servico armado") }
        diagnosticsTimer = Executors.newSingleThreadScheduledExecutor().also {
            it.scheduleWithFixedDelay(
                { runCatching { writeDiagnostics() } },
                DIAGNOSTICS_INTERVAL_MILLIS,
                DIAGNOSTICS_INTERVAL_MILLIS,
                TimeUnit.MILLISECONDS,
            )
        }
    }

    private fun writeDiagnostics() {
        val activeServer = server ?: return
        if (videoSize == null && activeServer.clientCount == 0) return
        diagnosticsLog?.append(activeServer.diagnosticsText())
    }

    private fun stopDiagnosticsLog() {
        diagnosticsTimer?.shutdownNow()
        diagnosticsTimer = null
        diagnosticsLog?.append("evento: servico encerrado")
        diagnosticsLog = null
    }

    private fun logEvent(text: String) {
        diagnosticsLog?.append("evento: $text")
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
        private const val DIAGNOSTICS_INTERVAL_MILLIS = 5000L

        fun arm(context: Context) = start(context, Intent(context, MirrorService::class.java).setAction(ACTION_ARM))

        fun stop(context: Context) = start(context, Intent(context, MirrorService::class.java).setAction(ACTION_STOP))

        fun toggleTvStats(context: Context) =
            start(context, Intent(context, MirrorService::class.java).setAction(ACTION_TOGGLE_TV_STATS))

        fun startCapture(context: Context, resultCode: Int, data: Intent) = start(
            context,
            Intent(context, MirrorService::class.java)
                .setAction(ACTION_START_CAPTURE)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_PROJECTION_DATA, data),
        )

        private fun start(context: Context, intent: Intent) {
            context.startForegroundService(intent)
        }
    }
}

@Suppress("DEPRECATION")
private inline fun <reified T : android.os.Parcelable> Intent.getParcelableExtraCompat(name: String): T? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) getParcelableExtra(name, T::class.java) else getParcelableExtra(name)

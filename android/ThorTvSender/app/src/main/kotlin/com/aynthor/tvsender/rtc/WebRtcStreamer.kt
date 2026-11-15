package com.aynthor.tvsender.rtc

import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.view.Surface
import com.aynthor.tvsender.capture.GameAudioCapture
import com.aynthor.tvsender.net.StreamServer
import com.aynthor.tvsender.video.VideoSize
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RTCStatsReport
import org.webrtc.RtpParameters
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule

class WebRtcStreamer(context: Context) {
    private class Peer(val channel: StreamServer.RtcChannel) {
        var connection: PeerConnection? = null
        var transceiver: RtpTransceiver? = null
        var offerSent = false
        var state = "aguardando captura"
        var stats: String? = null
        var audioStats: String? = null
        var lastBytesSent = 0L
        var lastStatsMicros = 0.0
        var lastAudioBytesSent = 0L
        var lastAudioStatsMicros = 0.0
    }

    private val appContext = context.applicationContext
    private val executor = Executors.newSingleThreadScheduledExecutor { runnable -> Thread(runnable, "webrtc-streamer") }
    private val eglBase: EglBase = EglBase.create()
    private val audioFeed = CapturedAudioFeed()
    private val audioModule: JavaAudioDeviceModule
    private val factory: PeerConnectionFactory
    private val peers = mutableMapOf<Int, Peer>()

    private var helper: SurfaceTextureHelper? = null
    private var source: VideoSource? = null
    private var track: VideoTrack? = null
    private var display: VirtualDisplay? = null
    private var gameAudio: GameAudioCapture? = null
    private var audioSource: AudioSource? = null
    private var audioTrack: AudioTrack? = null
    private var audioError: String? = null
    private var captureError: String? = null
    private var screenWidth = 0
    private var screenHeight = 0
    private var densityDpi = 0

    @Volatile
    var profile = RtcProfile()
        private set

    @Volatile
    private var summary: String = "WebRTC: sem TV"

    init {
        initializeOnce(appContext)
        audioModule = JavaAudioDeviceModule.builder(appContext)
            .setInputSampleRate(GameAudioCapture.SAMPLE_RATE)
            .setUseStereoInput(true)
            .setUseHardwareAcousticEchoCanceler(false)
            .setUseHardwareNoiseSuppressor(false)
            .setAudioBufferCallback(audioFeed)
            .createAudioDeviceModule()
        audioModule.setAudioRecordEnabled(false)
        factory = PeerConnectionFactory.builder()
            .setOptions(PeerConnectionFactory.Options().apply { disableNetworkMonitor = true })
            .setAudioDeviceModule(audioModule)
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true))
            .createPeerConnectionFactory()
        executor.scheduleWithFixedDelay({ collectStats() }, STATS_PERIOD_MILLIS, STATS_PERIOD_MILLIS, TimeUnit.MILLISECONDS)
    }

    fun describe(): String = summary

    private fun post(block: () -> Unit) {
        runCatching { executor.execute(block) }
    }

    fun startCapture(projection: MediaProjection, screenWidth: Int, screenHeight: Int, densityDpi: Int) = post {
        stopCaptureNow()
        captureError = null
        this.screenWidth = screenWidth
        this.screenHeight = screenHeight
        this.densityDpi = densityDpi
        val size = captureSize()
        try {
            val newHelper = SurfaceTextureHelper.create("rtc-capture", eglBase.eglBaseContext)
                ?: throw IllegalStateException("sem contexto de video")
            newHelper.setTextureSize(size.width, size.height)
            val newSource = factory.createVideoSource(false)
            newSource.adaptOutputFormat(size.width, size.height, profile.frameRate)
            newHelper.startListening { frame -> newSource.capturerObserver.onFrameCaptured(frame) }
            newSource.capturerObserver.onCapturerStarted(true)
            display = projection.createVirtualDisplay(
                DISPLAY_NAME,
                size.width,
                size.height,
                densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                Surface(newHelper.surfaceTexture),
                null,
                null,
            )
            helper = newHelper
            source = newSource
            track = factory.createVideoTrack(TRACK_ID, newSource)
            startGameAudio(projection)
            peers.values.forEach(::offer)
        } catch (error: Exception) {
            stopCaptureNow()
            val reason = "WebRTC indisponivel: ${error.message}"
            captureError = reason
            peers.values.forEach { it.channel.send(SignalMessages.unavailable(reason)) }
        }
        refreshSummary()
    }

    private fun startGameAudio(projection: MediaProjection) {
        audioError = null
        try {
            val capture = GameAudioCapture.start(projection)
            gameAudio = capture
            audioFeed.capture = capture
            val newAudioSource = factory.createAudioSource(rawAudioConstraints())
            audioSource = newAudioSource
            audioTrack = factory.createAudioTrack(AUDIO_TRACK_ID, newAudioSource)
        } catch (error: Exception) {
            stopGameAudio()
            audioError = "sem audio: ${error.message}"
        }
    }

    private fun rawAudioConstraints() = MediaConstraints().apply {
        RAW_AUDIO_CONSTRAINTS.forEach { mandatory.add(MediaConstraints.KeyValuePair(it, "false")) }
    }

    private fun stopGameAudio() {
        audioFeed.capture = null
        runCatching { gameAudio?.stop() }
        runCatching { audioTrack?.dispose() }
        runCatching { audioSource?.dispose() }
        gameAudio = null
        audioTrack = null
        audioSource = null
    }

    fun applyProfile(settings: Map<String, String>): RtcProfile {
        val next = profile.with(settings)
        post {
            val previous = profile
            profile = next
            val size = captureSize()
            if (display != null && size.width > 0) {
                runCatching { helper?.setTextureSize(size.width, size.height) }
                runCatching { display?.resize(size.width, size.height, densityDpi) }
                runCatching { source?.adaptOutputFormat(size.width, size.height, next.frameRate) }
            }
            peers.values.forEach { peer ->
                if (next.baselineOnly != previous.baselineOnly) {
                    offer(peer)
                } else {
                    peer.transceiver?.let(::limitSender)
                }
            }
            refreshSummary()
        }
        return next
    }

    private fun captureSize(): VideoSize =
        if (screenWidth > 0 && screenHeight > 0) {
            VideoSize.landscape(screenWidth, screenHeight, profile.maxLongSide)
        } else {
            VideoSize(0, 0)
        }

    fun stopCapture() {
        val done = runCatching {
            executor.submit {
                peers.values.forEach { peer ->
                    closeConnection(peer)
                    peer.channel.send(SignalMessages.bye())
                }
                stopCaptureNow()
                refreshSummary()
            }
        }.getOrNull() ?: return
        runCatching { done.get(STOP_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS) }
    }

    fun onPeerOpened(channel: StreamServer.RtcChannel) = post {
        val peer = Peer(channel)
        peers[channel.id] = peer
        val error = captureError
        when {
            error != null -> channel.send(SignalMessages.unavailable(error))
            track != null -> offer(peer)
        }
        refreshSummary()
    }

    fun onSignal(peerId: Int, text: String) = post {
        val peer = peers[peerId] ?: return@post
        val signal = SignalMessages.parse(text) ?: return@post
        if (signal.type == SignalMessages.TYPE_ANSWER && signal.sdp != null) {
            peer.connection?.setRemoteDescription(
                LoggingSdpObserver { failure -> post { peer.state = "resposta recusada: $failure" } },
                SessionDescription(SessionDescription.Type.ANSWER, OpusStereo.enable(signal.sdp, AUDIO_BITRATE_BPS)),
            )
            peer.state = "conectando"
        }
        refreshSummary()
    }

    fun onPeerClosed(peerId: Int) = post {
        peers.remove(peerId)?.let(::closeConnection)
        refreshSummary()
    }

    fun release() {
        post {
            peers.values.forEach(::closeConnection)
            peers.clear()
            stopCaptureNow()
            factory.dispose()
            audioModule.release()
            eglBase.release()
        }
        executor.shutdown()
    }

    private fun offer(peer: Peer) {
        val videoTrack = track ?: return
        closeConnection(peer)
        val configuration = PeerConnection.RTCConfiguration(emptyList()).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
            tcpCandidatePolicy = PeerConnection.TcpCandidatePolicy.DISABLED
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            enableCpuOveruseDetection = false
        }
        val connection = factory.createPeerConnection(configuration, PeerObserver(peer)) ?: run {
            peer.state = "falha ao criar conexao"
            return
        }
        peer.connection = connection
        peer.offerSent = false
        val transceiver = connection.addTransceiver(
            videoTrack,
            RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_ONLY, listOf(STREAM_ID)),
        )
        peer.transceiver = transceiver
        preferH264(transceiver)
        limitSender(transceiver)
        audioTrack?.let { gameTrack ->
            val audioTransceiver = connection.addTransceiver(
                gameTrack,
                RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_ONLY, listOf(STREAM_ID)),
            )
            limitAudioSender(audioTransceiver)
        }
        val onFailure: (String) -> Unit = { failure -> post { peer.state = "oferta falhou: $failure" } }
        connection.createOffer(object : LoggingSdpObserver(onFailure) {
            override fun onCreateSuccess(description: SessionDescription) {
                connection.setLocalDescription(object : LoggingSdpObserver(onFailure) {
                    override fun onSetSuccess() {
                        executor.schedule({
                            if (peer.connection === connection) sendOfferWhenGathered(peer)
                        }, GATHERING_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
                    }
                }, description)
            }
        }, MediaConstraints())
        peer.state = "negociando"
    }

    private fun preferH264(transceiver: RtpTransceiver) {
        val codecs = factory.getRtpSenderCapabilities(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO).codecs
        val ordered = CodecOrder.preferH264(codecs, profile.baselineOnly, { it.name }) { it.parameters?.get("profile-level-id") }
        runCatching { transceiver.setCodecPreferences(ordered) }
    }

    private fun limitSender(transceiver: RtpTransceiver) {
        val sender = transceiver.sender
        val parameters = sender.parameters
        parameters.degradationPreference = if (profile.keepFrameRate) {
            RtpParameters.DegradationPreference.MAINTAIN_FRAMERATE
        } else {
            RtpParameters.DegradationPreference.BALANCED
        }
        val current = profile
        parameters.encodings.forEach { encoding ->
            encoding.maxBitrateBps = current.maxKbps * 1000
            encoding.minBitrateBps = minOf(MIN_BITRATE_BPS, current.maxKbps * 1000)
            encoding.maxFramerate = current.frameRate
        }
        sender.setParameters(parameters)
    }

    private fun limitAudioSender(transceiver: RtpTransceiver) {
        val sender = transceiver.sender
        val parameters = sender.parameters
        parameters.encodings.forEach { it.maxBitrateBps = AUDIO_BITRATE_BPS }
        runCatching { sender.setParameters(parameters) }
    }

    private fun sendOfferWhenGathered(peer: Peer) {
        val connection = peer.connection ?: return
        if (peer.offerSent) return
        val description = connection.localDescription ?: return
        peer.offerSent = true
        peer.channel.send(SignalMessages.offer(description.description))
        peer.state = "oferta enviada"
    }

    private fun closeConnection(peer: Peer) {
        peer.connection?.let { connection ->
            runCatching { connection.close() }
            runCatching { connection.dispose() }
        }
        peer.connection = null
        peer.transceiver = null
        peer.offerSent = false
        peer.stats = null
        peer.audioStats = null
    }

    private fun stopCaptureNow() {
        stopGameAudio()
        runCatching { display?.release() }
        runCatching { helper?.stopListening() }
        runCatching { source?.capturerObserver?.onCapturerStopped() }
        runCatching { track?.dispose() }
        runCatching { source?.dispose() }
        runCatching { helper?.dispose() }
        display = null
        helper = null
        source = null
        track = null
    }

    private fun collectStats() {
        peers.values.forEach { peer ->
            peer.connection?.getStats { report ->
                post {
                    peer.stats = describeStats(peer, report)
                    peer.audioStats = describeAudio(peer, report)
                }
            }
        }
        refreshSummary()
    }

    private fun describeStats(peer: Peer, report: RTCStatsReport): String? {
        val outbound = report.statsMap.values.firstOrNull { it.type == "outbound-rtp" && it.members["kind"] == "video" }
            ?: return null
        val members = outbound.members
        val bytesSent = (members["bytesSent"] as? Number)?.toLong() ?: 0L
        val elapsedSeconds = (outbound.timestampUs - peer.lastStatsMicros) / 1_000_000
        val sendingKbps = if (peer.lastStatsMicros > 0 && elapsedSeconds > 0) {
            ((bytesSent - peer.lastBytesSent) * 8 / elapsedSeconds / 1000).toLong()
        } else {
            null
        }
        peer.lastBytesSent = bytesSent
        peer.lastStatsMicros = outbound.timestampUs
        val pair = report.statsMap.values.firstOrNull {
            it.type == "candidate-pair" && it.members["nominated"] == true && it.members["state"] == "succeeded"
        }
        val rttMs = (pair?.members?.get("currentRoundTripTime") as? Number)?.toDouble()?.times(1000)
        val availableKbps = (pair?.members?.get("availableOutgoingBitrate") as? Number)?.toLong()?.div(1000)
        return StatsText.outbound(
            width = (members["frameWidth"] as? Number)?.toInt(),
            height = (members["frameHeight"] as? Number)?.toInt(),
            fps = (members["framesPerSecond"] as? Number)?.toDouble(),
            targetKbps = (members["targetBitrate"] as? Number)?.toLong()?.div(1000),
            sendingKbps = sendingKbps,
            availableKbps = availableKbps,
            rttMs = rttMs,
            limitation = members["qualityLimitationReason"] as? String,
            encoder = members["encoderImplementation"] as? String,
        )
    }

    private fun describeAudio(peer: Peer, report: RTCStatsReport): String? {
        val outbound = report.statsMap.values.firstOrNull { it.type == "outbound-rtp" && it.members["kind"] == "audio" }
            ?: return null
        val bytesSent = (outbound.members["bytesSent"] as? Number)?.toLong() ?: 0L
        val elapsedSeconds = (outbound.timestampUs - peer.lastAudioStatsMicros) / 1_000_000
        val sendingKbps = if (peer.lastAudioStatsMicros > 0 && elapsedSeconds > 0) {
            ((bytesSent - peer.lastAudioBytesSent) * 8 / elapsedSeconds / 1000).toLong()
        } else {
            null
        }
        peer.lastAudioBytesSent = bytesSent
        peer.lastAudioStatsMicros = outbound.timestampUs
        val level = report.statsMap.values
            .firstOrNull { it.type == "media-source" && it.members["kind"] == "audio" }
            ?.members?.get("audioLevel") as? Number
        return StatsText.audio(sendingKbps, level?.toDouble())
    }

    private fun refreshSummary() {
        val body = when {
            captureError != null -> captureError ?: ""
            peers.isEmpty() -> "WebRTC: sem TV"
            else -> peers.values.joinToString("\n") { peer ->
                "WebRTC TV ${peer.channel.id}: ${peer.state}" +
                    (peer.stats?.let { ", $it" } ?: "") +
                    (peer.audioStats?.let { ", $it" } ?: "")
            }
        }
        val audio = audioError?.let { "\nWebRTC $it" } ?: ""
        summary = "$body$audio\nWebRTC ${profile.describe()}"
    }

    private inner class PeerObserver(private val peer: Peer) : PeerConnection.Observer {
        override fun onSignalingChange(state: PeerConnection.SignalingState) {}

        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {}

        override fun onConnectionChange(state: PeerConnection.PeerConnectionState) {
            post {
                peer.state = when (state) {
                    PeerConnection.PeerConnectionState.CONNECTED -> "conectada"
                    PeerConnection.PeerConnectionState.DISCONNECTED -> "sinal perdido"
                    PeerConnection.PeerConnectionState.FAILED -> "falhou"
                    else -> peer.state
                }
                refreshSummary()
            }
        }

        override fun onIceConnectionReceivingChange(receiving: Boolean) {}

        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {
            if (state == PeerConnection.IceGatheringState.COMPLETE) post { sendOfferWhenGathered(peer) }
        }

        override fun onIceCandidate(candidate: IceCandidate) {
            post {
                if (peer.offerSent && peer.connection != null) {
                    peer.channel.send(SignalMessages.candidate(candidate.sdp, candidate.sdpMid, candidate.sdpMLineIndex))
                }
            }
        }

        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) {}

        override fun onAddStream(stream: MediaStream) {}

        override fun onRemoveStream(stream: MediaStream) {}

        override fun onDataChannel(channel: DataChannel) {}

        override fun onRenegotiationNeeded() {}
    }

    private open class LoggingSdpObserver(private val onFailure: (String) -> Unit) : SdpObserver {
        override fun onCreateSuccess(description: SessionDescription) {}

        override fun onSetSuccess() {}

        override fun onCreateFailure(error: String) = onFailure(error)

        override fun onSetFailure(error: String) = onFailure(error)
    }

    companion object {
        const val MIN_BITRATE_BPS = 1_000_000
        private const val DISPLAY_NAME = "ThorTvSenderRtc"
        private const val TRACK_ID = "thor-screen"
        private const val AUDIO_TRACK_ID = "thor-game-audio"
        private const val AUDIO_BITRATE_BPS = 128_000
        private val RAW_AUDIO_CONSTRAINTS = listOf(
            "googEchoCancellation",
            "googAutoGainControl",
            "googNoiseSuppression",
            "googHighpassFilter",
        )
        private const val STREAM_ID = "thor"
        private const val STATS_PERIOD_MILLIS = 2_000L
        private const val GATHERING_TIMEOUT_MILLIS = 1_000L
        private const val STOP_TIMEOUT_MILLIS = 1_500L
        const val FIELD_TRIALS = "WebRTC-ForceSendPlayoutDelay/min_ms:0,max_ms:0/"

        @Volatile
        private var initialized = false

        @Synchronized
        private fun initializeOnce(context: Context) {
            if (initialized) return
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(context)
                    .setFieldTrials(FIELD_TRIALS)
                    .createInitializationOptions(),
            )
            initialized = true
        }
    }
}

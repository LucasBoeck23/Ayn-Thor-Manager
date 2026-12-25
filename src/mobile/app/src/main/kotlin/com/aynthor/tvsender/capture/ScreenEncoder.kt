package com.aynthor.tvsender.capture

import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.projection.MediaProjection
import android.os.Bundle
import android.os.Process
import android.view.Surface
import com.aynthor.core.StreamMessage
import com.aynthor.tvsender.video.VideoSize
import kotlin.concurrent.thread

class ScreenEncoder(
    private val projection: MediaProjection,
    private val size: VideoSize,
    private val densityDpi: Int,
    private val settings: EncoderSettings,
    private val sink: Sink,
) {
    interface Sink {
        fun onConfig(message: ByteArray)
        fun onFrame(message: ByteArray, isKeyFrame: Boolean)
        fun onStopped(reason: String?)
    }

    data class EncoderSettings(
        val bitrate: Int = BitratePolicy.SAFE_BITRATE,
        val frameRate: Int = DEFAULT_FRAME_RATE,
        val keyFrameIntervalSeconds: Int = DEFAULT_KEY_FRAME_INTERVAL_SECONDS,
    )

    private class ProfileChoice(val profile: Int, val level: Int?)


    private class Active(val codec: MediaCodec, val surface: Surface, val display: VirtualDisplay) {
        lateinit var worker: Thread
    }

    @Volatile
    private var active: Active? = null

    fun start() {
        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        encoder.configure(buildFormat(chooseProfile(encoder)), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val inputSurface = encoder.createInputSurface()
        encoder.start()
        val display = try {
            projection.createVirtualDisplay(
                DISPLAY_NAME,
                size.width,
                size.height,
                densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                inputSurface,
                null,
                null,
            ) ?: throw IllegalStateException("o Android nao criou a tela virtual")
        } catch (error: Exception) {
            releaseCodec(encoder, inputSurface)
            throw error
        }
        val started = Active(encoder, inputSurface, display)
        active = started
        started.worker = thread(name = "screen-encoder", isDaemon = true) { drain(started) }
    }

    @Volatile
    var bitrate = settings.bitrate
        private set

    @Synchronized
    fun changeBitrate(wanted: Int) {
        val current = active ?: return
        if (wanted == bitrate) return
        runCatching {
            current.codec.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, wanted) })
        }.onSuccess { bitrate = wanted }
    }

    fun requestKeyFrame() {
        val current = active ?: return
        runCatching {
            current.codec.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) })
        }
    }

    fun close() {
        release()
    }

    private fun stop(reason: String) {
        if (release()) sink.onStopped(reason)
    }

    private fun release(): Boolean {
        val current = synchronized(this) {
            val running = active ?: return false
            active = null
            running
        }
        current.worker.takeIf { it !== Thread.currentThread() }?.join(JOIN_MILLIS)
        runCatching { current.display.release() }
        releaseCodec(current.codec, current.surface)
        return true
    }

    private fun releaseCodec(codec: MediaCodec, surface: Surface) {
        runCatching { codec.stop() }
        runCatching { codec.release() }
        runCatching { surface.release() }
    }

    private fun chooseProfile(encoder: MediaCodec): ProfileChoice {
        val supported = runCatching {
            encoder.codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).profileLevels.toList()
        }.getOrDefault(emptyList())
        val profile = EncoderProfiles.pick(supported.map { it.profile })
        val level = EncoderProfiles.levelFor(size.width, size.height, settings.frameRate)
        val highestSupportedLevel = supported.filter { it.profile == profile }.maxOfOrNull { it.level }
        val usableLevel = level?.takeIf { highestSupportedLevel != null && it <= highestSupportedLevel }
        return ProfileChoice(profile, usableLevel)
    }

    private fun buildFormat(choice: ProfileChoice): MediaFormat =
        MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, size.width, size.height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, settings.bitrate)
            setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)
            setInteger(MediaFormat.KEY_FRAME_RATE, settings.frameRate)
            setFloat(KEY_MAX_FPS_TO_ENCODER, settings.frameRate.toFloat())
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, settings.keyFrameIntervalSeconds)
            setInteger(MediaFormat.KEY_PROFILE, choice.profile)
            choice.level?.let { setInteger(MediaFormat.KEY_LEVEL, it) }
            setInteger(MediaFormat.KEY_PRIORITY, 0)
            setInteger(MediaFormat.KEY_LATENCY, 1)
            setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
            setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, REPEAT_FRAME_AFTER_MICROS)
        }

    private fun drain(owner: Active) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY)
        val encoder = owner.codec
        val info = MediaCodec.BufferInfo()
        try {
            while (active === owner) {
                val index = encoder.dequeueOutputBuffer(info, DEQUEUE_TIMEOUT_MICROS)
                if (index < 0) continue
                val buffer = encoder.getOutputBuffer(index)
                if (buffer != null && info.size > 0) {
                    buffer.position(info.offset)
                    buffer.limit(info.offset + info.size)
                    val payload = ByteArray(info.size)
                    buffer.get(payload)
                    deliver(info, payload)
                }
                encoder.releaseOutputBuffer(index, false)
            }
        } catch (error: Exception) {
            stop("Falha no codificador: ${error.message}")
        }
    }

    private fun deliver(info: MediaCodec.BufferInfo, payload: ByteArray) {
        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
            sink.onConfig(StreamMessage.config(info.presentationTimeUs, size.width, size.height, payload))
            return
        }
        val isKey = info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
        sink.onFrame(StreamMessage.frame(isKey, info.presentationTimeUs, payload), isKey)
    }

    companion object {
        const val DEFAULT_FRAME_RATE = 60
        const val DEFAULT_KEY_FRAME_INTERVAL_SECONDS = 10
        private const val KEY_MAX_FPS_TO_ENCODER = "max-fps-to-encoder"
        private const val DISPLAY_NAME = "ThorTvSender"
        private const val DEQUEUE_TIMEOUT_MICROS = 100_000L
        private const val REPEAT_FRAME_AFTER_MICROS = 100_000L
        private const val JOIN_MILLIS = 1000L
    }
}

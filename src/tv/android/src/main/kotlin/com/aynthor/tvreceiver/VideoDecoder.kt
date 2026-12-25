package com.aynthor.tvreceiver

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Build
import android.os.Process
import android.view.Surface
import com.aynthor.core.H264
import com.aynthor.core.StreamEvent
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

class VideoDecoder(config: StreamEvent.VideoConfig, surface: Surface, private val onFailure: (Exception) -> Unit) {
    private val codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
    private val rendered = AtomicLong()
    private val skipped = AtomicLong()

    @Volatile
    private var running = true

    private val renderer: Thread

    val renderedFrames: Long get() = rendered.get()

    val skippedFrames: Long get() = skipped.get()

    val name: String

    val isLowLatency: Boolean

    init {
        try {
            name = codec.name
            isLowLatency = supportsLowLatency()
            codec.configure(formatFor(config), surface, null, 0)
            codec.start()
        } catch (error: Exception) {
            codec.release()
            throw error
        }
        renderer = thread(name = "video-renderer", isDaemon = true) { renderUntilReleased() }
    }

    fun offer(frame: StreamEvent.VideoFrame): Boolean {
        val index = codec.dequeueInputBuffer(INPUT_TIMEOUT_MICROS)
        if (index < 0) return false
        val input = codec.getInputBuffer(index) ?: return false
        val size = frame.payload.remaining()
        input.clear()
        input.put(frame.payload)
        codec.queueInputBuffer(index, 0, size, frame.ptsMicros, 0)
        return true
    }

    fun release() {
        running = false
        renderer.join(JOIN_MILLIS)
        runCatching { codec.stop() }
        runCatching { codec.release() }
    }

    private fun renderUntilReleased() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY)
        val info = MediaCodec.BufferInfo()
        try {
            while (running) renderNewest(info)
        } catch (error: Exception) {
            if (running) onFailure(error)
        }
    }

    private fun renderNewest(info: MediaCodec.BufferInfo) {
        var newest = codec.dequeueOutputBuffer(info, OUTPUT_TIMEOUT_MICROS)
        if (newest < 0) return
        while (true) {
            val next = codec.dequeueOutputBuffer(info, 0)
            if (next < 0) break
            codec.releaseOutputBuffer(newest, false)
            skipped.incrementAndGet()
            newest = next
        }
        codec.releaseOutputBuffer(newest, true)
        rendered.incrementAndGet()
    }

    private fun supportsLowLatency(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            codec.codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
                .isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency)

    private fun formatFor(config: StreamEvent.VideoConfig): MediaFormat {
        val sets = requireNotNull(H264.parameterSets(config.parameterSets)) { "configuracao H.264 sem SPS ou PPS" }
        return MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, config.width, config.height).apply {
            setByteBuffer("csd-0", ByteBuffer.wrap(sets.sps))
            setByteBuffer("csd-1", ByteBuffer.wrap(sets.pps))
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, MAX_FRAME_BYTES)
            setInteger(MediaFormat.KEY_PRIORITY, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && isLowLatency) setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
        }
    }

    companion object {
        private const val MAX_FRAME_BYTES = 2 * 1024 * 1024
        private const val INPUT_TIMEOUT_MICROS = 100_000L
        private const val OUTPUT_TIMEOUT_MICROS = 20_000L
        private const val JOIN_MILLIS = 500L
    }
}

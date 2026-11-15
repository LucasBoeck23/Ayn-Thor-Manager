package com.aynthor.tvsender.rtc

import com.aynthor.tvsender.capture.GameAudioCapture
import java.nio.ByteBuffer
import org.webrtc.audio.JavaAudioDeviceModule

class CapturedAudioFeed : JavaAudioDeviceModule.AudioBufferCallback {
    @Volatile
    var capture: GameAudioCapture? = null

    override fun onBuffer(
        buffer: ByteBuffer,
        audioFormat: Int,
        channelCount: Int,
        sampleRate: Int,
        bytesRead: Int,
        captureTimeNs: Long,
    ): Long {
        val source = capture
        val bytes = if (bytesRead > 0) bytesRead else buffer.capacity()
        val filled = source != null &&
            GameAudioCapture.matches(sampleRate, channelCount, audioFormat) &&
            source.readInto(buffer, bytes)
        if (!filled) waitOneBuffer()
        return captureTimeNs
    }

    private fun waitOneBuffer() {
        try {
            Thread.sleep(BUFFER_MILLIS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    companion object {
        private const val BUFFER_MILLIS = 10L
    }
}

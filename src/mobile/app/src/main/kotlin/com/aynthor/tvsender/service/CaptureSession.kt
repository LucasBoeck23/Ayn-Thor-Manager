package com.aynthor.tvsender.service

import android.media.projection.MediaProjection
import com.aynthor.tvsender.capture.GameAudioCapture
import com.aynthor.tvsender.capture.PcmAudioStreamer
import com.aynthor.tvsender.capture.ScreenEncoder
import com.aynthor.tvsender.video.VideoSize

class CaptureSession private constructor(
    val projection: MediaProjection,
    val size: VideoSize,
    private val encoder: ScreenEncoder,
    private val audio: PcmAudioStreamer?,
    val audioStatus: String,
) {
    val bitrate: Int get() = encoder.bitrate

    fun requestKeyFrame() = encoder.requestKeyFrame()

    fun changeBitrate(wanted: Int) = encoder.changeBitrate(wanted)

    fun close() {
        encoder.close()
        audio?.stop()
    }

    companion object {
        fun start(
            projection: MediaProjection,
            size: VideoSize,
            densityDpi: Int,
            bitrate: Int,
            videoSink: ScreenEncoder.Sink,
            audioSink: PcmAudioStreamer.Sink,
        ): CaptureSession {
            val audio = PcmAudioStreamer(projection, audioSink)
            val audioError = try {
                audio.start()
                null
            } catch (error: Exception) {
                error
            }
            val encoder = ScreenEncoder(projection, size, densityDpi, ScreenEncoder.EncoderSettings(bitrate = bitrate), videoSink)
            try {
                encoder.start()
            } catch (error: Exception) {
                if (audioError == null) audio.stop()
                throw error
            }
            val audioStatus = audioError?.let { "sem audio: ${it.message}" }
                ?: "audio PCM ${GameAudioCapture.SAMPLE_RATE / 1000} kHz estereo"
            return CaptureSession(projection, size, encoder, audio.takeIf { audioError == null }, audioStatus)
        }
    }
}

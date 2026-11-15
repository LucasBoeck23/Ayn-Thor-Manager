package com.aynthor.tvsender.capture

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import java.nio.ByteBuffer

class GameAudioCapture private constructor(private val record: AudioRecord) {
    private val readLock = Any()

    @Volatile
    private var running = true

    fun readInto(buffer: ByteBuffer, bytes: Int): Boolean = synchronized(readLock) {
        running && record.read(buffer, bytes, AudioRecord.READ_BLOCKING) > 0
    }

    fun readInto(chunk: ByteArray): Boolean = synchronized(readLock) {
        running && record.read(chunk, 0, chunk.size, AudioRecord.READ_BLOCKING) == chunk.size
    }

    fun stop() {
        running = false
        runCatching { record.stop() }
        synchronized(readLock) { runCatching { record.release() } }
    }

    companion object {
        const val SAMPLE_RATE = 48_000
        const val CHANNELS = 2
        private const val BUFFER_MILLIS = 40

        private val CAPTURED_USAGES = intArrayOf(
            AudioAttributes.USAGE_GAME,
            AudioAttributes.USAGE_MEDIA,
            AudioAttributes.USAGE_UNKNOWN,
        )

        fun matches(sampleRate: Int, channels: Int, audioFormat: Int): Boolean =
            sampleRate == SAMPLE_RATE && channels == CHANNELS && audioFormat == AudioFormat.ENCODING_PCM_16BIT

        @SuppressLint("MissingPermission")
        fun start(projection: MediaProjection): GameAudioCapture {
            val config = AudioPlaybackCaptureConfiguration.Builder(projection).apply {
                CAPTURED_USAGES.forEach(::addMatchingUsage)
            }.build()
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                .build()
            val minimum = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT)
            val wanted = SAMPLE_RATE * CHANNELS * 2 * BUFFER_MILLIS / 1000
            val record = AudioRecord.Builder()
                .setAudioFormat(format)
                .setBufferSizeInBytes(maxOf(minimum, wanted))
                .setAudioPlaybackCaptureConfig(config)
                .build()
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                record.release()
                throw IllegalStateException("o Android nao abriu a captura de audio")
            }
            record.startRecording()
            return GameAudioCapture(record)
        }
    }
}

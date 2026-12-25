package com.aynthor.tvreceiver

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.SystemClock
import com.aynthor.core.AudioBacklog
import com.aynthor.core.StreamEvent

class PcmPlayer(private val config: StreamEvent.AudioConfig) {
    private val track: AudioTrack
    private val backlog = AudioBacklog()
    private var writtenFrames = 0

    @Volatile
    private var overflowedBytes = 0L

    @Volatile
    private var trimmedChunks = 0

    @Volatile
    private var queuedMillis = 0L

    init {
        val mask = if (config.channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
        val minimum = AudioTrack.getMinBufferSize(config.sampleRate, mask, AudioFormat.ENCODING_PCM_16BIT)
        val wanted = framesIn(CAPACITY_MILLIS) * bytesPerFrame
        track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(config.sampleRate)
                    .setChannelMask(mask)
                    .build(),
            )
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .setBufferSizeInBytes(maxOf(minimum, wanted))
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) track.setStartThresholdInFrames(framesIn(START_MILLIS))
        track.play()
    }

    fun offer(chunk: StreamEvent.AudioChunk) {
        queuedMillis = (writtenFrames - track.playbackHeadPosition) * 1000L / config.sampleRate
        if (backlog.shouldSkipChunk(queuedMillis, SystemClock.elapsedRealtime())) {
            trimmedChunks++
            return
        }
        val size = chunk.pcm.remaining()
        val written = track.write(chunk.pcm, size, AudioTrack.WRITE_NON_BLOCKING)
        check(written >= 0) { "saida de audio falhou: $written" }
        writtenFrames += written / bytesPerFrame
        overflowedBytes += size - written
    }

    fun describe(): String =
        "audio fila $queuedMillis ms | falhas ${track.underrunCount} | aparados $trimmedChunks | descartado $overflowedBytes bytes"

    fun release() {
        runCatching { track.pause() }
        track.release()
    }

    private val bytesPerFrame: Int get() = config.channels * BYTES_PER_SAMPLE

    private fun framesIn(millis: Int): Int = config.sampleRate * millis / 1000

    companion object {
        private const val BYTES_PER_SAMPLE = 2
        private const val CAPACITY_MILLIS = 240
        private const val START_MILLIS = 60
    }
}

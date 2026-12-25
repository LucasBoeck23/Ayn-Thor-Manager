package com.aynthor.tvsender.capture

import android.media.projection.MediaProjection
import android.os.Process
import com.aynthor.core.StreamMessage
import kotlin.concurrent.thread

class PcmAudioStreamer(private val projection: MediaProjection, private val sink: Sink) {
    interface Sink {
        fun onAudioConfig(message: ByteArray)
        fun onAudio(message: ByteArray)
    }

    @Volatile
    private var running = false

    private lateinit var capture: GameAudioCapture
    private lateinit var worker: Thread

    fun start() {
        val newCapture = GameAudioCapture.start(projection)
        capture = newCapture
        running = true
        sink.onAudioConfig(StreamMessage.audioConfig(nowMicros(), GameAudioCapture.SAMPLE_RATE, GameAudioCapture.CHANNELS))
        worker = thread(name = "game-audio", isDaemon = true) { pump(newCapture) }
    }

    fun stop() {
        running = false
        capture.stop()
        worker.takeIf { it !== Thread.currentThread() }?.join(JOIN_MILLIS)
    }

    private fun pump(source: GameAudioCapture) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val clock = AudioClock(GameAudioCapture.SAMPLE_RATE)
        while (running) {
            val chunk = ByteArray(CHUNK_BYTES)
            if (!source.readInto(chunk)) {
                if (running) Thread.sleep(RETRY_MILLIS)
                continue
            }
            sink.onAudio(StreamMessage.audio(clock.ptsFor(nowMicros(), CHUNK_FRAMES), chunk))
        }
    }

    private fun nowMicros(): Long = System.nanoTime() / 1000

    companion object {
        const val CHUNK_MILLIS = 20
        const val CHUNK_FRAMES = GameAudioCapture.SAMPLE_RATE * CHUNK_MILLIS / 1000
        const val CHUNK_BYTES = CHUNK_FRAMES * GameAudioCapture.CHANNELS * 2
        private const val RETRY_MILLIS = 10L
        private const val JOIN_MILLIS = 500L
    }
}

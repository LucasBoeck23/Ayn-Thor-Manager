package com.aynthor.tvsender.video

class ThroughputMeter(private val windowMillis: Long = DEFAULT_WINDOW_MILLIS) {
    private class Sample(val atMillis: Long, val bytes: Int)

    private val samples = ArrayDeque<Sample>()
    private var totalBytes = 0L

    @Synchronized
    fun record(bytes: Int, nowMillis: Long) {
        samples.addLast(Sample(nowMillis, bytes))
        totalBytes += bytes
        dropOlderThan(nowMillis - windowMillis)
    }

    @Synchronized
    fun bitsPerSecond(nowMillis: Long): Long {
        dropOlderThan(nowMillis - windowMillis)
        return totalBytes * 8 * 1000 / windowMillis
    }

    private fun dropOlderThan(limitMillis: Long) {
        while (samples.isNotEmpty() && samples.first().atMillis <= limitMillis) {
            totalBytes -= samples.removeFirst().bytes
        }
    }

    companion object {
        const val DEFAULT_WINDOW_MILLIS = 1_000L
    }
}

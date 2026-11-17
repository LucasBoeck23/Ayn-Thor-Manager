package com.aynthor.tvsender.capture

import kotlin.math.abs

class AudioClock(
    private val sampleRate: Int,
    private val maxDriftMicros: Long = DEFAULT_MAX_DRIFT_MICROS,
) {
    private var anchored = false
    private var anchorMicros = 0L
    private var framesSinceAnchor = 0L

    fun ptsFor(readDoneMicros: Long, frames: Int): Long {
        val measuredStart = readDoneMicros - micros(frames.toLong())
        if (anchored) {
            val expected = anchorMicros + micros(framesSinceAnchor)
            if (abs(measuredStart - expected) <= maxDriftMicros) {
                framesSinceAnchor += frames
                return expected
            }
        }
        anchored = true
        anchorMicros = measuredStart
        framesSinceAnchor = frames.toLong()
        return measuredStart
    }

    private fun micros(frames: Long): Long = frames * 1_000_000L / sampleRate

    companion object {
        const val DEFAULT_MAX_DRIFT_MICROS = 100_000L
    }
}

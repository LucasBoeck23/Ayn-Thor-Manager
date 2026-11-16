package com.aynthor.tvsender.video

class BitrateController(
    private val minBps: Int = MIN_BPS,
    private val maxBps: Int = MAX_BPS,
    startBps: Int = START_BPS,
) {
    var currentBps: Int = startBps.coerceIn(minBps, maxBps)
        private set

    private var lastDecreaseMillis: Long? = null
    private var calmSinceMillis: Long? = null
    private var keyFrameGraceUntilMillis = 0L

    fun onCongestion(nowMillis: Long): Int? = decrease(nowMillis)

    fun onKeyFrame(nowMillis: Long) {
        keyFrameGraceUntilMillis = nowMillis + KEY_FRAME_GRACE_MILLIS
    }

    fun onBacklog(backlogMicros: Long, nowMillis: Long, measuredBps: Long? = null): Int? {
        if (nowMillis < keyFrameGraceUntilMillis) return null
        if (backlogMicros >= HIGH_BACKLOG_MICROS) return decrease(nowMillis)
        if (backlogMicros > LOW_BACKLOG_MICROS || isUnderused(measuredBps)) {
            calmSinceMillis = null
            return null
        }
        val calmSince = calmSinceMillis ?: nowMillis.also { calmSinceMillis = it }
        if (nowMillis - calmSince < CALM_BEFORE_INCREASE_MILLIS) return null
        calmSinceMillis = nowMillis
        return change((currentBps + INCREASE_STEP_BPS).coerceAtMost(maxBps))
    }

    private fun decrease(nowMillis: Long): Int? {
        calmSinceMillis = null
        val last = lastDecreaseMillis
        if (last != null && nowMillis - last < DECREASE_COOLDOWN_MILLIS) return null
        lastDecreaseMillis = nowMillis
        return change(Math.round(currentBps * DECREASE_FACTOR).toInt().coerceAtLeast(minBps))
    }

    private fun isUnderused(measuredBps: Long?): Boolean =
        measuredBps != null && measuredBps < currentBps * MIN_USAGE_BEFORE_INCREASE

    private fun change(next: Int): Int? {
        if (next == currentBps) return null
        currentBps = next
        return next
    }

    companion object {
        const val MIN_BPS = 4_000_000
        const val MAX_BPS = 12_000_000
        const val START_BPS = 8_000_000
        const val MIN_USAGE_BEFORE_INCREASE = 0.6
        const val HIGH_BACKLOG_MICROS = 40_000L
        const val LOW_BACKLOG_MICROS = 15_000L
        const val CALM_BEFORE_INCREASE_MILLIS = 2_000L
        const val DECREASE_COOLDOWN_MILLIS = 500L
        const val INCREASE_STEP_BPS = 1_000_000
        const val DECREASE_FACTOR = 0.7
        const val KEY_FRAME_GRACE_MILLIS = 800L
    }
}

package com.aynthor.core

class AudioBacklog(
    private val targetMillis: Long = DEFAULT_TARGET_MILLIS,
    private val windowMillis: Long = DEFAULT_WINDOW_MILLIS,
) {
    private var windowStart: Long? = null
    private var lowestInWindow = Long.MAX_VALUE

    fun shouldSkipChunk(queuedMillis: Long, nowMillis: Long): Boolean {
        val start = windowStart ?: nowMillis.also { windowStart = it }
        lowestInWindow = minOf(lowestInWindow, queuedMillis)
        if (nowMillis - start < windowMillis) return false
        val alwaysAhead = lowestInWindow > targetMillis
        windowStart = nowMillis
        lowestInWindow = Long.MAX_VALUE
        return alwaysAhead
    }

    companion object {
        const val DEFAULT_TARGET_MILLIS = 40L
        const val DEFAULT_WINDOW_MILLIS = 2_000L
    }
}

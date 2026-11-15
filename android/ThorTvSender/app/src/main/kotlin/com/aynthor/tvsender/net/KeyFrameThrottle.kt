package com.aynthor.tvsender.net

class KeyFrameThrottle(private val cooldownMillis: Long = DEFAULT_COOLDOWN_MILLIS) {
    private var lastRequestMillis: Long? = null

    @Synchronized
    fun tryAcquire(nowMillis: Long): Boolean {
        val last = lastRequestMillis
        if (last != null && nowMillis - last < cooldownMillis) return false
        lastRequestMillis = nowMillis
        return true
    }

    @Synchronized
    fun markRequested(nowMillis: Long) {
        lastRequestMillis = nowMillis
    }

    companion object {
        const val DEFAULT_COOLDOWN_MILLIS = 1_000L
    }
}

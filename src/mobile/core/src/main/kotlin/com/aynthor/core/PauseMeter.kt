package com.aynthor.core

class PauseMeter {
    private var lastArrival: Long? = null
    private var longest = 0L

    @Synchronized
    fun arrived(nowMillis: Long) {
        lastArrival?.let { longest = maxOf(longest, nowMillis - it) }
        lastArrival = nowMillis
    }

    @Synchronized
    fun takeLongest(): Long = longest.also { longest = 0 }
}

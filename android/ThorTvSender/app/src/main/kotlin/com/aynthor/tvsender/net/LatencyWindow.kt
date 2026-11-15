package com.aynthor.tvsender.net

class LatencyWindow(private val capacity: Int = DEFAULT_CAPACITY) {
    private val samples = LongArray(capacity)
    private var count = 0
    private var next = 0

    @Synchronized
    fun record(micros: Long) {
        samples[next] = micros
        next = (next + 1) % capacity
        if (count < capacity) count += 1
    }

    @Synchronized
    fun describe(): String? {
        if (count == 0) return null
        var total = 0L
        var max = Long.MIN_VALUE
        for (index in 0 until count) {
            total += samples[index]
            max = maxOf(max, samples[index])
        }
        return "media ${total / count / 1000} ms, max ${max / 1000} ms"
    }

    companion object {
        const val DEFAULT_CAPACITY = 120
    }
}

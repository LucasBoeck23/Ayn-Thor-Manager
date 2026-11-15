package com.aynthor.tvsender.net

object ClockSync {
    private val request = Regex("""^\{"sync":(-?\d{1,16}(?:\.\d{1,6})?)\}$""")

    fun replyTo(text: String, nowMicros: Long): String? {
        val tvTime = request.matchEntire(text.trim())?.groupValues?.get(1) ?: return null
        return "{\"sync\":$tvTime,\"thorMicros\":$nowMicros}"
    }
}

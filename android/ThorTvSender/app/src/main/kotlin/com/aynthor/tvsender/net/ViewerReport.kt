package com.aynthor.tvsender.net

class ViewerReport(val summary: String, val details: String) {
    fun isBehind(): Boolean = (arrivalAverageMillis() ?: 0.0) > BEHIND_ARRIVAL_MILLIS

    private fun arrivalAverageMillis(): Double? =
        ARRIVAL_AVERAGE.find(details)?.groupValues?.get(1)?.toDoubleOrNull()

    companion object {
        const val BEHIND_ARRIVAL_MILLIS = 250.0
        private val ARRIVAL_AVERAGE = Regex(""""arrival":\{"average":(-?\d+(?:\.\d+)?)""")
        const val MAX_REPORT_BYTES = 16 * 1024
        const val MAX_SUMMARY_CHARS = 240

        fun parse(payload: ByteArray): ViewerReport? {
            if (payload.isEmpty() || payload.size > MAX_REPORT_BYTES) return null
            val text = String(payload, Charsets.UTF_8)
            val summary = printable(text.substringBefore('\n')).take(MAX_SUMMARY_CHARS)
            if (summary.isEmpty()) return null
            val details = if (text.contains('\n')) text.substringAfter('\n').trim() else ""
            return ViewerReport(summary, details)
        }

        private fun printable(line: String): String =
            line.filter { it >= ' ' && it != '\u007F' }.trim()
    }
}

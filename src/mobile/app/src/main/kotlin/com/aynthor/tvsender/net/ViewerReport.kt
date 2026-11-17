package com.aynthor.tvsender.net

class ViewerReport(val summary: String, val details: String) {
    companion object {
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

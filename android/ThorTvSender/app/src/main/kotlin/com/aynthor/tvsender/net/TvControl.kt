package com.aynthor.tvsender.net

object TvControl {
    const val KIND_STATS = "showStats"

    fun showStats(visible: Boolean): String = "{\"$KIND_STATS\":$visible}"

    fun pageVersion(version: String): String {
        val safe = version.filter { it.isLetterOrDigit() || it == '.' || it == '-' }
        return "{\"pageVersion\":\"$safe\"}"
    }
}

package com.aynthor.tvsender.net

object TvControl {
    const val KIND_STATS = "showStats"

    fun showStats(visible: Boolean): String = "{\"$KIND_STATS\":$visible}"

}

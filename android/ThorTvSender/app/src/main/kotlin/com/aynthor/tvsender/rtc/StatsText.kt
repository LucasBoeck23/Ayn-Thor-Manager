package com.aynthor.tvsender.rtc

object StatsText {
    fun outbound(
        width: Int?,
        height: Int?,
        fps: Double?,
        targetKbps: Long?,
        sendingKbps: Long?,
        availableKbps: Long?,
        rttMs: Double?,
        limitation: String?,
        encoder: String?,
    ): String = listOfNotNull(
        if (width != null && height != null) "${width}x$height" else null,
        fps?.let { "${Math.round(it)} fps" },
        targetKbps?.let { "alvo $it kbps" },
        sendingKbps?.let { "enviando $it kbps" },
        availableKbps?.let { "rede $it kbps" },
        rttMs?.let { "rtt ${Math.round(it)} ms" },
        limitation?.takeIf { it != "none" }?.let { "limitado por $it" },
        encoder?.let { "encoder $it" },
    ).joinToString(", ")

    fun audio(sendingKbps: Long?, level: Double?): String = listOfNotNull(
        "audio",
        sendingKbps?.let { "$it kbps" },
        level?.let { "nivel %.2f".format(java.util.Locale.ROOT, it) },
    ).joinToString(" ")
}

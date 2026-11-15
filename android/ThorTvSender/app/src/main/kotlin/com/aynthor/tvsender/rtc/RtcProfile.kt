package com.aynthor.tvsender.rtc

data class RtcProfile(
    val maxLongSide: Int = DEFAULT_LONG_SIDE,
    val frameRate: Int = DEFAULT_FRAME_RATE,
    val maxKbps: Int = DEFAULT_MAX_KBPS,
    val baselineOnly: Boolean = true,
    val keepFrameRate: Boolean = true,
) {
    fun describe(): String =
        "perfil: lado $maxLongSide, $frameRate fps, ate $maxKbps kbps, H.264 ${if (baselineOnly) "baseline" else "high"}, " +
            "rede ruim ${if (keepFrameRate) "baixa resolucao" else "baixa fps e resolucao"}"

    fun with(settings: Map<String, String>): RtcProfile = copy(
        maxLongSide = settings["lado"]?.toIntOrNull()?.coerceIn(MIN_LONG_SIDE, MAX_LONG_SIDE) ?: maxLongSide,
        frameRate = settings["fps"]?.toIntOrNull()?.coerceIn(MIN_FRAME_RATE, MAX_FRAME_RATE) ?: frameRate,
        maxKbps = settings["kbps"]?.toIntOrNull()?.coerceIn(MIN_KBPS, MAX_KBPS) ?: maxKbps,
        baselineOnly = when (settings["h264"]?.lowercase()) {
            "baseline" -> true
            "high" -> false
            else -> baselineOnly
        },
        keepFrameRate = when (settings["prioridade"]?.lowercase()) {
            "fps" -> true
            "equilibrio" -> false
            else -> keepFrameRate
        },
    )

    companion object {
        const val DEFAULT_LONG_SIDE = 960
        const val DEFAULT_FRAME_RATE = 30
        const val DEFAULT_MAX_KBPS = 5_000
        const val MIN_LONG_SIDE = 480
        const val MAX_LONG_SIDE = 1920
        const val MIN_FRAME_RATE = 15
        const val MAX_FRAME_RATE = 60
        const val MIN_KBPS = 1_000
        const val MAX_KBPS = 20_000
    }
}

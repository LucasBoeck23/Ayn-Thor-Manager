package com.aynthor.tvsender.capture

object BitratePolicy {
    const val SAFE_BITRATE = 8_000_000
    const val FAST_BITRATE = 20_000_000
    private const val FIRST_5_GHZ_CHANNEL_MHZ = 4_900

    fun bitrateFor(tvFrequencyMhz: Int?): Int =
        if (tvFrequencyMhz != null && tvFrequencyMhz >= FIRST_5_GHZ_CHANNEL_MHZ) FAST_BITRATE else SAFE_BITRATE
}

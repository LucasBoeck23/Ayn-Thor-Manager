package com.aynthor.tvsender.rtc

object CodecOrder {
    private const val H264 = "H264"
    private const val BASELINE_PROFILE_PREFIX = "42"
    private val helpers = setOf("rtx", "red", "ulpfec", "flexfec-03")

    fun <T> preferH264(
        codecs: List<T>,
        baselineFirst: Boolean,
        nameOf: (T) -> String,
        profileOf: (T) -> String?,
    ): List<T> {
        val (h264, others) = codecs.partition { nameOf(it).equals(H264, ignoreCase = true) }
        val orderedH264 = if (baselineFirst) {
            val (baseline, rest) = h264.partition { isBaseline(profileOf(it)) }
            baseline + rest
        } else {
            val (baseline, rest) = h264.partition { isBaseline(profileOf(it)) }
            rest + baseline
        }
        val (support, media) = others.partition { nameOf(it).lowercase() in helpers }
        return orderedH264 + media + support
    }

    private fun isBaseline(profileLevelId: String?): Boolean =
        profileLevelId?.lowercase()?.startsWith(BASELINE_PROFILE_PREFIX) == true
}

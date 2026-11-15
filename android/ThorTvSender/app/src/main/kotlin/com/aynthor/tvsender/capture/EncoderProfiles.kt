package com.aynthor.tvsender.capture

object EncoderProfiles {
    const val AVC_BASELINE = 0x01
    const val AVC_MAIN = 0x02
    const val AVC_HIGH = 0x08

    const val AVC_LEVEL_31 = 0x200
    const val AVC_LEVEL_32 = 0x400
    const val AVC_LEVEL_4 = 0x800
    const val AVC_LEVEL_42 = 0x2000
    const val AVC_LEVEL_5 = 0x4000
    const val AVC_LEVEL_51 = 0x8000

    private const val MACROBLOCK_PIXELS = 16

    private class LevelLimit(val level: Int, val maxMacroblocksPerSecond: Long, val maxFrameMacroblocks: Int)

    private val levelLimits = listOf(
        LevelLimit(AVC_LEVEL_31, 108_000, 3_600),
        LevelLimit(AVC_LEVEL_32, 216_000, 5_120),
        LevelLimit(AVC_LEVEL_4, 245_760, 8_192),
        LevelLimit(AVC_LEVEL_42, 522_240, 8_704),
        LevelLimit(AVC_LEVEL_5, 589_824, 22_080),
        LevelLimit(AVC_LEVEL_51, 983_040, 36_864),
    )

    private val preference = listOf(AVC_HIGH, AVC_MAIN)

    fun pick(supported: Collection<Int>): Int = preference.firstOrNull { it in supported } ?: AVC_BASELINE

    fun levelFor(width: Int, height: Int, frameRate: Int): Int? {
        val frameMacroblocks = macroblocks(width) * macroblocks(height)
        val macroblocksPerSecond = frameMacroblocks.toLong() * frameRate
        return levelLimits.firstOrNull {
            frameMacroblocks <= it.maxFrameMacroblocks && macroblocksPerSecond <= it.maxMacroblocksPerSecond
        }?.level
    }

    private fun macroblocks(pixels: Int): Int = (pixels + MACROBLOCK_PIXELS - 1) / MACROBLOCK_PIXELS
}

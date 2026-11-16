package com.aynthor.tvsender.video

data class VideoSize(val width: Int, val height: Int) {
    companion object {
        const val ALIGNMENT = 8
        const val DEFAULT_MAX_LONG_SIDE = 1920
        const val TV_MAX_LONG_SIDE = 1920

        fun landscape(sourceWidth: Int, sourceHeight: Int, maxLongSide: Int = DEFAULT_MAX_LONG_SIDE): VideoSize =
            fit(maxOf(sourceWidth, sourceHeight), minOf(sourceWidth, sourceHeight), maxLongSide)

        fun fit(sourceWidth: Int, sourceHeight: Int, maxLongSide: Int = DEFAULT_MAX_LONG_SIDE): VideoSize {
            require(sourceWidth > 0 && sourceHeight > 0) { "dimensoes invalidas" }
            val longSide = maxOf(sourceWidth, sourceHeight)
            val scale = if (longSide > maxLongSide) maxLongSide.toDouble() / longSide else 1.0
            return VideoSize(
                align(sourceWidth * scale),
                align(sourceHeight * scale),
            )
        }

        private fun align(value: Double): Int {
            val aligned = Math.round(value / ALIGNMENT).toInt() * ALIGNMENT
            return maxOf(ALIGNMENT, aligned)
        }
    }
}

package com.aynthor.tvsender.capture

import org.junit.Assert.assertEquals
import org.junit.Test

class BitratePolicyTest {
    @Test
    fun onlyATvKnownToBeOn5GhzGetsTheHigherQuality() {
        assertEquals(BitratePolicy.FAST_BITRATE, BitratePolicy.bitrateFor(5180))
        assertEquals(BitratePolicy.SAFE_BITRATE, BitratePolicy.bitrateFor(2452))
        assertEquals(BitratePolicy.SAFE_BITRATE, BitratePolicy.bitrateFor(0))
        assertEquals(BitratePolicy.SAFE_BITRATE, BitratePolicy.bitrateFor(null))
    }
}

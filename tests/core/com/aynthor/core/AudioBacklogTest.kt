package com.aynthor.core

import org.junit.Assert.assertEquals
import org.junit.Test

class AudioBacklogTest {
    private fun skipsIn(seconds: Int, queuedAt: (Int) -> Long): Int {
        val backlog = AudioBacklog()
        return (0 until seconds * 50).count { backlog.shouldSkipChunk(queuedAt(it), it * 20L) }
    }

    @Test
    fun burstsThatDrainAreNeverCut() {
        assertEquals(0, skipsIn(20) { if (it % 25 == 0) 180 else (it % 25) * 5L })
    }

    @Test
    fun aQueueThatNeverDrainsIsTrimmedSlowly() {
        assertEquals(9, skipsIn(20) { 120 })
    }

    @Test
    fun aQueueAtTheTargetIsLeftAlone() {
        assertEquals(0, skipsIn(20) { AudioBacklog.DEFAULT_TARGET_MILLIS })
    }
}

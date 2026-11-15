package com.aynthor.tvsender.video

import com.aynthor.tvsender.video.BitrateController.Companion.CALM_BEFORE_INCREASE_MILLIS
import com.aynthor.tvsender.video.BitrateController.Companion.DECREASE_COOLDOWN_MILLIS
import com.aynthor.tvsender.video.BitrateController.Companion.HIGH_BACKLOG_MICROS
import com.aynthor.tvsender.video.BitrateController.Companion.LOW_BACKLOG_MICROS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BitrateControllerTest {
    private fun controller() = BitrateController(minBps = 1_000_000, maxBps = 6_000_000, startBps = 4_000_000)

    @Test
    fun startBitrateIsClampedToTheAllowedRange() {
        assertEquals(6_000_000, BitrateController(1_000_000, 6_000_000, 9_000_000).currentBps)
        assertEquals(1_000_000, BitrateController(1_000_000, 6_000_000, 10).currentBps)
    }

    @Test
    fun highBacklogCutsTheBitrateByThirtyPercent() {
        val bitrate = controller()

        assertEquals(2_800_000, bitrate.onBacklog(HIGH_BACKLOG_MICROS, 0))
        assertEquals(2_800_000, bitrate.currentBps)
    }

    @Test
    fun congestionCutsTheBitrate() {
        assertEquals(2_800_000, controller().onCongestion(0))
    }

    @Test
    fun cutsAreSpacedByTheCooldownSoOneBurstDoesNotCollapseTheQuality() {
        val bitrate = controller()
        bitrate.onCongestion(0)

        assertNull(bitrate.onCongestion(DECREASE_COOLDOWN_MILLIS - 1))
        assertEquals(1_960_000, bitrate.onCongestion(DECREASE_COOLDOWN_MILLIS))
    }

    @Test
    fun neverGoesBelowTheMinimum() {
        val bitrate = controller()

        repeat(20) { bitrate.onCongestion(it * DECREASE_COOLDOWN_MILLIS) }

        assertEquals(1_000_000, bitrate.currentBps)
        assertNull(bitrate.onCongestion(100 * DECREASE_COOLDOWN_MILLIS))
    }

    @Test
    fun climbsBackSlowlyOnlyAfterTheLinkStaysCalm() {
        val bitrate = controller()
        bitrate.onCongestion(0)

        assertNull(bitrate.onBacklog(0, 1_000))
        assertNull(bitrate.onBacklog(0, 1_000 + CALM_BEFORE_INCREASE_MILLIS - 1))
        assertEquals(2_800_000 + BitrateController.INCREASE_STEP_BPS, bitrate.onBacklog(0, 1_000 + CALM_BEFORE_INCREASE_MILLIS))
        assertNull(bitrate.onBacklog(0, 1_000 + CALM_BEFORE_INCREASE_MILLIS + 10))
    }

    @Test
    fun aModerateBacklogHoldsTheBitrateAndRestartsTheCalmPeriod() {
        val bitrate = controller()
        bitrate.onBacklog(0, 0)

        assertNull(bitrate.onBacklog(LOW_BACKLOG_MICROS + 1, CALM_BEFORE_INCREASE_MILLIS))
        assertNull(bitrate.onBacklog(0, CALM_BEFORE_INCREASE_MILLIS + 1))
        assertEquals(4_000_000, bitrate.currentBps)
    }

    @Test
    fun neverGoesAboveTheMaximum() {
        val bitrate = controller()
        var now = 0L

        repeat(30) {
            bitrate.onBacklog(0, now)
            now += CALM_BEFORE_INCREASE_MILLIS
        }

        assertEquals(6_000_000, bitrate.currentBps)
        assertNull(bitrate.onBacklog(0, now + CALM_BEFORE_INCREASE_MILLIS))
    }
}

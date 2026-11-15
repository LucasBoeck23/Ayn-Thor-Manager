package com.aynthor.tvsender.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ThroughputMeterTest {
    @Test
    fun countsTheBitsSentInTheLastSecond() {
        val meter = ThroughputMeter()

        meter.record(500_000, 0)
        meter.record(500_000, 500)

        assertEquals(8_000_000L, meter.bitsPerSecond(900))
    }

    @Test
    fun forgetsSamplesOlderThanTheWindow() {
        val meter = ThroughputMeter()
        meter.record(1_000_000, 0)
        meter.record(125_000, 800)

        assertEquals(1_000_000L, meter.bitsPerSecond(1_000))
        assertEquals(0L, meter.bitsPerSecond(1_800))
    }

    @Test
    fun aStaticScreenDoesNotPushTheBitrateUp() {
        val bitrate = BitrateController(minBps = 1_000_000, maxBps = 6_000_000, startBps = 4_000_000)
        bitrate.onBacklog(0, 0, measuredBps = 100_000)

        assertNull(bitrate.onBacklog(0, 60_000, measuredBps = 100_000))
        assertEquals(4_000_000, bitrate.currentBps)
    }

    @Test
    fun aBusyLinkWithoutBacklogStillClimbs() {
        val bitrate = BitrateController(minBps = 1_000_000, maxBps = 6_000_000, startBps = 4_000_000)
        bitrate.onBacklog(0, 0, measuredBps = 3_500_000)

        val next = bitrate.onBacklog(0, BitrateController.CALM_BEFORE_INCREASE_MILLIS, measuredBps = 3_500_000)

        assertEquals(4_000_000 + BitrateController.INCREASE_STEP_BPS, next)
    }
}

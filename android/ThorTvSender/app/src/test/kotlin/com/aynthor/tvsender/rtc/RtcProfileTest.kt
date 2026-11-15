package com.aynthor.tvsender.rtc

import com.aynthor.tvsender.net.HttpRequest
import org.junit.Assert.assertEquals
import org.junit.Test

class RtcProfileTest {
    @Test
    fun theDefaultIsLightForTvsThatDecodeInSoftware() {
        assertEquals(RtcProfile(960, 30, 5_000, true, true), RtcProfile())
    }

    @Test
    fun settingsFromTheQueryChangeOnlyWhatWasSent() {
        val tuned = RtcProfile().with(HttpRequest.parseQuery("lado=1280&kbps=8000&h264=high&prioridade=equilibrio"))

        assertEquals(RtcProfile(1280, 30, 8_000, false, false), tuned)
    }

    @Test
    fun valuesOutsideTheLimitsAreClamped() {
        val tuned = RtcProfile().with(mapOf("lado" to "99999", "fps" to "5", "kbps" to "1"))

        assertEquals(RtcProfile(1920, 15, 1_000, true), tuned)
    }

    @Test
    fun garbageIsIgnored() {
        val tuned = RtcProfile().with(mapOf("lado" to "abc", "h264" to "talvez"))

        assertEquals(RtcProfile(), tuned)
    }

    @Test
    fun theQueryParserKeepsKeysAndValues() {
        assertEquals(mapOf("a" to "1", "b" to "", "c" to "x=y"), HttpRequest.parseQuery("a=1&b&c=x=y&=z"))
    }
}

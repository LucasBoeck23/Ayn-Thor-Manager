package com.aynthor.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LinkReportTest {
    @Test
    fun survivesTheTripInsideALongerReport() {
        val report = LinkReport(5180, -56, 98)

        assertEquals(report, LinkReport.parse("antes\n${report.encode()}\ndepois"))
    }

    @Test
    fun ignoresReportsFromTvsThatDoNotMeasureTheLink() {
        assertNull(LinkReport.parse("{\"stats\":{}}"))
    }

    @Test
    fun keepsOnlyTheLongestPauseSinceTheLastReading() {
        val meter = PauseMeter()
        listOf(0L, 16L, 114L, 130L).forEach(meter::arrived)

        assertEquals(98, meter.takeLongest())
        meter.arrived(146)
        assertEquals(16, meter.takeLongest())
    }
}

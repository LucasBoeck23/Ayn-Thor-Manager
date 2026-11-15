package com.aynthor.tvsender.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ViewerReportTest {
    @Test
    fun theFirstLineIsTheSummaryAndTheRestAreTheDetails() {
        val report = ViewerReport.parse("atraso 80 ms | Tizen 6.0\n{\"stats\":{}}".toByteArray())!!

        assertEquals("atraso 80 ms | Tizen 6.0", report.summary)
        assertEquals("{\"stats\":{}}", report.details)
    }

    @Test
    fun aReportWithoutDetailsKeepsOnlyTheSummary() {
        val report = ViewerReport.parse("so resumo".toByteArray())!!

        assertEquals("so resumo", report.summary)
        assertEquals("", report.details)
    }

    @Test
    fun controlCharactersAreRemovedAndTheSummaryIsCapped() {
        val noisy = "a\u0007b\u001Bc" + "x".repeat(ViewerReport.MAX_SUMMARY_CHARS * 2)

        val report = ViewerReport.parse(noisy.toByteArray())!!

        assertEquals("abc", report.summary.take(3))
        assertEquals(ViewerReport.MAX_SUMMARY_CHARS, report.summary.length)
    }

    @Test
    fun emptyOrOversizedReportsAreIgnored() {
        assertNull(ViewerReport.parse(ByteArray(0)))
        assertNull(ViewerReport.parse("\n{}".toByteArray()))
        assertNull(ViewerReport.parse(ByteArray(ViewerReport.MAX_REPORT_BYTES + 1) { 'a'.code.toByte() }))
    }
}

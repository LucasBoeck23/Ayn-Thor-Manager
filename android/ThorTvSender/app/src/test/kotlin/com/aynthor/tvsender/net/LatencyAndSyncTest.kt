package com.aynthor.tvsender.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LatencyAndSyncTest {
    @Test
    fun anEmptyWindowHasNothingToDescribe() {
        assertNull(LatencyWindow().describe())
    }

    @Test
    fun theWindowReportsAverageAndMaximumInMilliseconds() {
        val window = LatencyWindow()

        listOf(10_000L, 20_000L, 60_000L).forEach(window::record)

        assertEquals("media 30 ms, max 60 ms", window.describe())
    }

    @Test
    fun theWindowKeepsOnlyTheMostRecentSamples() {
        val window = LatencyWindow(capacity = 2)

        listOf(900_000L, 10_000L, 30_000L).forEach(window::record)

        assertEquals("media 20 ms, max 30 ms", window.describe())
    }

    @Test
    fun aSyncRequestIsAnsweredWithTheThorClock() {
        assertEquals("{\"sync\":123.457,\"thorMicros\":42}", ClockSync.replyTo("{\"sync\":123.457}", 42))
        assertEquals("{\"sync\":5,\"thorMicros\":7}", ClockSync.replyTo(" {\"sync\":5} ", 7))
    }

    @Test
    fun anythingElseIsNotASyncRequest() {
        assertNull(ClockSync.replyTo("atraso 80 ms", 1))
        assertNull(ClockSync.replyTo("{\"sync\":\"x\"}", 1))
        assertNull(ClockSync.replyTo("{\"sync\":1,\"extra\":2}", 1))
    }
}

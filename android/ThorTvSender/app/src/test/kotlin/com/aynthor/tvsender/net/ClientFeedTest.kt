package com.aynthor.tvsender.net

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClientFeedTest {
    private val config = byteArrayOf(0)
    private val key = byteArrayOf(1)
    private val delta = byteArrayOf(2)
    private val frameMicros = 33_333L

    private fun at(frame: Int): Long = frame * frameMicros

    @Test
    fun startsAwaitingAKeyFrame() {
        assertTrue(ClientFeed(10).awaitingKeyFrame)
    }

    @Test
    fun skipsDeltaFramesUntilTheFirstKeyFrame() {
        val feed = ClientFeed(10)
        feed.offerConfig(config)

        assertEquals(ClientFeed.Offer.SKIPPED, feed.offerFrame(delta, false, at(0)))
        assertEquals(ClientFeed.Offer.QUEUED, feed.offerFrame(key, true, at(1)))
        assertEquals(ClientFeed.Offer.QUEUED, feed.offerFrame(delta, false, at(2)))

        assertArrayEquals(config, feed.take())
        assertArrayEquals(key, feed.take())
        assertArrayEquals(delta, feed.take())
        assertEquals(0, feed.pending)
    }

    @Test
    fun stopsAwaitingOnceAKeyFrameIsQueued() {
        val feed = ClientFeed(10)

        feed.offerFrame(key, true, at(0))

        assertFalse(feed.awaitingKeyFrame)
    }

    @Test
    fun newConfigDropsPendingFramesAndAwaitsANewKeyFrame() {
        val feed = ClientFeed(10)
        feed.offerFrame(key, true, at(0))
        feed.offerFrame(delta, false, at(1))

        feed.offerConfig(config)

        assertEquals(1, feed.pending)
        assertTrue(feed.awaitingKeyFrame)
        assertArrayEquals(config, feed.take())
    }

    @Test
    fun overflowByCountDropsTheBacklogAndAwaitsAKeyFrame() {
        val feed = ClientFeed(3)
        feed.offerFrame(key, true, at(0))
        feed.offerFrame(delta, false, at(1))
        feed.offerFrame(delta, false, at(2))

        val result = feed.offerFrame(delta, false, at(3))

        assertEquals(ClientFeed.Offer.OVERFLOWED, result)
        assertEquals(0, feed.pending)
        assertTrue(feed.awaitingKeyFrame)
        assertEquals(ClientFeed.Offer.SKIPPED, feed.offerFrame(delta, false, at(4)))
        assertEquals(ClientFeed.Offer.QUEUED, feed.offerFrame(key, true, at(5)))
    }

    @Test
    fun overflowByTimeDropsTheBacklogEvenWithFewFramesQueued() {
        val feed = ClientFeed(capacity = 100, maxBacklogMicros = 300_000)
        feed.offerFrame(key, true, 0)
        feed.offerFrame(delta, false, 100_000)

        val result = feed.offerFrame(delta, false, 400_000)

        assertEquals(ClientFeed.Offer.OVERFLOWED, result)
        assertEquals(0, feed.pending)
    }

    @Test
    fun backlogWithinTheLimitIsKept() {
        val feed = ClientFeed(capacity = 100, maxBacklogMicros = 300_000)
        feed.offerFrame(key, true, 0)

        assertEquals(ClientFeed.Offer.QUEUED, feed.offerFrame(delta, false, 300_000))
        assertEquals(300_000, feed.backlogMicros)
    }

    @Test
    fun aKeyFrameArrivingDuringCongestionReplacesTheBacklogInsteadOfWaiting() {
        val feed = ClientFeed(capacity = 100, maxBacklogMicros = 300_000)
        feed.offerFrame(key, true, 0)
        feed.offerFrame(delta, false, 100_000)

        val result = feed.offerFrame(key, true, 500_000)

        assertEquals(ClientFeed.Offer.DROPPED_BACKLOG, result)
        assertEquals(1, feed.pending)
        assertFalse(feed.awaitingKeyFrame)
        assertArrayEquals(key, feed.take())
    }

    @Test
    fun overflowKeepsAConfigThatWasNotSentYet() {
        val feed = ClientFeed(capacity = 2)
        feed.offerConfig(config)
        feed.offerFrame(key, true, at(0))

        feed.offerFrame(delta, false, at(1))

        assertEquals(1, feed.pending)
        assertArrayEquals(config, feed.take())
    }

    @Test
    fun configTimestampDoesNotCountAsBacklog() {
        val feed = ClientFeed(capacity = 100, maxBacklogMicros = 300_000)
        feed.offerConfig(config)

        assertEquals(ClientFeed.Offer.QUEUED, feed.offerFrame(key, true, 9_000_000_000))
        assertEquals(0, feed.backlogMicros)
    }

    @Test
    fun backlogIsZeroWhenNoFramesAreQueued() {
        assertEquals(0, ClientFeed(10).backlogMicros)
    }

    @Test
    fun takeReturnsNullAfterClose() {
        val feed = ClientFeed(3)

        feed.close()

        assertNull(feed.take())
    }

    @Test
    fun takeUnblocksWhenAnotherThreadCloses() {
        val feed = ClientFeed(3)
        var result: ByteArray? = byteArrayOf(9)
        val reader = Thread { result = feed.take() }

        reader.start()
        Thread.sleep(50)
        feed.close()
        reader.join(2000)

        assertFalse(reader.isAlive)
        assertNull(result)
    }

    @Test
    fun takeWakesUpAsSoonAsAFrameArrives() {
        val feed = ClientFeed(3)
        var result: ByteArray? = null
        val reader = Thread { result = feed.take() }

        reader.start()
        Thread.sleep(50)
        feed.offerFrame(key, true, 0)
        reader.join(150)

        assertFalse(reader.isAlive)
        assertArrayEquals(key, result)
    }
}

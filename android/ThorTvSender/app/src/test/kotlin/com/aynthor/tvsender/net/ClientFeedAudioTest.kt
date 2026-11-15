package com.aynthor.tvsender.net

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClientFeedAudioTest {
    private val config = byteArrayOf(0)
    private val key = byteArrayOf(1)
    private val delta = byteArrayOf(2)
    private val audioConfig = byteArrayOf(4)

    private fun audio(index: Int) = byteArrayOf(3, index.toByte())

    @Test
    fun aFeedWithoutAudioIgnoresAudio() {
        val feed = ClientFeed(10)
        feed.offerAudioConfig(audioConfig)

        assertFalse(feed.offerAudio(audio(1)))
        assertEquals(0, feed.pending)
    }

    @Test
    fun audioWaitsForItsConfig() {
        val feed = ClientFeed(10, wantsAudio = true)

        assertFalse(feed.offerAudio(audio(1)))
        feed.offerAudioConfig(audioConfig)
        assertTrue(feed.offerAudio(audio(2)))

        assertArrayEquals(audioConfig, feed.take())
        assertArrayEquals(audio(2), feed.take())
    }

    @Test
    fun aNewVideoConfigKeepsTheAudioConfigInFrontOfIt() {
        val feed = ClientFeed(10, wantsAudio = true)
        feed.offerAudioConfig(audioConfig)
        feed.offerConfig(config)

        assertArrayEquals(audioConfig, feed.take())
        assertArrayEquals(config, feed.take())
        assertEquals(0, feed.pending)
    }

    @Test
    fun onlyTheNewestAudioStaysQueued() {
        val feed = ClientFeed(10, wantsAudio = true, maxQueuedAudio = 2)
        feed.offerAudioConfig(audioConfig)
        feed.take()

        (1..4).forEach { feed.offerAudio(audio(it)) }

        assertArrayEquals(audio(3), feed.take())
        assertArrayEquals(audio(4), feed.take())
        assertEquals(0, feed.pending)
    }

    @Test
    fun queuedAudioDoesNotCountAsVideoBacklog() {
        val feed = ClientFeed(2, wantsAudio = true, maxQueuedAudio = 5)
        feed.offerAudioConfig(audioConfig)
        feed.take()
        (1..5).forEach { feed.offerAudio(audio(it)) }

        assertEquals(ClientFeed.Offer.QUEUED, feed.offerFrame(key, true, 0))
        assertEquals(ClientFeed.Offer.QUEUED, feed.offerFrame(delta, false, 33_000))
    }

    @Test
    fun aVideoOverflowKeepsTheQueuedAudio() {
        val feed = ClientFeed(1, wantsAudio = true)
        feed.offerAudioConfig(audioConfig)
        feed.take()
        feed.offerFrame(key, true, 0)
        feed.offerAudio(audio(1))

        assertEquals(ClientFeed.Offer.OVERFLOWED, feed.offerFrame(delta, false, 33_000))

        assertArrayEquals(audio(1), feed.take())
        assertEquals(0, feed.pending)
    }
}

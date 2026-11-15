package com.aynthor.tvsender.net

import com.aynthor.tvsender.state.MirrorSnapshot
import com.aynthor.tvsender.state.MirrorState
import com.aynthor.tvsender.video.VideoSize
import java.io.ByteArrayInputStream
import java.io.EOFException
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MessagesAndUtilitiesTest {
    @Test
    fun frameMessageCarriesTypeTimestampAndPayload() {
        val message = StreamMessage.frame(true, 5_000_000_123L, byteArrayOf(7, 8, 9))

        val buffer = ByteBuffer.wrap(message)
        assertEquals(StreamMessage.TYPE_KEY, buffer.get())
        assertEquals(5_000_000_123L, buffer.getLong())
        assertEquals(3, buffer.remaining())
        assertTrue(StreamMessage.isKeyFrame(message))
        assertFalse(StreamMessage.isConfig(message))
    }

    @Test
    fun timestampIsReadBackFromFramesAndConfigs() {
        assertEquals(5_000_000_123L, StreamMessage.ptsMicros(StreamMessage.frame(false, 5_000_000_123L, byteArrayOf(1))))
        assertEquals(42L, StreamMessage.ptsMicros(StreamMessage.config(42L, 1280, 720, byteArrayOf(1))))
    }

    @Test
    fun deltaFrameIsNotAKeyFrame() {
        assertFalse(StreamMessage.isKeyFrame(StreamMessage.frame(false, 0, byteArrayOf(1))))
    }

    @Test
    fun configMessageCarriesDimensionsBeforeThePayload() {
        val message = StreamMessage.config(0, 1280, 720, byteArrayOf(0, 0, 0, 1, 0x67))

        val buffer = ByteBuffer.wrap(message)
        assertEquals(StreamMessage.TYPE_CONFIG, buffer.get())
        buffer.getLong()
        assertEquals(1280, buffer.getShort().toInt())
        assertEquals(720, buffer.getShort().toInt())
        assertEquals(5, buffer.remaining())
        assertTrue(StreamMessage.isConfig(message))
    }

    @Test
    fun httpRequestParsesMethodPathAndLowercasedHeaders() {
        val request = HttpRequest.parse("GET /ws?x=1 HTTP/1.1\r\nHost: a\r\nUpgrade: WebSocket\r\nSec-WebSocket-Key: abc\r\n\r\n")

        assertEquals("GET", request.method)
        assertEquals("/ws", request.path)
        assertEquals("a", request.headers["host"])
        assertTrue(request.isWebSocketUpgrade)
    }

    @Test
    fun plainGetIsNotAWebSocketUpgrade() {
        assertFalse(HttpRequest.parse("GET / HTTP/1.1\r\nHost: a\r\n\r\n").isWebSocketUpgrade)
    }

    @Test
    fun httpRequestReadsUntilTheBlankLine() {
        val raw = "GET /ping HTTP/1.1\r\nHost: a\r\n\r\nEXTRA"
        val input = ByteArrayInputStream(raw.toByteArray())

        val request = HttpRequest.read(input)

        assertEquals("/ping", request.path)
        assertEquals("EXTRA", String(input.readBytes()))
    }

    @Test(expected = EOFException::class)
    fun httpRequestFailsWhenTheConnectionClosesEarly() {
        HttpRequest.read(ByteArrayInputStream("GET / HTTP/1.1\r\nHost".toByteArray()))
    }

    @Test(expected = IllegalArgumentException::class)
    fun httpRequestRejectsGarbage() {
        HttpRequest.parse("???")
    }

    @Test
    fun fullHdIsKeptAtFullHdWithout1088Rounding() {
        assertEquals(VideoSize(1920, 1080), VideoSize.fit(1920, 1080))
    }

    @Test
    fun thePortraitThorScreenBecomesALandscapeFullHdVideoForTheTv() {
        assertEquals(VideoSize(1920, 1080), VideoSize.landscape(1080, 1920))
        assertEquals(VideoSize(1920, 1080), VideoSize.landscape(1920, 1080))
    }

    @Test
    fun aSmallerLimitScalesTheThorScreenTo720p() {
        assertEquals(VideoSize(1280, 720), VideoSize.landscape(1080, 1920, maxLongSide = 1280))
    }

    @Test
    fun widerScreensAreScaledToTheMaximumLongSide() {
        assertEquals(VideoSize(1920, 864), VideoSize.fit(2400, 1080))
    }

    @Test
    fun smallScreensAreOnlyAlignedNeverUpscaled() {
        assertEquals(VideoSize(640, 360), VideoSize.fit(640, 360))
        assertEquals(VideoSize(1368, 768), VideoSize.fit(1366, 768, maxLongSide = 1920))
    }

    @Test
    fun everySideIsAMultipleOfEight() {
        listOf(1080 to 1240, 1200 to 1920, 2400 to 1080, 1366 to 768, 1081 to 1921).forEach { (width, height) ->
            val size = VideoSize.fit(width, height)

            assertEquals(0, size.width % 8)
            assertEquals(0, size.height % 8)
            assertTrue(maxOf(size.width, size.height) <= VideoSize.DEFAULT_MAX_LONG_SIDE + 8)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun zeroSizedScreensAreRejected() {
        VideoSize.fit(0, 1080)
    }

    @Test
    fun contentTypesCoverTheReceiverAssets() {
        assertEquals("text/html; charset=utf-8", ContentTypes.forPath("index.html"))
        assertEquals("application/javascript; charset=utf-8", ContentTypes.forPath("player.js"))
        assertEquals("image/png", ContentTypes.forPath("a/b/icon.PNG"))
        assertEquals("application/octet-stream", ContentTypes.forPath("arquivo"))
    }

    @Test
    fun hotspotInterfacesAreSortedFirst() {
        val addresses = listOf(
            LocalAddress("wlan0", "192.168.1.10"),
            LocalAddress("ap0", "192.168.43.1"),
            LocalAddress("rmnet0", "10.0.0.2"),
        )

        val sorted = NetworkAddresses.sortHotspotFirst(addresses)

        assertEquals("ap0", sorted.first().interfaceName)
        assertEquals(listOf("wlan0", "rmnet0"), sorted.drop(1).map { it.interfaceName })
    }

    @Test
    fun recognisesCommonHotspotInterfaceNames() {
        listOf("ap0", "swlan0", "wlan1", "rndis0").forEach { assertTrue(it, NetworkAddresses.isHotspotInterface(it)) }
        assertFalse(NetworkAddresses.isHotspotInterface("wlan0"))
        assertFalse(NetworkAddresses.isHotspotInterface("rmnet_data0"))
    }

    @Test
    fun stateNotifiesListenersOnlyWhenSomethingChanges() {
        val state = MirrorState()
        val received = mutableListOf<MirrorSnapshot>()
        state.addListener { received += it }

        state.update { it.copy(listening = true) }
        state.update { it.copy(listening = true) }
        state.update { it.copy(clients = 1) }

        assertEquals(3, received.size)
        assertTrue(received.last().tvWaitingForStream)
    }

    @Test
    fun stateStopsNotifyingRemovedListeners() {
        val state = MirrorState()
        var calls = 0
        val listener = MirrorState.Listener { calls++ }
        state.addListener(listener)
        state.removeListener(listener)

        state.update { it.copy(listening = true) }

        assertEquals(1, calls)
    }

    @Test
    fun tvIsNotWaitingOnceCapturing() {
        assertFalse(MirrorSnapshot(listening = true, clients = 1, capturing = true).tvWaitingForStream)
        assertFalse(MirrorSnapshot(listening = true, clients = 0).tvWaitingForStream)
        assertNull(MirrorSnapshot().error)
    }
}

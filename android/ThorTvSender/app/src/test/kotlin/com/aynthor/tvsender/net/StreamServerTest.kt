package com.aynthor.tvsender.net

import java.io.BufferedInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class StreamServerTest {
    private class RecordingListener : StreamServer.Listener {
        val counts = CopyOnWriteArrayList<Int>()
        val keyFrameRequests = AtomicInteger()
        val congestions = AtomicInteger()
        val events = CopyOnWriteArrayList<String>()

        override fun onClientsChanged(count: Int) {
            counts.add(count)
        }

        override fun onKeyFrameRequested() {
            keyFrameRequests.incrementAndGet()
            events.add(KEY_FRAME)
        }

        override fun onCongestion() {
            congestions.incrementAndGet()
            events.add(CONGESTION)
        }

        val reports = CopyOnWriteArrayList<String>()

        override fun onViewerReport(report: ViewerReport) {
            reports.add(report.summary)
        }

        override fun senderDiagnostics(): String = "video 1280x720 60 fps"

        val rtcPeers = CopyOnWriteArrayList<StreamServer.RtcChannel>()
        val rtcSignals = CopyOnWriteArrayList<String>()
        val closedRtcPeers = CopyOnWriteArrayList<Int>()

        override fun onRtcPeerOpened(peer: StreamServer.RtcChannel) {
            rtcPeers.add(peer)
        }

        override fun onRtcSignal(peerId: Int, text: String) {
            rtcSignals.add(text)
        }

        override fun onRtcPeerClosed(peerId: Int) {
            closedRtcPeers.add(peerId)
        }

        override fun onTune(settings: Map<String, String>): String =
            "ajuste " + settings.entries.sortedBy { it.key }.joinToString(" ") { "${it.key}=${it.value}" }
    }

    private companion object {
        const val KEY_FRAME = "key"
        const val CONGESTION = "congestion"
    }

    private val now = AtomicLong(0)

    private class Viewer(val socket: Socket, val input: InputStream, val output: OutputStream, val acceptHeader: String) {
        fun nextMessage(): ByteArray {
            val frame = WebSocketProtocol.readFrame(input)
            assertEquals(WebSocketProtocol.OPCODE_BINARY, frame.opcode)
            return frame.payload
        }

        fun sendMasked(opcode: Int, payload: ByteArray) {
            val mask = byteArrayOf(1, 2, 3, 4)
            val masked = ByteArray(payload.size) { (payload[it].toInt() xor mask[it % 4].toInt()).toByte() }
            output.write(byteArrayOf((0x80 or opcode).toByte(), (0x80 or payload.size).toByte()) + mask + masked)
            output.flush()
        }
    }

    private val listener = RecordingListener()
    private val viewers = mutableListOf<Socket>()
    private lateinit var server: StreamServer

    private val config = StreamMessage.config(0, 1280, 720, byteArrayOf(0, 0, 0, 1, 0x67, 0x42, 0xC0.toByte(), 0x1F))
    private val key = StreamMessage.frame(true, 1000, byteArrayOf(0, 0, 0, 1, 0x65, 1))
    private val delta = StreamMessage.frame(false, 34000, byteArrayOf(0, 0, 0, 1, 0x41, 2))

    @Before
    fun startServer() {
        val assets = StreamServer.AssetSource { path ->
            if (path == "index.html") StreamServer.Asset("<html>ok</html>".toByteArray(), "text/html; charset=utf-8") else null
        }
        server = StreamServer(0, assets, listener, queueCapacity = 8)
        server.start()
    }

    @After
    fun stopServer() {
        viewers.forEach { runCatching { it.close() } }
        server.stop()
    }

    private fun openSocket(): Socket {
        val socket = Socket("127.0.0.1", server.boundPort)
        socket.soTimeout = 3000
        viewers.add(socket)
        return socket
    }

    private fun httpGet(path: String): String {
        val socket = openSocket()
        socket.getOutputStream().write("GET $path HTTP/1.1\r\nHost: t\r\n\r\n".toByteArray())
        return String(socket.getInputStream().readBytes(), Charsets.ISO_8859_1)
    }

    private fun connectViewer(target: String = "/ws"): Viewer {
        val socket = openSocket()
        val key = "dGhlIHNhbXBsZSBub25jZQ=="
        socket.getOutputStream().write(
            ("GET $target HTTP/1.1\r\nHost: t\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                "Sec-WebSocket-Key: $key\r\nSec-WebSocket-Version: 13\r\n\r\n").toByteArray(),
        )
        val input = BufferedInputStream(socket.getInputStream())
        val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) head.append(input.read().toChar())
        return Viewer(socket, input, socket.getOutputStream(), head.toString())
    }

    private fun awaitClientCount(expected: Int) {
        val deadline = System.currentTimeMillis() + 3000
        while (server.clientCount != expected && System.currentTimeMillis() < deadline) Thread.sleep(10)
        assertEquals(expected, server.clientCount)
    }

    @Test
    fun rootServesTheReceiverPage() {
        val response = httpGet("/")

        assertTrue(response.startsWith("HTTP/1.1 200 OK"))
        assertTrue(response.contains("Content-Type: text/html; charset=utf-8"))
        assertTrue(response.endsWith("<html>ok</html>"))
    }

    @Test
    fun unknownPathsAnswer404() {
        assertTrue(httpGet("/nao-existe.js").startsWith("HTTP/1.1 404"))
    }

    @Test
    fun handshakeAnswers101WithTheRfcAcceptKey() {
        val viewer = connectViewer()

        assertTrue(viewer.acceptHeader.startsWith("HTTP/1.1 101"))
        assertTrue(viewer.acceptHeader.contains("Sec-WebSocket-Accept: s3pPLMBiTxaQ9kYGzzhZRbK+xOo="))
    }

    @Test
    fun aNewViewerReceivesTheStoredConfigAndThenWaitsForAKeyFrame() {
        server.publishConfig(config)
        val viewer = connectViewer()
        awaitClientCount(1)

        server.publishFrame(delta, false)
        server.publishFrame(key, true)
        server.publishFrame(delta, false)

        assertArrayEquals(config, viewer.nextMessage())
        assertArrayEquals(key, viewer.nextMessage())
        assertArrayEquals(delta, viewer.nextMessage())
    }

    @Test
    fun configPublishedAfterConnectingReachesTheViewer() {
        val viewer = connectViewer()
        awaitClientCount(1)

        server.publishConfig(config)
        server.publishFrame(key, true)

        assertArrayEquals(config, viewer.nextMessage())
        assertArrayEquals(key, viewer.nextMessage())
    }

    @Test
    fun everyConnectedViewerReceivesTheStream() {
        val first = connectViewer()
        val second = connectViewer()
        awaitClientCount(2)

        server.publishConfig(config)
        server.publishFrame(key, true)

        listOf(first, second).forEach {
            assertArrayEquals(config, it.nextMessage())
            assertArrayEquals(key, it.nextMessage())
        }
    }

    @Test
    fun listenerSeesViewersComeAndGoAndAKeyFrameIsRequestedOnArrival() {
        val viewer = connectViewer()
        awaitClientCount(1)
        assertTrue(listener.keyFrameRequests.get() >= 1)

        viewer.socket.close()
        awaitClientCount(0)
        val deadline = System.currentTimeMillis() + 3000
        while (listener.counts.lastOrNull() != 0 && System.currentTimeMillis() < deadline) Thread.sleep(10)

        assertEquals(listOf(1, 0), listener.counts.toList())
    }

    @Test
    fun answersPingFramesWithPong() {
        val viewer = connectViewer()
        awaitClientCount(1)

        viewer.sendMasked(WebSocketProtocol.OPCODE_PING, "oi".toByteArray())

        val frame = WebSocketProtocol.readFrame(viewer.input)
        assertEquals(WebSocketProtocol.OPCODE_PONG, frame.opcode)
        assertArrayEquals("oi".toByteArray(), frame.payload)
    }

    @Test
    fun aTextFrameFromTheTvBecomesAReportShownInTheDiagnosticsPage() {
        val viewer = connectViewer()
        awaitClientCount(1)
        assertTrue(httpGet("/diag").contains("nenhum relatorio"))

        viewer.sendMasked(WebSocketProtocol.OPCODE_TEXT, "atraso 90 ms | Tizen 6.0\n{\"a\":1}".toByteArray())
        val deadline = System.currentTimeMillis() + 3000
        while (listener.reports.isEmpty() && System.currentTimeMillis() < deadline) Thread.sleep(10)

        assertEquals(listOf("atraso 90 ms | Tizen 6.0"), listener.reports.toList())
        val page = httpGet("/diag")
        assertTrue(page.contains("Content-Type: text/plain; charset=utf-8"))
        assertTrue(page.contains("video 1280x720 60 fps"))
        assertTrue(page.contains("TVs conectadas: 1"))
        assertTrue(page.contains("atraso 90 ms | Tizen 6.0"))
        assertTrue(page.contains("{\"a\":1}"))
    }

    private fun nextText(viewer: Viewer): String {
        val frame = WebSocketProtocol.readFrame(viewer.input)
        assertEquals(WebSocketProtocol.OPCODE_TEXT, frame.opcode)
        return String(frame.payload, Charsets.UTF_8)
    }

    @Test
    fun aControlMessageReachesTheConnectedTvAsText() {
        val viewer = connectViewer()
        awaitClientCount(1)

        server.sendControl(TvControl.KIND_STATS, TvControl.showStats(true))

        assertEquals("{\"showStats\":true}", nextText(viewer))
    }

    @Test
    fun aClockSyncRequestIsAnsweredAndDoesNotBecomeAReport() {
        val viewer = connectViewer()
        awaitClientCount(1)

        viewer.sendMasked(WebSocketProtocol.OPCODE_TEXT, "{\"sync\":10.5}".toByteArray())

        val reply = nextText(viewer)
        assertTrue(reply, reply.startsWith("{\"sync\":10.5,\"thorMicros\":"))
        assertTrue(listener.reports.isEmpty())
    }

    @Test
    fun theDiagnosticsShowHowLongFramesTakeToLeaveTheThor() {
        val viewer = connectViewer()
        awaitClientCount(1)
        server.publishConfig(config)
        server.publishFrame(StreamMessage.frame(true, System.nanoTime() / 1000, byteArrayOf(0, 0, 0, 1, 0x65)), true)
        viewer.nextMessage()
        viewer.nextMessage()

        val deadline = System.currentTimeMillis() + 3000
        var page = httpGet("/diag")
        while (!page.contains("captura ate sair do Thor") && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
            page = httpGet("/diag")
        }

        assertTrue(page, page.contains("captura ate sair do Thor: media"))
    }

    @Test
    fun aConnectingTvLearnsThePageVersionSoItCanReloadAfterAnUpdate() {
        val versioned = StreamServer(0, { null }, listener, pageVersion = "1731600000")
        versioned.start()
        try {
            val socket = Socket("127.0.0.1", versioned.boundPort)
            socket.soTimeout = 3000
            viewers.add(socket)
            socket.getOutputStream().write(
                ("GET /ws HTTP/1.1\r\nHost: t\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                    "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\nSec-WebSocket-Version: 13\r\n\r\n").toByteArray(),
            )
            val input = BufferedInputStream(socket.getInputStream())
            val head = StringBuilder()
            while (!head.endsWith("\r\n\r\n")) head.append(input.read().toChar())

            val frame = WebSocketProtocol.readFrame(input)

            assertEquals(WebSocketProtocol.OPCODE_TEXT, frame.opcode)
            assertEquals("{\"pageVersion\":\"1731600000\"}", String(frame.payload, Charsets.UTF_8))
        } finally {
            versioned.stop()
        }
    }

    @Test
    fun thePageVersionKeepsOnlySafeCharacters() {
        assertEquals("{\"pageVersion\":\"1.2-ax\"}", TvControl.pageVersion("1.2-a\"}<x>"))
    }

    private fun connectRtcViewer(): Viewer {
        val socket = openSocket()
        socket.getOutputStream().write(
            ("GET /rtc HTTP/1.1\r\nHost: t\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\nSec-WebSocket-Version: 13\r\n\r\n").toByteArray(),
        )
        val input = BufferedInputStream(socket.getInputStream())
        val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) head.append(input.read().toChar())
        return Viewer(socket, input, socket.getOutputStream(), head.toString())
    }

    private fun awaitUntil(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 3000
        while (!condition() && System.currentTimeMillis() < deadline) Thread.sleep(10)
        assertTrue(condition())
    }

    @Test
    fun liveTuningFromLoopbackReachesTheListener() {
        val response = httpGet("/tune?lado=1280&fps=30")

        assertTrue(response.startsWith("HTTP/1.1 200 OK"))
        assertTrue(response, response.endsWith("ajuste fps=30 lado=1280\n"))
    }

    @Test
    fun aWebRtcViewerGetsAChannelAndCountsAsATv() {
        val viewer = connectRtcViewer()
        awaitUntil { listener.rtcPeers.isNotEmpty() }

        assertTrue(viewer.acceptHeader.startsWith("HTTP/1.1 101"))
        assertEquals(1, server.rtcPeerCount)
        assertEquals(0, server.clientCount)
        assertEquals(1, listener.counts.last())

        listener.rtcPeers.first().send("{\"type\":\"offer\",\"sdp\":\"v=0\"}")
        assertEquals("{\"type\":\"offer\",\"sdp\":\"v=0\"}", nextText(viewer))
    }

    @Test
    fun signalsFromTheTvGoToTheListenerAndSyncIsStillAnswered() {
        val viewer = connectRtcViewer()
        awaitUntil { listener.rtcPeers.isNotEmpty() }

        viewer.sendMasked(WebSocketProtocol.OPCODE_TEXT, "{\"type\":\"answer\",\"sdp\":\"v=0\"}".toByteArray())
        awaitUntil { listener.rtcSignals.isNotEmpty() }
        assertEquals("{\"type\":\"answer\",\"sdp\":\"v=0\"}", listener.rtcSignals.first())

        viewer.sendMasked(WebSocketProtocol.OPCODE_TEXT, "{\"sync\":3}".toByteArray())
        assertTrue(nextText(viewer).startsWith("{\"sync\":3,\"thorMicros\":"))
    }

    @Test
    fun closingTheWebRtcViewerNotifiesTheListener() {
        val viewer = connectRtcViewer()
        awaitUntil { listener.rtcPeers.isNotEmpty() }

        viewer.sendMasked(WebSocketProtocol.OPCODE_CLOSE, byteArrayOf())

        awaitUntil { listener.closedRtcPeers.isNotEmpty() }
        assertEquals(listener.rtcPeers.first().id, listener.closedRtcPeers.first())
        awaitUntil { server.rtcPeerCount == 0 }
    }

    @Test
    fun aTvThatConnectsLaterReceivesTheLatestControlFirst() {
        server.sendControl(TvControl.KIND_STATS, TvControl.showStats(true))
        server.sendControl(TvControl.KIND_STATS, TvControl.showStats(false))

        val viewer = connectViewer()

        assertEquals("{\"showStats\":false}", nextText(viewer))
    }

    @Test
    fun aViewerThatAsksForAudioGetsTheAudioConfigBeforeTheVideoConfigAndThenAudio() {
        val audioConfig = StreamMessage.audioConfig(0, 48_000, 2)
        val audio = StreamMessage.audio(10, ByteArray(8))
        server.publishAudioConfig(audioConfig)
        server.publishConfig(config)

        val viewer = connectViewer("/ws?audio=pcm")
        awaitClientCount(1)
        server.publishAudio(audio)

        assertArrayEquals(audioConfig, viewer.nextMessage())
        assertArrayEquals(config, viewer.nextMessage())
        assertArrayEquals(audio, viewer.nextMessage())
    }

    @Test
    fun aViewerThatDoesNotAskForAudioNeverReceivesIt() {
        server.publishAudioConfig(StreamMessage.audioConfig(0, 48_000, 2))
        server.publishConfig(config)

        val viewer = connectViewer()
        awaitClientCount(1)
        server.publishAudio(StreamMessage.audio(10, ByteArray(8)))
        server.publishFrame(key, true)

        assertArrayEquals(config, viewer.nextMessage())
        assertArrayEquals(key, viewer.nextMessage())
    }

    @Test
    fun aTvThatConnectsLaterReceivesTheLatestControlOfEachKind() {
        server.sendControl(TvControl.KIND_STATS, TvControl.showStats(true))
        server.sendControl("outro", "{\"outro\":1}")
        server.sendControl("outro", "{\"outro\":2}")

        val viewer = connectViewer()

        assertEquals(setOf("{\"showStats\":true}", "{\"outro\":2}"), setOf(nextText(viewer), nextText(viewer)))
    }

    @Test
    fun aCloseFrameRemovesTheViewer() {
        val viewer = connectViewer()
        awaitClientCount(1)

        viewer.sendMasked(WebSocketProtocol.OPCODE_CLOSE, byteArrayOf())

        awaitClientCount(0)
    }

    private fun startServerWithStalledViewer(queueCapacity: Int): StreamServer {
        val slowServer = StreamServer(0, { null }, listener, queueCapacity = queueCapacity, clock = { now.get() })
        slowServer.start()
        val socket = Socket("127.0.0.1", slowServer.boundPort)
        viewers.add(socket)
        socket.getOutputStream().write(
            ("GET /ws HTTP/1.1\r\nHost: t\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\nSec-WebSocket-Version: 13\r\n\r\n").toByteArray(),
        )
        val deadline = System.currentTimeMillis() + 3000
        while ((slowServer.clientCount != 1 || listener.keyFrameRequests.get() == 0) && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
        }
        assertEquals(1, slowServer.clientCount)
        assertTrue(listener.keyFrameRequests.get() > 0)
        return slowServer
    }

    private fun publishKeyThenDeltas(target: StreamServer, deltas: Int, firstPts: Long = 0) {
        val payload = ByteArray(512 * 1024)
        target.publishFrame(StreamMessage.frame(true, firstPts, payload), true)
        repeat(deltas) { target.publishFrame(StreamMessage.frame(false, firstPts + (it + 1) * 16_667L, payload), false) }
    }

    @Test
    fun aStalledViewerOverflowsAndReportsCongestionWithoutBlockingThePublisher() {
        val slowServer = startServerWithStalledViewer(queueCapacity = 2)

        val started = System.currentTimeMillis()
        publishKeyThenDeltas(slowServer, 60)
        val elapsed = System.currentTimeMillis() - started

        assertTrue(listener.congestions.get() > 0)
        assertTrue("publicar demorou $elapsed ms", elapsed < 1000)
        slowServer.stop()
    }

    @Test
    fun overflowsRightAfterTheArrivalKeyFrameDoNotAskForAnotherOne() {
        val slowServer = startServerWithStalledViewer(queueCapacity = 2)
        val requestsAfterConnect = listener.keyFrameRequests.get()

        publishKeyThenDeltas(slowServer, 60)

        assertTrue(listener.congestions.get() > 0)
        assertEquals(requestsAfterConnect, listener.keyFrameRequests.get())
        slowServer.stop()
    }

    @Test
    fun aViewerStillWaitingAfterTheCooldownGetsANewKeyFrameRequest() {
        val slowServer = startServerWithStalledViewer(queueCapacity = 2)
        publishKeyThenDeltas(slowServer, 60)
        val requestsBefore = listener.keyFrameRequests.get()

        now.set(KeyFrameThrottle.DEFAULT_COOLDOWN_MILLIS)
        slowServer.publishFrame(StreamMessage.frame(false, 5_000_000, byteArrayOf(0, 0, 0, 1, 0x41)), false)
        slowServer.publishFrame(StreamMessage.frame(false, 5_016_667, byteArrayOf(0, 0, 0, 1, 0x41)), false)

        assertEquals(requestsBefore + 1, listener.keyFrameRequests.get())
        slowServer.stop()
    }

    @Test
    fun theBitrateIsCutBeforeTheRecoveryKeyFrameIsRequested() {
        val slowServer = startServerWithStalledViewer(queueCapacity = 2)
        now.set(KeyFrameThrottle.DEFAULT_COOLDOWN_MILLIS)

        publishKeyThenDeltas(slowServer, 60)

        val recoveryRequest = listener.events.lastIndexOf(KEY_FRAME)
        assertTrue(recoveryRequest > 0)
        assertEquals(CONGESTION, listener.events[recoveryRequest - 1])
        slowServer.stop()
    }

    @Test
    fun keyFramesDuringCongestionReplaceTheBacklogAndOnlyReportCongestion() {
        val slowServer = startServerWithStalledViewer(queueCapacity = 2)
        val payload = ByteArray(512 * 1024)
        repeat(4) { slowServer.publishFrame(StreamMessage.frame(true, it * 33_333L, payload), true) }
        val requestsBefore = listener.keyFrameRequests.get()

        repeat(10) { slowServer.publishFrame(StreamMessage.frame(true, (it + 4) * 33_333L, payload), true) }

        assertEquals(requestsBefore, listener.keyFrameRequests.get())
        assertTrue(listener.congestions.get() > 0)
        slowServer.stop()
    }

    @Test
    fun backlogIsUnknownWithoutViewersAndReportedPerViewer() {
        assertEquals(null, server.maxBacklogMicros())

        connectViewer()
        awaitClientCount(1)

        assertEquals(0L, server.maxBacklogMicros())
    }

    @Test
    fun stoppingTheServerClosesViewerConnections() {
        val viewer = connectViewer()
        awaitClientCount(1)

        server.stop()

        val end = runCatching { viewer.input.read() }.getOrDefault(-1)
        assertEquals(-1, end)
    }
}

package com.aynthor.tvsender.net

import java.io.BufferedInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import com.aynthor.tvsender.rtc.SignalMessages
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class StreamServer(
    private val port: Int,
    private val assets: AssetSource,
    private val listener: Listener,
    private val queueCapacity: Int = DEFAULT_QUEUE_CAPACITY,
    private val clock: () -> Long = System::currentTimeMillis,
    keyFrameCooldownMillis: Long = KeyFrameThrottle.DEFAULT_COOLDOWN_MILLIS,
    private val microClock: () -> Long = { System.nanoTime() / 1000 },
    private val pageVersion: String = "",
) {
    private val keyFrameThrottle = KeyFrameThrottle(keyFrameCooldownMillis)
    private val sendLatency = LatencyWindow()

    interface Listener {
        fun onClientsChanged(count: Int)
        fun onKeyFrameRequested()
        fun onCongestion() {}
        fun onViewerReport(report: ViewerReport) {}
        fun senderDiagnostics(): String = ""
        fun onRtcPeerOpened(peer: RtcChannel) {}
        fun onRtcSignal(peerId: Int, text: String) {}
        fun onRtcPeerClosed(peerId: Int) {}
        fun onTune(settings: Map<String, String>): String = "ajuste indisponivel"
    }

    class RtcChannel(val id: Int, private val sendText: (String) -> Unit) {
        fun send(text: String) = sendText(text)
    }

    class Asset(val bytes: ByteArray, val contentType: String)

    fun interface AssetSource {
        fun read(path: String): Asset?
    }

    private val clients = CopyOnWriteArrayList<ClientFeed>()
    private val connections = CopyOnWriteArrayList<Socket>()
    private val viewerOutputs = CopyOnWriteArrayList<OutputStream>()
    private val rtcPeers = CopyOnWriteArrayList<Int>()
    private val nextRtcPeerId = AtomicInteger(1)

    private val latestControls = ConcurrentHashMap<String, ByteArray>()

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var latestConfig: ByteArray? = null

    @Volatile
    private var latestAudioConfig: ByteArray? = null

    @Volatile
    private var latestReport: ViewerReport? = null

    @Volatile
    private var latestReportMillis = 0L

    val boundPort: Int get() = serverSocket?.localPort ?: -1

    val clientCount: Int get() = clients.size

    val rtcPeerCount: Int get() = rtcPeers.size

    private val viewerCount: Int get() = clients.size + rtcPeers.size

    fun start() {
        val socket = ServerSocket()
        socket.reuseAddress = true
        socket.bind(InetSocketAddress(port))
        serverSocket = socket
        thread(name = "stream-accept", isDaemon = true) { acceptLoop(socket) }
    }

    fun stop() {
        serverSocket?.close()
        serverSocket = null
        connections.forEach { runCatching { it.close() } }
        connections.clear()
        clients.forEach { it.close() }
        clients.clear()
        viewerOutputs.clear()
        latestConfig = null
        latestAudioConfig = null
    }

    fun publishConfig(message: ByteArray) {
        latestConfig = message
        clients.forEach { it.offerConfig(message) }
        if (clients.isNotEmpty()) requestKeyFrameNow()
    }

    fun publishAudioConfig(message: ByteArray) {
        latestAudioConfig = message
        clients.forEach { it.offerAudioConfig(message) }
    }

    fun publishAudio(message: ByteArray) {
        clients.forEach { it.offerAudio(message) }
    }

    fun clearAudio() {
        latestAudioConfig = null
    }

    fun publishFrame(message: ByteArray, isKeyFrame: Boolean) {
        val ptsMicros = StreamMessage.ptsMicros(message)
        var congested = false
        for (client in clients) {
            when (client.offerFrame(message, isKeyFrame, ptsMicros)) {
                ClientFeed.Offer.OVERFLOWED, ClientFeed.Offer.DROPPED_BACKLOG -> congested = true
                else -> Unit
            }
        }
        if (congested) listener.onCongestion()
        if (clients.any { it.awaitingKeyFrame } && keyFrameThrottle.tryAcquire(clock())) {
            listener.onKeyFrameRequested()
        }
    }

    fun sendControl(kind: String, text: String) {
        val frame = WebSocketProtocol.encodeFrame(WebSocketProtocol.OPCODE_TEXT, text.toByteArray(Charsets.UTF_8))
        latestControls[kind] = frame
        viewerOutputs.forEach { writeQuietly(it, frame) }
    }

    private fun writeQuietly(output: OutputStream, frame: ByteArray) {
        runCatching {
            synchronized(output) {
                output.write(frame)
                output.flush()
            }
        }
    }

    private fun requestKeyFrameNow() {
        keyFrameThrottle.markRequested(clock())
        listener.onKeyFrameRequested()
    }

    fun maxBacklogMicros(): Long? = clients.maxOfOrNull { it.backlogMicros }

    private fun acceptLoop(socket: ServerSocket) {
        while (!socket.isClosed) {
            val connection = try {
                socket.accept()
            } catch (_: IOException) {
                return
            }
            connections.add(connection)
            thread(name = "stream-conn", isDaemon = true) { handle(connection) }
        }
    }

    private fun handle(connection: Socket) {
        try {
            connection.tcpNoDelay = true
            connection.sendBufferSize = SEND_BUFFER_BYTES
            connection.soTimeout = HEAD_TIMEOUT_MILLIS
            val input = BufferedInputStream(connection.getInputStream())
            val request = HttpRequest.read(input)
            val output = connection.getOutputStream()
            when {
                request.isWebSocketUpgrade && request.path == WEBSOCKET_PATH ->
                    serveWebSocket(connection, request, input, output)
                request.isWebSocketUpgrade && request.path == RTC_PATH ->
                    serveRtc(connection, request, input, output)
                request.path == TUNE_PATH -> serveTune(connection, request, output)
                else -> serveAsset(request, output)
            }
        } catch (_: Exception) {
        } finally {
            runCatching { connection.close() }
            connections.remove(connection)
        }
    }

    private fun serveAsset(request: HttpRequest, output: OutputStream) {
        if (request.method == "GET" && request.path == DIAGNOSTICS_PATH) {
            respond(output, 200, "text/plain; charset=utf-8", diagnosticsText().toByteArray(Charsets.UTF_8))
            return
        }
        val path = if (request.path == "/") "index.html" else request.path.removePrefix("/")
        val asset = if (request.method == "GET") assets.read(path) else null
        if (asset == null) {
            respond(output, 404, "text/plain", "nao encontrado".toByteArray())
        } else {
            respond(output, 200, asset.contentType, asset.bytes)
        }
    }

    private fun serveTune(connection: Socket, request: HttpRequest, output: OutputStream) {
        if (!connection.inetAddress.isLoopbackAddress) {
            respond(output, 403, "text/plain; charset=utf-8", "so pelo USB".toByteArray(Charsets.UTF_8))
            return
        }
        respond(output, 200, "text/plain; charset=utf-8", (listener.onTune(request.query) + "\n").toByteArray(Charsets.UTF_8))
    }

    private fun diagnosticsText(): String {
        val sender = buildString {
            appendLine("Thor")
            listener.senderDiagnostics().takeIf { it.isNotBlank() }?.let { appendLine(it.trim()) }
            appendLine("TVs conectadas: ${clients.size} (MSE), ${rtcPeers.size} (WebRTC)")
            maxBacklogMicros()?.let { appendLine("fila: ${it / 1000} ms") }
            sendLatency.describe()?.let { appendLine("captura ate sair do Thor: $it") }
        }
        val report = latestReport ?: return "$sender\nTV\nnenhum relatorio recebido ainda\n"
        val ageSeconds = (clock() - latestReportMillis) / 1000
        return "$sender\nTV (relatorio de $ageSeconds s atras)\n${report.summary}\n\n${report.details}\n"
    }

    private fun respond(output: OutputStream, status: Int, contentType: String, body: ByteArray) {
        val reason = when (status) {
            200 -> "OK"
            403 -> "Forbidden"
            else -> "Not Found"
        }
        val head = "HTTP/1.1 $status $reason\r\n" +
            "Content-Type: $contentType\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Cache-Control: no-store\r\n" +
            "Connection: close\r\n\r\n"
        output.write(head.toByteArray(Charsets.ISO_8859_1))
        output.write(body)
        output.flush()
    }

    private fun acceptWebSocket(connection: Socket, request: HttpRequest, output: OutputStream) {
        val accept = WebSocketProtocol.acceptKey(request.headers.getValue("sec-websocket-key"))
        val head = "HTTP/1.1 101 Switching Protocols\r\n" +
            "Upgrade: websocket\r\n" +
            "Connection: Upgrade\r\n" +
            "Sec-WebSocket-Accept: $accept\r\n\r\n"
        output.write(head.toByteArray(Charsets.ISO_8859_1))
        output.flush()
        connection.soTimeout = 0
        if (pageVersion.isNotBlank()) {
            writeQuietly(output, textFrame(TvControl.pageVersion(pageVersion)))
        }
        latestControls.values.forEach { writeQuietly(output, it) }
    }

    private fun textFrame(text: String): ByteArray =
        WebSocketProtocol.encodeFrame(WebSocketProtocol.OPCODE_TEXT, text.toByteArray(Charsets.UTF_8))

    private fun serveWebSocket(
        connection: Socket,
        request: HttpRequest,
        input: BufferedInputStream,
        output: OutputStream,
    ) {
        acceptWebSocket(connection, request, output)
        viewerOutputs.add(output)

        connection.keepAlive = true
        connection.soTimeout = VIEWER_IDLE_TIMEOUT_MILLIS
        val feed = ClientFeed(queueCapacity, wantsAudio = request.query[AUDIO_QUERY] == AUDIO_PCM)
        latestAudioConfig?.let { feed.offerAudioConfig(it) }
        latestConfig?.let { feed.offerConfig(it) }
        clients.add(feed)
        listener.onClientsChanged(viewerCount)
        requestKeyFrameNow()

        val writer = thread(name = "stream-writer", isDaemon = true) { writeLoop(feed, connection, output) }
        try {
            readLoop(input, output) { text -> handleText(text, output) }
        } finally {
            viewerOutputs.remove(output)
            feed.close()
            clients.remove(feed)
            writer.join(WRITER_JOIN_MILLIS)
            listener.onClientsChanged(viewerCount)
        }
    }

    private fun serveRtc(
        connection: Socket,
        request: HttpRequest,
        input: BufferedInputStream,
        output: OutputStream,
    ) {
        acceptWebSocket(connection, request, output)
        viewerOutputs.add(output)
        val peerId = nextRtcPeerId.getAndIncrement()
        rtcPeers.add(peerId)
        listener.onClientsChanged(viewerCount)
        listener.onRtcPeerOpened(RtcChannel(peerId) { text -> writeQuietly(output, textFrame(text)) })
        try {
            readLoop(input, output) { text ->
                if (SignalMessages.isSignal(String(text, Charsets.UTF_8))) {
                    listener.onRtcSignal(peerId, String(text, Charsets.UTF_8))
                } else {
                    handleText(text, output)
                }
            }
        } finally {
            viewerOutputs.remove(output)
            rtcPeers.remove(peerId)
            listener.onRtcPeerClosed(peerId)
            listener.onClientsChanged(viewerCount)
        }
    }

    private fun writeLoop(feed: ClientFeed, connection: Socket, output: OutputStream) {
        try {
            while (true) {
                val message = feed.take() ?: return
                synchronized(output) {
                    output.write(WebSocketProtocol.encodeFrame(WebSocketProtocol.OPCODE_BINARY, message))
                    output.flush()
                }
                if (StreamMessage.isVideoFrame(message)) {
                    sendLatency.record(microClock() - StreamMessage.ptsMicros(message))
                }
            }
        } catch (_: IOException) {
            runCatching { connection.close() }
        }
    }

    private fun readLoop(input: BufferedInputStream, output: OutputStream, onText: (ByteArray) -> Unit) {
        try {
            while (true) {
                val frame = WebSocketProtocol.readFrame(input)
                when (frame.opcode) {
                    WebSocketProtocol.OPCODE_CLOSE -> return
                    WebSocketProtocol.OPCODE_TEXT -> onText(frame.payload)
                    WebSocketProtocol.OPCODE_PING -> synchronized(output) {
                        output.write(WebSocketProtocol.encodeFrame(WebSocketProtocol.OPCODE_PONG, frame.payload))
                        output.flush()
                    }
                }
            }
        } catch (_: IOException) {
        }
    }

    private fun handleText(payload: ByteArray, output: OutputStream) {
        if (isKeyFrameRequest(payload)) {
            if (keyFrameThrottle.tryAcquire(clock())) listener.onKeyFrameRequested()
            return
        }
        val reply = if (payload.size <= MAX_SYNC_BYTES) {
            ClockSync.replyTo(String(payload, Charsets.UTF_8), microClock())
        } else {
            null
        }
        if (reply != null) {
            writeQuietly(output, WebSocketProtocol.encodeFrame(WebSocketProtocol.OPCODE_TEXT, reply.toByteArray(Charsets.UTF_8)))
            return
        }
        ViewerReport.parse(payload)?.let(::acceptReport)
    }

    private fun isKeyFrameRequest(payload: ByteArray): Boolean =
        payload.size <= MAX_SYNC_BYTES && String(payload, Charsets.UTF_8).trim() == KEY_FRAME_REQUEST

    private fun acceptReport(report: ViewerReport) {
        latestReport = report
        latestReportMillis = clock()
        listener.onViewerReport(report)
    }

    companion object {
        const val DEFAULT_PORT = 8080
        const val DEFAULT_QUEUE_CAPACITY = 45
        const val WEBSOCKET_PATH = "/ws"
        const val DIAGNOSTICS_PATH = "/diag"
        const val RTC_PATH = "/rtc"
        const val TUNE_PATH = "/tune"
        const val AUDIO_QUERY = "audio"
        const val AUDIO_PCM = "pcm"
        private const val MAX_SYNC_BYTES = 64
        const val KEY_FRAME_REQUEST = "{\"keyframe\":true}"
        const val VIEWER_IDLE_TIMEOUT_MILLIS = 10_000
        const val SEND_BUFFER_BYTES = 64 * 1024
        private const val HEAD_TIMEOUT_MILLIS = 5000
        private const val WRITER_JOIN_MILLIS = 500L
    }
}

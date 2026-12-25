package com.aynthor.tvsender.net

import com.aynthor.core.KeyFrameThrottle
import com.aynthor.core.StreamEndpoint
import com.aynthor.core.StreamMessage
import com.aynthor.core.WebSocketProtocol
import java.io.BufferedInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

class StreamServer(
    private val port: Int,
    private val listener: Listener,
    private val queueCapacity: Int = DEFAULT_QUEUE_CAPACITY,
    private val clock: () -> Long = System::currentTimeMillis,
    keyFrameCooldownMillis: Long = KeyFrameThrottle.DEFAULT_COOLDOWN_MILLIS,
    private val prepareWriter: () -> Unit = {},
) {
    private val keyFrameThrottle = KeyFrameThrottle(keyFrameCooldownMillis)

    interface Listener {
        fun onClientsChanged(count: Int)
        fun onKeyFrameRequested()
        fun onViewerReport(report: ViewerReport) {}
        fun senderDiagnostics(): String = ""
    }

    private val clients = CopyOnWriteArrayList<ClientFeed>()
    private val connections = CopyOnWriteArrayList<Socket>()
    private val viewerSockets = CopyOnWriteArrayList<Socket>()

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
        clients.forEach { it.offerFrame(message, isKeyFrame, ptsMicros) }
        if (clients.any { it.awaitingKeyFrame } && keyFrameThrottle.tryAcquire(clock())) {
            listener.onKeyFrameRequested()
        }
    }

    private fun writeFrame(output: OutputStream, frame: ByteArray) {
        synchronized(output) {
            output.write(frame)
            output.flush()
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
                request.isWebSocketUpgrade && request.path == StreamEndpoint.WEBSOCKET_PATH ->
                    serveWebSocket(connection, request, input, output)
                request.method == "GET" && request.path == DIAGNOSTICS_PATH ->
                    respond(output, 200, "text/plain; charset=utf-8", diagnosticsText().toByteArray(Charsets.UTF_8))
                else -> respond(output, 404, "text/plain", "nao encontrado".toByteArray())
            }
        } catch (_: Exception) {
        } finally {
            runCatching { connection.close() }
            connections.remove(connection)
        }
    }

    fun diagnosticsText(): String {
        val sender = buildString {
            appendLine("Thor")
            listener.senderDiagnostics().takeIf { it.isNotBlank() }?.let { appendLine(it.trim()) }
            appendLine("TVs conectadas: ${clients.size}")
            maxBacklogMicros()?.let { appendLine("fila: ${it / 1000} ms") }
        }
        val report = latestReport ?: return "$sender\nTV\nnenhum relatorio recebido ainda\n"
        val ageSeconds = (clock() - latestReportMillis) / 1000
        return "$sender\nTV (relatorio de $ageSeconds s atras)\n${report.summary}\n\n${report.details}\n"
    }

    private fun respond(output: OutputStream, status: Int, contentType: String, body: ByteArray) {
        val reason = when (status) {
            200 -> "OK"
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
    }

    private fun serveWebSocket(
        connection: Socket,
        request: HttpRequest,
        input: BufferedInputStream,
        output: OutputStream,
    ) {
        acceptWebSocket(connection, request, output)
        WifiPriority.prioritizeAsVideo(connection)
        connection.keepAlive = true
        connection.soTimeout = VIEWER_IDLE_TIMEOUT_MILLIS
        replaceStaleViewer(connection)
        val feed = ClientFeed(queueCapacity)
        latestAudioConfig?.let { feed.offerAudioConfig(it) }
        latestConfig?.let { feed.offerConfig(it) }
        clients.add(feed)
        listener.onClientsChanged(clients.size)
        requestKeyFrameNow()

        val writer = thread(name = "stream-writer", isDaemon = true) { writeLoop(feed, connection, output) }
        try {
            readLoop(input, output, ::handleText)
        } finally {
            feed.close()
            clients.remove(feed)
            viewerSockets.remove(connection)
            writer.join(WRITER_JOIN_MILLIS)
            listener.onClientsChanged(clients.size)
        }
    }

    private fun replaceStaleViewer(connection: Socket) {
        viewerSockets.filter { it.inetAddress == connection.inetAddress }.forEach { runCatching { it.close() } }
        viewerSockets.add(connection)
    }

    private fun writeLoop(feed: ClientFeed, connection: Socket, output: OutputStream) {
        prepareWriter()
        try {
            while (true) {
                val message = feed.take() ?: return
                writeFrame(output, WebSocketProtocol.encodeFrame(WebSocketProtocol.OPCODE_BINARY, message))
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
                    WebSocketProtocol.OPCODE_PING ->
                        writeFrame(output, WebSocketProtocol.encodeFrame(WebSocketProtocol.OPCODE_PONG, frame.payload))
                }
            }
        } catch (_: IOException) {
        }
    }

    private fun handleText(payload: ByteArray) {
        if (isKeyFrameRequest(payload)) {
            if (keyFrameThrottle.tryAcquire(clock())) listener.onKeyFrameRequested()
            return
        }
        ViewerReport.parse(payload)?.let(::acceptReport)
    }

    private fun isKeyFrameRequest(payload: ByteArray): Boolean =
        payload.size <= MAX_KEY_FRAME_REQUEST_BYTES && String(payload, Charsets.UTF_8).trim() == StreamEndpoint.KEY_FRAME_REQUEST

    private fun acceptReport(report: ViewerReport) {
        latestReport = report
        latestReportMillis = clock()
        listener.onViewerReport(report)
    }

    companion object {
        const val DEFAULT_QUEUE_CAPACITY = 45
        const val DIAGNOSTICS_PATH = "/diag"
        private const val MAX_KEY_FRAME_REQUEST_BYTES = 64
        const val VIEWER_IDLE_TIMEOUT_MILLIS = 10_000
        const val SEND_BUFFER_BYTES = 64 * 1024
        private const val HEAD_TIMEOUT_MILLIS = 5000
        private const val WRITER_JOIN_MILLIS = 500L
    }
}

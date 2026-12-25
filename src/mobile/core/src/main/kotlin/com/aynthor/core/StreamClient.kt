package com.aynthor.core

import java.io.BufferedInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import java.util.Base64
import javax.net.SocketFactory
import kotlin.concurrent.thread

class StreamClient(
    private val host: String,
    private val port: Int,
    private val listener: Listener,
    socketFactory: SocketFactory = SocketFactory.getDefault(),
    private val heartbeatMillis: Long = DEFAULT_HEARTBEAT_MILLIS,
    private val silenceTimeoutMillis: Int = DEFAULT_SILENCE_TIMEOUT_MILLIS,
) {
    interface Listener {
        fun onOpen()
        fun onEvent(event: StreamEvent)
        fun report(): String
    }

    private val random = SecureRandom()
    private val socket: Socket = socketFactory.createSocket()
    private val writeLock = Any()
    private val keyFrameThrottle = KeyFrameThrottle()

    fun run() {
        socket.use {
            socket.tcpNoDelay = true
            socket.soTimeout = silenceTimeoutMillis
            socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MILLIS)
            val input = BufferedInputStream(socket.getInputStream(), READ_BUFFER_BYTES)
            handshake(input, socket.getOutputStream())
            listener.onOpen()
            val heartbeat = thread(name = "stream-heartbeat", isDaemon = true) { beat() }
            try {
                receive(input)
            } finally {
                heartbeat.interrupt()
            }
        }
    }

    fun close() {
        runCatching { socket.close() }
    }

    fun requestKeyFrame() {
        if (keyFrameThrottle.tryAcquire(System.nanoTime() / 1_000_000)) {
            send(WebSocketProtocol.OPCODE_TEXT, StreamEndpoint.KEY_FRAME_REQUEST.toByteArray())
        }
    }

    private fun handshake(input: BufferedInputStream, output: OutputStream) {
        val key = Base64.getEncoder().encodeToString(randomBytes(HANDSHAKE_KEY_BYTES))
        val request = "GET ${StreamEndpoint.WEBSOCKET_PATH} HTTP/1.1\r\n" +
            "Host: $host:$port\r\n" +
            "Upgrade: websocket\r\n" +
            "Connection: Upgrade\r\n" +
            "Sec-WebSocket-Key: $key\r\n" +
            "Sec-WebSocket-Version: 13\r\n\r\n"
        output.write(request.toByteArray(Charsets.ISO_8859_1))
        output.flush()
        val response = HttpHead.read(input)
        val accepted = response.startsWith("HTTP/1.1 101") && response.contains(WebSocketProtocol.acceptKey(key))
        if (!accepted) throw IOException("$host nao e um Thor transmitindo")
    }

    private fun receive(input: BufferedInputStream) {
        while (true) {
            val frame = WebSocketProtocol.readFrame(input, MAX_MESSAGE_BYTES)
            when (frame.opcode) {
                WebSocketProtocol.OPCODE_CLOSE -> return
                WebSocketProtocol.OPCODE_BINARY -> StreamMessage.parse(frame.payload)?.let(listener::onEvent)
            }
        }
    }

    private fun beat() {
        try {
            while (true) {
                send(WebSocketProtocol.OPCODE_PING, byteArrayOf())
                send(WebSocketProtocol.OPCODE_TEXT, listener.report().toByteArray())
                Thread.sleep(heartbeatMillis)
            }
        } catch (_: InterruptedException) {
        } catch (_: IOException) {
            close()
        }
    }

    private fun send(opcode: Int, payload: ByteArray) {
        val frame = WebSocketProtocol.encodeMaskedFrame(opcode, payload, randomBytes(WebSocketProtocol.MASK_BYTES))
        synchronized(writeLock) { socket.getOutputStream().write(frame) }
    }

    private fun randomBytes(count: Int): ByteArray = ByteArray(count).also(random::nextBytes)

    companion object {
        const val DEFAULT_HEARTBEAT_MILLIS = 2_000L
        const val DEFAULT_SILENCE_TIMEOUT_MILLIS = 5_000
        private const val CONNECT_TIMEOUT_MILLIS = 3_000
        private const val READ_BUFFER_BYTES = 64 * 1024
        private const val MAX_MESSAGE_BYTES = 8 shl 20
        private const val HANDSHAKE_KEY_BYTES = 16
    }
}

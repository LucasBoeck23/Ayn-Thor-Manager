package com.aynthor.core

import java.io.EOFException
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Base64

object WebSocketProtocol {
    const val OPCODE_TEXT = 0x1
    const val OPCODE_BINARY = 0x2
    const val OPCODE_CLOSE = 0x8
    const val OPCODE_PING = 0x9
    const val OPCODE_PONG = 0xA

    private const val HANDSHAKE_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
    private const val FIN_BIT = 0x80
    private const val MASK_BIT = 0x80
    private const val SMALL_PAYLOAD_LIMIT = 125
    private const val MEDIUM_PAYLOAD_LIMIT = 0xFFFF
    private const val MEDIUM_MARKER = 126
    private const val LARGE_MARKER = 127
    private const val MAX_INCOMING_PAYLOAD = 1 shl 20
    const val MASK_BYTES = 4

    class Frame(val opcode: Int, val payload: ByteArray)

    fun acceptKey(clientKey: String): String {
        val digest = MessageDigest.getInstance("SHA-1")
            .digest((clientKey + HANDSHAKE_GUID).toByteArray(Charsets.US_ASCII))
        return Base64.getEncoder().encodeToString(digest)
    }

    fun encodeFrame(opcode: Int, payload: ByteArray): ByteArray = header(opcode, payload.size, maskBit = 0) + payload

    fun encodeMaskedFrame(opcode: Int, payload: ByteArray, mask: ByteArray): ByteArray =
        header(opcode, payload.size, MASK_BIT) + mask + payload.copyOf().also { applyMask(it, mask) }

    private fun header(opcode: Int, length: Int, maskBit: Int): ByteArray {
        val first = (FIN_BIT or opcode).toByte()
        return when {
            length <= SMALL_PAYLOAD_LIMIT -> byteArrayOf(first, (maskBit or length).toByte())
            length <= MEDIUM_PAYLOAD_LIMIT ->
                ByteBuffer.allocate(4).put(first).put((maskBit or MEDIUM_MARKER).toByte()).putShort(length.toShort()).array()
            else ->
                ByteBuffer.allocate(10).put(first).put((maskBit or LARGE_MARKER).toByte()).putLong(length.toLong()).array()
        }
    }

    private fun applyMask(payload: ByteArray, mask: ByteArray) {
        for (index in payload.indices) {
            payload[index] = (payload[index].toInt() xor mask[index % MASK_BYTES].toInt()).toByte()
        }
    }

    fun readFrame(input: InputStream, maxPayload: Int = MAX_INCOMING_PAYLOAD): Frame {
        val first = readByte(input)
        val second = readByte(input)
        val opcode = first and 0x0F
        val masked = second and MASK_BIT != 0
        val length = readLength(input, second and 0x7F)
        require(length in 0..maxPayload) { "payload grande demais: $length" }
        val mask = if (masked) readFully(input, MASK_BYTES) else null
        val payload = readFully(input, length.toInt())
        if (mask != null) applyMask(payload, mask)
        return Frame(opcode, payload)
    }

    private fun readLength(input: InputStream, marker: Int): Long = when (marker) {
        MEDIUM_MARKER -> readUnsigned(input, 2)
        LARGE_MARKER -> readUnsigned(input, 8)
        else -> marker.toLong()
    }

    private fun readUnsigned(input: InputStream, byteCount: Int): Long {
        var value = 0L
        repeat(byteCount) { value = (value shl 8) or readByte(input).toLong() }
        return value
    }

    private fun readByte(input: InputStream): Int {
        val value = input.read()
        if (value < 0) throw EOFException("conexao encerrada")
        return value
    }

    private fun readFully(input: InputStream, count: Int): ByteArray {
        val buffer = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val read = input.read(buffer, offset, count - offset)
            if (read < 0) throw EOFException("conexao encerrada")
            offset += read
        }
        return buffer
    }
}

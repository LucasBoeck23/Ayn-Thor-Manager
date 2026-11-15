package com.aynthor.tvsender.net

import java.io.ByteArrayInputStream
import java.io.EOFException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class WebSocketProtocolTest {
    @Test
    fun acceptKeyMatchesTheRfc6455Example() {
        assertEquals("s3pPLMBiTxaQ9kYGzzhZRbK+xOo=", WebSocketProtocol.acceptKey("dGhlIHNhbXBsZSBub25jZQ=="))
    }

    @Test
    fun smallPayloadUsesTwoByteHeader() {
        val frame = WebSocketProtocol.encodeFrame(WebSocketProtocol.OPCODE_BINARY, ByteArray(10))

        assertEquals(12, frame.size)
        assertEquals(0x82.toByte(), frame[0])
        assertEquals(10.toByte(), frame[1])
    }

    @Test
    fun mediumPayloadUsesSixteenBitLength() {
        val frame = WebSocketProtocol.encodeFrame(WebSocketProtocol.OPCODE_BINARY, ByteArray(300))

        assertEquals(304, frame.size)
        assertEquals(126.toByte(), frame[1])
        assertEquals(1.toByte(), frame[2])
        assertEquals(44.toByte(), frame[3])
    }

    @Test
    fun largePayloadUsesSixtyFourBitLength() {
        val frame = WebSocketProtocol.encodeFrame(WebSocketProtocol.OPCODE_BINARY, ByteArray(70000))

        assertEquals(70010, frame.size)
        assertEquals(127.toByte(), frame[1])
        assertEquals(0x01.toByte(), frame[7])
        assertEquals(0x11.toByte(), frame[8])
        assertEquals(0x70.toByte(), frame[9])
    }

    @Test
    fun encodedFramesRoundTripForEverySizeClass() {
        listOf(0, 1, 125, 126, 65535, 65536, 100000).forEach { size ->
            val payload = ByteArray(size) { (it % 251).toByte() }

            val frame = WebSocketProtocol.readFrame(
                ByteArrayInputStream(WebSocketProtocol.encodeFrame(WebSocketProtocol.OPCODE_BINARY, payload)),
            )

            assertEquals(WebSocketProtocol.OPCODE_BINARY, frame.opcode)
            assertArrayEquals("tamanho $size", payload, frame.payload)
        }
    }

    @Test
    fun readsMaskedClientFrames() {
        val mask = byteArrayOf(0x12, 0x34, 0x56, 0x78)
        val text = "ping".toByteArray()
        val masked = ByteArray(text.size) { (text[it].toInt() xor mask[it % 4].toInt()).toByte() }
        val raw = byteArrayOf(0x89.toByte(), (0x80 or text.size).toByte()) + mask + masked

        val frame = WebSocketProtocol.readFrame(ByteArrayInputStream(raw))

        assertEquals(WebSocketProtocol.OPCODE_PING, frame.opcode)
        assertArrayEquals(text, frame.payload)
    }

    @Test(expected = EOFException::class)
    fun truncatedFrameThrowsEndOfFile() {
        WebSocketProtocol.readFrame(ByteArrayInputStream(byteArrayOf(0x82.toByte(), 10, 1, 2)))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOversizedIncomingPayloads() {
        val header = byteArrayOf(0x82.toByte(), 127, 0, 0, 0, 0, 0x7F, 0, 0, 0)

        WebSocketProtocol.readFrame(ByteArrayInputStream(header))
    }
}

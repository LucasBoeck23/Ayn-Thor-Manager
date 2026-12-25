package com.aynthor.core

import java.io.ByteArrayInputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamProtocolTest {
    private val sps = byteArrayOf(0, 0, 0, 1, 0x67, 0x64, 0, 0x2A)
    private val pps = byteArrayOf(0, 0, 0, 1, 0x68, 0x11)

    @Test
    fun aFrameIsParsedBackWithoutLosingAnything() {
        val event = StreamMessage.parse(StreamMessage.frame(true, 5_000_000_123L, byteArrayOf(7, 8, 9))) as StreamEvent.VideoFrame

        assertTrue(event.isKeyFrame)
        assertEquals(5_000_000_123L, event.ptsMicros)
        assertArrayEquals(byteArrayOf(7, 8, 9), ByteArray(event.payload.remaining()).also { event.payload.get(it) })
    }

    @Test
    fun configsAreParsedBack() {
        val video = StreamMessage.parse(StreamMessage.config(0, 1920, 1080, sps + pps)) as StreamEvent.VideoConfig

        assertEquals(1920 to 1080, video.width to video.height)
        assertArrayEquals(sps + pps, video.parameterSets)
        assertEquals(StreamEvent.AudioConfig(48_000, 2), StreamMessage.parse(StreamMessage.audioConfig(0, 48_000, 2)))
    }

    @Test
    fun malformedMessagesAreIgnored() {
        assertNull(StreamMessage.parse(byteArrayOf()))
        assertNull(StreamMessage.parse(ByteArray(StreamMessage.HEADER_BYTES)))
        assertNull(StreamMessage.parse(ByteArray(20).also { it[0] = 99 }))
        assertNull(StreamMessage.parse(StreamMessage.audioConfig(0, 0, 2)))
    }

    @Test
    fun parameterSetsAreSplitForTheDecoder() {
        val sets = H264.parameterSets(sps + pps)!!

        assertArrayEquals(sps, sets.sps)
        assertArrayEquals(pps, sets.pps)
        assertNull(H264.parameterSets(sps))
        assertNull(H264.parameterSets(byteArrayOf(0, 0)))
    }

    @Test
    fun maskedFramesRoundTripAndAreMarkedAsMasked() {
        listOf(0, 125, 126, 70_000).forEach { size ->
            val payload = ByteArray(size) { it.toByte() }
            val raw = WebSocketProtocol.encodeMaskedFrame(WebSocketProtocol.OPCODE_TEXT, payload, byteArrayOf(1, 2, 3, 4))

            assertTrue(raw[1].toInt() and 0x80 != 0)
            assertArrayEquals(payload, WebSocketProtocol.readFrame(ByteArrayInputStream(raw)).payload)
        }
    }

    @Test
    fun theGateOnlyOpensOnAKeyFrame() {
        val gate = KeyFrameGate()

        assertFalse(gate.admits(false))
        assertTrue(gate.admits(true))
        assertTrue(gate.admits(false))
        gate.close()
        assertFalse(gate.admits(false))
    }
}

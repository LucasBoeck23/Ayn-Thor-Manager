package com.aynthor.tvsender.rtc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalMessagesTest {
    private val sdp = "v=0\r\no=- 1 2 IN IP4 127.0.0.1\r\na=fmtp:102 profile-level-id=42e01f\r\n"

    @Test
    fun anOfferCarriesTheSdpEscapedAsJson() {
        val offer = SignalMessages.offer(sdp)

        assertTrue(offer.startsWith("{\"type\":\"offer\",\"sdp\":\"v=0\\r\\no=-"))
        assertEquals(sdp, SignalMessages.parse(offer)!!.sdp)
    }

    @Test
    fun anAnswerFromTheBrowserIsParsed() {
        val signal = SignalMessages.parse("{\"type\":\"answer\",\"sdp\":\"v=0\\r\\nm=video 9 UDP\\/TLS\\/RTP\\/SAVPF 102\\r\\n\"}")!!

        assertEquals(SignalMessages.TYPE_ANSWER, signal.type)
        assertEquals("v=0\r\nm=video 9 UDP/TLS/RTP/SAVPF 102\r\n", signal.sdp)
    }

    @Test
    fun unicodeEscapesAndSpacesAreHandled() {
        assertEquals("a\u00e9b", SignalMessages.stringField("{ \"type\" : \"x\", \"sdp\" : \"a\\u00e9b\" }", "sdp"))
    }

    @Test
    fun controlCharactersAreEscapedWhenQuoting() {
        assertEquals("\"a\\u0001b\\\"c\\\\\"", SignalMessages.quote("a\u0001b\"c\\"))
    }

    @Test
    fun onlyTypedMessagesAreSignals() {
        assertTrue(SignalMessages.isSignal(" {\"type\":\"answer\"}"))
        assertFalse(SignalMessages.isSignal("{\"sync\":1}"))
        assertFalse(SignalMessages.isSignal("atraso 80 ms"))
    }

    @Test
    fun brokenMessagesAreRejected() {
        assertNull(SignalMessages.parse("{\"sdp\":\"x\"}"))
        assertNull(SignalMessages.stringField("{\"type\":\"unterminated", "type"))
        assertNull(SignalMessages.stringField("{\"type\":\"bad\\q\"}", "type"))
        assertNull(SignalMessages.stringField("{\"type\":3}", "type"))
    }

    @Test
    fun aCandidateCarriesItsSdpLineAndMediaSection() {
        val message = SignalMessages.candidate("candidate:1 1 udp 2122260223 192.168.151.83 40000 typ host", "0", 0)

        assertEquals(
            "{\"type\":\"candidate\",\"candidate\":\"candidate:1 1 udp 2122260223 192.168.151.83 40000 typ host\",\"sdpMid\":\"0\",\"sdpMLineIndex\":0}",
            message,
        )
        assertEquals(SignalMessages.TYPE_CANDIDATE, SignalMessages.parse(message)!!.type)
        assertTrue(SignalMessages.candidate("c", null, 1).contains("\"sdpMid\":null"))
    }

    @Test
    fun byeAndUnavailableAreTyped() {
        assertEquals(SignalMessages.TYPE_BYE, SignalMessages.parse(SignalMessages.bye())!!.type)
        val unavailable = SignalMessages.parse(SignalMessages.unavailable("sem \"captura\""))!!
        assertEquals(SignalMessages.TYPE_UNAVAILABLE, unavailable.type)
        assertEquals("sem \"captura\"", SignalMessages.stringField(SignalMessages.unavailable("sem \"captura\""), "reason"))
    }
}

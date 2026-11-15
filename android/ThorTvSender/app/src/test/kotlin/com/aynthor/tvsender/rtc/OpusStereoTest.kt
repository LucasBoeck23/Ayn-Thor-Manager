package com.aynthor.tvsender.rtc

import org.junit.Assert.assertEquals
import org.junit.Test

class OpusStereoTest {
    private val answer = listOf(
        "v=0",
        "m=audio 9 UDP/TLS/RTP/SAVPF 111 63",
        "a=rtpmap:111 opus/48000/2",
        "a=fmtp:111 minptime=10;useinbandfec=1",
        "a=rtpmap:63 red/48000/2",
        "a=fmtp:63 111/111",
        "",
    ).joinToString("\r\n")

    @Test
    fun theOpusLineAsksForStereoAndKeepsTheBrowserParameters() {
        val result = OpusStereo.enable(answer, 128_000)

        assertEquals(
            "a=fmtp:111 minptime=10;useinbandfec=1;stereo=1;sprop-stereo=1;maxaveragebitrate=128000",
            result.split("\r\n")[3],
        )
        assertEquals("a=fmtp:63 111/111", result.split("\r\n")[5])
        assertEquals(answer.split("\r\n").size, result.split("\r\n").size)
    }

    @Test
    fun existingStereoValuesAreReplacedNotDuplicated() {
        val sdp = "a=rtpmap:111 opus/48000/2\na=fmtp:111 stereo=0;useinbandfec=1"

        assertEquals(
            "a=rtpmap:111 opus/48000/2\na=fmtp:111 stereo=1;useinbandfec=1;sprop-stereo=1;maxaveragebitrate=96000",
            OpusStereo.enable(sdp, 96_000),
        )
    }

    @Test
    fun anOpusCodecWithoutParametersGetsAParameterLine() {
        assertEquals(
            "a=rtpmap:109 opus/48000/2\na=fmtp:109 stereo=1;sprop-stereo=1;maxaveragebitrate=128000\na=end",
            OpusStereo.enable("a=rtpmap:109 opus/48000/2\na=end", 128_000),
        )
    }

    @Test
    fun aDescriptionWithoutOpusIsUntouched() {
        val videoOnly = "v=0\r\nm=video 9 UDP/TLS/RTP/SAVPF 96\r\na=rtpmap:96 H264/90000\r\n"

        assertEquals(videoOnly, OpusStereo.enable(videoOnly, 128_000))
    }

    @Test
    fun theAudioSummaryShowsBitrateAndLevel() {
        assertEquals("audio 96 kbps nivel 0.25", StatsText.audio(96, 0.2512))
        assertEquals("audio", StatsText.audio(null, null))
    }
}

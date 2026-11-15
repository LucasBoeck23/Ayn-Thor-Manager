package com.aynthor.tvsender.rtc

import org.junit.Assert.assertEquals
import org.junit.Test

class CodecOrderTest {
    private class Codec(val name: String, val profile: String? = null) {
        override fun toString() = if (profile == null) name else "$name/$profile"
    }

    private val codecs = listOf(
        Codec("VP8"), Codec("rtx"), Codec("H264", "640c1f"), Codec("red"), Codec("H264", "42e01f"),
        Codec("VP9"), Codec("ulpfec"), Codec("AV1"),
    )

    @Test
    fun baselineH264ComesFirstWhenTheTvDecodesInSoftware() {
        assertEquals(
            "[H264/42e01f, H264/640c1f, VP8, VP9, AV1, rtx, red, ulpfec]",
            CodecOrder.preferH264(codecs, true, { it.name }) { it.profile }.toString(),
        )
    }

    @Test
    fun highProfileComesFirstWhenAsked() {
        assertEquals(
            "[H264/640c1f, H264/42e01f, VP8, VP9, AV1, rtx, red, ulpfec]",
            CodecOrder.preferH264(codecs, false, { it.name }) { it.profile }.toString(),
        )
    }

    @Test
    fun theOutboundSummaryOnlyShowsKnownValues() {
        assertEquals(
            "1280x720, 30 fps, alvo 6000 kbps, enviando 5800 kbps, rtt 4 ms, limitado por bandwidth, encoder c2.qti.avc.encoder",
            StatsText.outbound(1280, 720, 29.7, 6000, 5800, null, 4.2, "bandwidth", "c2.qti.avc.encoder"),
        )
        assertEquals("", StatsText.outbound(null, null, null, null, null, null, null, "none", null))
    }
}

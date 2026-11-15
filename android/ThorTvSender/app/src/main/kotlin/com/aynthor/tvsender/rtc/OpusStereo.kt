package com.aynthor.tvsender.rtc

object OpusStereo {
    private val OPUS_RTPMAP = Regex("^a=rtpmap:(\\d+) opus/48000/2$", RegexOption.IGNORE_CASE)

    fun enable(sdp: String, maxAverageBitrate: Int): String {
        val lineBreak = if (sdp.contains("\r\n")) "\r\n" else "\n"
        val lines = sdp.split(lineBreak)
        val payloads = lines.mapNotNull { OPUS_RTPMAP.find(it)?.groupValues?.get(1) }
        if (payloads.isEmpty()) return sdp
        val wanted = linkedMapOf(
            "stereo" to "1",
            "sprop-stereo" to "1",
            "maxaveragebitrate" to maxAverageBitrate.toString(),
        )
        val withFmtp = payloads.filter { payload -> lines.any { it.startsWith(fmtpPrefix(payload)) } }.toSet()
        val result = mutableListOf<String>()
        lines.forEach { line ->
            val fmtpPayload = payloads.firstOrNull { line.startsWith(fmtpPrefix(it)) }
            if (fmtpPayload != null) {
                result += fmtpPrefix(fmtpPayload) + merge(line.removePrefix(fmtpPrefix(fmtpPayload)), wanted)
                return@forEach
            }
            result += line
            val rtpmapPayload = OPUS_RTPMAP.find(line)?.groupValues?.get(1)
            if (rtpmapPayload != null && rtpmapPayload !in withFmtp) {
                result += fmtpPrefix(rtpmapPayload) + merge("", wanted)
            }
        }
        return result.joinToString(lineBreak)
    }

    private fun fmtpPrefix(payload: String) = "a=fmtp:$payload "

    private fun merge(parameters: String, wanted: Map<String, String>): String {
        val merged = linkedMapOf<String, String>()
        parameters.split(';').map(String::trim).filter(String::isNotEmpty).forEach { entry ->
            merged[entry.substringBefore('=').trim()] = entry.substringAfter('=', "").trim()
        }
        merged.putAll(wanted)
        return merged.entries.joinToString(";") { "${it.key}=${it.value}" }
    }
}

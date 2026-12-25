package com.aynthor.core

data class LinkReport(val frequencyMhz: Int, val rssiDbm: Int, val longestPauseMillis: Long) {
    fun encode(): String = "Wi-Fi da TV $frequencyMhz MHz | sinal $rssiDbm dBm | maior pausa $longestPauseMillis ms"

    companion object {
        private val pattern = Regex("""Wi-Fi da TV (\d{1,6}) MHz \| sinal (-?\d{1,4}) dBm \| maior pausa (\d{1,9}) ms""")

        fun parse(text: String): LinkReport? =
            pattern.find(text)?.destructured?.let { (frequency, rssi, pause) ->
                LinkReport(frequency.toInt(), rssi.toInt(), pause.toLong())
            }
    }
}

package com.aynthor.tvsender.service

object WifiAdvice {
    private const val LAST_24_GHZ_CHANNEL_MHZ = 2_500

    class ThorWifi(val frequencyMhz: Int?)

    fun warning(homeWifi: ThorWifi?, tvFrequencyMhz: Int?): String? = when {
        tvFrequencyMhz.is24Ghz() ->
            "A TV esta no hotspot em 2.4 GHz, a mesma faixa do controle Bluetooth. " +
                "Nas configuracoes de hotspot do Android, escolha a banda de 5 GHz."
        homeWifi == null -> null
        homeWifi.frequencyMhz.is24Ghz() ->
            "O Thor ainda esta no Wi-Fi de casa em 2.4 GHz, a mesma faixa do controle Bluetooth. " +
                "Desligue o Wi-Fi do Thor enquanto joga. O hotspot continua ligado."
        else ->
            "O Thor ainda esta no Wi-Fi de casa e divide o radio com o hotspot. " +
                "Desligue o Wi-Fi do Thor enquanto joga. O hotspot continua ligado."
    }

    private fun Int?.is24Ghz(): Boolean = this != null && this in 1..LAST_24_GHZ_CHANNEL_MHZ
}

package com.aynthor.tvsender.service

import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiAdviceTest {
    @Test
    fun aTvOn24GhzIsTheFirstThingToFix() {
        assertTrue(WifiAdvice.warning(WifiAdvice.ThorWifi(2452), 2412)!!.contains("escolha a banda de 5 GHz"))
    }

    @Test
    fun homeWifiOn24GhzCompetesWithTheBluetoothController() {
        assertTrue(WifiAdvice.warning(WifiAdvice.ThorWifi(2452), 5180)!!.contains("controle Bluetooth"))
    }

    @Test
    fun homeWifiOnAnyOtherBandStillSharesTheRadio() {
        assertTrue(WifiAdvice.warning(WifiAdvice.ThorWifi(5745), 5180)!!.contains("divide o radio"))
        assertTrue(WifiAdvice.warning(WifiAdvice.ThorWifi(null), null)!!.contains("divide o radio"))
    }

    @Test
    fun aHotspotAloneOn5GhzNeedsNothing() {
        assertNull(WifiAdvice.warning(null, 5180))
        assertNull(WifiAdvice.warning(null, null))
    }
}

package com.aynthor.tvsender.remote

import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayOnTvTest {
    private val log = mutableListOf<String>()
    private val credentials = HotspotCredentials("AndroidShare_1", "senha123")

    private inner class FakeSteps(
        val tvHost: String? = "192.168.1.2",
        val installed: Boolean = true,
        val onHotspot: Boolean = false,
        val viewerArrives: Boolean = true,
        val approved: Boolean = true,
    ) : PlayOnTv.Steps {
        override fun findTv() = tvHost?.let { PlayOnTv.FoundTv(it, onHotspot) }
        override fun tvApk() = byteArrayOf(1)
        override fun credentials() = this@PlayOnTvTest.credentials

        override fun openHotspot() {
            log += "hotspot"
        }

        override fun waitForViewer() = viewerArrives

        override fun connect(host: String) = object : PlayOnTv.Tv {
            override fun waitForApproval() {
                if (!approved) throw IOException("Device rejected authentication")
                log += "aprovar"
            }

            override fun hasApp(apk: ByteArray) = installed

            override fun install(apk: ByteArray) {
                log += "instalar"
            }

            override fun openApp() {
                log += "abrir"
            }

            override fun join(credentials: HotspotCredentials) {
                log += "entrar ${credentials.ssid}"
            }

            override fun close() = Unit
        }
    }

    private fun play(steps: FakeSteps) = PlayOnTv(steps) {}.run()

    @Test
    fun theTvKnowsTheNetworkBeforeTheHotspotShakesTheWifi() {
        play(FakeSteps(installed = false))

        assertEquals(listOf("aprovar", "instalar", "abrir", "entrar AndroidShare_1", "hotspot"), log)
    }

    @Test
    fun doesNotReinstallAnUpToDateApp() {
        play(FakeSteps())

        assertFalse("instalar" in log)
    }

    @Test
    fun aTvAlreadyOnTheHotspotOnlyHasToOpenTheApp() {
        play(FakeSteps(onHotspot = true))

        assertEquals(listOf("aprovar", "abrir"), log)
    }

    @Test
    fun explainsARefusedTvWithoutTouchingTheHotspot() {
        val error = assertThrows(IOException::class.java) { play(FakeSteps(approved = false)) }

        assertTrue(error.message!!.contains("nao liberou a depuracao"))
        assertTrue(log.isEmpty())
    }

    @Test
    fun explainsAMissingTvWithoutTouchingTheHotspot() {
        assertThrows(IOException::class.java) { play(FakeSteps(tvHost = null)) }

        assertTrue(log.isEmpty())
    }

    @Test
    fun failsWhenTheTvNeverArrives() {
        assertThrows(IOException::class.java) { play(FakeSteps(viewerArrives = false)) }
    }

    @Test
    fun aTvIsAHostWithEveryRequiredPortOpen() {
        val address = InetAddress.getByName("127.0.0.7")
        ServerSocket(0, 5, address).use { adb ->
            ServerSocket(0, 5, address).use { remote ->
                val hosts = listOf("127.0.0.5", "127.0.0.7")

                assertEquals("127.0.0.7", TvFinder(listOf(adb.localPort, remote.localPort)).firstTvIn(hosts))
                assertNull(TvFinder(listOf(adb.localPort, 1)).firstTvIn(hosts))
            }
        }
    }

    @Test
    fun neighboursSkipTheThorItself() {
        val neighbours = TvFinder().neighboursOf("192.168.1.21")

        assertEquals(253, neighbours.size)
        assertFalse("192.168.1.21" in neighbours)
    }
}

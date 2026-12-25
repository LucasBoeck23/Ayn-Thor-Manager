package com.aynthor.tvsender.state

import org.junit.Assert.assertEquals
import org.junit.Test

class AvailableActionsTest {
    private fun shown(snapshot: MirrorSnapshot): List<String> = listOfNotNull(
        "jogar".takeIf { snapshot.canPlayOnTv },
        "transmitir".takeIf { snapshot.tvWaitingForStream },
        "parar".takeIf { snapshot.canStop },
        "rede".takeIf { snapshot.canEditHotspot },
    )

    @Test
    fun nothingConnectedOffersOnlyTheStart() {
        assertEquals(listOf("jogar", "rede"), shown(MirrorSnapshot()))
        assertEquals(listOf("jogar", "rede"), shown(MirrorSnapshot(listening = true)))
    }

    @Test
    fun settingUpTheTvCanOnlyBeStopped() {
        assertEquals(listOf("parar"), shown(MirrorSnapshot(listening = true, tvSetup = "Procurando a TV...")))
    }

    @Test
    fun aConnectedTvWithoutPictureCanReceiveIt() {
        assertEquals(listOf("jogar", "transmitir", "parar"), shown(MirrorSnapshot(listening = true, clients = 1)))
    }

    @Test
    fun streamingCanOnlyBeStopped() {
        assertEquals(listOf("parar"), shown(MirrorSnapshot(listening = true, clients = 1, capturing = true)))
        assertEquals(listOf("parar"), shown(MirrorSnapshot(listening = true, capturing = true)))
    }
}

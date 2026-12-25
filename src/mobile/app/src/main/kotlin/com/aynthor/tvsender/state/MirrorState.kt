package com.aynthor.tvsender.state

import java.util.concurrent.CopyOnWriteArrayList

data class MirrorSnapshot(
    val listening: Boolean = false,
    val clients: Int = 0,
    val capturing: Boolean = false,
    val error: String? = null,
    val wifiWarning: String? = null,
    val tvSetup: String? = null,
) {
    val tvWaitingForStream: Boolean get() = listening && clients > 0 && !capturing

    val canPlayOnTv: Boolean get() = !capturing && tvSetup == null

    val canStop: Boolean get() = clients > 0 || capturing || tvSetup != null

    val canEditHotspot: Boolean get() = !canStop
}

class MirrorState {
    fun interface Listener {
        fun onChanged(snapshot: MirrorSnapshot)
    }

    private val listeners = CopyOnWriteArrayList<Listener>()

    @Volatile
    var snapshot = MirrorSnapshot()
        private set

    fun update(transform: (MirrorSnapshot) -> MirrorSnapshot) {
        val next = synchronized(this) {
            val updated = transform(snapshot)
            if (updated == snapshot) return
            snapshot = updated
            updated
        }
        listeners.forEach { it.onChanged(next) }
    }

    fun addListener(listener: Listener) {
        listeners.add(listener)
        listener.onChanged(snapshot)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    companion object {
        val shared = MirrorState()
    }
}

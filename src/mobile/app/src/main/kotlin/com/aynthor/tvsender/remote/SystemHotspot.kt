package com.aynthor.tvsender.remote

import android.annotation.SuppressLint
import android.content.Context
import android.net.TetheringManager
import android.provider.Settings
import com.aynthor.tvsender.net.NetworkAddresses
import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

@SuppressLint("NewApi", "WrongConstant")
class SystemHotspot(private val context: Context) : AutoCloseable {
    private val tethering get() = context.getSystemService("tethering") as TetheringManager
    private var startedHere = false
    private var closed = false

    @Synchronized
    fun open() {
        if (closed || isOn()) return
        val failure = CompletableFuture<Int?>()
        val request = TetheringManager.TetheringRequest.Builder(TetheringManager.TETHERING_WIFI).build()
        try {
            tethering.startTethering(
                request,
                Runnable::run,
                object : TetheringManager.StartTetheringCallback {
                    override fun onTetheringStarted() {
                        failure.complete(null)
                    }

                    override fun onTetheringFailed(error: Int) {
                        failure.complete(error)
                    }
                },
            )
        } catch (error: LinkageError) {
            throw IOException("este Android nao deixa o app ligar o hotspot. Ligue o hotspot e tente de novo.", error)
        }
        startedHere = true
        val error = try {
            failure.get(START_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        } catch (_: TimeoutException) {
            throw IOException("o hotspot demorou demais para ligar")
        }
        if (error != null) {
            startedHere = false
            throw IOException("o hotspot nao ligou (erro $error)")
        }
    }

    @Synchronized
    override fun close() {
        closed = true
        if (!startedHere) return
        startedHere = false
        runCatching {
            TetheringManager::class.java.getMethod("stopTethering", Int::class.javaPrimitiveType)
                .invoke(tethering, TetheringManager.TETHERING_WIFI)
        }
    }

    companion object {
        private const val START_TIMEOUT_SECONDS = 20L

        fun isAllowed(context: Context): Boolean = Settings.System.canWrite(context)

        fun isOn(): Boolean = NetworkAddresses.list().any { NetworkAddresses.isHotspotInterface(it.interfaceName) }
    }
}

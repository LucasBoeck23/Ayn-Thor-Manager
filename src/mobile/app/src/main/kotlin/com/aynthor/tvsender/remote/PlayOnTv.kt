package com.aynthor.tvsender.remote

import java.io.IOException

class PlayOnTv(private val steps: Steps, private val onProgress: (String) -> Unit) {
    interface Tv : AutoCloseable {
        fun waitForApproval()
        fun hasApp(apk: ByteArray): Boolean
        fun install(apk: ByteArray)
        fun openApp()
        fun join(credentials: HotspotCredentials)
    }

    class FoundTv(val host: String, val isOnHotspot: Boolean)

    interface Steps {
        fun findTv(): FoundTv?
        fun connect(host: String): Tv
        fun tvApk(): ByteArray
        fun credentials(): HotspotCredentials
        fun openHotspot()
        fun waitForViewer(): Boolean
    }

    fun run() {
        onProgress("Procurando a TV...")
        val found = steps.findTv()
            ?: throw IOException("nao achei a TV. Deixe o hotspot desligado e a TV ligada no mesmo Wi-Fi do Thor. O app liga o hotspot sozinho.")
        val credentials = steps.credentials()
        steps.connect(found.host).use { tv ->
            prepare(tv)
            tv.openApp()
            if (!found.isOnHotspot) {
                onProgress("Levando a TV para o hotspot...")
                tv.join(credentials)
            }
        }
        if (!found.isOnHotspot) {
            steps.openHotspot()
            onProgress("Hotspot ligado. Esperando a TV entrar nele...")
        }
        if (!steps.waitForViewer()) {
            throw IOException("a TV nao chegou. Confira o nome e a senha em \"Rede do hotspot\".")
        }
    }

    private fun prepare(tv: Tv) {
        onProgress("Se a TV perguntar, permita a depuracao nela e marque \"Sempre permitir\".")
        try {
            tv.waitForApproval()
        } catch (error: IOException) {
            throw IOException("a TV nao liberou a depuracao para o Thor. Tente de novo e aceite o aviso nela.", error)
        }
        val apk = steps.tvApk()
        if (!tv.hasApp(apk)) {
            onProgress("Instalando o app na TV...")
            tv.install(apk)
        }
    }
}

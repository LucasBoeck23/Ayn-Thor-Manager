package com.aynthor.tvsender.remote

import android.content.Context
import com.aynthor.tvsender.net.NetworkAddresses
import java.io.File

class ThorPlayOnTvSteps(
    private val context: Context,
    private val hotspot: SystemHotspot,
    private val hotspotCredentials: HotspotCredentials,
    private val hasViewer: () -> Boolean,
) : PlayOnTv.Steps {
    private val saved = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    override fun findTv(): PlayOnTv.FoundTv? =
        NetworkAddresses.list().filter { NetworkAddresses.isWifiInterface(it.interfaceName) }.firstNotNullOfOrNull { own ->
            TvFinder().find(own.ip, saved.getString(KEY_LAST_TV + own.interfaceName, null))?.let { host ->
                saved.edit().putString(KEY_LAST_TV + own.interfaceName, host).apply()
                PlayOnTv.FoundTv(host, isOnHotspot = NetworkAddresses.isHotspotInterface(own.interfaceName))
            }
        }

    override fun connect(host: String): PlayOnTv.Tv = TvRemote(host, File(context.filesDir, "adb"))

    override fun tvApk(): ByteArray = context.assets.open(TV_APK).use { it.readBytes() }

    override fun credentials(): HotspotCredentials = hotspotCredentials

    override fun openHotspot() = hotspot.open()

    override fun waitForViewer(): Boolean {
        repeat(VIEWER_TIMEOUT_SECONDS * CHECKS_PER_SECOND) {
            if (hasViewer()) return true
            Thread.sleep(1_000L / CHECKS_PER_SECOND)
        }
        return false
    }

    companion object {
        private const val PREFERENCES = "tv"
        private const val KEY_LAST_TV = "last_host_"
        private const val TV_APK = "thor-tv.apk"
        private const val VIEWER_TIMEOUT_SECONDS = 120
        private const val CHECKS_PER_SECOND = 4
    }
}

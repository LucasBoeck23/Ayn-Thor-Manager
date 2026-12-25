package com.aynthor.tvsender.remote

import android.content.Context

class HotspotSettings(context: Context) {
    private val saved = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    fun load(): HotspotCredentials? {
        val ssid = saved.getString(KEY_SSID, null) ?: return null
        val passphrase = saved.getString(KEY_PASSPHRASE, null) ?: return null
        return HotspotCredentials(ssid, passphrase)
    }

    fun save(credentials: HotspotCredentials) {
        saved.edit().putString(KEY_SSID, credentials.ssid).putString(KEY_PASSPHRASE, credentials.passphrase).apply()
    }

    companion object {
        const val MIN_PASSPHRASE_CHARS = 8
        private const val PREFERENCES = "hotspot"
        private const val KEY_SSID = "ssid"
        private const val KEY_PASSPHRASE = "passphrase"
    }
}

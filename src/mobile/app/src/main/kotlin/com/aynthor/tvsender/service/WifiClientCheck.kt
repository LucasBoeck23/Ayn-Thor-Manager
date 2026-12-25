package com.aynthor.tvsender.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager

object WifiClientCheck {
    fun homeWifi(context: Context): WifiAdvice.ThorWifi? =
        if (isWifiClientConnected(context)) WifiAdvice.ThorWifi(clientFrequencyMhz(context)) else null

    private fun isWifiClientConnected(context: Context): Boolean {
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return false
        @Suppress("DEPRECATION")
        return connectivity.allNetworks.any { network ->
            connectivity.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }
    }

    private fun clientFrequencyMhz(context: Context): Int? {
        val wifi = context.applicationContext.getSystemService(WifiManager::class.java) ?: return null
        @Suppress("DEPRECATION")
        val frequency = runCatching { wifi.connectionInfo?.frequency }.getOrNull()
        return frequency?.takeIf { it > 0 }
    }
}

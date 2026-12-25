package com.aynthor.tvreceiver

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import java.net.Inet4Address

class ThorAddress(val host: String, val network: Network)

class ThorLocator(context: Context) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    @Suppress("DEPRECATION")
    fun candidates(): List<ThorAddress> =
        connectivity.allNetworks
            .sortedByDescending(::isWifi)
            .mapNotNull { network -> thorOn(network)?.let { ThorAddress(it, network) } }

    private fun isWifi(network: Network): Boolean =
        connectivity.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true

    private fun thorOn(network: Network): String? {
        val link = connectivity.getLinkProperties(network) ?: return null
        return gatewayOf(link) ?: dhcpServerOf(link)
    }

    private fun gatewayOf(link: LinkProperties): String? =
        link.routes
            .filter { it.isDefaultRoute }
            .mapNotNull { it.gateway as? Inet4Address }
            .firstOrNull { !it.isAnyLocalAddress }
            ?.hostAddress

    private fun dhcpServerOf(link: LinkProperties): String? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) link.dhcpServerAddress?.hostAddress else null
}

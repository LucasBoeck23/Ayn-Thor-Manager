package com.aynthor.tvsender.net

import java.net.Inet4Address
import java.net.NetworkInterface

data class LocalAddress(val interfaceName: String, val ip: String)

object NetworkAddresses {
    private val hotspotPrefixes = listOf("ap", "swlan", "softap", "wlan1", "wlan2", "rndis")

    fun isHotspotInterface(name: String): Boolean =
        hotspotPrefixes.any { name.lowercase().startsWith(it) }

    fun isWifiInterface(name: String): Boolean = isHotspotInterface(name) || name.lowercase().startsWith("wlan")

    fun sortHotspotFirst(addresses: List<LocalAddress>): List<LocalAddress> =
        addresses.sortedBy { if (isHotspotInterface(it.interfaceName)) 0 else 1 }

    fun list(): List<LocalAddress> {
        val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        val found = interfaces
            .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
            .flatMap { network ->
                network.inetAddresses.toList()
                    .filterIsInstance<Inet4Address>()
                    .filter { !it.isLoopbackAddress }
                    .map { LocalAddress(network.name, it.hostAddress.orEmpty()) }
            }
        return sortHotspotFirst(found)
    }
}

package com.aynthor.tvsender.remote

import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.Executors

class TvFinder(
    private val requiredPorts: List<Int> = listOf(TvRemote.ADB_PORT, ANDROID_TV_REMOTE_PORT),
    private val timeoutMillis: Int = 1_500,
    private val rounds: Int = 3,
) {
    fun find(ownAddress: String, lastKnown: String?): String? {
        val neighbours = neighboursOf(ownAddress)
        repeat(rounds) {
            lastKnown?.takeIf { it in neighbours && isTv(it) }?.let { return it }
            firstTvIn(neighbours)?.let { return it }
        }
        return null
    }

    fun firstTvIn(hosts: List<String>): String? {
        val pool = Executors.newFixedThreadPool(PARALLEL_PROBES)
        try {
            val probes = hosts.map { host -> pool.submit(Callable { host.takeIf(::isTv) }) }
            return probes.firstNotNullOfOrNull { it.get() }
        } finally {
            pool.shutdownNow()
        }
    }

    fun neighboursOf(ownAddress: String): List<String> {
        val prefix = ownAddress.substringBeforeLast('.')
        return (1..254).map { "$prefix.$it" }.filter { it != ownAddress }
    }

    private fun isTv(host: String): Boolean = requiredPorts.all { accepts(host, it) }

    private fun accepts(host: String, port: Int): Boolean =
        runCatching { Socket().use { it.connect(InetSocketAddress(host, port), timeoutMillis) } }.isSuccess

    companion object {
        const val ANDROID_TV_REMOTE_PORT = 6466
        private const val PARALLEL_PROBES = 64
    }
}

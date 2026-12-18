package com.zlyvo.notify.util

import android.os.SystemClock
import java.net.Inet4Address
import java.net.NetworkInterface

object Network {
    @Volatile
    private var cached: List<String> = emptyList()

    @Volatile
    private var cachedAt: Long = 0L

    fun cachedIpv4Addresses(): List<String> = cached

    fun cachedPrimaryAddress(): String? = cached.firstOrNull()

    fun ipv4Addresses(force: Boolean = false): List<String> {
        val now = SystemClock.elapsedRealtime()
        if (!force && cachedAt != 0L && now - cachedAt < 5000L) return cached

        val result = mutableListOf<String>()
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
            while (interfaces.hasMoreElements()) {
                val nif = interfaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue
                val addresses = nif.inetAddresses
                while (addresses.hasMoreElements()) {
                    val addr = addresses.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        addr.hostAddress?.let { result.add(it) }
                    }
                }
            }
        }
        val sorted = result.distinct().sortedBy { score(it) }
        cached = sorted
        cachedAt = now
        return sorted
    }

    private fun score(ip: String): Int = when {
        ip.startsWith("192.168.") -> 0
        ip.startsWith("10.") -> 1
        ip.startsWith("172.") -> 2
        else -> 3
    }

    fun primaryAddress(): String? = ipv4Addresses().firstOrNull()

    fun endpointUrl(ip: String, port: Int, path: String): String =
        "http://$ip:$port${if (path.startsWith("/")) path else "/$path"}"
}

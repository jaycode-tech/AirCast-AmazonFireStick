package com.aircast.firetv.discovery

import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.UUID

object NetworkUtils {

    fun getLocalIpv4Address(): String? {
        return try {
            NetworkInterface.getNetworkInterfaces()?.toList()
                ?.filter { it.isUp && !it.isLoopback }
                ?.flatMap { it.inetAddresses.toList() }
                ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                ?.hostAddress
        } catch (_: Exception) {
            null
        }
    }

    fun getStableMacIdentifier(): String {
        return try {
            val iface = NetworkInterface.getNetworkInterfaces()?.toList()
                ?.firstOrNull { it.isUp && !it.isLoopback && it.hardwareAddress != null }
            val hw = iface?.hardwareAddress
            if (hw != null && hw.size >= 6) {
                hw.take(6).joinToString(":") { "%02X".format(it) }
            } else {
                "58:55:CA:1A:E2:88"
            }
        } catch (_: Exception) {
            "58:55:CA:1A:E2:88"
        }
    }

    fun deterministicUuid(seed: String): String {
        return UUID.nameUUIDFromBytes(seed.toByteArray()).toString()
    }
}

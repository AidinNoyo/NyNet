package org.ny.Nynet.network

import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Collections

data class LanEndpoint(val label: String, val ip: String)

object NetworkUtils {
    fun getLanEndpoints(): List<LanEndpoint> {
        val out = mutableListOf<LanEndpoint>()
        runCatching {
            val ifs = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
            for (ni in Collections.list(ifs)) {
                if (!ni.isUp || ni.isLoopback) continue
                val n = ni.name.lowercase()
                if (n.startsWith("tun") || n.startsWith("ppp") || n.startsWith("rmnet")) continue
                for (a in Collections.list(ni.inetAddresses)) {
                    if (a is Inet4Address && !a.isLoopbackAddress) {
                        val ip = a.hostAddress ?: continue
                        if (ip == "10.0.0.2") continue
                        val label = when {
                            n.contains("ap") || n.contains("wlan1") || n.contains("swlan") -> "Hotspot"
                            n.contains("wlan") -> "Wi-Fi"
                            n.contains("rndis") || n.contains("usb") -> "USB"
                            else -> ni.name
                        }
                        out.add(LanEndpoint(label, ip))
                    }
                }
            }
        }
        return out.distinctBy { it.ip }
    }
}

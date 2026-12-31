package com.example.core

import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.core.content.ContextCompat
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.Collections

data class LocalNetworkInfo(
    val ipAddress: String,
    val interfaceName: String,
    val isWifiOrLan: Boolean
)

object NetworkUtils {
    const val PERMISSION_ACCESS_LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

    private val IGNORED_IFACE_PREFIXES = listOf(
        "rmnet", "r_rmnet", "ccmni", "pdp", "seth", "wwan", "clat", "v4-",
        "tun", "tap", "ppp", "dummy", "sit", "ip6", "lo", "epdg", "ims"
    )

    private val LAN_IFACE_PREFIXES = listOf(
        "wlan", "wl", "ap", "swlan", "softap", "eth", "rndis", "p2p"
    )

    private fun isIgnoredInterface(rawName: String): Boolean {
        val name = rawName.lowercase()
        return IGNORED_IFACE_PREFIXES.any { name.startsWith(it) }
    }

    private fun isLanInterface(rawName: String): Boolean {
        val name = rawName.lowercase()
        if (isIgnoredInterface(name)) return false
        return LAN_IFACE_PREFIXES.any { name.startsWith(it) }
    }

    fun hasLocalNetworkPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= 37) {
            ContextCompat.checkSelfPermission(context, PERMISSION_ACCESS_LOCAL_NETWORK) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun getBroadcastAddresses(): List<InetAddress> {
        val result = mutableSetOf<InetAddress>()
        runCatching {
            val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
                if (!isLanInterface(iface.name.orEmpty())) continue
                for (interfaceAddr in iface.interfaceAddresses) {
                    val broadcast = interfaceAddr.broadcast
                    if (broadcast is Inet4Address && !broadcast.isLoopbackAddress) {
                        result.add(broadcast)
                    }
                }
            }
        }
        runCatching { result.add(InetAddress.getByName("255.255.255.255")) }
        return result.toList()
    }

    @Suppress("DEPRECATION")
    fun detectLocalNetwork(context: Context): LocalNetworkInfo {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

        // 1) Primary source of truth: inspect ConnectivityManager networks with Wi-Fi or Ethernet transport.
        //    This strictly avoids picking 4G/5G carrier CGNAT (10.x.x.x) or VPN tunnel (tun0) addresses.
        if (cm != null) {
            val candidateNetworks = buildList {
                cm.activeNetwork?.let { add(it) }
                runCatching { addAll(cm.allNetworks) }
            }.distinct()

            var bestCmIp = ""
            var bestCmIface = ""
            var bestCmScore = -1

            for (network in candidateNetworks) {
                val caps = runCatching { cm.getNetworkCapabilities(network) }.getOrNull() ?: continue
                val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                val isEth = caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                if (!isWifi && !isEth) continue

                val lp = runCatching { cm.getLinkProperties(network) }.getOrNull() ?: continue
                val ifaceName = lp.interfaceName.orEmpty()
                if (ifaceName.isNotBlank() && isIgnoredInterface(ifaceName)) continue

                for (linkAddr in lp.linkAddresses) {
                    val addr = linkAddr.address
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        val score = when {
                            isWifi && ip.startsWith("192.168.") -> 120
                            isWifi -> 110
                            isEth && ip.startsWith("192.168.") -> 105
                            isEth -> 95
                            else -> 80
                        }
                        if (score > bestCmScore) {
                            bestCmScore = score
                            bestCmIp = ip
                            bestCmIface = ifaceName.ifBlank { if (isWifi) "wlan0" else "eth0" }
                        }
                    }
                }
            }

            if (bestCmIp.isNotBlank()) {
                return LocalNetworkInfo(
                    ipAddress = bestCmIp,
                    interfaceName = bestCmIface,
                    isWifiOrLan = true
                )
            }
        }

        // 2) Fallback: scan NetworkInterfaces strictly limited to Wi-Fi / Hotspot / P2P / Ethernet.
        //    Never returns cellular (rmnet/ccmni) or VPN (tun/tap/ppp) addresses.
        var bestIp = ""
        var bestIface = ""
        var bestScore = -1

        runCatching {
            val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
                val name = iface.name.orEmpty().lowercase()
                if (!isLanInterface(name)) continue

                val addrs = Collections.list(iface.inetAddresses)
                for (addr in addrs) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        val score = when {
                            (name.startsWith("wlan") || name.startsWith("wl")) && ip.startsWith("192.168.") -> 100
                            name.startsWith("wlan") || name.startsWith("wl") -> 95
                            name.startsWith("ap") || name.startsWith("swlan") || name.startsWith("softap") -> 92
                            name.startsWith("p2p") -> 88
                            name.startsWith("eth") || name.startsWith("rndis") -> 85
                            else -> 70
                        }
                        if (score > bestScore) {
                            bestScore = score
                            bestIp = ip
                            bestIface = iface.displayName ?: iface.name
                        }
                    }
                }
            }
        }

        return if (bestIp.isNotBlank()) {
            LocalNetworkInfo(
                ipAddress = bestIp,
                interfaceName = bestIface.ifBlank { "lan" },
                isWifiOrLan = true
            )
        } else {
            LocalNetworkInfo(
                ipAddress = "127.0.0.1",
                interfaceName = "offline",
                isWifiOrLan = false
            )
        }
    }
}

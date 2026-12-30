package com.example.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Collections

data class LocalNetworkInfo(
    val ipAddress: String,
    val interfaceName: String,
    val isWifiOrLan: Boolean
)

object NetworkUtils {
    fun detectLocalNetwork(context: Context): LocalNetworkInfo {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val activeNetwork = cm?.activeNetwork
        val caps = cm?.getNetworkCapabilities(activeNetwork)
        val hasWifiOrEthernet = caps?.let {
            it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        } ?: false

        var bestIp = ""
        var bestIface = ""
        var bestScore = -1

        runCatching {
            val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
                val name = iface.name.lowercase()
                val addrs = Collections.list(iface.inetAddresses)
                for (addr in addrs) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        val score = when {
                            name.startsWith("wlan") || name.startsWith("wl") -> 100
                            name.startsWith("ap") || name.startsWith("swlan") -> 95
                            name.startsWith("eth") -> 90
                            addr.isSiteLocalAddress -> 50
                            else -> 10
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

        val connected = bestIp.isNotBlank() && (hasWifiOrEthernet || bestScore >= 50)
        return LocalNetworkInfo(
            ipAddress = bestIp.ifBlank { "127.0.0.1" },
            interfaceName = bestIface.ifBlank { "offline" },
            isWifiOrLan = connected
        )
    }
}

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

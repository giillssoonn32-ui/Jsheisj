package com.example.core

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat

data class WifiNetworkItem(
    val ssid: String,
    val bssid: String,
    val rssi: Int,
    val signalLevel: Int,
    val frequencyMhz: Int,
    val bandLabel: String,
    val securityLabel: String,
    val isSecured: Boolean,
    val isConnected: Boolean
)

data class WifiScanSnapshot(
    val networks: List<WifiNetworkItem> = emptyList(),
    val connectedSsid: String = "",
    val isScanning: Boolean = false,
    val hasPermission: Boolean = false,
    val isLocationEnabled: Boolean = false,
    val isWifiEnabled: Boolean = false,
    val statusMessage: String = ""
)

object WifiNetworksScanner {

    fun requiredPermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.NEARBY_WIFI_DEVICES
            )
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    fun hasScanPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun isLocationEnabled(context: Context): Boolean {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lm.isLocationEnabled
        } else {
            runCatching {
                lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                    lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            }.getOrDefault(false)
        }
    }

    fun openFullWifiSettings(context: Context) {
        val intent = Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun openLocationSettings(context: Context) {
        val intent = Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    @Suppress("DEPRECATION")
    fun readCurrentSsid(context: Context): String {
        return runCatching {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val raw = wm?.connectionInfo?.ssid.orEmpty().trim('"')
            if (raw.isBlank() || raw == "<unknown ssid>" || raw == "0x") "" else raw
        }.getOrDefault("")
    }

    @Suppress("DEPRECATION")
    fun readSnapshot(
        context: Context,
        isScanning: Boolean = false,
        customStatus: String? = null
    ): WifiScanSnapshot {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val wifiEnabled = runCatching { wm?.isWifiEnabled == true }.getOrDefault(false)
        val hasPerm = hasScanPermission(context)
        val locEnabled = isLocationEnabled(context)
        val connectedSsid = if (hasPerm) readCurrentSsid(context) else ""

        if (!wifiEnabled) {
            return WifiScanSnapshot(
                hasPermission = hasPerm,
                isLocationEnabled = locEnabled,
                isWifiEnabled = false,
                statusMessage = "Wi-Fi está desativado neste aparelho."
            )
        }
        if (!hasPerm) {
            return WifiScanSnapshot(
                hasPermission = false,
                isLocationEnabled = locEnabled,
                isWifiEnabled = true,
                statusMessage = "O Android exige permissão de Localização apenas para listar todas as redes Wi-Fi próximas."
            )
        }
        if (!locEnabled) {
            return WifiScanSnapshot(
                hasPermission = true,
                isLocationEnabled = false,
                isWifiEnabled = true,
                connectedSsid = connectedSsid,
                statusMessage = "Ative a Localização do Android para liberar a lista de redes Wi-Fi próximas."
            )
        }

        val rawResults: List<ScanResult> = runCatching { wm?.scanResults.orEmpty() }.getOrDefault(emptyList())
        val deduped = linkedMapOf<String, WifiNetworkItem>()

        for (sr in rawResults) {
            val ssid = readSsidFromResult(sr)
            if (ssid.isBlank()) continue
            val freq = sr.frequency
            val band = when {
                freq >= 5925 -> "6 GHz"
                freq >= 4900 -> "5 GHz"
                freq >= 2400 -> "2.4 GHz"
                else -> ""
            }
            val caps = sr.capabilities.orEmpty().uppercase()
            val security = when {
                caps.contains("SAE") || caps.contains("WPA3") -> "WPA3"
                caps.contains("WPA2") -> "WPA2"
                caps.contains("WPA") -> "WPA"
                caps.contains("WEP") -> "WEP"
                else -> "Aberta"
            }
            val isSecured = security != "Aberta"
            val level = runCatching { WifiManager.calculateSignalLevel(sr.level, 5) }.getOrDefault(2)
            val isConnected = connectedSsid.isNotBlank() && ssid.equals(connectedSsid, ignoreCase = true)

            val candidate = WifiNetworkItem(
                ssid = ssid,
                bssid = sr.BSSID.orEmpty(),
                rssi = sr.level,
                signalLevel = level,
                frequencyMhz = freq,
                bandLabel = band,
                securityLabel = security,
                isSecured = isSecured,
                isConnected = isConnected
            )
            val existing = deduped[ssid]
            if (existing == null || candidate.rssi > existing.rssi) {
                deduped[ssid] = candidate
            }
        }

        val sorted = deduped.values.sortedWith(
            compareByDescending<WifiNetworkItem> { it.isConnected }
                .thenByDescending { it.rssi }
                .thenBy { it.ssid.lowercase() }
        )

        val status = customStatus ?: when {
            isScanning -> "Procurando todas as redes Wi-Fi próximas…"
            sorted.isEmpty() -> "Nenhuma rede retornada agora. O Android pode limitar buscas repetidas — tente novamente em alguns segundos ou abra os ajustes Wi-Fi."
            else -> "${sorted.size} rede(s) Wi-Fi encontrada(s)"
        }

        return WifiScanSnapshot(
            networks = sorted,
            connectedSsid = connectedSsid,
            isScanning = isScanning,
            hasPermission = true,
            isLocationEnabled = true,
            isWifiEnabled = true,
            statusMessage = status
        )
    }

    @Suppress("DEPRECATION")
    fun triggerScan(context: Context): Boolean {
        if (!hasScanPermission(context) || !isLocationEnabled(context)) return false
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return false
        return runCatching { wm.startScan() }.getOrDefault(false)
    }

    fun registerResultsReceiver(
        context: Context,
        onResults: (updated: Boolean) -> Unit
    ): BroadcastReceiver {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                val updated = intent.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED, false)
                onResults(updated)
            }
        }
        val filter = IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)
        ContextCompat.registerReceiver(
            context,
            receiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        return receiver
    }

    @Suppress("DEPRECATION")
    private fun readSsidFromResult(sr: ScanResult): String {
        val fromField = sr.SSID.orEmpty().trim()
        if (fromField.isNotBlank() && fromField != "<unknown ssid>") return fromField
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { sr.wifiSsid?.toString()?.trim('"').orEmpty() }.getOrDefault("")
        } else {
            ""
        }
    }
}

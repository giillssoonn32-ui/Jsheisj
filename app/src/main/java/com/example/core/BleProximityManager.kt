package com.example.core

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import com.example.data.BleNearbySignal
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

class BleProximityManager(private val context: Context) {

    companion object {
        // Custom 128-bit VeloShare proximity service UUID
        val VELOSHARE_SERVICE_UUID: UUID = UUID.fromString("8c7f2a10-4b2d-4c8e-9a11-56e8c0a1b201")
    }

    private val bluetoothManager: BluetoothManager? =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val adapter: BluetoothAdapter? get() = bluetoothManager?.adapter

    private val _isAdvertising = MutableStateFlow(false)
    val isAdvertising: StateFlow<Boolean> = _isAdvertising.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _signals = MutableStateFlow<List<BleNearbySignal>>(emptyList())
    val signals: StateFlow<List<BleNearbySignal>> = _signals.asStateFlow()

    private val _statusMessage = MutableStateFlow("Desativado")
    val statusMessage: StateFlow<String> = _statusMessage.asStateFlow()

    private var advertiser: BluetoothLeAdvertiser? = null
    private var scanner: BluetoothLeScanner? = null

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings) {
            _isAdvertising.value = true
            updateStatus()
        }

        override fun onStartFailure(errorCode: Int) {
            _isAdvertising.value = false
            _statusMessage.value = "Anúncio BLE indisponível (cód. $errorCode)"
        }
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device ?: return
            val addr = device.address ?: return
            val rawName = runCatching {
                if (hasConnectPermission()) device.name else null
            }.getOrNull() ?: result.scanRecord?.deviceName ?: "VeloShare próximo"
            val signal = BleNearbySignal(
                address = addr,
                name = rawName.ifBlank { "VeloShare próximo" },
                rssi = result.rssi,
                lastSeenMs = System.currentTimeMillis()
            )
            val updated = _signals.value.toMutableList()
            updated.removeAll { it.address == addr }
            updated.add(signal)
            // Keep signals fresh (drop older than 30s)
            val now = System.currentTimeMillis()
            _signals.value = updated
                .filter { now - it.lastSeenMs < 30_000L }
                .sortedByDescending { it.rssi }
        }

        override fun onScanFailed(errorCode: Int) {
            _isScanning.value = false
            _statusMessage.value = "Scanner BLE indisponível (cód. $errorCode)"
        }
    }

    fun hasBlePermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_SCAN) ==
                PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_ADVERTISE) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        }
    }

    private fun hasConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
        } else true
    }

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (!hasBlePermissions()) {
            _statusMessage.value = "Permissão Bluetooth necessária"
            return false
        }
        val bt = adapter
        if (bt == null || !bt.isEnabled) {
            _statusMessage.value = "Ative o Bluetooth do aparelho"
            return false
        }

        // Start advertising
        runCatching {
            advertiser = bt.bluetoothLeAdvertiser
            val advSettings = AdvertiseSettings.Builder()
                .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
                .setConnectable(false)
                .build()
            val advData = AdvertiseData.Builder()
                .setIncludeDeviceName(false)
                .addServiceUuid(ParcelUuid(VELOSHARE_SERVICE_UUID))
                .build()
            advertiser?.startAdvertising(advSettings, advData, advertiseCallback)
        }.onFailure {
            _isAdvertising.value = false
        }

        // Start scanning for nearby VeloShare UUID
        runCatching {
            scanner = bt.bluetoothLeScanner
            val filter = ScanFilter.Builder()
                .setServiceUuid(ParcelUuid(VELOSHARE_SERVICE_UUID))
                .build()
            val scanSettings = ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build()
            scanner?.startScan(listOf(filter), scanSettings, scanCallback)
            _isScanning.value = true
        }.onFailure {
            _isScanning.value = false
        }

        updateStatus()
        return _isScanning.value || _isAdvertising.value
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        runCatching {
            if (hasBlePermissions()) {
                scanner?.stopScan(scanCallback)
                advertiser?.stopAdvertising(advertiseCallback)
            }
        }
        _isScanning.value = false
        _isAdvertising.value = false
        _signals.value = emptyList()
        _statusMessage.value = "Desativado"
    }

    private fun updateStatus() {
        _statusMessage.value = when {
            _isAdvertising.value && _isScanning.value -> "Radar BLE ativo (envio e busca)"
            _isScanning.value -> "Buscando por BLE…"
            _isAdvertising.value -> "Visível por BLE"
            else -> "Desativado"
        }
    }
}

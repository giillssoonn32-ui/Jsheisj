package com.example.core

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Looper
import androidx.core.content.ContextCompat
import com.example.data.WifiDirectPeer
import com.example.data.WifiDirectState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class WifiDirectManager(private val context: Context) {

    private val p2pManager: WifiP2pManager? =
        context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
    private var channel: WifiP2pManager.Channel? = null
    private var receiverRegistered = false

    private val _state = MutableStateFlow(WifiDirectState())
    val state: StateFlow<WifiDirectState> = _state.asStateFlow()

    private val receiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
                    val stateCode = intent.getIntExtra(
                        WifiP2pManager.EXTRA_WIFI_STATE,
                        WifiP2pManager.WIFI_P2P_STATE_DISABLED
                    )
                    val enabled = stateCode == WifiP2pManager.WIFI_P2P_STATE_ENABLED
                    _state.value = _state.value.copy(
                        isEnabled = enabled,
                        statusMessage = if (enabled) "Wi-Fi Direct pronto" else "Ative o Wi-Fi do aparelho"
                    )
                }

                WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
                    requestPeers()
                }

                WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                    requestConnectionInfo()
                }
            }
        }
    }

    fun hasPermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.NEARBY_WIFI_DEVICES) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        }
    }

    private fun ensureInitialized() {
        if (channel == null && p2pManager != null) {
            channel = p2pManager.initialize(context, Looper.getMainLooper(), null)
        }
        if (!receiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
                addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
                addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
                addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                context.registerReceiver(receiver, filter)
            }
            receiverRegistered = true
        }
    }

    @SuppressLint("MissingPermission")
    fun startDiscovery(): Boolean {
        if (!hasPermissions()) {
            _state.value = _state.value.copy(statusMessage = "Permissão de dispositivos próximos necessária")
            return false
        }
        if (p2pManager == null) {
            _state.value = _state.value.copy(statusMessage = "Wi-Fi Direct não suportado neste aparelho")
            return false
        }
        ensureInitialized()
        val ch = channel ?: return false
        p2pManager.discoverPeers(
            ch,
            object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    _state.value = _state.value.copy(
                        isEnabled = true,
                        isDiscovering = true,
                        statusMessage = "Procurando aparelhos sem roteador…"
                    )
                    requestPeers()
                }

                override fun onFailure(reason: Int) {
                    val hint = when (reason) {
                        WifiP2pManager.ERROR -> "Ative o Wi-Fi e a Localização do aparelho e tente novamente"
                        WifiP2pManager.P2P_UNSUPPORTED -> "Wi-Fi Direct não suportado neste aparelho"
                        WifiP2pManager.BUSY -> "Wi-Fi ocupado. Aguarde alguns segundos e tente de novo"
                        else -> "Falha na busca P2P (cód. $reason)"
                    }
                    _state.value = _state.value.copy(
                        isDiscovering = false,
                        statusMessage = hint
                    )
                }
            }
        )
        return true
    }

    @SuppressLint("MissingPermission")
    fun createDirectGroup() {
        if (!hasPermissions() || p2pManager == null) return
        ensureInitialized()
        val ch = channel ?: return
        p2pManager.createGroup(
            ch,
            object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    _state.value = _state.value.copy(
                        isGroupOwner = true,
                        statusMessage = "Grupo direto criado (aguardando conexão)"
                    )
                    requestConnectionInfo()
                }

                override fun onFailure(reason: Int) {
                    _state.value = _state.value.copy(statusMessage = "Erro ao criar grupo direto (cód. $reason)")
                }
            }
        )
    }

    @SuppressLint("MissingPermission")
    fun connectToPeer(deviceAddress: String, deviceName: String) {
        if (!hasPermissions() || p2pManager == null) return
        ensureInitialized()
        val ch = channel ?: return
        val config = WifiP2pConfig().apply {
            this.deviceAddress = deviceAddress
        }
        p2pManager.connect(
            ch,
            config,
            object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    _state.value = _state.value.copy(
                        statusMessage = "Conectando diretamente a $deviceName…"
                    )
                }

                override fun onFailure(reason: Int) {
                    _state.value = _state.value.copy(
                        statusMessage = "Falha ao conectar a $deviceName (cód. $reason)"
                    )
                }
            }
        )
    }

    @SuppressLint("MissingPermission")
    private fun requestPeers() {
        if (!hasPermissions() || p2pManager == null) return
        val ch = channel ?: return
        p2pManager.requestPeers(ch) { peerList ->
            val mapped = peerList.deviceList.map { d: WifiP2pDevice ->
                WifiDirectPeer(
                    deviceAddress = d.deviceAddress ?: "",
                    deviceName = d.deviceName?.ifBlank { "Dispositivo Wi-Fi Direct" } ?: "Dispositivo Wi-Fi Direct",
                    statusCode = d.status
                )
            }
            _state.value = _state.value.copy(peers = mapped)
        }
    }

    private fun requestConnectionInfo() {
        if (p2pManager == null) return
        val ch = channel ?: return
        p2pManager.requestConnectionInfo(ch) { info: WifiP2pInfo? ->
            if (info != null && info.groupFormed) {
                val goIp = info.groupOwnerAddress?.hostAddress ?: ""
                _state.value = _state.value.copy(
                    isConnected = true,
                    isGroupOwner = info.isGroupOwner,
                    groupOwnerIp = goIp,
                    statusMessage = if (info.isGroupOwner) {
                        "Link direto ativo (host $goIp)"
                    } else {
                        "Conectado sem roteador (host $goIp)"
                    }
                )
            } else {
                _state.value = _state.value.copy(
                    isConnected = false,
                    isGroupOwner = false,
                    groupOwnerIp = ""
                )
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        val ch = channel
        if (p2pManager != null && ch != null) {
            runCatching { p2pManager?.stopPeerDiscovery(ch, null) }
            runCatching { p2pManager?.removeGroup(ch, null) }
        }
        _state.value = WifiDirectState(statusMessage = "Desativado")
    }

    fun release() {
        stop()
        if (receiverRegistered) {
            runCatching { context.unregisterReceiver(receiver) }
            receiverRegistered = false
        }
    }
}

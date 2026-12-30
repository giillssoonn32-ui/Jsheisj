package com.example.core

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import com.example.data.ActiveTransfer
import com.example.data.NearbyPeer
import com.example.data.SelectedFile
import com.example.data.TransferDirection
import com.example.data.TransferMethod
import com.example.data.TransferStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

class NearbyDiscoveryManager(private val context: Context) {
    private val nsdManager: NsdManager? =
        context.getSystemService(Context.NSD_SERVICE) as? NsdManager

    private val serviceType = "_veloshare._tcp."
    private val _peers = MutableStateFlow<List<NearbyPeer>>(emptyList())
    val peers: StateFlow<List<NearbyPeer>> = _peers.asStateFlow()

    private val _isAdvertising = MutableStateFlow(false)
    val isAdvertising: StateFlow<Boolean> = _isAdvertising.asStateFlow()

    private val _isDiscovering = MutableStateFlow(false)
    val isDiscovering: StateFlow<Boolean> = _isDiscovering.asStateFlow()

    private var registeredServiceName: String? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    fun startAdvertising(deviceName: String, port: Int) {
        if (port <= 0 || nsdManager == null) return
        stopAdvertising()

        val safeName = "VeloShare-${deviceName.take(20).replace(Regex("[^a-zA-Z0-9_-]"), "")}-${port}"
        val serviceInfo = NsdServiceInfo().apply {
            this.serviceName = safeName
            this.serviceType = this@NearbyDiscoveryManager.serviceType
            this.port = port
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                setAttribute("name", deviceName.take(24))
                setAttribute("platform", "Android")
            }
        }

        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {
                registeredServiceName = info.serviceName
                _isAdvertising.value = true
            }

            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {
                _isAdvertising.value = false
            }

            override fun onServiceUnregistered(info: NsdServiceInfo) {
                _isAdvertising.value = false
            }

            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) {
                _isAdvertising.value = false
            }
        }

        registrationListener = listener
        runCatching {
            nsdManager?.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure {
            _isAdvertising.value = false
        }
    }

    fun stopAdvertising() {
        val listener = registrationListener ?: return
        registrationListener = null
        runCatching { nsdManager?.unregisterService(listener) }
        _isAdvertising.value = false
        registeredServiceName = null
    }

    fun startDiscovery() {
        if (nsdManager == null) return
        stopDiscovery()
        _peers.value = emptyList()

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                _isDiscovering.value = true
            }

            override fun onServiceFound(service: NsdServiceInfo) {
                if (!service.serviceType.contains("_veloshare")) return
                if (service.serviceName == registeredServiceName) return
                resolvePeer(service)
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                _peers.value = _peers.value.filterNot { it.id == service.serviceName }
            }

            override fun onDiscoveryStopped(serviceType: String) {
                _isDiscovering.value = false
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                _isDiscovering.value = false
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                _isDiscovering.value = false
            }
        }

        discoveryListener = listener
        runCatching {
            nsdManager?.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure {
            _isDiscovering.value = false
        }
    }

    fun stopDiscovery() {
        val listener = discoveryListener ?: return
        discoveryListener = null
        runCatching { nsdManager?.stopServiceDiscovery(listener) }
        _isDiscovering.value = false
    }

    @Suppress("DEPRECATION")
    private fun resolvePeer(service: NsdServiceInfo) {
        runCatching {
            nsdManager?.resolveService(
                service,
                object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                        val host = serviceInfo.host?.hostAddress ?: return
                        if (serviceInfo.serviceName == registeredServiceName) return
                        val attrName = runCatching {
                            serviceInfo.attributes["name"]?.decodeToString()
                        }.getOrNull()
                        val displayName = attrName?.takeIf { it.isNotBlank() }
                            ?: serviceInfo.serviceName.removePrefix("VeloShare-")
                        val platform = runCatching {
                            serviceInfo.attributes["platform"]?.decodeToString()
                        }.getOrNull() ?: "Android"

                        val peer = NearbyPeer(
                            id = serviceInfo.serviceName,
                            name = displayName,
                            host = host,
                            port = serviceInfo.port,
                            platform = platform
                        )
                        val current = _peers.value.toMutableList()
                        current.removeAll { it.id == peer.id || (it.host == peer.host && it.port == peer.port) }
                        current.add(peer)
                        _peers.value = current
                    }
                }
            )
        }
    }

    suspend fun sendFileToPeer(
        peer: NearbyPeer,
        file: SelectedFile,
        senderName: String,
        listener: ServerEventListener
    ): Boolean = withContext(Dispatchers.IO) {
        val transferId = UUID.randomUUID().toString()
        val startMs = System.currentTimeMillis()
        var sent = 0L

        val success = runCatching {
            val url = URL("http://${peer.host}:${peer.port}/api/direct/send")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 8000
                readTimeout = 30000
                setRequestProperty("Content-Type", file.mimeType)
                setRequestProperty("X-File-Name", URLEncoder.encode(file.displayName, "UTF-8"))
                setRequestProperty("X-Mime-Type", file.mimeType)
                setRequestProperty("X-File-Size", file.sizeBytes.toString())
                setRequestProperty("X-Sender-Name", URLEncoder.encode(senderName, "UTF-8"))
                if (file.sizeBytes > 0L) {
                    setFixedLengthStreamingMode(file.sizeBytes)
                } else {
                    setChunkedStreamingMode(32 * 1024)
                }
            }

            context.contentResolver.openInputStream(file.uri)?.use { input ->
                BufferedOutputStream(conn.outputStream).use { out ->
                    val buf = ByteArray(32 * 1024)
                    var read: Int
                    var lastReportMs = 0L
                    while (input.read(buf).also { read = it } != -1) {
                        out.write(buf, 0, read)
                        sent += read
                        val now = System.currentTimeMillis()
                        if (now - lastReportMs > 120L) {
                            val elapsedSec = ((now - startMs).coerceAtLeast(1L)) / 1000.0
                            listener.onTransferProgress(
                                ActiveTransfer(
                                    id = transferId,
                                    fileName = file.displayName,
                                    peerName = peer.name,
                                    direction = TransferDirection.SENT,
                                    bytesTransferred = sent,
                                    totalBytes = if (file.sizeBytes > 0L) file.sizeBytes else sent,
                                    speedBytesPerSec = sent / elapsedSec
                                )
                            )
                            lastReportMs = now
                        }
                    }
                    out.flush()
                }
            } ?: return@withContext false

            val code = conn.responseCode
            conn.disconnect()
            code in 200..299
        }.getOrDefault(false)

        val elapsedSec = ((System.currentTimeMillis() - startMs).coerceAtLeast(1L)) / 1000.0
        val speed = sent / elapsedSec
        listener.onTransferProgress(
            ActiveTransfer(
                id = transferId,
                fileName = file.displayName,
                peerName = peer.name,
                direction = TransferDirection.SENT,
                bytesTransferred = sent,
                totalBytes = maxOf(sent, file.sizeBytes),
                speedBytesPerSec = speed,
                isFinished = true
            )
        )
        listener.onTransferCompleted(
            fileName = file.displayName,
            mimeType = file.mimeType,
            sizeBytes = maxOf(sent, file.sizeBytes),
            direction = TransferDirection.SENT,
            method = TransferMethod.DIRECT_LAN,
            peerName = peer.name,
            status = if (success) TransferStatus.COMPLETED else TransferStatus.FAILED,
            sha256Prefix = file.sha256Prefix ?: "ok",
            localPathOrUri = file.uri.toString(),
            speedBytesPerSec = speed
        )
        success
    }

    fun release() {
        stopDiscovery()
        stopAdvertising()
    }
}

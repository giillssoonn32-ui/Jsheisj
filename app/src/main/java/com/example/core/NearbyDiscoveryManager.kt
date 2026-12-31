package com.example.core

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import com.example.data.ActiveTransfer
import com.example.data.NearbyPeer
import com.example.data.SelectedFile
import com.example.data.TransferDirection
import com.example.data.TransferMethod
import com.example.data.TransferStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

class NearbyDiscoveryManager(private val context: Context) {
    private val nsdManager: NsdManager? =
        context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val wifiManager: WifiManager? =
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val serviceType = "_veloshare._tcp."
    private val udpPort = 8769
    private val peerStaleMs = 18_000L

    private val _peers = MutableStateFlow<List<NearbyPeer>>(emptyList())
    val peers: StateFlow<List<NearbyPeer>> = _peers.asStateFlow()

    private val _isAdvertising = MutableStateFlow(false)
    val isAdvertising: StateFlow<Boolean> = _isAdvertising.asStateFlow()

    private val _isDiscovering = MutableStateFlow(false)
    val isDiscovering: StateFlow<Boolean> = _isDiscovering.asStateFlow()

    private val _discoveryStatus = MutableStateFlow("Aguardando permissão de rede local")
    val discoveryStatus: StateFlow<String> = _discoveryStatus.asStateFlow()

    private var registeredServiceName: String? = null
    private var localDeviceId: String = UUID.randomUUID().toString()
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    private var udpListenJob: Job? = null
    private var udpBroadcastJob: Job? = null
    private var udpSocket: DatagramSocket? = null

    private val peerLastSeen = ConcurrentHashMap<String, Long>()
    private val resolveQueue = ConcurrentLinkedQueue<NsdServiceInfo>()
    private val isResolving = AtomicBoolean(false)

    fun setLocalDeviceId(id: String) {
        if (id.isNotBlank()) localDeviceId = id
    }

    private fun acquireMulticastLock() {
        runCatching {
            if (multicastLock == null) {
                multicastLock = wifiManager?.createMulticastLock("veloshare_mdns_lock")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (multicastLock?.isHeld != true) {
                multicastLock?.acquire()
            }
        }
    }

    private fun releaseMulticastLock() {
        runCatching {
            if (multicastLock?.isHeld == true) {
                multicastLock?.release()
            }
        }
    }

    fun startAdvertising(deviceName: String, port: Int) {
        if (port <= 0) return
        if (!NetworkUtils.hasLocalNetworkPermission(context)) {
            _isAdvertising.value = false
            _discoveryStatus.value = "Permissão de rede local necessária"
            return
        }
        stopAdvertising()
        acquireMulticastLock()
        startUdpBeacon(deviceName, port)

        if (nsdManager == null) return
        val safeName = "VeloShare-${deviceName.take(20).replace(Regex("[^a-zA-Z0-9_-]"), "")}-${port}"
        val serviceInfo = NsdServiceInfo().apply {
            this.serviceName = safeName
            this.serviceType = this@NearbyDiscoveryManager.serviceType
            this.port = port
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                setAttribute("name", deviceName.take(24))
                setAttribute("platform", "Android")
                setAttribute("id", localDeviceId.take(16))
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
        stopUdpBeacon()
        val listener = registrationListener
        registrationListener = null
        if (listener != null) {
            runCatching { nsdManager?.unregisterService(listener) }
        }
        _isAdvertising.value = false
        registeredServiceName = null
        if (!_isDiscovering.value) releaseMulticastLock()
    }

    fun startDiscovery() {
        if (!NetworkUtils.hasLocalNetworkPermission(context)) {
            _isDiscovering.value = false
            _discoveryStatus.value = "Permissão de rede local necessária"
            return
        }
        stopDiscovery()
        acquireMulticastLock()
        startUdpListener()
        _discoveryStatus.value = "Procurando aparelhos VeloShare na rede Wi-Fi…"

        if (nsdManager == null) {
            _isDiscovering.value = udpListenJob?.isActive == true
            return
        }

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                _isDiscovering.value = true
                _discoveryStatus.value = "Procurando aparelhos VeloShare na rede Wi-Fi…"
            }

            override fun onServiceFound(service: NsdServiceInfo) {
                if (!service.serviceType.contains("_veloshare")) return
                if (service.serviceName == registeredServiceName) return
                enqueueResolve(service)
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                peerLastSeen.remove(service.serviceName)
                _peers.value = _peers.value.filterNot { it.id == service.serviceName }
            }

            override fun onDiscoveryStopped(serviceType: String) {
                _isDiscovering.value = udpListenJob?.isActive == true
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                // Keep UDP discovery alive even if router/OEM blocks mDNS
                _isDiscovering.value = udpListenJob?.isActive == true
                _discoveryStatus.value = "Buscando via broadcast Wi-Fi (mDNS cód. $errorCode)…"
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                _isDiscovering.value = udpListenJob?.isActive == true
            }
        }

        discoveryListener = listener
        runCatching {
            nsdManager?.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure {
            _isDiscovering.value = udpListenJob?.isActive == true
            _discoveryStatus.value = "Buscando via broadcast Wi-Fi…"
        }
    }

    fun stopDiscovery() {
        stopUdpListener()
        resolveQueue.clear()
        isResolving.set(false)
        val listener = discoveryListener
        discoveryListener = null
        if (listener != null) {
            runCatching { nsdManager?.stopServiceDiscovery(listener) }
        }
        _isDiscovering.value = false
        if (!_isAdvertising.value) releaseMulticastLock()
    }

    private fun startUdpBeacon(deviceName: String, port: Int) {
        stopUdpBeacon()
        udpBroadcastJob = scope.launch {
            val socket = runCatching {
                DatagramSocket().apply { broadcast = true }
            }.getOrNull() ?: return@launch

            try {
                while (isActive) {
                    if (!NetworkUtils.hasLocalNetworkPermission(context)) break
                    val localIp = NetworkUtils.detectLocalNetwork(context).ipAddress
                    if (localIp.isNotBlank() && localIp != "127.0.0.1") {
                        val payload = JSONObject().apply {
                            put("app", "VeloShare")
                            put("id", localDeviceId)
                            put("name", deviceName.take(28))
                            put("host", localIp)
                            put("port", port)
                            put("platform", "Android")
                        }.toString().toByteArray(StandardCharsets.UTF_8)

                        for (addr in NetworkUtils.getBroadcastAddresses()) {
                            runCatching {
                                val packet = DatagramPacket(payload, payload.size, addr, udpPort)
                                socket.send(packet)
                            }
                        }
                    }
                    pruneStalePeers()
                    delay(4_000L)
                }
            } finally {
                runCatching { socket.close() }
            }
        }
    }

    private fun stopUdpBeacon() {
        udpBroadcastJob?.cancel()
        udpBroadcastJob = null
    }

    private fun startUdpListener() {
        stopUdpListener()
        udpListenJob = scope.launch {
            val socket = runCatching {
                DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    bind(InetSocketAddress(udpPort))
                    soTimeout = 3_000
                }
            }.getOrNull() ?: return@launch

            udpSocket = socket
            val buffer = ByteArray(2048)
            try {
                while (isActive && !socket.isClosed) {
                    if (!NetworkUtils.hasLocalNetworkPermission(context)) break
                    val packet = DatagramPacket(buffer, buffer.size)
                    val received = runCatching {
                        socket.receive(packet)
                        true
                    }.getOrDefault(false)
                    if (!received) {
                        pruneStalePeers()
                        continue
                    }

                    val text = String(packet.data, 0, packet.length, StandardCharsets.UTF_8)
                    val json = runCatching { JSONObject(text) }.getOrNull() ?: continue
                    if (json.optString("app") != "VeloShare") continue

                    val peerId = json.optString("id")
                    if (peerId.isBlank() || peerId == localDeviceId) continue

                    val advertisedHost = json.optString("host")
                    val host = if (advertisedHost.isNotBlank() && advertisedHost != "127.0.0.1") {
                        advertisedHost
                    } else {
                        packet.address?.hostAddress ?: continue
                    }
                    val port = json.optInt("port", 0)
                    if (port <= 0) continue

                    val name = json.optString("name").ifBlank { "Dispositivo VeloShare" }
                    val platform = json.optString("platform").ifBlank { "Android" }
                    upsertPeer(
                        NearbyPeer(
                            id = peerId,
                            name = name,
                            host = host,
                            port = port,
                            platform = platform
                        )
                    )
                }
            } finally {
                runCatching { socket.close() }
                if (udpSocket === socket) udpSocket = null
            }
        }
    }

    private fun stopUdpListener() {
        udpListenJob?.cancel()
        udpListenJob = null
        runCatching { udpSocket?.close() }
        udpSocket = null
    }

    private fun enqueueResolve(service: NsdServiceInfo) {
        resolveQueue.offer(service)
        drainResolveQueue()
    }

    @Suppress("DEPRECATION")
    private fun drainResolveQueue() {
        if (!isResolving.compareAndSet(false, true)) return
        val next = resolveQueue.poll()
        if (next == null) {
            isResolving.set(false)
            return
        }

        val resolved = runCatching {
            nsdManager?.resolveService(
                next,
                object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        isResolving.set(false)
                        drainResolveQueue()
                    }

                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                        try {
                            val host = serviceInfo.host?.hostAddress ?: return
                            if (serviceInfo.serviceName == registeredServiceName) return
                            val remoteId = runCatching {
                                serviceInfo.attributes["id"]?.decodeToString()
                            }.getOrNull()
                            if (!remoteId.isNullOrBlank() && localDeviceId.startsWith(remoteId)) return

                            val attrName = runCatching {
                                serviceInfo.attributes["name"]?.decodeToString()
                            }.getOrNull()
                            val displayName = attrName?.takeIf { it.isNotBlank() }
                                ?: serviceInfo.serviceName.removePrefix("VeloShare-")
                            val platform = runCatching {
                                serviceInfo.attributes["platform"]?.decodeToString()
                            }.getOrNull() ?: "Android"

                            upsertPeer(
                                NearbyPeer(
                                    id = remoteId?.takeIf { it.isNotBlank() } ?: serviceInfo.serviceName,
                                    name = displayName,
                                    host = host,
                                    port = serviceInfo.port,
                                    platform = platform
                                )
                            )
                        } finally {
                            isResolving.set(false)
                            drainResolveQueue()
                        }
                    }
                }
            ) != null
        }.getOrDefault(false)

        if (!resolved) {
            isResolving.set(false)
            drainResolveQueue()
        }
    }

    private fun upsertPeer(peer: NearbyPeer) {
        val now = System.currentTimeMillis()
        peerLastSeen[peer.id] = now
        val current = _peers.value.toMutableList()
        current.removeAll { it.id == peer.id || (it.host == peer.host && it.port == peer.port) }
        current.add(peer)
        _peers.value = current.sortedBy { it.name.lowercase() }
        _discoveryStatus.value = "${current.size} dispositivo(s) VeloShare pronto(s)"
    }

    private fun pruneStalePeers() {
        val now = System.currentTimeMillis()
        val staleIds = peerLastSeen.entries
            .filter { now - it.value > peerStaleMs }
            .map { it.key }
            .toSet()
        if (staleIds.isNotEmpty()) {
            staleIds.forEach { peerLastSeen.remove(it) }
            val updated = _peers.value.filterNot { it.id in staleIds }
            _peers.value = updated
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
        releaseMulticastLock()
    }
}

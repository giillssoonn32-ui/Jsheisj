package com.example.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.VeloShareApp
import com.example.core.ActiveLanHost
import com.example.core.BleProximityManager
import com.example.core.FormatUtils
import com.example.core.LocalShareServer
import com.example.core.NearbyDiscoveryManager
import com.example.core.NetworkUtils
import com.example.core.QrCodeGenerator
import com.example.core.ServerEventListener
import com.example.core.UninstallHelper
import com.example.core.VaultProtocolClient
import com.example.core.VaultStorageHelper
import com.example.core.WifiDirectManager
import com.example.data.AccessRequestStatus
import com.example.data.ActiveTransfer
import com.example.data.ApkShareSession
import com.example.data.AuthorizedVaultItem
import com.example.data.BleNearbySignal
import com.example.data.DeviceSettings
import com.example.data.LinkPortalMode
import com.example.data.NearbyPeer
import com.example.data.NetworkStatus
import com.example.data.OutgoingAccessRequest
import com.example.data.PendingIncomingAccessRequest
import com.example.data.QuotaConstants
import com.example.data.RemoteVaultBrowserState
import com.example.data.SelectedFile
import com.example.data.ShareSession
import com.example.data.TransferDirection
import com.example.data.TransferMethod
import com.example.data.TransferRecordEntity
import com.example.data.TransferStatus
import com.example.data.TrustedPeerEntity
import com.example.data.VaultAccessMode
import com.example.data.VaultRootEntity
import com.example.data.VisibilityMode
import com.example.data.WifiDirectState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

enum class AppTab {
    NEARBY, VAULT, LINK_QR, HISTORY, SETTINGS
}

enum class HistoryFilter(val label: String) {
    ALL("Todos"),
    SENT("Enviados"),
    RECEIVED("Recebidos")
}

class VeloShareViewModel(application: Application) : AndroidViewModel(application), ServerEventListener {

    private val app = application as VeloShareApp
    private val transferRepo = app.transferRepository
    private val vaultRepo = app.vaultRepository
    private val settingsRepo = app.settingsRepository
    private val secureRandom = SecureRandom()

    private val discoveryManager = NearbyDiscoveryManager(application)
    private val bleManager = BleProximityManager(application)
    private val wifiDirectManager = WifiDirectManager(application)
    private val shareServer = LocalShareServer(application, viewModelScope, this)

    private val _currentTab = MutableStateFlow(AppTab.NEARBY)
    val currentTab: StateFlow<AppTab> = _currentTab.asStateFlow()

    val settings: StateFlow<DeviceSettings> = settingsRepo.settingsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = DeviceSettings()
        )

    val allTransfers: StateFlow<List<TransferRecordEntity>> = transferRepo.allTransfers
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val vaultRoots: StateFlow<List<VaultRootEntity>> = vaultRepo.vaultRoots
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val trustedPeers: StateFlow<List<TrustedPeerEntity>> = vaultRepo.activeTrustedPeers
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    // Lock-free snapshots for HTTP ServerSocket threads
    @Volatile
    private var vaultRootsSnapshot: List<VaultRootEntity> = emptyList()
    private val activeGrantsByToken = ConcurrentHashMap<String, TrustedPeerEntity>()

    val todaySentBytes: StateFlow<Long> = transferRepo
        .observeTodaySentBytes(FormatUtils.startOfTodayMillis())
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0L)

    val todaySentCount: StateFlow<Int> = transferRepo
        .observeTodaySentCount(FormatUtils.startOfTodayMillis())
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val nearbyPeers: StateFlow<List<NearbyPeer>> = discoveryManager.peers
    val otherActiveHosts: StateFlow<List<ActiveLanHost>> = discoveryManager.otherActiveHosts
    val isSweepActive: StateFlow<Boolean> = discoveryManager.isSweepActive
    val discoveryStatus: StateFlow<String> = discoveryManager.discoveryStatus
    val bleSignals: StateFlow<List<BleNearbySignal>> = bleManager.signals
    val bleStatus: StateFlow<String> = bleManager.statusMessage
    val bleActive: StateFlow<Boolean> = bleManager.isScanning
    val wifiDirectState: StateFlow<WifiDirectState> = wifiDirectManager.state

    private val _hasLocalNetworkPermission = MutableStateFlow(NetworkUtils.hasLocalNetworkPermission(app))
    val hasLocalNetworkPermission: StateFlow<Boolean> = _hasLocalNetworkPermission.asStateFlow()

    private val _apkShareSession = MutableStateFlow<ApkShareSession?>(null)
    val apkShareSession: StateFlow<ApkShareSession?> = _apkShareSession.asStateFlow()

    private val _apkQrBitmap = MutableStateFlow<Bitmap?>(null)
    val apkQrBitmap: StateFlow<Bitmap?> = _apkQrBitmap.asStateFlow()

    private val _lightShareUrl = MutableStateFlow("")
    val lightShareUrl: StateFlow<String> = _lightShareUrl.asStateFlow()

    private val _lightQrBitmap = MutableStateFlow<Bitmap?>(null)
    val lightQrBitmap: StateFlow<Bitmap?> = _lightQrBitmap.asStateFlow()

    private val _isInviteDialogVisible = MutableStateFlow(false)
    val isInviteDialogVisible: StateFlow<Boolean> = _isInviteDialogVisible.asStateFlow()

    private val _networkStatus = MutableStateFlow(NetworkStatus())
    val networkStatus: StateFlow<NetworkStatus> = _networkStatus.asStateFlow()

    private val _selectedFiles = MutableStateFlow<List<SelectedFile>>(emptyList())
    val selectedFiles: StateFlow<List<SelectedFile>> = _selectedFiles.asStateFlow()

    private val _activeTransfer = MutableStateFlow<ActiveTransfer?>(null)
    val activeTransfer: StateFlow<ActiveTransfer?> = _activeTransfer.asStateFlow()

    // Bidirectional Vault Consent & Browser State
    private val _incomingAccessRequests = MutableStateFlow<List<PendingIncomingAccessRequest>>(emptyList())
    val incomingAccessRequests: StateFlow<List<PendingIncomingAccessRequest>> = _incomingAccessRequests.asStateFlow()

    private val _outgoingAccessRequest = MutableStateFlow<OutgoingAccessRequest?>(null)
    val outgoingAccessRequest: StateFlow<OutgoingAccessRequest?> = _outgoingAccessRequest.asStateFlow()

    private val _remoteBrowser = MutableStateFlow<RemoteVaultBrowserState?>(null)
    val remoteBrowser: StateFlow<RemoteVaultBrowserState?> = _remoteBrowser.asStateFlow()

    private val _isSecondaryTempExpired = MutableStateFlow(false)
    val isSecondaryTempExpired: StateFlow<Boolean> = _isSecondaryTempExpired.asStateFlow()

    @Volatile
    private var tempExpiryCleanupDone = false

    private var outgoingPollJob: Job? = null

    private val _linkMode = MutableStateFlow(LinkPortalMode.SEND_FILES)
    val linkMode: StateFlow<LinkPortalMode> = _linkMode.asStateFlow()

    private val _activeSession = MutableStateFlow<ShareSession?>(null)
    val activeSession: StateFlow<ShareSession?> = _activeSession.asStateFlow()

    private val _qrBitmap = MutableStateFlow<Bitmap?>(null)
    val qrBitmap: StateFlow<Bitmap?> = _qrBitmap.asStateFlow()

    private val _sessionRemainingMs = MutableStateFlow(0L)
    val sessionRemainingMs: StateFlow<Long> = _sessionRemainingMs.asStateFlow()

    private val _pinEnabled = MutableStateFlow(true)
    val pinEnabled: StateFlow<Boolean> = _pinEnabled.asStateFlow()

    private val _expiryMinutes = MutableStateFlow(60)
    val expiryMinutes: StateFlow<Int> = _expiryMinutes.asStateFlow()

    private val _historySearch = MutableStateFlow("")
    val historySearch: StateFlow<String> = _historySearch.asStateFlow()

    private val _historyFilter = MutableStateFlow(HistoryFilter.ALL)
    val historyFilter: StateFlow<HistoryFilter> = _historyFilter.asStateFlow()

    val filteredTransfers: StateFlow<List<TransferRecordEntity>> = combine(
        allTransfers,
        _historySearch,
        _historyFilter
    ) { records, query, filter ->
        val q = query.trim().lowercase()
        records.filter { rec ->
            val matchFilter = when (filter) {
                HistoryFilter.ALL -> true
                HistoryFilter.SENT -> rec.direction == TransferDirection.SENT.name
                HistoryFilter.RECEIVED -> rec.direction == TransferDirection.RECEIVED.name
            }
            val matchQuery = q.isEmpty() ||
                rec.fileName.lowercase().contains(q) ||
                rec.peerName.lowercase().contains(q) ||
                rec.method.lowercase().contains(q)
            matchFilter && matchQuery
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 10)
    val events: SharedFlow<String> = _events.asSharedFlow()

    init {
        startNetworkEngine()
        observeSettingsSync()
        observeVaultSnapshots()
        startSessionTicker()
    }

    private fun observeVaultSnapshots() {
        viewModelScope.launch {
            vaultRoots.collect { list ->
                vaultRootsSnapshot = list
            }
        }
        viewModelScope.launch {
            trustedPeers.collect { peers ->
                activeGrantsByToken.clear()
                peers.forEach { p ->
                    discoveryManager.registerKnownPeerHint(p.host, p.port)
                    if (!p.isRevoked && p.direction == "OUTBOUND_GRANT") {
                        activeGrantsByToken[p.token] = p
                    }
                }
            }
        }
    }

    private fun startNetworkEngine() {
        viewModelScope.launch(Dispatchers.IO) {
            discoveryManager.setLocalDeviceId(shareServer.deviceId)
            val port = runCatching { shareServer.start(8765) }.getOrDefault(0)
            val granted = NetworkUtils.hasLocalNetworkPermission(app)
            _hasLocalNetworkPermission.value = granted
            refreshNetworkStatus(port)
            val currentSettings = settings.value
            if (currentSettings.visibility == VisibilityMode.EVERYONE && port > 0 && granted) {
                discoveryManager.startAdvertising(currentSettings.deviceName, port)
                discoveryManager.startDiscovery()
            }
            refreshNetworkStatus(port)
        }
    }

    private fun observeSettingsSync() {
        viewModelScope.launch {
            var initializedDefaults = false
            settings.collect { s ->
                shareServer.deviceName = s.deviceName
                shareServer.verifySha256 = s.verifySha256
                shareServer.requireApprovalForVault = s.requireApprovalForVault
                shareServer.vaultDefaultExpiryMinutes = s.vaultDefaultExpiryMinutes
                if (!initializedDefaults) {
                    _pinEnabled.value = s.requirePinByDefault
                    _expiryMinutes.value = s.defaultExpiryMinutes
                    initializedDefaults = true
                }
                val now = System.currentTimeMillis()
                val isTempExpired = s.secondaryTempModeEnabled &&
                    s.secondaryTempExpiresAtMs > 0L &&
                    now >= s.secondaryTempExpiresAtMs
                if (isTempExpired) {
                    if (!tempExpiryCleanupDone) {
                        tempExpiryCleanupDone = true
                        handleSecondaryTempExpiry()
                    }
                    _isSecondaryTempExpired.value = true
                } else {
                    tempExpiryCleanupDone = false
                    _isSecondaryTempExpired.value = false
                }

                val port = shareServer.listeningPort
                if (port > 0) {
                    val granted = NetworkUtils.hasLocalNetworkPermission(app)
                    _hasLocalNetworkPermission.value = granted
                    if (s.visibility == VisibilityMode.EVERYONE && granted && !isTempExpired) {
                        if (!discoveryManager.isAdvertisingAs(s.deviceName, port)) {
                            discoveryManager.startAdvertising(s.deviceName, port)
                        }
                        if (!discoveryManager.isActivelyScanning()) {
                            discoveryManager.startDiscovery()
                        }
                    } else if (s.visibility != VisibilityMode.EVERYONE || isTempExpired) {
                        discoveryManager.release()
                    }
                    refreshNetworkStatus(port)
                }
            }
        }
    }

    private suspend fun handleSecondaryTempExpiry() {
        val roots = vaultRepo.getVaultRootsOnce()
        val resolver = app.contentResolver
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        roots.forEach { root ->
            runCatching {
                resolver.releasePersistableUriPermission(Uri.parse(root.treeUri), flags)
            }
        }
        vaultRepo.clearAllRoots()
        vaultRepo.revokeAllOutboundGrants()
        activeGrantsByToken.clear()
        discoveryManager.release()
        _events.emit("Período temporário de 30 dias encerrado: pastas e acessos foram revogados.")
    }

    fun onLocalNetworkPermissionResult(granted: Boolean) {
        _hasLocalNetworkPermission.value = granted
        if (granted) {
            rescanNearby()
        } else {
            discoveryManager.release()
            viewModelScope.launch {
                _events.emit("Permita 'Rede local / Dispositivos próximos' para descobrir outros aparelhos VeloShare.")
            }
        }
    }

    private fun startSessionTicker() {
        viewModelScope.launch {
            while (isActive) {
                val session = _activeSession.value
                if (session != null && session.isActive) {
                    val remaining = session.expiresAtMs - System.currentTimeMillis()
                    if (remaining <= 0L) {
                        stopSession()
                        _events.emit("A sessão de link/QR expirou e foi encerrada.")
                    } else {
                        _sessionRemainingMs.value = remaining
                    }
                } else {
                    _sessionRemainingMs.value = 0L
                }
                delay(1000L)
            }
        }
    }

    private fun refreshNetworkStatus(port: Int = shareServer.listeningPort) {
        val info = NetworkUtils.detectLocalNetwork(app)
        _networkStatus.value = NetworkStatus(
            ipAddress = info.ipAddress,
            interfaceName = info.interfaceName,
            isConnected = info.isWifiOrLan,
            serverPort = port,
            isServerRunning = shareServer.isRunning,
            isAdvertising = discoveryManager.isAdvertising.value,
            isDiscovering = discoveryManager.isDiscovering.value
        )
    }

    fun selectTab(tab: AppTab) {
        _currentTab.value = tab
        if (tab == AppTab.NEARBY || tab == AppTab.VAULT) {
            refreshNetworkStatus()
        }
    }

    fun setLinkMode(mode: LinkPortalMode) {
        _linkMode.value = mode
    }

    fun setPinEnabled(enabled: Boolean) {
        _pinEnabled.value = enabled
    }

    fun setExpiryMinutes(minutes: Int) {
        _expiryMinutes.value = minutes
    }

    fun setHistorySearch(query: String) {
        _historySearch.value = query
    }

    fun setHistoryFilter(filter: HistoryFilter) {
        _historyFilter.value = filter
    }

    fun rescanNearby() {
        viewModelScope.launch(Dispatchers.IO) {
            discoveryManager.setLocalDeviceId(shareServer.deviceId)
            if (shareServer.listeningPort <= 0) shareServer.start(8765)
            val granted = NetworkUtils.hasLocalNetworkPermission(app)
            _hasLocalNetworkPermission.value = granted
            refreshNetworkStatus()
            val s = settings.value
            if (!granted) {
                _events.emit("Permita acesso à rede local para encontrar aparelhos VeloShare próximos.")
                return@launch
            }
            if (s.visibility == VisibilityMode.EVERYONE) {
                discoveryManager.startAdvertising(s.deviceName, shareServer.listeningPort)
                discoveryManager.startDiscovery()
                _events.emit("Busca de dispositivos VeloShare atualizada.")
            } else {
                _events.emit("Altere a visibilidade para 'Todos' para descobrir aparelhos.")
            }
            delay(400)
            refreshNetworkStatus()
        }
    }

    // ---------- Vault Folder & File Authorization ----------
    fun authorizeVaultFolder(treeUri: Uri) {
        viewModelScope.launch {
            runCatching {
                app.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val meta = withContext(Dispatchers.IO) {
                VaultStorageHelper.resolveTreeMetadata(app, treeUri)
            }
            vaultRepo.addVaultRoot(
                treeUri = treeUri.toString(),
                displayName = meta.displayName,
                isFolder = true,
                countHint = meta.itemCountHint
            )
            val msg = if (meta.itemCountHint > 0) {
                "Pasta '${meta.displayName}' liberada (${meta.itemCountHint} arquivo(s))!"
            } else {
                "Pasta '${meta.displayName}' liberada (nenhum arquivo visível ainda — verifique subpastas)."
            }
            _events.emit(msg)
        }
    }

    fun authorizeVaultFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            var count = 0
            for (uri in uris) {
                runCatching {
                    app.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
                val meta = withContext(Dispatchers.IO) {
                    VaultStorageHelper.resolveSingleFileMetadata(app, uri)
                }
                vaultRepo.addVaultRoot(
                    treeUri = uri.toString(),
                    displayName = meta.displayName,
                    isFolder = false,
                    countHint = 1
                )
                count++
            }
            _events.emit("$count arquivo(s) autorizados no Cofre.")
        }
    }

    fun removeVaultRoot(id: Long) {
        viewModelScope.launch {
            vaultRepo.removeVaultRoot(id)
            _events.emit("Pasta/arquivo removido do Cofre.")
        }
    }

    // ---------- Consent-Based Bidirectional Access Request Flow ----------
    fun requestAccessToPeer(peer: NearbyPeer, mode: VaultAccessMode) {
        requestAccessByAddress(peer.host, peer.port, peer.name, mode)
    }

    fun requestAccessByAddress(host: String, port: Int, label: String, mode: VaultAccessMode) {
        val cleanHost = host.trim()
        if (cleanHost.isBlank() || port <= 0) {
            viewModelScope.launch { _events.emit("Informe um endereço IP e porta válidos.") }
            return
        }
        viewModelScope.launch {
            refreshNetworkStatus()
            val net = _networkStatus.value
            val result = VaultProtocolClient.requestAccess(
                host = cleanHost,
                port = port,
                requesterId = shareServer.deviceId,
                requesterName = settings.value.deviceName,
                requesterHost = net.ipAddress,
                requesterPort = net.serverPort,
                mode = mode
            )
            result.onSuccess { res ->
                val outgoing = OutgoingAccessRequest(
                    peerName = res.peerName.ifBlank { label },
                    host = cleanHost,
                    port = port,
                    requestId = res.requestId,
                    mode = mode,
                    status = res.status
                )
                _outgoingAccessRequest.value = outgoing
                startPollingOutgoingRequest(outgoing)
            }.onFailure {
                _events.emit("Não foi possível alcançar $cleanHost:$port na rede Wi-Fi.")
            }
        }
    }

    private fun startPollingOutgoingRequest(initial: OutgoingAccessRequest) {
        outgoingPollJob?.cancel()
        outgoingPollJob = viewModelScope.launch {
            while (isActive) {
                val cur = _outgoingAccessRequest.value ?: break
                if (cur.requestId != initial.requestId) break
                if (cur.status == AccessRequestStatus.VERIFIED ||
                    cur.status == AccessRequestStatus.REJECTED ||
                    cur.status == AccessRequestStatus.EXPIRED
                ) break

                val statusRes = VaultProtocolClient.checkStatus(cur.host, cur.port, cur.requestId)
                statusRes.onSuccess { status ->
                    if (status != cur.status) {
                        _outgoingAccessRequest.value = _outgoingAccessRequest.value?.copy(
                            status = status,
                            errorMessage = when (status) {
                                AccessRequestStatus.REJECTED -> "Pedido recusado pelo outro aparelho."
                                AccessRequestStatus.EXPIRED -> "O pedido expirou. Envie novamente."
                                else -> null
                            }
                        )
                    }
                }
                delay(1200L)
            }
        }
    }

    fun submitOutgoingPin(pin: String) {
        val cur = _outgoingAccessRequest.value ?: return
        if (pin.trim().length < 4) return
        viewModelScope.launch {
            _outgoingAccessRequest.value = cur.copy(isSubmitting = true, errorMessage = null)
            val result = VaultProtocolClient.verifyPin(cur.host, cur.port, cur.requestId, pin)
            if (result.success) {
                val key = "IN_${result.peerId}_${cur.host}"
                val trusted = TrustedPeerEntity(
                    peerKey = key,
                    peerId = result.peerId,
                    peerName = result.peerName,
                    host = cur.host,
                    port = cur.port,
                    direction = "INBOUND_ACCESS",
                    accessMode = result.mode.name,
                    token = result.token,
                    expiresAtMs = result.expiresAtMs,
                    isRevoked = false
                )
                vaultRepo.upsertTrustedPeer(trusted)
                outgoingPollJob?.cancel()
                _outgoingAccessRequest.value = null
                _events.emit("Acesso autorizado ao Cofre de ${result.peerName}!")
                openRemoteVault(trusted)
            } else {
                _outgoingAccessRequest.value = _outgoingAccessRequest.value?.copy(
                    isSubmitting = false,
                    errorMessage = result.errorMessage
                )
            }
        }
    }

    fun dismissOutgoingRequest() {
        outgoingPollJob?.cancel()
        _outgoingAccessRequest.value = null
    }

    fun approveIncomingRequest(
        requestId: String,
        mode: VaultAccessMode,
        enableTemp30Days: Boolean = true
    ) {
        shareServer.approveAccessRequest(requestId, mode)
        if (enableTemp30Days && !settings.value.secondaryTempModeEnabled) {
            enableSecondaryTempMode(30)
        }
    }

    fun rejectIncomingRequest(requestId: String) {
        shareServer.rejectAccessRequest(requestId)
        _incomingAccessRequests.value = _incomingAccessRequests.value.filterNot { it.requestId == requestId }
    }

    fun revokeTrustedPeer(peer: TrustedPeerEntity) {
        viewModelScope.launch {
            vaultRepo.revokeTrustedPeer(peer.peerKey)
            activeGrantsByToken.remove(peer.token)
            if (peer.direction == "INBOUND_ACCESS") {
                VaultProtocolClient.revokeRemoteToken(peer.host, peer.port, peer.token)
                if (_remoteBrowser.value?.token == peer.token) {
                    _remoteBrowser.value = null
                }
            }
            _events.emit("Acesso de ${peer.peerName} revogado.")
        }
    }

    // ---------- Remote Vault Browser & Pull Transfers ----------
    fun openRemoteVault(peer: TrustedPeerEntity) {
        val mode = runCatching { VaultAccessMode.valueOf(peer.accessMode) }
            .getOrDefault(VaultAccessMode.READ_ONLY)
        val livePeer = nearbyPeers.value.firstOrNull {
            it.id == peer.peerId || it.name.equals(peer.peerName, ignoreCase = true)
        }
        val targetHost = livePeer?.host ?: peer.host
        val targetPort = livePeer?.port ?: peer.port
        if (livePeer != null && (livePeer.host != peer.host || livePeer.port != peer.port)) {
            viewModelScope.launch {
                vaultRepo.upsertTrustedPeer(peer.copy(host = livePeer.host, port = livePeer.port))
            }
        }
        _remoteBrowser.value = RemoteVaultBrowserState(
            peerId = peer.peerId,
            peerName = peer.peerName,
            host = targetHost,
            port = targetPort,
            token = peer.token,
            accessMode = mode,
            isLoading = true
        )
        _currentTab.value = AppTab.VAULT
        refreshRemoteVault()
    }

    fun refreshRemoteVault() {
        val state = _remoteBrowser.value ?: return
        viewModelScope.launch {
            _remoteBrowser.value = state.copy(isLoading = true, errorMessage = null)
            var activeHost = state.host
            var activePort = state.port
            var result = VaultProtocolClient.listRemoteVault(activeHost, activePort, state.token)

            // If the saved IP:port is unreachable, automatically retry using live NSD/UDP discovery
            if (result.isFailure && result.exceptionOrNull() !is VaultProtocolClient.VaultHttpException) {
                val livePeer = nearbyPeers.value.firstOrNull {
                    it.id == state.peerId || it.name.equals(state.peerName, ignoreCase = true)
                }
                if (livePeer != null && (livePeer.host != activeHost || livePeer.port != activePort)) {
                    val retry = VaultProtocolClient.listRemoteVault(livePeer.host, livePeer.port, state.token)
                    if (retry.isSuccess || retry.exceptionOrNull() is VaultProtocolClient.VaultHttpException) {
                        activeHost = livePeer.host
                        activePort = livePeer.port
                        result = retry
                        trustedPeers.value.firstOrNull {
                            it.direction == "INBOUND_ACCESS" && it.token == state.token
                        }?.let { existing ->
                            vaultRepo.upsertTrustedPeer(existing.copy(host = activeHost, port = activePort))
                        }
                    }
                }
            }

            result.onSuccess { listing ->
                val hintMessage = when {
                    listing.items.isNotEmpty() -> null
                    listing.rootCount == 0 ->
                        "Nenhuma pasta ou arquivo foi liberado no Cofre de ${state.peerName} ainda. Lá no outro celular, abra a aba Cofre e toque em \"Liberar pasta\"."
                    listing.accessibleRoots == 0 ->
                        "O celular ${state.peerName} perdeu permissão de leitura da pasta liberada. Peça para remover e adicionar a pasta novamente lá."
                    else ->
                        "A pasta liberada em ${state.peerName} está vazia (ou contém apenas arquivos ocultos)."
                }
                _remoteBrowser.value = _remoteBrowser.value?.copy(
                    host = activeHost,
                    port = activePort,
                    isLoading = false,
                    items = listing.items,
                    errorMessage = hintMessage
                )
            }.onFailure { err ->
                val friendlyError = when {
                    err is VaultProtocolClient.VaultHttpException && err.statusCode == 401 ->
                        "Acesso expirado ou revogado em ${state.peerName}. Toque em Voltar e peça um novo PIN."
                    err is VaultProtocolClient.VaultHttpException ->
                        "Erro ao ler o Cofre de ${state.peerName} (HTTP ${err.statusCode})."
                    else ->
                        "Não foi possível alcançar ${state.peerName} em $activeHost:$activePort. Confirme que o VeloShare está aberto no outro celular e no mesmo Wi-Fi."
                }
                _remoteBrowser.value = _remoteBrowser.value?.copy(
                    isLoading = false,
                    errorMessage = friendlyError
                )
            }
        }
    }

    fun pullFileFromRemoteVault(item: AuthorizedVaultItem) {
        val state = _remoteBrowser.value ?: return
        val key = "${item.entryId}:${item.docId}"
        viewModelScope.launch {
            _remoteBrowser.value = _remoteBrowser.value?.copy(
                activeDownloads = (_remoteBrowser.value?.activeDownloads ?: emptySet()) + key
            )
            val ok = VaultProtocolClient.downloadRemoteFile(
                context = app,
                host = state.host,
                port = state.port,
                token = state.token,
                item = item,
                peerName = state.peerName,
                verifySha256 = settings.value.verifySha256,
                listener = this@VeloShareViewModel
            )
            _remoteBrowser.value = _remoteBrowser.value?.let { cur ->
                cur.copy(
                    activeDownloads = cur.activeDownloads - key,
                    completedDownloads = if (ok) cur.completedDownloads + key else cur.completedDownloads
                )
            }
            _events.emit(
                if (ok) "'${item.name}' salvo no seu celular!"
                else "Falha ao baixar '${item.name}'."
            )
        }
    }

    fun closeRemoteBrowser() {
        _remoteBrowser.value = null
    }

    fun startBleProximity() {
        val ok = bleManager.start()
        viewModelScope.launch {
            _events.emit(if (ok) "Radar Bluetooth LE ativado!" else bleManager.statusMessage.value)
        }
    }

    fun stopBleProximity() {
        bleManager.stop()
        viewModelScope.launch { _events.emit("Radar BLE desativado.") }
    }

    fun startWifiDirectDiscovery() {
        val ok = wifiDirectManager.startDiscovery()
        viewModelScope.launch {
            _events.emit(if (ok) "Busca Wi-Fi Direct (sem roteador) iniciada!" else wifiDirectManager.state.value.statusMessage)
        }
    }

    fun createWifiDirectGroup() {
        wifiDirectManager.createDirectGroup()
        viewModelScope.launch { _events.emit("Criando grupo Wi-Fi Direct sem roteador…") }
    }

    fun connectWifiDirectPeer(deviceAddress: String, deviceName: String) {
        wifiDirectManager.connectToPeer(deviceAddress, deviceName)
    }

    fun stopWifiDirect() {
        wifiDirectManager.stop()
        viewModelScope.launch { _events.emit("Wi-Fi Direct encerrado.") }
    }

    fun hasBlePermissions(): Boolean = bleManager.hasBlePermissions()
    fun hasWifiDirectPermissions(): Boolean = wifiDirectManager.hasPermissions()

    fun startApkShareQrSession(withPin: Boolean = true) {
        viewModelScope.launch {
            val port = withContext(Dispatchers.IO) {
                if (shareServer.listeningPort <= 0) shareServer.start(8765) else shareServer.listeningPort
            }
            refreshNetworkStatus(port)
            val net = _networkStatus.value
            val p2pIp = wifiDirectManager.state.value.groupOwnerIp
            val hostIp = when {
                p2pIp.isNotBlank() && wifiDirectManager.state.value.isConnected -> p2pIp
                net.isConnected && net.ipAddress.isNotBlank() && net.ipAddress != "127.0.0.1" -> net.ipAddress
                else -> "127.0.0.1"
            }
            if (hostIp == "127.0.0.1") {
                _events.emit("Sem Wi-Fi detectado! Conecte ambos os celulares no mesmo Wi-Fi (ou ative o Roteador Wi-Fi).")
            }

            val apkInfo = withContext(Dispatchers.IO) {
                val apkFile = File(app.applicationInfo.sourceDir)
                val size = if (apkFile.exists()) apkFile.length() else 0L
                val hash = if (apkFile.exists()) FormatUtils.computeFileSha256Prefix(apkFile) else "ok"
                size to hash
            }
            val token = generateToken()
            val pin = if (withPin) generatePin() else null
            val expiresAt = System.currentTimeMillis() + 30 * 60_000L
            val url = "http://$hostIp:$port/install/$token"
            val lightUrl = "http://$hostIp:$port/receive/$token"
            val session = ApkShareSession(
                token = token,
                url = url,
                apkSizeBytes = apkInfo.first,
                sha256Prefix = apkInfo.second,
                pin = pin,
                expiresAtMs = expiresAt,
                downloadCount = 0
            )
            shareServer.setApkSession(session)
            _apkShareSession.value = session
            _lightShareUrl.value = lightUrl
            val bitmaps = withContext(Dispatchers.Default) {
                QrCodeGenerator.generate(url, sizePx = 600) to
                    QrCodeGenerator.generate(lightUrl, sizePx = 600)
            }
            _apkQrBitmap.value = bitmaps.first
            _lightQrBitmap.value = bitmaps.second
            _isInviteDialogVisible.value = true
        }
    }

    fun hideInviteDialog() {
        // Keep the HTTP token alive in the background so shared links keep working for 30 minutes
        _isInviteDialogVisible.value = false
    }

    fun stopApkShareSession() {
        _isInviteDialogVisible.value = false
        shareServer.setApkSession(null)
        _apkShareSession.value = null
        _apkQrBitmap.value = null
        _lightShareUrl.value = ""
        _lightQrBitmap.value = null
    }

    fun copyLightWebLink(context: Context) {
        val url = _lightShareUrl.value.takeIf { it.isNotBlank() } ?: return
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("VeloShare Link Leve", url))
        viewModelScope.launch { _events.emit("Link leve copiado!") }
    }

    fun shareLightWebLink(context: Context) {
        val session = _apkShareSession.value ?: return
        val url = _lightShareUrl.value.takeIf { it.isNotBlank() } ?: return
        val text = buildString {
            append("Abra no navegador (sem instalar app) na mesma rede Wi-Fi para enviar arquivos ou pastas:\n")
            append(url)
            if (!session.pin.isNullOrBlank()) {
                append("\nPIN: ${session.pin}")
            }
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Enviar para VeloShare (sem instalar)")
            putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(
                Intent.createChooser(intent, "Enviar link leve (WhatsApp, Bluetooth, etc.)")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure {
            viewModelScope.launch { _events.emit("Não foi possível abrir o compartilhamento de link.") }
        }
    }

    fun copyApkInstallLink(context: Context) {
        val url = _apkShareSession.value?.url ?: return
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("VeloShare APK Link", url))
        viewModelScope.launch { _events.emit("Link de instalação copiado!") }
    }

    fun shareApkInstallLink(context: Context) {
        val session = _apkShareSession.value ?: return
        val text = buildString {
            append("Instale o VeloShare na mesma rede Wi-Fi:\n")
            append(session.url)
            if (!session.pin.isNullOrBlank()) {
                append("\nPIN: ${session.pin}")
            }
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Instalar VeloShare")
            putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(
                Intent.createChooser(intent, "Enviar link de instalação (Bluetooth, WhatsApp, etc.)")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure {
            viewModelScope.launch { _events.emit("Não foi possível abrir o compartilhamento de link.") }
        }
    }

    fun shareApkFileDirectly(context: Context) {
        viewModelScope.launch {
            val uri = withContext(Dispatchers.IO) {
                runCatching {
                    val src = File(context.applicationInfo.sourceDir)
                    if (!src.exists()) return@runCatching null
                    val outDir = File(context.cacheDir, "apk_share").apply { mkdirs() }
                    val outFile = File(outDir, "VeloShare.apk")
                    src.inputStream().use { input ->
                        outFile.outputStream().use { output -> input.copyTo(output) }
                    }
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
                }.getOrNull()
            }
            if (uri == null) {
                _events.emit("Não foi possível preparar o arquivo VeloShare.apk.")
                return@launch
            }
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/vnd.android.package-archive"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "VeloShare.apk")
                clipData = ClipData.newUri(context.contentResolver, "VeloShare.apk", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            // Explicitly propagate read permission to all resolved chooser targets
            runCatching {
                val resInfos = context.packageManager.queryIntentActivities(intent, 0)
                for (info in resInfos) {
                    context.grantUriPermission(
                        info.activityInfo.packageName,
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
            }
            runCatching {
                val chooser = Intent.createChooser(intent, "Enviar VeloShare.apk (use Quick Share; Bluetooth bloqueia .apk)")
                    .apply {
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                context.startActivity(chooser)
            }.onFailure {
                _events.emit("Nenhum app disponível para enviar o APK. Use o QR Code ou envie o link.")
            }
        }
    }

    fun shareAppInvite(context: Context) {
        startApkShareQrSession(withPin = settings.value.requirePinByDefault)
    }

    // ---------- Direct File Selection & Sending ----------
    fun addSelectedUris(uris: List<Uri>, navigateToLinkIfEmptyPeers: Boolean = false) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val current = _selectedFiles.value.toMutableList()
            var rejectedSize = 0
            var addedCount = 0

            withContext(Dispatchers.IO) {
                for (uri in uris) {
                    if (current.size >= QuotaConstants.MAX_FILES_PER_SESSION) break
                    if (current.any { it.uri == uri }) continue
                    val resolved = FormatUtils.resolveSelectedFile(app, uri) ?: continue
                    if (resolved.sizeBytes > QuotaConstants.MAX_FILE_SIZE_BYTES) {
                        rejectedSize++
                        continue
                    }
                    val withHash = if (settings.value.verifySha256) {
                        resolved.copy(sha256Prefix = FormatUtils.computeSha256Prefix(app, uri))
                    } else {
                        resolved
                    }
                    current.add(withHash)
                    addedCount++
                }
            }

            _selectedFiles.value = current
            if (addedCount > 0) {
                _events.emit("$addedCount arquivo(s) prontos em qualidade original.")
                if (navigateToLinkIfEmptyPeers && nearbyPeers.value.isEmpty()) {
                    _currentTab.value = AppTab.NEARBY
                }
            }
            if (rejectedSize > 0) {
                _events.emit("$rejectedSize arquivo(s) excedem o limite de 10 GB por arquivo.")
            }
        }
    }

    fun removeSelectedFile(id: String) {
        _selectedFiles.value = _selectedFiles.value.filterNot { it.id == id }
    }

    fun clearSelectedFiles() {
        _selectedFiles.value = emptyList()
    }

    fun sendSelectedToPeer(peer: NearbyPeer) {
        val files = _selectedFiles.value
        if (files.isEmpty()) {
            viewModelScope.launch { _events.emit("Selecione ao menos um arquivo antes de enviar.") }
            return
        }
        viewModelScope.launch {
            var okCount = 0
            val senderName = settings.value.deviceName
            for (file in files) {
                val ok = discoveryManager.sendFileToPeer(peer, file, senderName, this@VeloShareViewModel)
                if (ok) okCount++
            }
            if (okCount == files.size) {
                _events.emit("$okCount arquivo(s) enviados para ${peer.name}!")
                _selectedFiles.value = emptyList()
            } else {
                _events.emit("$okCount de ${files.size} arquivo(s) enviados. Verifique a conexão Wi-Fi.")
            }
        }
    }

    fun shareSelectedFilesViaSystem(context: Context) {
        val files = _selectedFiles.value
        if (files.isEmpty()) {
            viewModelScope.launch { _events.emit("Selecione arquivos primeiro para enviar por Bluetooth ou outros apps.") }
            return
        }
        val uris = ArrayList(files.map { it.uri })
        val commonMime = if (files.map { it.mimeType }.distinct().size == 1) {
            files.first().mimeType.ifBlank { "*/*" }
        } else {
            "*/*"
        }
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = commonMime
                putExtra(Intent.EXTRA_STREAM, uris.first())
                clipData = ClipData.newUri(context.contentResolver, files.first().displayName, uris.first())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = commonMime
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                val clip = ClipData.newUri(context.contentResolver, files.first().displayName, uris.first())
                for (i in 1 until uris.size) {
                    clip.addItem(ClipData.Item(uris[i]))
                }
                clipData = clip
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        runCatching {
            val resInfos = context.packageManager.queryIntentActivities(intent, 0)
            for (info in resInfos) {
                for (uri in uris) {
                    context.grantUriPermission(
                        info.activityInfo.packageName,
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
            }
        }
        runCatching {
            val chooser = Intent.createChooser(intent, "Enviar por Bluetooth, Quick Share ou Apps").apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }.onFailure {
            viewModelScope.launch { _events.emit("Não foi possível abrir o compartilhamento do sistema.") }
        }
    }

    // ---------- QR Code & Web Portal Sessions ----------
    fun createShareSession(mode: LinkPortalMode = _linkMode.value) {
        if (mode == LinkPortalMode.SEND_FILES && _selectedFiles.value.isEmpty()) {
            viewModelScope.launch { _events.emit("Selecione arquivos primeiro para gerar o QR Code.") }
            return
        }
        viewModelScope.launch {
            val port = withContext(Dispatchers.IO) {
                if (shareServer.listeningPort <= 0) shareServer.start(8765) else shareServer.listeningPort
            }
            refreshNetworkStatus(port)
            val net = _networkStatus.value
            val token = generateToken()
            val pin = if (_pinEnabled.value) generatePin() else null
            val now = System.currentTimeMillis()
            val expiresAt = now + _expiryMinutes.value * 60_000L
            val pathPrefix = if (mode == LinkPortalMode.SEND_FILES) "s" else "receive"
            val url = "http://${net.ipAddress}:$port/$pathPrefix/$token"

            val session = ShareSession(
                mode = mode,
                token = token,
                url = url,
                pin = pin,
                createdAtMs = now,
                expiresAtMs = expiresAt,
                files = if (mode == LinkPortalMode.SEND_FILES) _selectedFiles.value else emptyList(),
                transferCount = 0,
                isActive = true
            )
            shareServer.setSession(session)
            _activeSession.value = session
            _sessionRemainingMs.value = expiresAt - now
            _qrBitmap.value = withContext(Dispatchers.Default) {
                QrCodeGenerator.generate(url, sizePx = 600)
            }
            _currentTab.value = AppTab.LINK_QR
            _events.emit(
                if (mode == LinkPortalMode.SEND_FILES) "Link e QR Code prontos!"
                else "Portal de recebimento ativado!"
            )
        }
    }

    fun stopSession() {
        shareServer.setSession(null)
        _activeSession.value = null
        _qrBitmap.value = null
        _sessionRemainingMs.value = 0L
    }

    fun copySessionLink(context: Context) {
        val url = _activeSession.value?.url ?: return
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("VeloShare Link", url))
        viewModelScope.launch { _events.emit("Link copiado para a área de transferência.") }
    }

    fun shareSessionLink(context: Context) {
        val session = _activeSession.value ?: return
        val text = buildString {
            append("Acesse os arquivos no VeloShare (qualidade original):\n")
            append(session.url)
            if (!session.pin.isNullOrBlank()) {
                append("\nPIN: ${session.pin}")
            }
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(Intent.createChooser(intent, "Compartilhar link VeloShare").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    // ---------- History Open / Share / Delete ----------
    fun openHistoryItem(context: Context, item: TransferRecordEntity) {
        val uri = resolvePlayableUri(context, item.localPathOrUri) ?: run {
            viewModelScope.launch { _events.emit("Arquivo não está mais acessível neste aparelho.") }
            return
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, item.mimeType.ifBlank { "*/*" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(intent)
        }.onFailure {
            viewModelScope.launch { _events.emit("Nenhum app encontrado para abrir este tipo de arquivo.") }
        }
    }

    fun shareHistoryItem(context: Context, item: TransferRecordEntity) {
        val uri = resolvePlayableUri(context, item.localPathOrUri) ?: run {
            viewModelScope.launch { _events.emit("Arquivo não está mais acessível.") }
            return
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = item.mimeType.ifBlank { "*/*" }
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newUri(context.contentResolver, item.fileName, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            val chooser = Intent.createChooser(intent, "Compartilhar ${item.fileName}").apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }
    }

    private fun resolvePlayableUri(context: Context, pathOrUri: String): Uri? {
        return runCatching {
            if (pathOrUri.startsWith("content://") || pathOrUri.startsWith("file://")) {
                Uri.parse(pathOrUri)
            } else {
                val file = File(pathOrUri)
                if (!file.exists()) return null
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }
        }.getOrNull()
    }

    fun deleteHistoryItem(id: Long) {
        viewModelScope.launch { transferRepo.delete(id) }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            transferRepo.clearAll()
            _events.emit("Histórico local apagado.")
        }
    }

    // ---------- Settings ----------
    fun updateDeviceName(name: String) {
        viewModelScope.launch { settingsRepo.updateDeviceName(name) }
    }

    fun updateVisibility(mode: VisibilityMode) {
        viewModelScope.launch { settingsRepo.updateVisibility(mode) }
    }

    fun updateVerifySha256(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.updateVerifySha256(enabled) }
    }

    fun updateRequirePinByDefault(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.updateRequirePin(enabled)
            _pinEnabled.value = enabled
        }
    }

    fun updateRequireApprovalForVault(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.updateRequireApprovalForVault(enabled) }
    }

    fun updateVaultDefaultExpiry(minutes: Int) {
        viewModelScope.launch { settingsRepo.updateVaultDefaultExpiry(minutes) }
    }

    fun updateDefaultExpiry(minutes: Int) {
        viewModelScope.launch {
            settingsRepo.updateDefaultExpiry(minutes)
            _expiryMinutes.value = minutes
        }
    }

    fun updateDarkTheme(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.updateDarkTheme(enabled) }
    }

    fun enableSecondaryTempMode(days: Int = 30) {
        viewModelScope.launch {
            tempExpiryCleanupDone = false
            _isSecondaryTempExpired.value = false
            settingsRepo.enableSecondaryTempMode(days)
            _events.emit("Modo temporário ativado: acesso expira em $days dias.")
        }
    }

    fun disableSecondaryTempMode() {
        viewModelScope.launch {
            tempExpiryCleanupDone = false
            _isSecondaryTempExpired.value = false
            settingsRepo.disableSecondaryTempMode()
            _events.emit("Modo temporário desativado. Este aparelho permanece permanente.")
        }
    }

    fun requestUninstallApp(context: Context) {
        val opened = UninstallHelper.openUninstallPrompt(context)
        if (!opened) {
            viewModelScope.launch {
                _events.emit("Abra Configurações > Apps > VeloShare para desinstalar.")
            }
        }
    }

    private fun generateToken(): String {
        val chars = "abcdefghjkmnpqrstuvwxyz23456789"
        return buildString(8) {
            repeat(8) { append(chars[secureRandom.nextInt(chars.length)]) }
        }
    }

    private fun generatePin(): String {
        return String.format("%04d", secureRandom.nextInt(10000))
    }

    // ---------- ServerEventListener ----------
    override fun onTransferProgress(transfer: ActiveTransfer) {
        _activeTransfer.value = transfer
        if (transfer.isFinished) {
            viewModelScope.launch {
                delay(2200L)
                if (_activeTransfer.value?.id == transfer.id) {
                    _activeTransfer.value = null
                }
            }
        }
    }

    override fun onTransferCompleted(
        fileName: String,
        mimeType: String,
        sizeBytes: Long,
        direction: TransferDirection,
        method: TransferMethod,
        peerName: String,
        status: TransferStatus,
        sha256Prefix: String,
        localPathOrUri: String,
        speedBytesPerSec: Double
    ) {
        viewModelScope.launch {
            transferRepo.recordTransfer(
                fileName = fileName,
                mimeType = mimeType,
                sizeBytes = sizeBytes,
                direction = direction,
                method = method,
                peerName = peerName,
                status = status,
                sha256Prefix = sha256Prefix,
                localPathOrUri = localPathOrUri,
                speedBytesPerSec = speedBytesPerSec
            )
        }
    }

    override fun onSessionTransferIncremented(token: String) {
        val current = _activeSession.value ?: return
        if (current.token == token) {
            _activeSession.value = current.copy(transferCount = current.transferCount + 1)
        }
    }

    override fun onIncomingAccessRequest(request: PendingIncomingAccessRequest) {
        viewModelScope.launch {
            val cur = _incomingAccessRequests.value.toMutableList()
            cur.removeAll { it.requestId == request.requestId }
            cur.add(0, request)
            _incomingAccessRequests.value = cur
            _events.emit("${request.requesterName} solicitou acesso ao seu Cofre!")
        }
    }

    override fun onIncomingRequestUpdated(request: PendingIncomingAccessRequest) {
        viewModelScope.launch {
            if (request.status == AccessRequestStatus.VERIFIED && !request.issuedToken.isNullOrBlank()) {
                val peerEntity = TrustedPeerEntity(
                    peerKey = "OUT_${request.requesterId}_${request.requesterHost}",
                    peerId = request.requesterId,
                    peerName = request.requesterName,
                    host = request.requesterHost,
                    port = request.requesterPort,
                    direction = "OUTBOUND_GRANT",
                    accessMode = request.requestedMode.name,
                    token = request.issuedToken,
                    expiresAtMs = request.expiresAtMs,
                    isRevoked = false
                )
                activeGrantsByToken[request.issuedToken] = peerEntity
                vaultRepo.upsertTrustedPeer(peerEntity)
                _incomingAccessRequests.value = _incomingAccessRequests.value.filterNot { it.requestId == request.requestId }
                _events.emit("${request.requesterName} confirmou o PIN e está conectado!")
            } else if (request.status == AccessRequestStatus.REJECTED || request.status == AccessRequestStatus.EXPIRED) {
                _incomingAccessRequests.value = _incomingAccessRequests.value.filterNot { it.requestId == request.requestId }
            } else {
                _incomingAccessRequests.value = _incomingAccessRequests.value.map {
                    if (it.requestId == request.requestId) request else it
                }
            }
        }
    }

    override fun onVaultGrantRevoked(token: String) {
        activeGrantsByToken.remove(token)
        viewModelScope.launch {
            vaultRepo.revokeByToken(token)
        }
    }

    override fun onApkDownloadIncremented(token: String) {
        val cur = _apkShareSession.value ?: return
        if (cur.token == token) {
            _apkShareSession.value = cur.copy(downloadCount = cur.downloadCount + 1)
        }
    }

    override fun getVaultRootsSnapshot(): List<VaultRootEntity> = vaultRootsSnapshot

    override fun getActiveGrantByToken(token: String): TrustedPeerEntity? = activeGrantsByToken[token]

    override fun onCleared() {
        super.onCleared()
        outgoingPollJob?.cancel()
        bleManager.stop()
        wifiDirectManager.release()
        discoveryManager.release()
        shareServer.stop()
    }
}

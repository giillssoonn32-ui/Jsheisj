package com.example

import com.example.ui.theme.VeloIcons

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.LinkPortalMode
import com.example.data.PendingIncomingAccessRequest
import com.example.data.VaultAccessMode
import com.example.ui.AppTab
import com.example.ui.VeloShareViewModel
import com.example.ui.components.ActiveTransferBanner
import com.example.ui.components.AppInviteQrDialog
import com.example.ui.components.IncomingAccessRequestDialog
import com.example.ui.components.OutgoingPinVerificationDialog
import com.example.ui.components.SecondaryTempExpiredDialog
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.LinkQrScreen
import com.example.ui.screens.NearbyScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.VaultScreen
import com.example.ui.theme.VeloShareTheme

class MainActivity : ComponentActivity() {
    private val viewModel: VeloShareViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingShareIntent(intent)

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            VeloShareTheme(darkTheme = settings.darkTheme) {
                VeloShareRoot(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShareIntent(intent)
    }

    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent == null) return
        val uris = mutableListOf<Uri>()
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val single = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (single != null) uris.add(single)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                }
                if (list != null) uris.addAll(list)
            }
        }
        if (uris.isNotEmpty()) {
            viewModel.addSelectedUris(uris, navigateToLinkIfEmptyPeers = true)
        }
    }
}

private data class NavItem(
    val tab: AppTab,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val primaryNavItems = listOf(
    NavItem(
        tab = AppTab.NEARBY,
        labelRes = R.string.nav_nearby,
        selectedIcon = VeloIcons.WifiTethering,
        unselectedIcon = VeloIcons.WifiTethering,
        testTag = "nav_nearby"
    ),
    NavItem(
        tab = AppTab.VAULT,
        labelRes = R.string.nav_vault,
        selectedIcon = VeloIcons.FolderShared,
        unselectedIcon = VeloIcons.FolderSharedOutlined,
        testTag = "nav_vault"
    ),
    NavItem(
        tab = AppTab.LINK_QR,
        labelRes = R.string.nav_link,
        selectedIcon = VeloIcons.QrCode2,
        unselectedIcon = VeloIcons.QrCode2,
        testTag = "nav_link"
    ),
    NavItem(
        tab = AppTab.HISTORY,
        labelRes = R.string.nav_history,
        selectedIcon = VeloIcons.History,
        unselectedIcon = VeloIcons.History,
        testTag = "nav_history"
    )
)

@Composable
private fun VeloShareRoot(viewModel: VeloShareViewModel) {
    val context = LocalContext.current
    val currentTab by viewModel.currentTab.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val networkStatus by viewModel.networkStatus.collectAsStateWithLifecycle()
    val hasLocalNetworkPermission by viewModel.hasLocalNetworkPermission.collectAsStateWithLifecycle()
    val discoveryStatus by viewModel.discoveryStatus.collectAsStateWithLifecycle()
    val peers by viewModel.nearbyPeers.collectAsStateWithLifecycle()
    val otherActiveHosts by viewModel.otherActiveHosts.collectAsStateWithLifecycle()
    val isSweepActive by viewModel.isSweepActive.collectAsStateWithLifecycle()
    val bleSignals by viewModel.bleSignals.collectAsStateWithLifecycle()
    val bleStatus by viewModel.bleStatus.collectAsStateWithLifecycle()
    val bleActive by viewModel.bleActive.collectAsStateWithLifecycle()
    val wifiDirectState by viewModel.wifiDirectState.collectAsStateWithLifecycle()
    val apkShareSession by viewModel.apkShareSession.collectAsStateWithLifecycle()
    val apkQrBitmap by viewModel.apkQrBitmap.collectAsStateWithLifecycle()
    val lightShareUrl by viewModel.lightShareUrl.collectAsStateWithLifecycle()
    val lightQrBitmap by viewModel.lightQrBitmap.collectAsStateWithLifecycle()
    val isInviteDialogVisible by viewModel.isInviteDialogVisible.collectAsStateWithLifecycle()
    val selectedFiles by viewModel.selectedFiles.collectAsStateWithLifecycle()
    val activeTransfer by viewModel.activeTransfer.collectAsStateWithLifecycle()
    val linkMode by viewModel.linkMode.collectAsStateWithLifecycle()
    val activeSession by viewModel.activeSession.collectAsStateWithLifecycle()
    val qrBitmap by viewModel.qrBitmap.collectAsStateWithLifecycle()
    val remainingMs by viewModel.sessionRemainingMs.collectAsStateWithLifecycle()
    val pinEnabled by viewModel.pinEnabled.collectAsStateWithLifecycle()
    val expiryMinutes by viewModel.expiryMinutes.collectAsStateWithLifecycle()
    val allTransfers by viewModel.allTransfers.collectAsStateWithLifecycle()
    val filteredTransfers by viewModel.filteredTransfers.collectAsStateWithLifecycle()
    val historySearch by viewModel.historySearch.collectAsStateWithLifecycle()
    val historyFilter by viewModel.historyFilter.collectAsStateWithLifecycle()
    val todaySentBytes by viewModel.todaySentBytes.collectAsStateWithLifecycle()
    val todaySentCount by viewModel.todaySentCount.collectAsStateWithLifecycle()

    // Bidirectional Vault State
    val vaultRoots by viewModel.vaultRoots.collectAsStateWithLifecycle()
    val trustedPeers by viewModel.trustedPeers.collectAsStateWithLifecycle()
    val incomingRequests by viewModel.incomingAccessRequests.collectAsStateWithLifecycle()
    val outgoingRequest by viewModel.outgoingAccessRequest.collectAsStateWithLifecycle()
    val remoteBrowser by viewModel.remoteBrowser.collectAsStateWithLifecycle()
    val isSecondaryTempExpired by viewModel.isSecondaryTempExpired.collectAsStateWithLifecycle()

    var reviewedRequest by remember { mutableStateOf<PendingIncomingAccessRequest?>(null) }

    val activeIncomingDialogReq = reviewedRequest?.let { rev ->
        incomingRequests.firstOrNull { it.requestId == rev.requestId }
    } ?: incomingRequests.firstOrNull()

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.events.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    // Back handler returns from secondary tabs/Settings to Nearby home
    BackHandler(enabled = currentTab != AppTab.NEARBY && remoteBrowser == null) {
        viewModel.selectTab(AppTab.NEARBY)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp
        val showChrome = currentTab != AppTab.SETTINGS

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useNavRail && showChrome) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        primaryNavItems.forEach { item ->
                            val selected = currentTab == item.tab
                            val badgeCount = if (item.tab == AppTab.VAULT) incomingRequests.size else 0
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(item.tab) },
                                icon = {
                                    BadgedBox(
                                        badge = {
                                            if (badgeCount > 0) {
                                                Badge { Text("$badgeCount") }
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                            contentDescription = stringResource(item.labelRes)
                                        )
                                    }
                                },
                                label = {
                                    Text(
                                        text = stringResource(item.labelRes),
                                        maxLines = 1
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                ),
                                modifier = Modifier.testTag(item.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail && showChrome) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                    ) {
                        primaryNavItems.forEach { item ->
                            val selected = currentTab == item.tab
                            val badgeCount = if (item.tab == AppTab.VAULT) incomingRequests.size else 0
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(item.tab) },
                                icon = {
                                    BadgedBox(
                                        badge = {
                                            if (badgeCount > 0) {
                                                Badge { Text("$badgeCount") }
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                            contentDescription = stringResource(item.labelRes)
                                        )
                                    }
                                },
                                label = { Text(stringResource(item.labelRes)) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                ),
                                modifier = Modifier.testTag(item.testTag)
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    when (currentTab) {
                        AppTab.NEARBY -> NearbyScreen(
                            settings = settings,
                            networkStatus = networkStatus,
                            hasLocalNetworkPermission = hasLocalNetworkPermission,
                            discoveryStatus = discoveryStatus,
                            peers = peers,
                            otherActiveHosts = otherActiveHosts,
                            isSweepActive = isSweepActive,
                            bleSignals = bleSignals,
                            bleStatus = bleStatus,
                            bleActive = bleActive,
                            wifiDirectState = wifiDirectState,
                            selectedFiles = selectedFiles,
                            onLocalNetworkPermissionResult = viewModel::onLocalNetworkPermissionResult,
                            onAddFiles = { viewModel.addSelectedUris(it) },
                            onRemoveFile = viewModel::removeSelectedFile,
                            onClearFiles = viewModel::clearSelectedFiles,
                            onSendToPeer = viewModel::sendSelectedToPeer,
                            onShareSelectedFiles = { viewModel.shareSelectedFilesViaSystem(context) },
                            onRequestVaultAccess = { peer ->
                                viewModel.requestAccessToPeer(peer, VaultAccessMode.READ_ONLY)
                            },
                            onOpenVault = { viewModel.selectTab(AppTab.VAULT) },
                            onOpenSettings = { viewModel.selectTab(AppTab.SETTINGS) },
                            onToggleBle = {
                                if (bleActive) viewModel.stopBleProximity() else viewModel.startBleProximity()
                            },
                            onToggleWifiDirect = {
                                if (wifiDirectState.isDiscovering || wifiDirectState.isConnected) {
                                    viewModel.stopWifiDirect()
                                } else {
                                    viewModel.startWifiDirectDiscovery()
                                }
                            },
                            onCreateWifiDirectGroup = viewModel::createWifiDirectGroup,
                            onConnectWifiDirectPeer = viewModel::connectWifiDirectPeer,
                            onShareAppApk = { viewModel.startApkShareQrSession(withPin = settings.requirePinByDefault) },
                            onVisibilityChange = viewModel::updateVisibility,
                            onRescan = viewModel::rescanNearby,
                            onQuickQrSend = {
                                if (selectedFiles.isNotEmpty()) {
                                    viewModel.setLinkMode(LinkPortalMode.SEND_FILES)
                                    viewModel.createShareSession(LinkPortalMode.SEND_FILES)
                                } else {
                                    viewModel.selectTab(AppTab.LINK_QR)
                                }
                            },
                            vaultFolderCount = vaultRoots.size,
                            onQuickAuthorizeFolder = viewModel::authorizeVaultFolder
                        )

                        AppTab.VAULT -> VaultScreen(
                            settings = settings,
                            vaultRoots = vaultRoots,
                            trustedPeers = trustedPeers,
                            nearbyPeers = peers,
                            incomingRequests = incomingRequests,
                            remoteBrowser = remoteBrowser,
                            onAuthorizeFolder = viewModel::authorizeVaultFolder,
                            onAuthorizeFiles = viewModel::authorizeVaultFiles,
                            onRemoveVaultRoot = viewModel::removeVaultRoot,
                            onRequestAccessToPeer = viewModel::requestAccessToPeer,
                            onRequestAccessByIp = { host, port, mode ->
                                viewModel.requestAccessByAddress(host, port, "$host:$port", mode)
                            },
                            onOpenRemoteVault = viewModel::openRemoteVault,
                            onRevokeTrustedPeer = viewModel::revokeTrustedPeer,
                            onRefreshRemoteVault = viewModel::refreshRemoteVault,
                            onPullRemoteFile = viewModel::pullFileFromRemoteVault,
                            onCloseRemoteBrowser = viewModel::closeRemoteBrowser,
                            onShareAppInvite = { viewModel.shareAppInvite(context) },
                            onReviewIncomingRequest = { req -> reviewedRequest = req },
                            onUninstallApp = { viewModel.requestUninstallApp(context) },
                            onDisableTempMode = viewModel::disableSecondaryTempMode
                        )

                        AppTab.LINK_QR -> LinkQrScreen(
                            mode = linkMode,
                            selectedFiles = selectedFiles,
                            activeSession = activeSession,
                            qrBitmap = qrBitmap,
                            remainingMs = remainingMs,
                            pinEnabled = pinEnabled,
                            expiryMinutes = expiryMinutes,
                            todaySentBytes = todaySentBytes,
                            todaySentCount = todaySentCount,
                            onModeChange = viewModel::setLinkMode,
                            onPinEnabledChange = viewModel::setPinEnabled,
                            onExpiryChange = viewModel::setExpiryMinutes,
                            onAddFiles = { viewModel.addSelectedUris(it) },
                            onRemoveFile = viewModel::removeSelectedFile,
                            onStartSession = viewModel::createShareSession,
                            onStopSession = viewModel::stopSession,
                            onCopyLink = { viewModel.copySessionLink(context) },
                            onShareLink = { viewModel.shareSessionLink(context) }
                        )

                        AppTab.HISTORY -> HistoryScreen(
                            allRecords = allTransfers,
                            filteredRecords = filteredTransfers,
                            searchQuery = historySearch,
                            activeFilter = historyFilter,
                            onSearchChange = viewModel::setHistorySearch,
                            onFilterChange = viewModel::setHistoryFilter,
                            onOpenItem = { viewModel.openHistoryItem(context, it) },
                            onShareItem = { viewModel.shareHistoryItem(context, it) },
                            onDeleteItem = viewModel::deleteHistoryItem
                        )

                        AppTab.SETTINGS -> SettingsScreen(
                            settings = settings,
                            networkStatus = networkStatus,
                            bleStatus = bleStatus,
                            wifiDirectState = wifiDirectState,
                            onUpdateDeviceName = viewModel::updateDeviceName,
                            onUpdateVisibility = viewModel::updateVisibility,
                            onUpdateVerifySha256 = viewModel::updateVerifySha256,
                            onUpdateRequirePin = viewModel::updateRequirePinByDefault,
                            onUpdateRequireApprovalForVault = viewModel::updateRequireApprovalForVault,
                            onUpdateVaultDefaultExpiry = viewModel::updateVaultDefaultExpiry,
                            onUpdateDefaultExpiry = viewModel::updateDefaultExpiry,
                            onUpdateDarkTheme = viewModel::updateDarkTheme,
                            onEnableSecondaryTempMode = { viewModel.enableSecondaryTempMode(30) },
                            onDisableSecondaryTempMode = viewModel::disableSecondaryTempMode,
                            onUninstallApp = { viewModel.requestUninstallApp(context) },
                            onClearHistory = viewModel::clearAllHistory,
                            onBack = { viewModel.selectTab(AppTab.NEARBY) }
                        )
                    }

                    // Live floating transfer banner
                    ActiveTransferBanner(
                        transfer = activeTransfer,
                        modifier = Modifier.align(Alignment.TopCenter)
                    )
                }
            }
        }
    }

    // Global Consent + PIN Dialog for incoming requests from another device
    activeIncomingDialogReq?.let { req ->
        IncomingAccessRequestDialog(
            request = req,
            vaultRoots = vaultRoots,
            onAuthorizeFolder = viewModel::authorizeVaultFolder,
            onApprove = { chosenMode, enableTemp30Days ->
                viewModel.approveIncomingRequest(req.requestId, chosenMode, enableTemp30Days)
            },
            onReject = {
                reviewedRequest = null
                viewModel.rejectIncomingRequest(req.requestId)
            }
        )
    }

    // Global 30-day Temporary Mode Expired Dialog
    if (isSecondaryTempExpired) {
        SecondaryTempExpiredDialog(
            onUninstall = { viewModel.requestUninstallApp(context) },
            onRenew30Days = { viewModel.enableSecondaryTempMode(30) },
            onMakePermanent = viewModel::disableSecondaryTempMode
        )
    }

    // Global Outgoing Request Polling + PIN Entry Dialog
    outgoingRequest?.let { req ->
        OutgoingPinVerificationDialog(
            request = req,
            onSubmitPin = viewModel::submitOutgoingPin,
            onDismiss = viewModel::dismissOutgoingRequest
        )
    }

    // Global Direct APK / Light Web Link QR Code Dialog
    val activeInviteSession = apkShareSession
    if (isInviteDialogVisible && activeInviteSession != null) {
        AppInviteQrDialog(
            session = activeInviteSession,
            qrBitmap = apkQrBitmap,
            lightUrl = lightShareUrl,
            lightQrBitmap = lightQrBitmap,
            onCopyLink = { viewModel.copyApkInstallLink(context) },
            onShareLink = { viewModel.shareApkInstallLink(context) },
            onCopyLightLink = { viewModel.copyLightWebLink(context) },
            onShareLightLink = { viewModel.shareLightWebLink(context) },
            onShareApkFile = { viewModel.shareApkFileDirectly(context) },
            onCloseKeepAlive = viewModel::hideInviteDialog,
            onRevokeSession = viewModel::stopApkShareSession
        )
    }
}

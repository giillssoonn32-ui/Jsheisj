package com.example.ui.screens

import com.example.ui.theme.VeloIcons

import android.Manifest
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.ActiveLanHost
import com.example.core.FormatUtils
import com.example.core.NetworkUtils
import com.example.core.WifiNetworksScanner
import com.example.data.BleNearbySignal
import com.example.data.DeviceSettings
import com.example.data.NearbyPeer
import com.example.data.NetworkStatus
import com.example.data.SelectedFile
import com.example.data.VisibilityMode
import com.example.data.WifiDirectState
import com.example.ui.components.RadarCanvas
import com.example.ui.components.SelectedFileRow
import com.example.ui.components.WifiNetworksDialog
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun NearbyScreen(
    settings: DeviceSettings,
    networkStatus: NetworkStatus,
    hasLocalNetworkPermission: Boolean,
    discoveryStatus: String,
    peers: List<NearbyPeer>,
    otherActiveHosts: List<ActiveLanHost> = emptyList(),
    isSweepActive: Boolean = false,
    bleSignals: List<BleNearbySignal>,
    bleStatus: String,
    bleActive: Boolean,
    wifiDirectState: WifiDirectState,
    selectedFiles: List<SelectedFile>,
    onLocalNetworkPermissionResult: (Boolean) -> Unit,
    onAddFiles: (List<Uri>) -> Unit,
    onRemoveFile: (String) -> Unit,
    onClearFiles: () -> Unit,
    onSendToPeer: (NearbyPeer) -> Unit,
    onShareSelectedFiles: () -> Unit,
    onRequestVaultAccess: (NearbyPeer) -> Unit,
    onOpenVault: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleBle: () -> Unit,
    onToggleWifiDirect: () -> Unit,
    onCreateWifiDirectGroup: () -> Unit,
    onConnectWifiDirectPeer: (String, String) -> Unit,
    onShareAppApk: () -> Unit,
    onVisibilityChange: (VisibilityMode) -> Unit,
    onRescan: () -> Unit,
    onQuickQrSend: () -> Unit,
    vaultFolderCount: Int = 0,
    onQuickAuthorizeFolder: (Uri) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val quickFolderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
        onResult = { uri -> if (uri != null) onQuickAuthorizeFolder(uri) }
    )
    var showWifiNetworksDialog by rememberSaveable { mutableStateOf(false) }
    val localNetPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = onLocalNetworkPermissionResult
    )
    var askedLocalNetOnce by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(hasLocalNetworkPermission) {
        if (Build.VERSION.SDK_INT >= 37 && !hasLocalNetworkPermission && !askedLocalNetOnce) {
            askedLocalNetOnce = true
            localNetPermLauncher.launch(NetworkUtils.PERMISSION_ACCESS_LOCAL_NETWORK)
        }
    }

    val blePermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results.values.any { it }) onToggleBle()
    }
    val p2pPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results.values.any { it }) onToggleWifiDirect()
    }
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 50),
        onResult = { uris -> if (uris.isNotEmpty()) onAddFiles(uris) }
    )
    val docPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
        onResult = { uris -> if (uris.isNotEmpty()) onAddFiles(uris) }
    )

    val isVisible = settings.visibility == VisibilityMode.EVERYONE
    val totalSelectedBytes = selectedFiles.sumOf { it.sizeBytes }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Brand Header + Network Pill
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(
                                            MaterialTheme.colorScheme.primary,
                                            MaterialTheme.colorScheme.secondary
                                        )
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = VeloIcons.Bolt,
                                contentDescription = stringResource(R.string.cd_app_brand),
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Column {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.headlineMedium
                            )
                            Text(
                                text = settings.deviceName,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (networkStatus.isConnected)
                                MaterialTheme.colorScheme.secondaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Text(
                                text = if (networkStatus.isConnected) {
                                    "${networkStatus.ipAddress}:${networkStatus.serverPort}"
                                } else {
                                    "Offline"
                                },
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (networkStatus.isConnected)
                                    MaterialTheme.colorScheme.secondary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                        IconButton(
                            onClick = onRescan,
                            modifier = Modifier.testTag("rescan_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = stringResource(R.string.nearby_rescan),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        IconButton(
                            onClick = onOpenSettings,
                            modifier = Modifier.testTag("open_settings_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = stringResource(R.string.nav_settings),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }

            if (vaultFolderCount == 0) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = VeloIcons.FolderShared,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(22.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Liberar acesso rápido",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                Text(
                                    text = "Escolha uma pasta para o celular principal acessar com PIN.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                                )
                            }
                            FilledTonalButton(
                                onClick = { quickFolderPicker.launch(null) },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("nearby_quick_authorize_folder")
                            ) {
                                Text("Liberar", maxLines = 1)
                            }
                        }
                    }
                }
            }

            // Visibility Selector Row
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VisibilityMode.entries.forEach { mode ->
                        val selected = settings.visibility == mode
                        FilterChip(
                            selected = selected,
                            onClick = { onVisibilityChange(mode) },
                            label = {
                                Text(
                                    text = mode.shortLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("visibility_${mode.name.lowercase()}")
                        )
                    }
                }
            }

            // Radar Hero Surface
            item {
                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        val context = LocalContext.current
                        val currentSsid = remember(networkStatus.ipAddress, hasLocalNetworkPermission, isSweepActive) {
                            if (WifiNetworksScanner.hasScanPermission(context)) {
                                WifiNetworksScanner.readCurrentSsid(context)
                            } else ""
                        }
                        val subnetShort = remember(networkStatus.ipAddress) {
                            if (networkStatus.isConnected && networkStatus.ipAddress.contains(".")) {
                                "${networkStatus.ipAddress.substringBeforeLast(".")}.x"
                            } else ""
                        }

                        if (currentSsid.isNotBlank() || subnetShort.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                                modifier = Modifier.padding(bottom = 8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Icon(
                                        imageVector = VeloIcons.Wifi,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = when {
                                            currentSsid.isNotBlank() -> "Rede atual: $currentSsid"
                                            else -> "Sub-rede Wi-Fi: $subnetShort"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        RadarCanvas(
                            isScanning = isSweepActive && isVisible && hasLocalNetworkPermission,
                            isOnline = networkStatus.isConnected && isVisible && hasLocalNetworkPermission,
                            peerCount = peers.size,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(190.dp)
                        )
                        Spacer(Modifier.height(6.dp))
                        val statusText = when {
                            !isVisible -> stringResource(R.string.nearby_status_hidden)
                            !hasLocalNetworkPermission -> "Permissão de rede local necessária"
                            !networkStatus.isConnected -> stringResource(R.string.nearby_status_offline)
                            peers.isNotEmpty() -> "${peers.size} com VeloShare aberto na rede"
                            isSweepActive -> "Varrendo a rede Wi-Fi…"
                            otherActiveHosts.isNotEmpty() -> "${otherActiveHosts.size} aparelho(s) ativo(s) no Wi-Fi"
                            else -> discoveryStatus
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = when {
                                !hasLocalNetworkPermission -> "O Android 17 exige permissão de rede local para descobrir aparelhos próximos."
                                isSweepActive -> "Procurando aparelhos com VeloShare e outros dispositivos ativos (~3s)…"
                                else -> "Busca rápida no Wi-Fi • Qualidade original"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        if (Build.VERSION.SDK_INT >= 37 && !hasLocalNetworkPermission) {
                            Spacer(Modifier.height(10.dp))
                            Button(
                                onClick = {
                                    localNetPermLauncher.launch(NetworkUtils.PERMISSION_ACCESS_LOCAL_NETWORK)
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("grant_local_network_button")
                            ) {
                                Text("Permitir busca na rede local")
                            }
                        } else if (!isSweepActive && isVisible && hasLocalNetworkPermission && networkStatus.isConnected) {
                            Spacer(Modifier.height(10.dp))
                            FilledTonalButton(
                                onClick = onRescan,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("radar_rescan_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Buscar novamente", maxLines = 1)
                            }
                        }
                    }
                }
            }

            // Clear Send & Connection Modes: Wi-Fi, Bluetooth / Apps, QR Code & Invite
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Como enviar ou conectar",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = if (wifiDirectState.isConnected) "P2P ativo"
                                else if (bleActive) "Radar BLE ligado"
                                else "Escolha um modo",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (bleActive || wifiDirectState.isConnected)
                                    MaterialTheme.colorScheme.secondary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }

                        // 3 crystal-clear primary actions
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = wifiDirectState.isDiscovering || wifiDirectState.isConnected,
                                onClick = {
                                    if (wifiDirectState.isDiscovering || wifiDirectState.isConnected) {
                                        onToggleWifiDirect()
                                    } else {
                                        val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES)
                                        } else {
                                            arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION)
                                        }
                                        p2pPermLauncher.launch(perms)
                                    }
                                },
                                leadingIcon = {
                                    Icon(VeloIcons.WifiTethering, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                label = { Text("Wi-Fi P2P", maxLines = 1) },
                                modifier = Modifier
                                    .weight(1.1f)
                                    .testTag("toggle_wifidirect_chip")
                            )
                            FilterChip(
                                selected = bleActive,
                                onClick = {
                                    if (bleActive) {
                                        onToggleBle()
                                    } else {
                                        val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                            arrayOf(
                                                Manifest.permission.BLUETOOTH_SCAN,
                                                Manifest.permission.BLUETOOTH_ADVERTISE,
                                                Manifest.permission.BLUETOOTH_CONNECT
                                            )
                                        } else {
                                            arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION)
                                        }
                                        blePermLauncher.launch(perms)
                                    }
                                },
                                leadingIcon = {
                                    Icon(VeloIcons.Bluetooth, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                label = { Text("Bluetooth", maxLines = 1) },
                                modifier = Modifier
                                    .weight(1.05f)
                                    .testTag("toggle_ble_chip")
                            )
                            FilterChip(
                                selected = false,
                                onClick = onShareAppApk,
                                leadingIcon = {
                                    Icon(VeloIcons.Android, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                label = { Text("Convite", maxLines = 1) },
                                modifier = Modifier
                                    .weight(0.95f)
                                    .testTag("send_apk_chip")
                            )
                        }

                        OutlinedButton(
                            onClick = { showWifiNetworksDialog = true },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("open_wifi_networks_button")
                        ) {
                            Icon(VeloIcons.Wifi, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.nearby_switch_wifi), maxLines = 1)
                        }

                        Text(
                            text = "• Redes Wi-Fi: lista todas as redes próximas (2.4 / 5 / 6 GHz) para conferir ou trocar.\n• Wi-Fi P2P: ligação direta sem roteador entre dois Android.\n• Bluetooth: ativa o radar BLE (arquivos saem via \"Bluetooth / Apps\").\n• Convite: envia Link leve (0 MB, navegador) ou o App Cofre.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (bleActive) {
                            Text(
                                text = "Status BLE: $bleStatus",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        if ((wifiDirectState.isDiscovering || wifiDirectState.statusMessage != "Desativado") && !wifiDirectState.isConnected) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = wifiDirectState.statusMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (wifiDirectState.isDiscovering) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                                    modifier = Modifier.weight(1f)
                                )
                                if (wifiDirectState.isDiscovering) {
                                    TextButton(onClick = onCreateWifiDirectGroup) {
                                        Text("Criar grupo")
                                    }
                                }
                            }
                        }

                        if (wifiDirectState.isConnected && wifiDirectState.groupOwnerIp.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer
                            ) {
                                Text(
                                    text = "Wi-Fi P2P ativo sem roteador • Host ${wifiDirectState.groupOwnerIp}",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }

                        if (bleSignals.isNotEmpty()) {
                            Text(
                                text = "Sinais BLE próximos: ${bleSignals.joinToString { "${it.name} (${it.proximityLabel})" }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        wifiDirectState.peers.forEach { p2p ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onConnectWifiDirectPeer(p2p.deviceAddress, p2p.deviceName) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = p2p.deviceName,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "Conectar P2P",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Zero-permission Action Pickers
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            photoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                            )
                        },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(54.dp)
                            .testTag("pick_media_button")
                    ) {
                        Icon(
                            imageVector = VeloIcons.PhotoLibrary,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.nearby_pick_media),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    FilledTonalButton(
                        onClick = { docPicker.launch(arrayOf("*/*")) },
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(54.dp)
                            .testTag("pick_files_button")
                    ) {
                        Icon(
                            imageVector = VeloIcons.FolderOpen,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Arquivos",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Selected Files Queue Card
            item {
                AnimatedVisibility(visible = selectedFiles.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = stringResource(R.string.nearby_send_ready),
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.nearby_selected_count,
                                            selectedFiles.size,
                                            FormatUtils.formatBytes(totalSelectedBytes)
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                TextButton(onClick = onClearFiles) {
                                    Text(stringResource(R.string.nearby_clear_selection))
                                }
                            }

                            selectedFiles.take(4).forEach { file ->
                                SelectedFileRow(
                                    file = file,
                                    onRemove = { onRemoveFile(file.id) }
                                )
                            }
                            if (selectedFiles.size > 4) {
                                Text(
                                    text = "+ ${selectedFiles.size - 4} arquivo(s) adicionais",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 6.dp)
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = onQuickQrSend,
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.secondary,
                                        contentColor = MaterialTheme.colorScheme.onSecondary
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(50.dp)
                                        .testTag("send_via_qr_button")
                                ) {
                                    Icon(
                                        imageVector = VeloIcons.QrCode2,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "QR / Link",
                                        maxLines = 1,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                FilledTonalButton(
                                    onClick = onShareSelectedFiles,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1.15f)
                                        .height(50.dp)
                                        .testTag("send_via_bluetooth_apps_button")
                                ) {
                                    Icon(
                                        imageVector = VeloIcons.Bluetooth,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "Bluetooth / Apps",
                                        maxLines = 1,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Nearby Peers List OR Honest Empty State
            if (peers.isNotEmpty()) {
                item {
                    Text(
                        text = "Dispositivos detectados",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                items(peers, key = { it.id }) { peer ->
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSendToPeer(peer) }
                            .testTag("peer_card_${peer.id}")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (peer.platform.contains("Win", true) ||
                                            peer.platform.contains("Mac", true)
                                        ) VeloIcons.Laptop else VeloIcons.Smartphone,
                                        contentDescription = stringResource(R.string.cd_device_avatar),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = peer.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${peer.platform} • ${peer.host}:${peer.port}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { onRequestVaultAccess(peer) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("request_vault_${peer.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Lock,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Acessar (PIN)", maxLines = 1)
                                }
                                FilledTonalButton(
                                    onClick = { onSendToPeer(peer) },
                                    enabled = selectedFiles.isNotEmpty(),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Send,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Enviar", maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }

            if (otherActiveHosts.isNotEmpty()) {
                item {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.padding(top = 8.dp)
                    ) {
                        Text(
                            text = "Outros aparelhos ativos neste Wi-Fi (${otherActiveHosts.size})",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Conectados na mesma rede, mas sem o VeloShare aberto agora. Por privacidade, o Android não exibe o modelo deles — abra o app lá ou envie o convite.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                items(otherActiveHosts, key = { "host_${it.ip}" }) { host ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("active_host_card_${host.ip}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = VeloIcons.Smartphone,
                                    contentDescription = stringResource(R.string.cd_device_avatar),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = host.hostName.ifBlank { "Aparelho ativo" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = host.ip,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                            OutlinedButton(
                                onClick = onShareAppApk,
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("invite_host_${host.ip}")
                            ) {
                                Text("Convite", maxLines = 1)
                            }
                        }
                    }
                }
            }

            if (peers.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (isVisible) VeloIcons.QrCode2 else VeloIcons.VisibilityOff,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Text(
                                    text = if (isVisible) stringResource(R.string.nearby_empty_title)
                                    else "Modo privado ativo",
                                    style = MaterialTheme.typography.titleSmall
                                )
                            }
                            val subnetLabel = if (networkStatus.isConnected && networkStatus.ipAddress.contains(".")) {
                                "${networkStatus.ipAddress.substringBeforeLast(".")}.x"
                            } else null
                            Text(
                                text = when {
                                    !isVisible -> "Ative \"Todos próximos\" para aparecer na busca dos outros aparelhos da rede."
                                    subnetLabel != null -> stringResource(R.string.nearby_empty_desc_subnet, subnetLabel)
                                    else -> stringResource(R.string.nearby_empty_desc_offline)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = { showWifiNetworksDialog = true },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("empty_wifi_settings_cta")
                            ) {
                                Icon(
                                    imageVector = VeloIcons.Wifi,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.nearby_switch_wifi), maxLines = 1)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onQuickQrSend,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("empty_qr_cta")
                                ) {
                                    Icon(
                                        imageVector = VeloIcons.QrCode2,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("QR Code", maxLines = 1)
                                }
                                FilledTonalButton(
                                    onClick = onOpenVault,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("empty_vault_cta")
                                ) {
                                    Icon(
                                        imageVector = VeloIcons.FolderShared,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Cofre PIN", maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showWifiNetworksDialog) {
        WifiNetworksDialog(
            onDismiss = { showWifiNetworksDialog = false },
            onReturnedFromSettings = onRescan
        )
    }
}

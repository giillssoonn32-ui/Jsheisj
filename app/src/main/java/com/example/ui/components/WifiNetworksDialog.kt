package com.example.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.core.WifiNetworkItem
import com.example.core.WifiNetworksScanner
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VeloIcons

@Composable
fun WifiNetworksDialog(
    onDismiss: () -> Unit,
    onReturnedFromSettings: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var snapshot by remember { mutableStateOf(WifiNetworksScanner.readSnapshot(context)) }
    var leftForSettings by remember { mutableStateOf(false) }

    fun refreshScan() {
        val perm = WifiNetworksScanner.hasScanPermission(context)
        val loc = WifiNetworksScanner.isLocationEnabled(context)
        if (perm && loc) {
            val started = WifiNetworksScanner.triggerScan(context)
            snapshot = WifiNetworksScanner.readSnapshot(
                context = context,
                isScanning = started,
                customStatus = if (!started) {
                    "Mostrando redes recentes (o Android limitou nova varredura imediata)."
                } else null
            )
        } else {
            snapshot = WifiNetworksScanner.readSnapshot(context)
        }
    }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshScan()
    }

    DisposableEffect(context, lifecycleOwner) {
        val receiver = WifiNetworksScanner.registerResultsReceiver(context) { updated ->
            snapshot = WifiNetworksScanner.readSnapshot(
                context = context,
                isScanning = false,
                customStatus = if (!updated && snapshot.networks.isNotEmpty()) {
                    "Mostrando últimas ${snapshot.networks.size} rede(s) detectadas pelo Android"
                } else null
            )
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (leftForSettings) {
                    leftForSettings = false
                    onReturnedFromSettings()
                }
                refreshScan()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(Unit) {
        refreshScan()
    }

    LaunchedEffect(snapshot.isScanning) {
        if (snapshot.isScanning) {
            kotlinx.coroutines.delay(6_000L)
            if (snapshot.isScanning) {
                val updated = WifiNetworksScanner.readSnapshot(context, isScanning = false)
                snapshot = if (updated.networks.isNotEmpty()) {
                    updated
                } else {
                    updated.copy(
                        statusMessage = "Busca finalizada. Toque em 'Abrir ajustes Wi-Fi completos' se alguma rede não apareceu."
                    )
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = VeloIcons.Wifi,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp)
            )
        },
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Redes Wi-Fi próximas",
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { refreshScan() },
                    modifier = Modifier.testTag("wifi_dialog_refresh")
                ) {
                    if (snapshot.isScanning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Atualizar redes Wi-Fi",
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = snapshot.statusMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                when {
                    !snapshot.hasPermission -> {
                        Button(
                            onClick = {
                                permLauncher.launch(WifiNetworksScanner.requiredPermissions())
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("wifi_dialog_grant_permission")
                        ) {
                            Icon(Icons.Rounded.LocationOn, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Permitir listar redes Wi-Fi")
                        }
                    }

                    !snapshot.isLocationEnabled -> {
                        Button(
                            onClick = {
                                leftForSettings = true
                                WifiNetworksScanner.openLocationSettings(context)
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("wifi_dialog_enable_location")
                        ) {
                            Icon(Icons.Rounded.LocationOn, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Ativar Localização")
                        }
                    }

                    snapshot.networks.isNotEmpty() -> {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 280.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(snapshot.networks, key = { "${it.ssid}_${it.bssid}" }) { net ->
                                WifiNetworkRow(
                                    item = net,
                                    onClick = {
                                        leftForSettings = true
                                        WifiNetworksScanner.openFullWifiSettings(context)
                                    }
                                )
                            }
                        }
                    }
                }

                FilledTonalButton(
                    onClick = {
                        leftForSettings = true
                        WifiNetworksScanner.openFullWifiSettings(context)
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("wifi_dialog_open_settings")
                ) {
                    Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Abrir ajustes Wi-Fi completos")
                }

                Text(
                    text = "Toque em uma rede para abrir a tela completa do Android e informar a senha com segurança.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Fechar")
            }
        }
    )
}

@Composable
private fun WifiNetworkRow(
    item: WifiNetworkItem,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (item.isConnected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        border = BorderStroke(
            1.dp,
            if (item.isConnected) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
            else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (item.isSecured) VeloIcons.WifiLock else VeloIcons.Wifi,
                    contentDescription = null,
                    tint = if (item.isConnected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = item.ssid,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (item.isConnected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (item.isConnected) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Conectada",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                val details = listOfNotNull(
                    item.bandLabel.takeIf { it.isNotBlank() },
                    item.securityLabel,
                    "${item.rssi} dBm"
                ).joinToString(" • ")
                Text(
                    text = if (item.isConnected) "Conectada • $details" else details,
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (item.isConnected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

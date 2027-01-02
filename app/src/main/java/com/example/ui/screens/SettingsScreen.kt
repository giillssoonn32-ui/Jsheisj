package com.example.ui.screens

import com.example.ui.theme.VeloIcons

import android.os.Build
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.UninstallHelper
import com.example.data.DeviceSettings
import com.example.data.NetworkStatus
import com.example.data.VisibilityMode
import com.example.data.WifiDirectState
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun SettingsScreen(
    settings: DeviceSettings,
    networkStatus: NetworkStatus,
    bleStatus: String,
    wifiDirectState: WifiDirectState,
    onUpdateDeviceName: (String) -> Unit,
    onUpdateVisibility: (VisibilityMode) -> Unit,
    onUpdateVerifySha256: (Boolean) -> Unit,
    onUpdateRequirePin: (Boolean) -> Unit,
    onUpdateRequireApprovalForVault: (Boolean) -> Unit,
    onUpdateVaultDefaultExpiry: (Int) -> Unit,
    onUpdateDefaultExpiry: (Int) -> Unit,
    onUpdateDarkTheme: (Boolean) -> Unit,
    onEnableSecondaryTempMode: () -> Unit,
    onDisableSecondaryTempMode: () -> Unit,
    onUninstallApp: () -> Unit,
    onClearHistory: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showNameDialog by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }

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
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("settings_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Voltar"
                        )
                    }
                    Text(
                        text = stringResource(R.string.settings_title),
                        style = MaterialTheme.typography.headlineMedium
                    )
                }
            }

            // Device Identity Card
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 14.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = VeloIcons.Smartphone,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(26.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_device_name),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = settings.deviceName,
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        IconButton(
                            onClick = { showNameDialog = true },
                            modifier = Modifier.testTag("edit_device_name_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = "Editar nome do dispositivo",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            // Visibility Selector
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.settings_visibility),
                            style = MaterialTheme.typography.titleSmall
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            VisibilityMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = settings.visibility == mode,
                                    onClick = { onUpdateVisibility(mode) },
                                    label = { Text(mode.shortLabel, maxLines = 1) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            // Security & Preferences
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SettingSwitchRow(
                            icon = VeloIcons.VerifiedUser,
                            title = stringResource(R.string.settings_verify_hash),
                            subtitle = stringResource(R.string.settings_verify_hash_desc),
                            checked = settings.verifySha256,
                            onCheckedChange = onUpdateVerifySha256,
                            tag = "toggle_sha256"
                        )
                        SettingSwitchRow(
                            icon = VeloIcons.Security,
                            title = "Exigir aceite manual no Cofre",
                            subtitle = "Pede Aceitar/Recusar na tela antes de liberar o PIN de acesso",
                            checked = settings.requireApprovalForVault,
                            onCheckedChange = onUpdateRequireApprovalForVault,
                            tag = "toggle_vault_approval"
                        )
                        SettingSwitchRow(
                            icon = Icons.Rounded.Lock,
                            title = stringResource(R.string.settings_auto_pin),
                            subtitle = stringResource(R.string.settings_auto_pin_desc),
                            checked = settings.requirePinByDefault,
                            onCheckedChange = onUpdateRequirePin,
                            tag = "toggle_default_pin"
                        )
                        SettingSwitchRow(
                            icon = VeloIcons.DarkMode,
                            title = stringResource(R.string.settings_dark_mode),
                            subtitle = stringResource(R.string.settings_dark_mode_desc),
                            checked = settings.darkTheme,
                            onCheckedChange = onUpdateDarkTheme,
                            tag = "toggle_dark_mode"
                        )
                    }
                }
            }

            // Vault Default Expiry
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Duração padrão do acesso ao Cofre",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(60 to "1h", 1440 to "24h", 43200 to "30d", 0 to "Fixo").forEach { (mins, label) ->
                                FilterChip(
                                    selected = settings.vaultDefaultExpiryMinutes == mins,
                                    onClick = { onUpdateVaultDefaultExpiry(mins) },
                                    label = { Text(label, maxLines = 1) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            // Secondary Phone Temporary Mode (30 days)
            item {
                val daysLeft = UninstallHelper.daysRemaining(settings.secondaryTempExpiresAtMs)
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SettingSwitchRow(
                            icon = VeloIcons.HourglassTop,
                            title = "Modo temporário (30 dias)",
                            subtitle = if (settings.secondaryTempModeEnabled) {
                                if (daysLeft > 0) "Ativo • expira em $daysLeft dia(s)"
                                else "Prazo encerrado • pronto para desinstalar"
                            } else {
                                "Ideal para celulares secundários: revoga pastas e pede desinstalação em 30 dias"
                            },
                            checked = settings.secondaryTempModeEnabled,
                            onCheckedChange = { checked ->
                                if (checked) onEnableSecondaryTempMode() else onDisableSecondaryTempMode()
                            },
                            tag = "toggle_secondary_temp_mode"
                        )
                        Text(
                            text = "Por segurança, o Android não permite desinstalar em segredo; ao vencer os 30 dias, o app revoga todos os acessos e abre a tela de confirmação.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (settings.secondaryTempModeEnabled) {
                            OutlinedButton(
                                onClick = onUninstallApp,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("settings_uninstall_now_button")
                            ) {
                                Text(
                                    text = "Desinstalar VeloShare agora",
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }

            // Default Expiry
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.settings_default_expiry),
                            style = MaterialTheme.typography.titleSmall
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(15 to "15m", 60 to "1h", 360 to "6h", 1440 to "24h").forEach { (mins, label) ->
                                FilterChip(
                                    selected = settings.defaultExpiryMinutes == mins,
                                    onClick = { onUpdateDefaultExpiry(mins) },
                                    label = { Text(label, maxLines = 1) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            // Real Network Diagnostics Card
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = VeloIcons.Router,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = stringResource(R.string.settings_diagnostics),
                                style = MaterialTheme.typography.titleSmall
                            )
                        }
                        DiagRow("Endereço IPv4", networkStatus.ipAddress.ifBlank { "Offline" })
                        DiagRow("Interface ativa", networkStatus.interfaceName.ifBlank { "-" })
                        DiagRow("Porta HTTP local", if (networkStatus.serverPort > 0) "${networkStatus.serverPort}" else "Inativa")
                        DiagRow("Servidor embutido", if (networkStatus.isServerRunning) "Ativo" else "Parado")
                        DiagRow("Anúncio NSD/mDNS", if (networkStatus.isAdvertising) "Transmitindo" else "Pausado")
                        DiagRow("Descoberta NSD", if (networkStatus.isDiscovering) "Ativa" else "Inativa")
                        DiagRow("Radar BLE (opcional)", if (bleStatus == "Desativado") "Em espera (opcional)" else bleStatus)
                        DiagRow("Wi-Fi Direct (opcional)", if (wifiDirectState.statusMessage == "Desativado") "Em espera (opcional)" else wifiDirectState.statusMessage)
                        DiagRow("Host P2P", wifiDirectState.groupOwnerIp.ifBlank { "-" })
                        DiagRow("Android SDK", "API ${Build.VERSION.SDK_INT} (${Build.VERSION.RELEASE})")
                        Text(
                            text = "Com Servidor embutido e NSD ativos no Wi-Fi, o app já está 100% pronto. BLE e Wi-Fi Direct ficam em espera para economizar bateria e só são usados se você ativar na aba Próximos.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            }

            // Clear History
            item {
                OutlinedButton(
                    onClick = { showClearDialog = true },
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("clear_history_button")
                ) {
                    Icon(
                        imageVector = VeloIcons.DeleteForever,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.settings_clear_history),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }

    if (showNameDialog) {
        var draft by remember(settings.deviceName) { mutableStateOf(settings.deviceName) }
        AlertDialog(
            onDismissRequest = { showNameDialog = false },
            title = { Text(stringResource(R.string.settings_device_name)) },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { if (it.length <= 32) draft = it },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onUpdateDeviceName(draft)
                        showNameDialog = false
                    }
                ) {
                    Text(stringResource(R.string.settings_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showNameDialog = false }) {
                    Text(stringResource(R.string.settings_cancel))
                }
            }
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text(stringResource(R.string.settings_clear_history)) },
            text = { Text(stringResource(R.string.settings_clear_history_confirm)) },
            confirmButton = {
                Button(
                    onClick = {
                        onClearHistory()
                        showClearDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text(stringResource(R.string.settings_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text(stringResource(R.string.settings_cancel))
                }
            }
        )
    }
}

@Composable
private fun SettingSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag)
        )
    }
}

@Composable
private fun DiagRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            fontFamily = JetBrainsMonoFontFamily,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f)
        )
    }
}

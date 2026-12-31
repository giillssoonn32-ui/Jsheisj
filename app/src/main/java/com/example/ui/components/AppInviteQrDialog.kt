package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.FormatUtils
import com.example.data.ApkShareSession
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VeloIcons

@Composable
fun AppInviteQrDialog(
    session: ApkShareSession,
    qrBitmap: Bitmap?,
    lightUrl: String,
    lightQrBitmap: Bitmap?,
    onCopyLink: () -> Unit,
    onShareLink: () -> Unit,
    onCopyLightLink: () -> Unit,
    onShareLightLink: () -> Unit,
    onShareApkFile: () -> Unit,
    onCloseKeepAlive: () -> Unit,
    onRevokeSession: () -> Unit
) {
    // 0 = App Cofre (APK direto — mais confiável, funciona via Quick Share/WhatsApp mesmo sem Wi-Fi!)
    // 1 = Link navegador (0 MB, para enviar arquivos sem instalar app)
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val isApkMode = selectedTab == 0
    val activeUrl = if (isApkMode) session.url else lightUrl
    val activeQr = if (isApkMode) qrBitmap else lightQrBitmap
    val hasValidLanIp = activeUrl.startsWith("http://") &&
        !activeUrl.contains("127.0.0.1") &&
        !activeUrl.contains("://:")

    AlertDialog(
        onDismissRequest = onCloseKeepAlive,
        icon = {
            Icon(
                imageVector = if (isApkMode) VeloIcons.Android else VeloIcons.Link,
                contentDescription = null,
                tint = if (isApkMode) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(30.dp)
            )
        },
        title = {
            Text(
                text = if (isApkMode) "Enviar app (1 toque para instalar)" else "Link no navegador (0 MB)",
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = isApkMode,
                        onClick = { selectedTab = 0 },
                        label = { Text("Enviar APK", maxLines = 1) },
                        leadingIcon = {
                            Icon(VeloIcons.Android, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.secondary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("invite_mode_apk_tab")
                    )
                    FilterChip(
                        selected = !isApkMode,
                        onClick = { selectedTab = 1 },
                        label = { Text("Link web (0 MB)", maxLines = 1) },
                        leadingIcon = {
                            Icon(VeloIcons.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("invite_mode_light_tab")
                    )
                }

                if (isApkMode) {
                    // Most reliable path: direct APK file via Quick Share / WhatsApp / Telegram (no IP/browser failures!)
                    Button(
                        onClick = onShareApkFile,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("share_apk_file_button")
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Enviar VeloShare.apk (Quick Share / Apps)")
                    }
                    Text(
                        text = "Mais fácil e sem erro de link: envia o arquivo (${FormatUtils.formatBytes(session.apkSizeBytes)}) direto — mesmo sem Wi-Fi. No outro celular, toque no arquivo para instalar em 1 toque.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                } else {
                    Text(
                        text = "Abre direto no navegador (sem instalar app) para enviar arquivos e pastas inteiras pelo mesmo Wi-Fi.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }

                if (!hasValidLanIp) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (isApkMode) {
                                "Sem Wi-Fi local agora — use o botão azul acima (Quick Share / WhatsApp). O QR Code e o link só funcionam quando ambos estiverem no mesmo Wi-Fi."
                            } else {
                                "Sem Wi-Fi detectado! Conecte os dois celulares na mesma rede Wi-Fi (ou ative o Roteador Wi-Fi de um deles) — dados móveis (4G/5G) não funcionam para este link."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Wi-Fi local pronto • O outro celular precisa estar no mesmo Wi-Fi para abrir o link/QR.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = Color.White,
                        modifier = Modifier.size(172.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(10.dp)) {
                            if (activeQr != null) {
                                Image(
                                    bitmap = activeQr.asImageBitmap(),
                                    contentDescription = if (isApkMode) "QR Code para baixar VeloShare.apk" else "QR Code do link leve",
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Icon(
                                    imageVector = VeloIcons.QrCode2,
                                    contentDescription = null,
                                    tint = Color(0xFF0B0F17),
                                    modifier = Modifier.size(84.dp)
                                )
                            }
                        }
                    }

                    if (!session.pin.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Lock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "PIN: ${session.pin}",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = activeUrl,
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                }

                if (isApkMode) {
                    Text(
                        text = "${FormatUtils.formatBytes(session.apkSizeBytes)} • SHA-256 ${session.sha256Prefix} • ${session.downloadCount} download(s)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        textAlign = TextAlign.Center
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onShareLink,
                            enabled = hasValidLanIp,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("share_apk_link_button")
                        ) {
                            Icon(VeloIcons.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Link Wi-Fi", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onCopyLink,
                            enabled = hasValidLanIp,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("copy_apk_link_button")
                        ) {
                            Icon(VeloIcons.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Copiar", maxLines = 1)
                        }
                    }
                    Text(
                        text = "O link continua ativo por 30 min mesmo se você fechar esta janela. Bluetooth comum bloqueia .apk — prefira Quick Share ou WhatsApp.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                } else {
                    Button(
                        onClick = onShareLightLink,
                        enabled = hasValidLanIp,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("share_light_link_button")
                    ) {
                        Icon(VeloIcons.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Enviar link web (WhatsApp / Bluetooth)")
                    }
                    OutlinedButton(
                        onClick = onCopyLightLink,
                        enabled = hasValidLanIp,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("copy_light_link_button")
                    ) {
                        Icon(VeloIcons.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Copiar link web")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onCloseKeepAlive) {
                Text("Fechar (manter ativo)")
            }
        },
        dismissButton = {
            TextButton(onClick = onRevokeSession) {
                Text("Encerrar link", color = MaterialTheme.colorScheme.error)
            }
        }
    )
}

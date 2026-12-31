package com.example.ui.components

import com.example.ui.theme.VeloIcons

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.AccessRequestStatus
import com.example.data.OutgoingAccessRequest
import com.example.data.PendingIncomingAccessRequest
import com.example.data.VaultAccessMode
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun IncomingAccessRequestDialog(
    request: PendingIncomingAccessRequest,
    authorizedFolderCount: Int,
    onAuthorizeFolder: (android.net.Uri) -> Unit,
    onApprove: (VaultAccessMode) -> Unit,
    onReject: () -> Unit
) {
    var selectedMode by remember(request.requestId) { mutableStateOf(request.requestedMode) }
    val alreadyApproved = request.status == AccessRequestStatus.APPROVED_AWAITING_PIN
    val folderPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree(),
        onResult = { uri -> if (uri != null) onAuthorizeFolder(uri) }
    )

    AlertDialog(
        onDismissRequest = { /* Force explicit accept or reject decision */ },
        icon = {
            Icon(
                imageVector = VeloIcons.Security,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(30.dp)
            )
        },
        title = {
            Text(
                text = if (alreadyApproved) "Informe este PIN ao outro celular"
                else "Pedido de acesso ao Cofre",
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = VeloIcons.Smartphone,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column {
                            Text(
                                text = request.requesterName,
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "${request.requesterHost}:${request.requesterPort}",
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Clear inline folder status & 1-tap picker so secondary phone never approves an empty vault by accident
                if (authorizedFolderCount == 0) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "Nenhuma pasta liberada ainda!",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "Escolha pelo menos uma pasta (ex.: DCIM, Fotos ou Downloads) para o outro celular conseguir visualizar os arquivos.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.9f),
                                textAlign = TextAlign.Center
                            )
                            OutlinedButton(
                                onClick = { folderPicker.launch(null) },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("incoming_dialog_pick_folder")
                            ) {
                                Icon(
                                    imageVector = VeloIcons.CreateNewFolder,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Liberar pasta agora")
                            }
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "$authorizedFolderCount pasta(s)/arquivo(s) pronto(s) para acesso",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { folderPicker.launch(null) }) {
                                Text("Mais")
                            }
                        }
                    }
                }

                if (!alreadyApproved) {
                    Text(
                        text = "Escolha o nível de permissão antes de aceitar. Somente as pastas autorizadas no seu Cofre ficarão visíveis.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        VaultAccessMode.entries.forEach { mode ->
                            FilterChip(
                                selected = selectedMode == mode,
                                onClick = { selectedMode = mode },
                                label = { Text(mode.shortLabel, maxLines = 1) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // Prominent Generated 4-Digit PIN Card
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.65f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(vertical = 14.dp, horizontal = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "PIN DE CONFIRMAÇÃO",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = request.generatedPin,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 34.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 8.sp,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.testTag("incoming_access_pin")
                        )
                    }
                }

                if (alreadyApproved) {
                    Text(
                        text = "Aceite registrado! Aguardando ${request.requesterName} digitar o PIN acima.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary,
                        textAlign = TextAlign.Center
                    )
                }
            }
        },
        confirmButton = {
            if (!alreadyApproved) {
                Button(
                    onClick = { onApprove(selectedMode) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary
                    ),
                    modifier = Modifier.testTag("approve_access_button")
                ) {
                    Text("Aceitar e liberar")
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onReject,
                modifier = Modifier.testTag("reject_access_button")
            ) {
                Text(
                    text = if (alreadyApproved) "Cancelar" else "Recusar",
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    )
}

@Composable
fun OutgoingPinVerificationDialog(
    request: OutgoingAccessRequest,
    onSubmitPin: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var pinInput by remember(request.requestId) { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            when (request.status) {
                AccessRequestStatus.PENDING_OWNER_APPROVAL -> {
                    Icon(
                        imageVector = VeloIcons.HourglassTop,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(30.dp)
                    )
                }
                AccessRequestStatus.APPROVED_AWAITING_PIN -> {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(30.dp)
                    )
                }
                else -> {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
        },
        title = {
            Text(
                text = when (request.status) {
                    AccessRequestStatus.PENDING_OWNER_APPROVAL -> "Aguardando aceite…"
                    AccessRequestStatus.APPROVED_AWAITING_PIN -> "Digite o PIN de ${request.peerName}"
                    AccessRequestStatus.REJECTED -> "Acesso recusado"
                    AccessRequestStatus.EXPIRED -> "Pedido expirado"
                    AccessRequestStatus.VERIFIED -> "Conectado!"
                },
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = when (request.status) {
                        AccessRequestStatus.PENDING_OWNER_APPROVAL ->
                            "Peça para a pessoa em ${request.peerName} tocar em \"Aceitar e liberar\" na tela."
                        AccessRequestStatus.APPROVED_AWAITING_PIN ->
                            "O acesso foi aceito! Digite o PIN de 4 dígitos exibido na tela de ${request.peerName}."
                        AccessRequestStatus.REJECTED ->
                            request.errorMessage ?: "O outro dispositivo recusou a solicitação de acesso."
                        AccessRequestStatus.EXPIRED ->
                            request.errorMessage ?: "O tempo limite terminou. Tente pedir acesso novamente."
                        AccessRequestStatus.VERIFIED -> "Abrindo cofre autorizado…"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                if (request.status == AccessRequestStatus.PENDING_OWNER_APPROVAL) {
                    Box(
                        modifier = Modifier
                            .padding(vertical = 8.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .padding(horizontal = 18.dp, vertical = 12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                            Text(
                                text = "Verificando aceite em tempo real…",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }

                if (request.status == AccessRequestStatus.APPROVED_AWAITING_PIN) {
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { raw ->
                            val digits = raw.filter { it.isDigit() }.take(4)
                            pinInput = digits
                        },
                        placeholder = { Text("0000", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        textStyle = MaterialTheme.typography.headlineMedium.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            letterSpacing = 8.sp,
                            textAlign = TextAlign.Center
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("outgoing_pin_input")
                    )
                    if (!request.errorMessage.isNullOrBlank()) {
                        Text(
                            text = request.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (request.status == AccessRequestStatus.APPROVED_AWAITING_PIN) {
                Button(
                    onClick = { onSubmitPin(pinInput) },
                    enabled = pinInput.length == 4 && !request.isSubmitting,
                    modifier = Modifier.testTag("submit_pin_button")
                ) {
                    if (request.isSubmitting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text("Confirmar PIN")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Fechar")
            }
        }
    )
}

@Composable
fun ManualConnectDialog(
    onConnect: (host: String, port: Int, mode: VaultAccessMode) -> Unit,
    onDismiss: () -> Unit
) {
    var ip by remember { mutableStateOf("") }
    var portText by remember { mutableStateOf("8765") }
    var mode by remember { mutableStateOf(VaultAccessMode.READ_ONLY) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Conectar a celular por IP") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Digite o IP e a porta mostrados no topo da tela do outro celular com VeloShare aberto.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = ip,
                    onValueChange = { ip = it.trim() },
                    label = { Text("Endereço IP (ex.: 192.168.0.15)") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manual_ip_input")
                )
                OutlinedTextField(
                    value = portText,
                    onValueChange = { portText = it.filter { c -> c.isDigit() }.take(5) },
                    label = { Text("Porta") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VaultAccessMode.entries.forEach { m ->
                        FilterChip(
                            selected = mode == m,
                            onClick = { mode = m },
                            label = { Text(m.shortLabel, maxLines = 1) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val port = portText.toIntOrNull() ?: 8765
                    onConnect(ip, port, mode)
                },
                enabled = ip.isNotBlank(),
                modifier = Modifier.testTag("manual_connect_submit")
            ) {
                Text("Pedir acesso (PIN)")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}

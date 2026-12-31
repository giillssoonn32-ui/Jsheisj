package com.example.ui.screens

import com.example.ui.theme.VeloIcons

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.FormatUtils
import com.example.data.AuthorizedVaultItem
import com.example.data.NearbyPeer
import com.example.data.PendingIncomingAccessRequest
import com.example.data.RemoteVaultBrowserState
import com.example.data.TrustedPeerEntity
import com.example.data.VaultAccessMode
import com.example.data.VaultRootEntity
import com.example.ui.components.ManualConnectDialog
import com.example.ui.components.iconForCategory
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun VaultScreen(
    vaultRoots: List<VaultRootEntity>,
    trustedPeers: List<TrustedPeerEntity>,
    nearbyPeers: List<NearbyPeer>,
    incomingRequests: List<PendingIncomingAccessRequest>,
    remoteBrowser: RemoteVaultBrowserState?,
    onAuthorizeFolder: (Uri) -> Unit,
    onAuthorizeFiles: (List<Uri>) -> Unit,
    onRemoveVaultRoot: (Long) -> Unit,
    onRequestAccessToPeer: (NearbyPeer, VaultAccessMode) -> Unit,
    onRequestAccessByIp: (String, Int, VaultAccessMode) -> Unit,
    onOpenRemoteVault: (TrustedPeerEntity) -> Unit,
    onRevokeTrustedPeer: (TrustedPeerEntity) -> Unit,
    onRefreshRemoteVault: () -> Unit,
    onPullRemoteFile: (AuthorizedVaultItem) -> Unit,
    onCloseRemoteBrowser: () -> Unit,
    onShareAppInvite: () -> Unit,
    onReviewIncomingRequest: (PendingIncomingAccessRequest) -> Unit,
    modifier: Modifier = Modifier
) {
    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
        onResult = { uri -> if (uri != null) onAuthorizeFolder(uri) }
    )
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
        onResult = { uris -> if (uris.isNotEmpty()) onAuthorizeFiles(uris) }
    )

    var showManualDialog by remember { mutableStateOf(false) }

    if (remoteBrowser != null) {
        BackHandler { onCloseRemoteBrowser() }
        RemoteVaultBrowserView(
            state = remoteBrowser,
            onBack = onCloseRemoteBrowser,
            onRefresh = onRefreshRemoteVault,
            onPullFile = onPullRemoteFile,
            modifier = modifier
        )
        return
    }

    val inboundPeers = trustedPeers.filter { it.direction == "INBOUND_ACCESS" }
    val outboundGrants = trustedPeers.filter { it.direction == "OUTBOUND_GRANT" }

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
            // Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Cofre Bidirecional",
                            style = MaterialTheme.typography.headlineMedium
                        )
                        Text(
                            text = "Acesse e resgate arquivos com aceite e PIN",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onShareAppInvite,
                        modifier = Modifier.testTag("invite_app_button")
                    ) {
                        Icon(
                            imageVector = VeloIcons.PersonAdd,
                            contentDescription = "Convidar outro celular",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Security Guarantee Card
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = VeloIcons.Security,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Protegido por Aceite + PIN",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Nenhum aparelho acessa suas pastas sem sua aprovação explícita e confirmação do PIN de 4 dígitos.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Pending Incoming Access Requests Banner
            if (incomingRequests.isNotEmpty()) {
                items(incomingRequests, key = { it.requestId }) { req ->
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.tertiary),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${req.requesterName} pediu acesso",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = "PIN: ${req.generatedPin}",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                            Button(onClick = { onReviewIncomingRequest(req) }) {
                                Text("Responder")
                            }
                        }
                    }
                }
            }

            // Warning when another device is authorized but no folder has been shared yet!
            if (outboundGrants.isNotEmpty() && vaultRoots.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.tertiary),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Nenhuma pasta liberada para ${outboundGrants.first().peerName}",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Text(
                                text = "O acesso foi aceito, mas você ainda precisa escolher quais pastas ou arquivos este aparelho poderá ver.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                            )
                            Button(
                                onClick = { folderPicker.launch(null) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("warning_authorize_folder_button")
                            ) {
                                Icon(VeloIcons.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Liberar pasta agora")
                            }
                        }
                    }
                }
            }

            // Quick Actions: Connect by IP & Invite Secondary Phone
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { showManualDialog = true },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("connect_by_ip_button")
                    ) {
                        Icon(VeloIcons.Router, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Conectar por IP", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onShareAppInvite,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("share_invite_button")
                    ) {
                        Icon(VeloIcons.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Enviar convite", maxLines = 1)
                    }
                }
            }

            // Connected Remote Vaults (I can browse & pull from them!)
            item {
                Text(
                    text = "Celulares que posso acessar (${inboundPeers.size})",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            if (inboundPeers.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Nenhum cofre remoto conectado ainda",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Com o VeloShare aberto no celular secundário, toque em \"Conectar por IP\" ou peça acesso na lista de dispositivos próximos e confirme o PIN.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(inboundPeers, key = { it.peerKey }) { peer ->
                    TrustedPeerCard(
                        peer = peer,
                        primaryLabel = "Abrir Cofre",
                        onPrimary = { onOpenRemoteVault(peer) },
                        onRevoke = { onRevokeTrustedPeer(peer) }
                    )
                }
            }

            // Nearby Discovered Peers quick pair (exclude already-paired inbound peers)
            val unpairedNearby = nearbyPeers.filter { candidate ->
                inboundPeers.none { paired ->
                    paired.peerId == candidate.id ||
                        (paired.host == candidate.host && paired.port == candidate.port) ||
                        paired.peerName.equals(candidate.name, ignoreCase = true)
                }
            }
            if (unpairedNearby.isNotEmpty()) {
                item {
                    Text(
                        text = "Solicitar acesso na rede",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                items(unpairedNearby, key = { "req_${it.id}" }) { peer ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = VeloIcons.Smartphone,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(peer.name, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "${peer.host}:${peer.port}",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            FilledTonalButton(
                                onClick = { onRequestAccessToPeer(peer, VaultAccessMode.READ_ONLY) }
                            ) {
                                Text("Pedir PIN")
                            }
                        }
                    }
                }
            }

            // Devices authorized to access MY Vault
            if (outboundGrants.isNotEmpty()) {
                item {
                    Text(
                        text = "Quem tem acesso ao meu Cofre (${outboundGrants.size})",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                items(outboundGrants, key = { it.peerKey }) { peer ->
                    TrustedPeerCard(
                        peer = peer,
                        primaryLabel = null,
                        onPrimary = null,
                        onRevoke = { onRevokeTrustedPeer(peer) }
                    )
                }
            }

            // My Authorized Folders & Files (SAF)
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Minhas pastas liberadas (${vaultRoots.size})",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilledTonalButton(
                        onClick = { folderPicker.launch(null) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("authorize_folder_button")
                    ) {
                        Icon(VeloIcons.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Liberar pasta", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { filePicker.launch(arrayOf("*/*")) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("authorize_file_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Liberar arquivo", maxLines = 1)
                    }
                }
            }

            if (vaultRoots.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = VeloIcons.FolderShared,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(28.dp)
                            )
                            Text(
                                text = "Nenhuma pasta liberada ainda. Somente o que você adicionar aqui poderá ser acessado por aparelhos autorizados com aceite + PIN.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(vaultRoots, key = { it.id }) { root ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (root.isFolder) VeloIcons.Folder else VeloIcons.InsertDriveFile,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = root.displayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (root.isFolder) "${root.itemCountHint} item(ns) visíveis"
                                    else "Arquivo avulso autorizado",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = { onRemoveVaultRoot(root.id) },
                                modifier = Modifier.testTag("remove_vault_root_${root.id}")
                            ) {
                                Icon(
                                    imageVector = VeloIcons.DeleteOutline,
                                    contentDescription = "Remover do cofre",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showManualDialog) {
        ManualConnectDialog(
            onConnect = { host, port, mode ->
                showManualDialog = false
                onRequestAccessByIp(host, port, mode)
            },
            onDismiss = { showManualDialog = false }
        )
    }
}

@Composable
private fun TrustedPeerCard(
    peer: TrustedPeerEntity,
    primaryLabel: String?,
    onPrimary: (() -> Unit)?,
    onRevoke: () -> Unit
) {
    val modeLabel = runCatching { VaultAccessMode.valueOf(peer.accessMode).shortLabel }
        .getOrDefault("Leitura")
    val expiryText = FormatUtils.formatExpiryTime(peer.expiresAtMs)

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = VeloIcons.VerifiedUser,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = peer.peerName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "$modeLabel • ${peer.host}:${peer.port}",
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = expiryText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (primaryLabel != null && onPrimary != null) {
                    Button(
                        onClick = onPrimary,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("open_remote_vault_${peer.peerId}")
                    ) {
                        Icon(VeloIcons.FolderShared, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(primaryLabel)
                    }
                }
                OutlinedButton(
                    onClick = onRevoke,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .let { if (primaryLabel == null) it.fillMaxWidth() else it }
                        .height(48.dp)
                        .testTag("revoke_peer_${peer.peerId}")
                ) {
                    Icon(VeloIcons.LinkOff, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Revogar")
                }
            }
        }
    }
}

@Composable
private fun RemoteVaultBrowserView(
    state: RemoteVaultBrowserState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onPullFile: (AuthorizedVaultItem) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Voltar")
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.peerName,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Cofre autorizado • ${state.accessMode.shortLabel} • ${state.host}:${state.port}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Atualizar arquivos")
                    }
                }
            }

            if (state.isLoading) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
            } else if (!state.errorMessage.isNullOrBlank()) {
                val isEmptyHint = state.errorMessage.contains("Nenhuma pasta") ||
                    state.errorMessage.contains("está vazia") ||
                    state.errorMessage.contains("perdeu permissão")
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = if (isEmptyHint) {
                            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f)
                        },
                        border = BorderStroke(
                            1.dp,
                            if (isEmptyHint) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)
                            else MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = if (isEmptyHint) "Falta liberar uma pasta em ${state.peerName}" else "Não foi possível carregar",
                                style = MaterialTheme.typography.titleSmall,
                                color = if (isEmptyHint) MaterialTheme.colorScheme.onTertiaryContainer
                                else MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                text = state.errorMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (isEmptyHint) MaterialTheme.colorScheme.onTertiaryContainer
                                else MaterialTheme.colorScheme.onErrorContainer
                            )
                            if (isEmptyHint && state.errorMessage.contains("Nenhuma pasta")) {
                                Text(
                                    text = "1. No ${state.peerName}, abra a aba Cofre.\n2. Toque em \"Liberar pasta\" (ex.: DCIM, Fotos ou Downloads).\n3. Volte aqui e toque em \"Atualizar agora\".",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.9f)
                                )
                            }
                            OutlinedButton(
                                onClick = onRefresh,
                                modifier = Modifier.height(48.dp)
                            ) {
                                Text(if (isEmptyHint) "Atualizar agora" else "Tentar novamente")
                            }
                        }
                    }
                }
            } else if (state.items.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Nenhuma pasta ou arquivo foi liberado no Cofre de ${state.peerName} ainda.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(20.dp)
                        )
                    }
                }
            } else {
                items(state.items, key = { "${it.entryId}:${it.docId}" }) { item ->
                    val key = "${item.entryId}:${item.docId}"
                    val isDownloading = state.activeDownloads.contains(key)
                    val isSaved = state.completedDownloads.contains(key)
                    val category = FormatUtils.categoryForMime(item.mimeType, item.name)

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = iconForCategory(category),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${item.rootLabel} • ${FormatUtils.formatBytes(item.sizeBytes)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            when {
                                isDownloading -> {
                                    Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                                    }
                                }
                                isSaved -> {
                                    IconButton(onClick = { onPullFile(item) }) {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = "Salvo",
                                            tint = MaterialTheme.colorScheme.secondary
                                        )
                                    }
                                }
                                else -> {
                                    IconButton(onClick = { onPullFile(item) }) {
                                        Icon(
                                            imageVector = VeloIcons.Download,
                                            contentDescription = "Salvar no meu celular",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.example.core.FormatUtils
import com.example.core.StandardFolderPreset
import com.example.core.StandardVaultFolders
import com.example.core.VaultProtocolClient
import com.example.data.AuthorizedVaultItem
import com.example.data.RemoteVaultBrowserState
import com.example.data.VaultRootEntity
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VeloIcons
import kotlinx.coroutines.launch
import java.io.File
import java.net.URLEncoder

private enum class RemoteMediaFilter(val label: String) {
    ALL("Todos"),
    PHOTOS("Fotos"),
    VIDEOS("Vídeos"),
    DOCS("Arquivos")
}

private fun vaultPreviewUrl(state: RemoteVaultBrowserState, item: AuthorizedVaultItem, thumb: Boolean): String {
    val e = URLEncoder.encode(item.entryId, "UTF-8")
    val d = URLEncoder.encode(item.docId, "UTF-8")
    val t = if (thumb) "&thumb=1" else ""
    return "http://${state.host}:${state.port}/api/vault/preview?entryId=$e&docId=$d$t"
}

private fun topFolderName(rootLabel: String): String =
    rootLabel.substringBefore(" / ").trim().ifBlank { "Pasta" }

@Composable
fun QuickFolderPresetsRow(
    vaultRoots: List<VaultRootEntity>,
    onPickPreset: (StandardFolderPreset) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "Atalhos rápidos de pastas:",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StandardVaultFolders.presets.forEach { preset ->
                val granted = StandardVaultFolders.isGranted(vaultRoots, preset)
                FilterChip(
                    selected = granted,
                    onClick = { onPickPreset(preset) },
                    leadingIcon = {
                        Icon(
                            imageVector = if (granted) Icons.Rounded.CheckCircle else VeloIcons.Folder,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text(preset.label, maxLines = 1) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        selectedLeadingIconColor = MaterialTheme.colorScheme.secondary
                    )
                )
            }
        }
    }
}

@Composable
fun RemoteVaultGalleryView(
    state: RemoteVaultBrowserState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onPullFile: (AuthorizedVaultItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var searchQuery by rememberSaveable(state.peerId) { mutableStateOf("") }
    var mediaFilter by rememberSaveable(state.peerId) { mutableStateOf(RemoteMediaFilter.ALL) }
    var selectedFolder by rememberSaveable(state.peerId) { mutableStateOf("") }
    var isGridMode by rememberSaveable(state.peerId) { mutableStateOf(true) }
    var previewItem by remember { mutableStateOf<AuthorizedVaultItem?>(null) }
    var openingExternalName by remember { mutableStateOf<String?>(null) }

    fun openExternally(item: AuthorizedVaultItem) {
        if (openingExternalName != null) return
        openingExternalName = item.name
        scope.launch {
            val result = VaultProtocolClient.fetchVaultFileToCache(
                context = context,
                host = state.host,
                port = state.port,
                token = state.token,
                item = item
            )
            openingExternalName = null
            result.onSuccess { file ->
                val ok = VaultProtocolClient.openFileInExternalApp(
                    context = context,
                    file = file,
                    mimeType = item.mimeType,
                    title = "Abrir ${item.name} com…"
                )
                if (!ok) {
                    Toast.makeText(
                        context,
                        "Nenhum aplicativo encontrado para abrir este arquivo.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }.onFailure { err ->
                Toast.makeText(
                    context,
                    "Não foi possível abrir '${item.name}': ${err.message ?: "erro de conexão"}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val availableFolders = remember(state.items) {
        state.items.map { topFolderName(it.rootLabel) }.distinct().sorted()
    }

    val filteredItems = remember(state.items, searchQuery, mediaFilter, selectedFolder) {
        state.items.filter { item ->
            val matchesQuery = searchQuery.isBlank() ||
                item.name.contains(searchQuery, ignoreCase = true) ||
                item.rootLabel.contains(searchQuery, ignoreCase = true)
            val matchesFolder = selectedFolder.isBlank() ||
                topFolderName(item.rootLabel).equals(selectedFolder, ignoreCase = true)
            val matchesMedia = when (mediaFilter) {
                RemoteMediaFilter.ALL -> true
                RemoteMediaFilter.PHOTOS -> item.mimeType.startsWith("image/")
                RemoteMediaFilter.VIDEOS -> item.mimeType.startsWith("video/")
                RemoteMediaFilter.DOCS -> !item.mimeType.startsWith("image/") && !item.mimeType.startsWith("video/")
            }
            matchesQuery && matchesFolder && matchesMedia
        }
    }

    val imageItems = remember(filteredItems) {
        filteredItems.filter { it.mimeType.startsWith("image/") }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Top bar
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
                        text = "${state.items.size} item(ns) • ${state.accessMode.shortLabel} • ${state.host}:${state.port}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = { isGridMode = !isGridMode },
                    modifier = Modifier.testTag("toggle_remote_view_mode")
                ) {
                    Icon(
                        imageVector = if (isGridMode) VeloIcons.Description else VeloIcons.PhotoLibrary,
                        contentDescription = if (isGridMode) "Mudar para lista" else "Mudar para grade de fotos"
                    )
                }
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Atualizar arquivos")
                }
            }

            if (state.isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            } else if (!state.errorMessage.isNullOrBlank()) {
                val isEmptyHint = state.errorMessage.contains("Nenhuma pasta") ||
                    state.errorMessage.contains("está vazia") ||
                    state.errorMessage.contains("perdeu permissão")
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = if (isEmptyHint) MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
                    else MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f),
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
                                text = "1. No ${state.peerName}, abra a aba Cofre.\n2. Use os atalhos (Câmera, Fotos, Downloads…) para liberar.\n3. Volte aqui e toque em \"Atualizar agora\".",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.9f)
                            )
                        }
                        OutlinedButton(onClick = onRefresh, modifier = Modifier.height(48.dp)) {
                            Text(if (isEmptyHint) "Atualizar agora" else "Tentar novamente")
                        }
                    }
                }
            } else if (state.items.isEmpty()) {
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
            } else {
                // Search field
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Buscar foto, vídeo ou documento…") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotBlank()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Limpar busca")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("remote_vault_search")
                )

                // Media type filter chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    RemoteMediaFilter.entries.forEach { filter ->
                        FilterChip(
                            selected = mediaFilter == filter,
                            onClick = { mediaFilter = filter },
                            label = { Text(filter.label, maxLines = 1) }
                        )
                    }
                }

                // Folder filter chips (only when >1 folder)
                if (availableFolders.size > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = selectedFolder.isBlank(),
                            onClick = { selectedFolder = "" },
                            leadingIcon = {
                                Icon(VeloIcons.Folder, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            label = { Text("Todas pastas", maxLines = 1) }
                        )
                        availableFolders.forEach { folder ->
                            FilterChip(
                                selected = selectedFolder == folder,
                                onClick = { selectedFolder = if (selectedFolder == folder) "" else folder },
                                label = { Text(folder, maxLines = 1) }
                            )
                        }
                    }
                }

                if (filteredItems.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Nenhum arquivo corresponde ao filtro atual.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else if (isGridMode) {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 112.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(bottom = 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filteredItems, key = { "${it.entryId}:${it.docId}" }) { item ->
                            val key = "${item.entryId}:${item.docId}"
                            RemoteVaultGridTile(
                                state = state,
                                item = item,
                                isDownloading = state.activeDownloads.contains(key),
                                isSaved = state.completedDownloads.contains(key),
                                onOpenPreview = {
                                    if (item.mimeType.startsWith("image/")) {
                                        previewItem = item
                                    } else {
                                        openExternally(item)
                                    }
                                },
                                onDownload = { onPullFile(item) }
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filteredItems, key = { "${it.entryId}:${it.docId}" }) { item ->
                            val key = "${item.entryId}:${item.docId}"
                            RemoteVaultListRow(
                                state = state,
                                item = item,
                                isDownloading = state.activeDownloads.contains(key),
                                isSaved = state.completedDownloads.contains(key),
                                onOpenPreview = {
                                    if (item.mimeType.startsWith("image/")) previewItem = item else openExternally(item)
                                },
                                onDownload = { onPullFile(item) }
                            )
                        }
                    }
                }
            }
        }

        if (openingExternalName != null) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.inverseSurface,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 20.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.inverseOnSurface
                    )
                    Text(
                        text = "Abrindo ${openingExternalName}…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.inverseOnSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }

    // Fullscreen built-in zoomable Photo Viewer Dialog
    previewItem?.let { current ->
        val idx = imageItems.indexOfFirst { it.entryId == current.entryId && it.docId == current.docId }
        val key = "${current.entryId}:${current.docId}"
        RemotePhotoPreviewDialog(
            state = state,
            item = current,
            isDownloading = state.activeDownloads.contains(key),
            isSaved = state.completedDownloads.contains(key),
            canPrev = idx > 0,
            canNext = idx in 0 until (imageItems.size - 1),
            positionLabel = if (idx >= 0) "${idx + 1} / ${imageItems.size}" else "",
            onPrev = { if (idx > 0) previewItem = imageItems[idx - 1] },
            onNext = { if (idx in 0 until (imageItems.size - 1)) previewItem = imageItems[idx + 1] },
            onDownload = { onPullFile(current) },
            onOpenExternal = { cachedFile ->
                if (cachedFile != null) {
                    val ok = VaultProtocolClient.openFileInExternalApp(
                        context = context,
                        file = cachedFile,
                        mimeType = current.mimeType,
                        title = "Abrir ${current.name} com…"
                    )
                    if (!ok) {
                        Toast.makeText(
                            context,
                            "Nenhum aplicativo encontrado para abrir esta imagem.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                } else {
                    openExternally(current)
                }
            },
            onDismiss = { previewItem = null }
        )
    }
}

@Composable
private fun RemoteVaultGridTile(
    state: RemoteVaultBrowserState,
    item: AuthorizedVaultItem,
    isDownloading: Boolean,
    isSaved: Boolean,
    onOpenPreview: () -> Unit,
    onDownload: () -> Unit
) {
    val context = LocalContext.current
    val isVisual = item.mimeType.startsWith("image/") || item.mimeType.startsWith("video/")
    val category = FormatUtils.categoryForMime(item.mimeType, item.name)
    val thumbRequest = remember(state.host, state.port, state.token, item.entryId, item.docId) {
        if (isVisual) {
            ImageRequest.Builder(context)
                .data(vaultPreviewUrl(state, item, thumb = true))
                .addHeader("X-Vault-Token", state.token)
                .crossfade(true)
                .build()
        } else null
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.92f)
            .clickable(onClick = onOpenPreview)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (thumbRequest != null) {
                SubcomposeAsyncImage(
                    model = thumbRequest,
                    contentDescription = item.name,
                    contentScale = ContentScale.Crop,
                    loading = {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = iconForCategory(category),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    },
                    error = {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = iconForCategory(category),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = iconForCategory(category),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(36.dp)
                    )
                }
            }

            // Bottom gradient with filename & size
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))
                        )
                    )
                    .padding(horizontal = 7.dp, vertical = 6.dp)
            ) {
                Column {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = FormatUtils.formatBytes(item.sizeBytes),
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.8f),
                        maxLines = 1
                    )
                }
            }

            // Type badge (VIDEO)
            if (item.mimeType.startsWith("video/")) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = Color.Black.copy(alpha = 0.65f),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                ) {
                    Text(
                        text = "VÍDEO",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
            }

            // Quick status / download icon button
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
            ) {
                when {
                    isDownloading -> {
                        Surface(shape = CircleShape, color = Color.Black.copy(alpha = 0.6f)) {
                            CircularProgressIndicator(
                                modifier = Modifier
                                    .padding(6.dp)
                                    .size(18.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                        }
                    }
                    isSaved -> {
                        Surface(shape = CircleShape, color = Color.Black.copy(alpha = 0.6f)) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "Baixado",
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier
                                    .padding(4.dp)
                                    .size(20.dp)
                            )
                        }
                    }
                    else -> {
                        IconButton(onClick = onDownload) {
                            Surface(
                                shape = CircleShape,
                                color = Color.Black.copy(alpha = 0.55f)
                            ) {
                                Icon(
                                    imageVector = VeloIcons.Download,
                                    contentDescription = "Baixar ${item.name}",
                                    tint = Color.White,
                                    modifier = Modifier
                                        .padding(5.dp)
                                        .size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteVaultListRow(
    state: RemoteVaultBrowserState,
    item: AuthorizedVaultItem,
    isDownloading: Boolean,
    isSaved: Boolean,
    onOpenPreview: () -> Unit,
    onDownload: () -> Unit
) {
    val context = LocalContext.current
    val isVisual = item.mimeType.startsWith("image/") || item.mimeType.startsWith("video/")
    val category = FormatUtils.categoryForMime(item.mimeType, item.name)
    val thumbRequest = remember(state.host, state.port, state.token, item.entryId, item.docId) {
        if (isVisual) {
            ImageRequest.Builder(context)
                .data(vaultPreviewUrl(state, item, thumb = true))
                .addHeader("X-Vault-Token", state.token)
                .crossfade(true)
                .build()
        } else null
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenPreview)
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                if (thumbRequest != null) {
                    SubcomposeAsyncImage(
                        model = thumbRequest,
                        contentDescription = item.name,
                        contentScale = ContentScale.Crop,
                        error = {
                            Icon(
                                imageVector = iconForCategory(category),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp)
                            )
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = iconForCategory(category),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                }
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
                    IconButton(onClick = onDownload) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Baixado (tocar para baixar novamente)",
                            tint = MaterialTheme.colorScheme.secondary
                        )
                    }
                }
                else -> {
                    IconButton(onClick = onDownload) {
                        Icon(
                            imageVector = VeloIcons.Download,
                            contentDescription = "Baixar ${item.name}",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RemotePhotoPreviewDialog(
    state: RemoteVaultBrowserState,
    item: AuthorizedVaultItem,
    isDownloading: Boolean,
    isSaved: Boolean,
    canPrev: Boolean,
    canNext: Boolean,
    positionLabel: String,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onDownload: () -> Unit,
    onOpenExternal: (File?) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var scale by remember(item.entryId, item.docId) { mutableFloatStateOf(1f) }
    var offset by remember(item.entryId, item.docId) { mutableStateOf(Offset.Zero) }
    var retryTick by remember(item.entryId, item.docId) { mutableIntStateOf(0) }
    var cachedFile by remember(item.entryId, item.docId) { mutableStateOf<File?>(null) }
    var isLoadingPreview by remember(item.entryId, item.docId) { mutableStateOf(true) }
    var previewError by remember(item.entryId, item.docId) { mutableStateOf<String?>(null) }

    LaunchedEffect(state.host, state.port, state.token, item.entryId, item.docId, retryTick) {
        isLoadingPreview = true
        previewError = null
        cachedFile = null
        val result = VaultProtocolClient.fetchVaultFileToCache(
            context = context,
            host = state.host,
            port = state.port,
            token = state.token,
            item = item
        )
        result.onSuccess { file ->
            cachedFile = file
            isLoadingPreview = false
        }.onFailure { err ->
            val msg = when {
                err is VaultProtocolClient.VaultHttpException && err.statusCode == 401 ->
                    "Acesso expirado ou revogado no outro celular (HTTP 401)."
                err is VaultProtocolClient.VaultHttpException ->
                    "O outro celular retornou HTTP ${err.statusCode}."
                else ->
                    "Não foi possível baixar a prévia (${err.message ?: "verifique o Wi-Fi"})."
            }
            previewError = msg
            isLoadingPreview = false
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = Color(0xFF06090F),
            modifier = Modifier.fillMaxSize()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Fechar visualizador",
                            tint = Color.White
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.name,
                            style = MaterialTheme.typography.titleSmall,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = listOfNotNull(
                                positionLabel.takeIf { it.isNotBlank() },
                                item.rootLabel,
                                FormatUtils.formatBytes(item.sizeBytes)
                            ).joinToString(" • "),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = { onOpenExternal(cachedFile) },
                        modifier = Modifier.testTag("preview_open_external_icon")
                    ) {
                        Icon(
                            imageVector = VeloIcons.OpenInNew,
                            contentDescription = "Abrir na galeria ou outro app",
                            tint = Color.White
                        )
                    }
                }

                // Zoomable image canvas
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .pointerInput(item.entryId, item.docId) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (scale > 1.2f) {
                                        scale = 1f
                                        offset = Offset.Zero
                                    } else {
                                        scale = 2.5f
                                    }
                                }
                            )
                        }
                        .pointerInput(item.entryId, item.docId) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val newScale = (scale * zoom).coerceIn(1f, 5f)
                                scale = newScale
                                offset = if (newScale > 1.05f) {
                                    Offset(offset.x + pan.x, offset.y + pan.y)
                                } else {
                                    Offset.Zero
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        isLoadingPreview -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(color = Color.White)
                                Text(
                                    text = "Carregando foto…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.75f)
                                )
                            }
                        }
                        previewError != null -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.padding(24.dp)
                            ) {
                                Text(
                                    text = previewError ?: "Não foi possível carregar a prévia desta imagem.",
                                    color = Color.White.copy(alpha = 0.85f),
                                    textAlign = TextAlign.Center
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedButton(
                                        onClick = { retryTick++ },
                                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.5f))
                                    ) {
                                        Text("Tentar novamente", color = Color.White)
                                    }
                                    Button(onClick = { onOpenExternal(null) }) {
                                        Text("Abrir em app")
                                    }
                                }
                            }
                        }
                        cachedFile != null -> {
                            val localRequest = remember(cachedFile) {
                                ImageRequest.Builder(context)
                                    .data(cachedFile)
                                    .crossfade(true)
                                    .build()
                            }
                            SubcomposeAsyncImage(
                                model = localRequest,
                                contentDescription = item.name,
                                contentScale = ContentScale.Fit,
                                loading = {
                                    CircularProgressIndicator(color = Color.White)
                                },
                                error = {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.padding(24.dp)
                                    ) {
                                        Text(
                                            text = "Formato de imagem não suportado na prévia interna.",
                                            color = Color.White.copy(alpha = 0.82f),
                                            textAlign = TextAlign.Center
                                        )
                                        Button(onClick = { onOpenExternal(cachedFile) }) {
                                            Text("Abrir na galeria do celular")
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        scaleX = scale
                                        scaleY = scale
                                        translationX = offset.x
                                        translationY = offset.y
                                    }
                            )
                        }
                    }
                }

                // Footer controls
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF0E1420))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = onPrev, enabled = canPrev) {
                            Text(
                                "◀ Anterior",
                                color = if (canPrev) Color.White else Color.White.copy(alpha = 0.3f)
                            )
                        }
                        Text(
                            text = "Toque duplo ou pinça",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.55f)
                        )
                        TextButton(onClick = onNext, enabled = canNext) {
                            Text(
                                "Próxima ▶",
                                color = if (canNext) Color.White else Color.White.copy(alpha = 0.3f)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onOpenExternal(cachedFile) },
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.4f)),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .testTag("preview_open_gallery_button")
                        ) {
                            Icon(
                                imageVector = VeloIcons.PhotoLibrary,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Galeria / app", color = Color.White, maxLines = 1)
                        }

                        Button(
                            onClick = onDownload,
                            enabled = !isDownloading,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isSaved) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1.2f)
                                .height(50.dp)
                                .testTag("preview_download_original_button")
                        ) {
                            when {
                                isDownloading -> {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Baixando…", maxLines = 1)
                                }
                                isSaved -> {
                                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Salvo!", maxLines = 1)
                                }
                                else -> {
                                    Icon(VeloIcons.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Baixar", maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

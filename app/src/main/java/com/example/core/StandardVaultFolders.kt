package com.example.core

import android.net.Uri
import android.provider.DocumentsContract
import com.example.data.VaultRootEntity

data class StandardFolderPreset(
    val id: String,
    val label: String,
    val primaryPath: String
) {
    fun buildInitialUri(): Uri? = runCatching {
        DocumentsContract.buildDocumentUri(
            "com.android.externalstorage.documents",
            "primary:$primaryPath"
        )
    }.getOrNull()
}

/**
 * Standard user-visible Android folders for 1-tap guided SAF authorization.
 * Android blocks apps from silently unlocking all storage without user confirmation;
 * passing EXTRA_INITIAL_URI lets the user tap "Usar esta pasta" in ~1 second per folder.
 */
object StandardVaultFolders {
    val presets: List<StandardFolderPreset> = listOf(
        StandardFolderPreset(id = "dcim", label = "Câmera (DCIM)", primaryPath = "DCIM"),
        StandardFolderPreset(id = "pictures", label = "Fotos (Pictures)", primaryPath = "Pictures"),
        StandardFolderPreset(id = "download", label = "Downloads", primaryPath = "Download"),
        StandardFolderPreset(id = "documents", label = "Documentos", primaryPath = "Documents"),
        StandardFolderPreset(id = "movies", label = "Vídeos (Movies)", primaryPath = "Movies"),
        StandardFolderPreset(id = "music", label = "Músicas", primaryPath = "Music")
    )

    fun isGranted(vaultRoots: List<VaultRootEntity>, preset: StandardFolderPreset): Boolean {
        val targetEncoded = "primary%3A${preset.primaryPath.lowercase()}"
        val targetPlain = "primary:${preset.primaryPath.lowercase()}"
        return vaultRoots.any { root ->
            if (!root.isFolder) return@any false
            val u = root.treeUri.lowercase()
            val n = root.displayName.lowercase()
            u.endsWith(targetEncoded) ||
                u.endsWith(targetPlain) ||
                u.contains("$targetEncoded/") ||
                u.contains("$targetPlain/") ||
                n == preset.primaryPath.lowercase()
        }
    }

    fun nextMissingPreset(vaultRoots: List<VaultRootEntity>): StandardFolderPreset? {
        return presets.firstOrNull { !isGranted(vaultRoots, it) }
    }
}

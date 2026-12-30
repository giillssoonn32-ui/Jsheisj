package com.example.core

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.example.data.AuthorizedVaultItem
import com.example.data.VaultRootEntity
import java.io.InputStream

object VaultStorageHelper {

    data class ResolvedRoot(
        val displayName: String,
        val isFolder: Boolean,
        val itemCountHint: Int
    )

    fun resolveTreeMetadata(context: Context, treeUri: Uri): ResolvedRoot {
        return runCatching {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            var name = "Pasta compartilhada"
            context.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    if (idx >= 0 && !c.isNull(idx)) {
                        name = c.getString(idx)
                    }
                }
            }
            val count = countChildrenQuick(context, treeUri, docId)
            ResolvedRoot(displayName = name, isFolder = true, itemCountHint = count)
        }.getOrDefault(ResolvedRoot("Pasta compartilhada", true, 0))
    }

    fun resolveSingleFileMetadata(context: Context, fileUri: Uri): ResolvedRoot {
        return runCatching {
            var name = "Arquivo compartilhado"
            context.contentResolver.query(
                fileUri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0 && !c.isNull(idx)) {
                        name = c.getString(idx)
                    }
                }
            }
            ResolvedRoot(displayName = name, isFolder = false, itemCountHint = 1)
        }.getOrDefault(ResolvedRoot("Arquivo compartilhado", false, 1))
    }

    private fun countChildrenQuick(context: Context, treeUri: Uri, parentDocId: String): Int {
        return runCatching {
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
            context.contentResolver.query(
                childrenUri,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                null,
                null,
                null
            )?.use { it.count } ?: 0
        }.getOrDefault(0)
    }

    fun listAuthorizedItems(
        context: Context,
        roots: List<VaultRootEntity>,
        maxItemsPerRoot: Int = 150
    ): List<AuthorizedVaultItem> {
        val results = mutableListOf<AuthorizedVaultItem>()
        for (root in roots) {
            val uri = runCatching { Uri.parse(root.treeUri) }.getOrNull() ?: continue
            if (root.isFolder) {
                runCatching {
                    val treeDocId = DocumentsContract.getTreeDocumentId(uri)
                    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(uri, treeDocId)
                    context.contentResolver.query(
                        childrenUri,
                        arrayOf(
                            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                            DocumentsContract.Document.COLUMN_MIME_TYPE,
                            DocumentsContract.Document.COLUMN_SIZE,
                            DocumentsContract.Document.COLUMN_LAST_MODIFIED
                        ),
                        null,
                        null,
                        null
                    )?.use { c ->
                        val idIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                        val nameIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                        val mimeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                        val sizeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                        val modIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                        var added = 0
                        while (c.moveToNext() && added < maxItemsPerRoot) {
                            val docId = if (idIdx >= 0 && !c.isNull(idIdx)) c.getString(idIdx) else continue
                            val name = if (nameIdx >= 0 && !c.isNull(nameIdx)) c.getString(nameIdx) else "item"
                            val mime = if (mimeIdx >= 0 && !c.isNull(mimeIdx)) c.getString(mimeIdx) else "application/octet-stream"
                            val size = if (sizeIdx >= 0 && !c.isNull(sizeIdx)) c.getLong(sizeIdx) else 0L
                            val mod = if (modIdx >= 0 && !c.isNull(modIdx)) c.getLong(modIdx) else 0L
                            val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                            if (!isDir) {
                                results.add(
                                    AuthorizedVaultItem(
                                        entryId = root.id.toString(),
                                        docId = docId,
                                        name = name,
                                        mimeType = mime,
                                        sizeBytes = size,
                                        isFolder = false,
                                        rootLabel = root.displayName,
                                        lastModifiedMs = mod
                                    )
                                )
                                added++
                            }
                        }
                    }
                }
            } else {
                val resolved = FormatUtils.resolveSelectedFile(context, uri)
                if (resolved != null) {
                    results.add(
                        AuthorizedVaultItem(
                            entryId = root.id.toString(),
                            docId = "single",
                            name = resolved.displayName,
                            mimeType = resolved.mimeType,
                            sizeBytes = resolved.sizeBytes,
                            isFolder = false,
                            rootLabel = "Arquivo avulso",
                            lastModifiedMs = root.addedAtMs
                        )
                    )
                }
            }
        }
        return results
    }

    data class OpenedVaultFile(
        val stream: InputStream,
        val displayName: String,
        val mimeType: String,
        val sizeBytes: Long
    )

    fun openAuthorizedFile(
        context: Context,
        roots: List<VaultRootEntity>,
        entryId: String,
        docId: String
    ): OpenedVaultFile? {
        val root = roots.firstOrNull { it.id.toString() == entryId } ?: return null
        val rootUri = runCatching { Uri.parse(root.treeUri) }.getOrNull() ?: return null
        return runCatching {
            if (!root.isFolder) {
                val meta = FormatUtils.resolveSelectedFile(context, rootUri) ?: return null
                val stream = context.contentResolver.openInputStream(rootUri) ?: return null
                OpenedVaultFile(stream, meta.displayName, meta.mimeType, meta.sizeBytes)
            } else {
                // Strictly verify docId is a direct child of the authorized tree root
                val treeDocId = DocumentsContract.getTreeDocumentId(rootUri)
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootUri, treeDocId)
                var verifiedName = ""
                var verifiedMime = "application/octet-stream"
                var verifiedSize = 0L
                var found = false
                context.contentResolver.query(
                    childrenUri,
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE,
                        DocumentsContract.Document.COLUMN_SIZE
                    ),
                    null,
                    null,
                    null
                )?.use { c ->
                    val idIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    while (c.moveToNext()) {
                        val candidateId = if (idIdx >= 0 && !c.isNull(idIdx)) c.getString(idIdx) else continue
                        if (candidateId == docId) {
                            verifiedName = if (nameIdx >= 0 && !c.isNull(nameIdx)) c.getString(nameIdx) else "arquivo"
                            verifiedMime = if (mimeIdx >= 0 && !c.isNull(mimeIdx)) c.getString(mimeIdx) else "application/octet-stream"
                            verifiedSize = if (sizeIdx >= 0 && !c.isNull(sizeIdx)) c.getLong(sizeIdx) else 0L
                            found = true
                            break
                        }
                    }
                }
                if (!found) return null
                val docUri = DocumentsContract.buildDocumentUriUsingTree(rootUri, docId)
                val stream = context.contentResolver.openInputStream(docUri) ?: return null
                OpenedVaultFile(stream, verifiedName, verifiedMime, verifiedSize)
            }
        }.getOrNull()
    }
}

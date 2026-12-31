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

    private const val MAX_TRAVERSAL_DEPTH = 4
    private const val MAX_ITEMS_PER_ROOT = 400
    private const val MAX_FOLDERS_VISITED = 80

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
            val count = countFilesRecursive(context, treeUri, docId)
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

    fun isRootAccessible(context: Context, root: VaultRootEntity): Boolean {
        val uri = runCatching { Uri.parse(root.treeUri) }.getOrNull() ?: return false
        return runCatching {
            if (root.isFolder) {
                val treeDocId = DocumentsContract.getTreeDocumentId(uri)
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(uri, treeDocId)
                context.contentResolver.query(
                    childrenUri,
                    arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                    null,
                    null,
                    null
                )?.use { true } ?: false
            } else {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
            }
        }.getOrDefault(false)
    }

    private fun countFilesRecursive(context: Context, treeUri: Uri, rootDocId: String): Int {
        var count = 0
        val visited = mutableSetOf<String>()
        val queue = ArrayDeque<Pair<String, Int>>()
        queue.add(rootDocId to 0)
        visited.add(rootDocId)

        while (queue.isNotEmpty() && count < MAX_ITEMS_PER_ROOT && visited.size <= MAX_FOLDERS_VISITED) {
            val (parentDocId, depth) = queue.removeFirst()
            runCatching {
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
                context.contentResolver.query(
                    childrenUri,
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_MIME_TYPE
                    ),
                    null,
                    null,
                    null
                )?.use { c ->
                    val idIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val mimeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    while (c.moveToNext() && count < MAX_ITEMS_PER_ROOT) {
                        val docId = if (idIdx >= 0 && !c.isNull(idIdx)) c.getString(idIdx) else continue
                        val mime = if (mimeIdx >= 0 && !c.isNull(mimeIdx)) c.getString(mimeIdx) else ""
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            if (depth < MAX_TRAVERSAL_DEPTH && visited.add(docId) && visited.size <= MAX_FOLDERS_VISITED) {
                                queue.add(docId to (depth + 1))
                            }
                        } else {
                            count++
                        }
                    }
                }
            }
        }
        return count
    }

    fun listAuthorizedItems(
        context: Context,
        roots: List<VaultRootEntity>,
        maxItemsPerRoot: Int = MAX_ITEMS_PER_ROOT
    ): List<AuthorizedVaultItem> {
        val results = mutableListOf<AuthorizedVaultItem>()
        for (root in roots) {
            val uri = runCatching { Uri.parse(root.treeUri) }.getOrNull() ?: continue
            if (root.isFolder) {
                val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: continue
                val visitedFolders = mutableSetOf(rootDocId)
                val queue = ArrayDeque<Triple<String, String, Int>>()
                queue.add(Triple(rootDocId, root.displayName, 0))
                var addedForRoot = 0

                while (queue.isNotEmpty() && addedForRoot < maxItemsPerRoot && visitedFolders.size <= MAX_FOLDERS_VISITED) {
                    val (parentDocId, labelPath, depth) = queue.removeFirst()
                    runCatching {
                        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(uri, parentDocId)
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
                            while (c.moveToNext() && addedForRoot < maxItemsPerRoot) {
                                val docId = if (idIdx >= 0 && !c.isNull(idIdx)) c.getString(idIdx) else continue
                                val name = if (nameIdx >= 0 && !c.isNull(nameIdx)) c.getString(nameIdx) else "item"
                                val mime = if (mimeIdx >= 0 && !c.isNull(mimeIdx)) c.getString(mimeIdx) else "application/octet-stream"
                                val size = if (sizeIdx >= 0 && !c.isNull(sizeIdx)) c.getLong(sizeIdx) else 0L
                                val mod = if (modIdx >= 0 && !c.isNull(modIdx)) c.getLong(modIdx) else 0L
                                val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                                if (isDir) {
                                    // Skip hidden system/cache subfolders
                                    if (!name.startsWith(".") && depth < MAX_TRAVERSAL_DEPTH && visitedFolders.add(docId)) {
                                        queue.add(Triple(docId, "$labelPath / $name", depth + 1))
                                    }
                                } else if (!name.startsWith(".")) {
                                    results.add(
                                        AuthorizedVaultItem(
                                            entryId = root.id.toString(),
                                            docId = docId,
                                            name = name,
                                            mimeType = mime,
                                            sizeBytes = size,
                                            isFolder = false,
                                            rootLabel = labelPath,
                                            lastModifiedMs = mod
                                        )
                                    )
                                    addedForRoot++
                                }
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
        return results.sortedByDescending { it.lastModifiedMs }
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
                // Strictly verify docId belongs inside the authorized SAF tree (including subfolders)
                val treeDocId = DocumentsContract.getTreeDocumentId(rootUri)
                val visited = mutableSetOf(treeDocId)
                val queue = ArrayDeque<Pair<String, Int>>()
                queue.add(treeDocId to 0)

                var verifiedName = ""
                var verifiedMime = "application/octet-stream"
                var verifiedSize = 0L
                var found = false

                while (queue.isNotEmpty() && !found && visited.size <= MAX_FOLDERS_VISITED) {
                    val (parentDocId, depth) = queue.removeFirst()
                    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootUri, parentDocId)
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
                            val mime = if (mimeIdx >= 0 && !c.isNull(mimeIdx)) c.getString(mimeIdx) else "application/octet-stream"
                            if (candidateId == docId && mime != DocumentsContract.Document.MIME_TYPE_DIR) {
                                verifiedName = if (nameIdx >= 0 && !c.isNull(nameIdx)) c.getString(nameIdx) else "arquivo"
                                verifiedMime = mime
                                verifiedSize = if (sizeIdx >= 0 && !c.isNull(sizeIdx)) c.getLong(sizeIdx) else 0L
                                found = true
                                break
                            }
                            if (mime == DocumentsContract.Document.MIME_TYPE_DIR && depth < MAX_TRAVERSAL_DEPTH && visited.add(candidateId)) {
                                queue.add(candidateId to (depth + 1))
                            }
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

    private fun resolveAuthorizedDocUri(
        context: Context,
        roots: List<VaultRootEntity>,
        entryId: String,
        docId: String
    ): Pair<Uri, String>? {
        val root = roots.firstOrNull { it.id.toString() == entryId } ?: return null
        val rootUri = runCatching { Uri.parse(root.treeUri) }.getOrNull() ?: return null
        if (!root.isFolder) {
            val meta = FormatUtils.resolveSelectedFile(context, rootUri) ?: return null
            return rootUri to meta.mimeType
        }
        val treeDocId = runCatching { DocumentsContract.getTreeDocumentId(rootUri) }.getOrNull() ?: return null
        val visited = mutableSetOf(treeDocId)
        val queue = ArrayDeque<Pair<String, Int>>()
        queue.add(treeDocId to 0)
        while (queue.isNotEmpty() && visited.size <= MAX_FOLDERS_VISITED) {
            val (parentDocId, depth) = queue.removeFirst()
            val found = runCatching {
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(rootUri, parentDocId)
                var pair: Pair<Uri, String>? = null
                context.contentResolver.query(
                    childrenUri,
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_MIME_TYPE
                    ),
                    null,
                    null,
                    null
                )?.use { c ->
                    val idIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val mimeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    while (c.moveToNext()) {
                        val candidateId = if (idIdx >= 0 && !c.isNull(idIdx)) c.getString(idIdx) else continue
                        val mime = if (mimeIdx >= 0 && !c.isNull(mimeIdx)) c.getString(mimeIdx) else "application/octet-stream"
                        if (candidateId == docId && mime != DocumentsContract.Document.MIME_TYPE_DIR) {
                            pair = DocumentsContract.buildDocumentUriUsingTree(rootUri, docId) to mime
                            break
                        }
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR && depth < MAX_TRAVERSAL_DEPTH && visited.add(candidateId)) {
                            queue.add(candidateId to (depth + 1))
                        }
                    }
                }
                pair
            }.getOrNull()
            if (found != null) return found
        }
        return null
    }

    /**
     * Generates a lightweight JPEG thumbnail (~8–25 KB) for authorized photos and videos.
     * Uses Android's native getDocumentThumbnail first, falling back to downsampled BitmapFactory.
     */
    fun loadPreviewThumbnailBytes(
        context: Context,
        roots: List<VaultRootEntity>,
        entryId: String,
        docId: String,
        sizePx: Int = 360
    ): ByteArray? {
        val (docUri, mime) = resolveAuthorizedDocUri(context, roots, entryId, docId) ?: return null
        if (!mime.startsWith("image/") && !mime.startsWith("video/")) return null

        val nativeThumb = runCatching {
            DocumentsContract.getDocumentThumbnail(
                context.contentResolver,
                docUri,
                android.graphics.Point(sizePx, sizePx),
                null
            )
        }.getOrNull()

        val bitmap = nativeThumb ?: if (mime.startsWith("image/")) {
            runCatching {
                val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(docUri)?.use {
                    android.graphics.BitmapFactory.decodeStream(it, null, opts)
                }
                var sample = 1
                val maxDim = maxOf(opts.outWidth, opts.outHeight)
                while (maxDim / sample > sizePx * 2) {
                    sample *= 2
                }
                val decodeOpts = android.graphics.BitmapFactory.Options().apply {
                    inSampleSize = sample.coerceAtLeast(1)
                }
                context.contentResolver.openInputStream(docUri)?.use {
                    android.graphics.BitmapFactory.decodeStream(it, null, decodeOpts)
                }
            }.getOrNull()
        } else {
            null
        } ?: return null

        return try {
            java.io.ByteArrayOutputStream().use { out ->
                bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, out)
                out.toByteArray()
            }
        } finally {
            runCatching { bitmap.recycle() }
        }
    }
}

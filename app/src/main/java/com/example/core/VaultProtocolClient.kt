package com.example.core

import android.content.Context
import com.example.data.AccessRequestStatus
import com.example.data.ActiveTransfer
import com.example.data.AuthorizedVaultItem
import com.example.data.TransferDirection
import com.example.data.TransferMethod
import com.example.data.TransferStatus
import com.example.data.VaultAccessMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.UUID

object VaultProtocolClient {

    class VaultHttpException(val statusCode: Int, override val message: String) : Exception(message)

    data class RemoteVaultListing(
        val items: List<AuthorizedVaultItem>,
        val rootCount: Int,
        val accessibleRoots: Int
    )

    data class RequestAccessResult(
        val requestId: String,
        val peerName: String,
        val status: AccessRequestStatus
    )

    data class VerifyPinResult(
        val success: Boolean,
        val token: String = "",
        val peerName: String = "",
        val peerId: String = "",
        val mode: VaultAccessMode = VaultAccessMode.READ_ONLY,
        val expiresAtMs: Long = 0L,
        val errorMessage: String = ""
    )

    suspend fun requestAccess(
        host: String,
        port: Int,
        requesterId: String,
        requesterName: String,
        requesterHost: String,
        requesterPort: Int,
        mode: VaultAccessMode
    ): Result<RequestAccessResult> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply {
                put("requesterId", requesterId)
                put("requesterName", requesterName)
                put("requesterHost", requesterHost)
                put("requesterPort", requesterPort)
                put("mode", mode.name)
            }
            val resp = postJson("http://$host:$port/api/vault/request-access", payload)
            val json = JSONObject(resp)
            val reqId = json.getString("requestId")
            val peerName = json.optString("peerName", "$host:$port")
            val statusStr = json.optString("status", AccessRequestStatus.PENDING_OWNER_APPROVAL.name)
            val status = runCatching { AccessRequestStatus.valueOf(statusStr) }
                .getOrDefault(AccessRequestStatus.PENDING_OWNER_APPROVAL)
            RequestAccessResult(reqId, peerName, status)
        }
    }

    suspend fun checkStatus(
        host: String,
        port: Int,
        requestId: String
    ): Result<AccessRequestStatus> = withContext(Dispatchers.IO) {
        runCatching {
            val resp = getText("http://$host:$port/api/vault/request-status/$requestId", emptyMap())
            val json = JSONObject(resp)
            val statusStr = json.optString("status", AccessRequestStatus.EXPIRED.name)
            runCatching { AccessRequestStatus.valueOf(statusStr) }
                .getOrDefault(AccessRequestStatus.EXPIRED)
        }
    }

    suspend fun verifyPin(
        host: String,
        port: Int,
        requestId: String,
        pin: String
    ): VerifyPinResult = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply {
                put("requestId", requestId)
                put("pin", pin.trim())
            }
            val url = URL("http://$host:$port/api/vault/verify-pin")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 7000
                readTimeout = 10000
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            conn.outputStream.use { it.write(payload.toString().toByteArray(StandardCharsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
            conn.disconnect()
            if (code in 200..299) {
                val json = JSONObject(body)
                VerifyPinResult(
                    success = true,
                    token = json.getString("token"),
                    peerName = json.optString("peerName", "$host:$port"),
                    peerId = json.optString("peerId", "$host:$port"),
                    mode = runCatching { VaultAccessMode.valueOf(json.optString("mode")) }
                        .getOrDefault(VaultAccessMode.READ_ONLY),
                    expiresAtMs = json.optLong("expiresAtMs", 0L)
                )
            } else {
                val msg = runCatching { JSONObject(body).optString("error") }
                    .getOrDefault("PIN inválido ou pedido ainda não aceito.")
                VerifyPinResult(success = false, errorMessage = msg.ifBlank { "Falha na verificação do PIN." })
            }
        }.getOrElse {
            VerifyPinResult(success = false, errorMessage = "Não foi possível conectar ao outro dispositivo.")
        }
    }

    suspend fun listRemoteVault(
        host: String,
        port: Int,
        token: String
    ): Result<RemoteVaultListing> = withContext(Dispatchers.IO) {
        runCatching {
            val resp = getText(
                "http://$host:$port/api/vault/list",
                mapOf("X-Vault-Token" to token)
            )
            val json = JSONObject(resp)
            val arr: JSONArray = json.optJSONArray("items") ?: JSONArray()
            val items = mutableListOf<AuthorizedVaultItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                items.add(
                    AuthorizedVaultItem(
                        entryId = obj.getString("entryId"),
                        docId = obj.getString("docId"),
                        name = obj.getString("name"),
                        mimeType = obj.optString("mimeType", "application/octet-stream"),
                        sizeBytes = obj.optLong("sizeBytes", 0L),
                        isFolder = obj.optBoolean("isFolder", false),
                        rootLabel = obj.optString("rootLabel", "Cofre"),
                        lastModifiedMs = obj.optLong("lastModifiedMs", 0L)
                    )
                )
            }
            RemoteVaultListing(
                items = items,
                rootCount = json.optInt("rootCount", items.size),
                accessibleRoots = json.optInt("accessibleRoots", json.optInt("rootCount", items.size))
            )
        }
    }

    suspend fun downloadRemoteFile(
        context: Context,
        host: String,
        port: Int,
        token: String,
        item: AuthorizedVaultItem,
        peerName: String,
        verifySha256: Boolean,
        listener: ServerEventListener
    ): Boolean = withContext(Dispatchers.IO) {
        val transferId = UUID.randomUUID().toString()
        val startMs = System.currentTimeMillis()
        var received = 0L

        val safeName = item.name.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[<>:\"/\\\\|?*]"), "_")
            .take(120)
            .ifBlank { "cofre_${System.currentTimeMillis()}" }
        val receivedDir = File(context.filesDir, "received").apply { mkdirs() }
        var target = File(receivedDir, safeName)
        if (target.exists()) {
            val base = safeName.substringBeforeLast('.')
            val ext = safeName.substringAfterLast('.', "")
            val suffix = "_${System.currentTimeMillis() % 10000}"
            target = File(receivedDir, if (ext.isNotEmpty() && ext != safeName) "$base$suffix.$ext" else "$safeName$suffix")
        }

        val ok = runCatching {
            val qEntry = URLEncoder.encode(item.entryId, "UTF-8")
            val qDoc = URLEncoder.encode(item.docId, "UTF-8")
            val url = URL("http://$host:$port/api/vault/download?entryId=$qEntry&docId=$qDoc")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 30000
                setRequestProperty("X-Vault-Token", token)
            }
            if (conn.responseCode !in 200..299) {
                conn.disconnect()
                return@runCatching false
            }
            val total = conn.contentLengthLong.takeIf { it > 0L } ?: item.sizeBytes
            conn.inputStream.use { input ->
                FileOutputStream(target).use { fos ->
                    val buf = ByteArray(32 * 1024)
                    var read: Int
                    var lastReportMs = 0L
                    while (input.read(buf).also { read = it } != -1) {
                        fos.write(buf, 0, read)
                        received += read
                        val now = System.currentTimeMillis()
                        if (now - lastReportMs > 120L) {
                            val elapsedSec = ((now - startMs).coerceAtLeast(1L)) / 1000.0
                            listener.onTransferProgress(
                                ActiveTransfer(
                                    id = transferId,
                                    fileName = target.name,
                                    peerName = peerName,
                                    direction = TransferDirection.RECEIVED,
                                    bytesTransferred = received,
                                    totalBytes = if (total > 0L) total else received,
                                    speedBytesPerSec = received / elapsedSec
                                )
                            )
                            lastReportMs = now
                        }
                    }
                }
            }
            conn.disconnect()
            true
        }.getOrDefault(false)

        val elapsedSec = ((System.currentTimeMillis() - startMs).coerceAtLeast(1L)) / 1000.0
        val speed = received / elapsedSec
        val hash = if (ok && verifySha256) FormatUtils.computeFileSha256Prefix(target) else "ok"

        if (!ok) {
            runCatching { target.delete() }
        }
        listener.onTransferProgress(
            ActiveTransfer(
                id = transferId,
                fileName = target.name,
                peerName = peerName,
                direction = TransferDirection.RECEIVED,
                bytesTransferred = received,
                totalBytes = maxOf(received, item.sizeBytes),
                speedBytesPerSec = speed,
                isFinished = true
            )
        )
        listener.onTransferCompleted(
            fileName = target.name,
            mimeType = item.mimeType,
            sizeBytes = if (ok) received else item.sizeBytes,
            direction = TransferDirection.RECEIVED,
            method = TransferMethod.VAULT_PULL,
            peerName = peerName,
            status = if (ok) TransferStatus.COMPLETED else TransferStatus.FAILED,
            sha256Prefix = hash,
            localPathOrUri = target.absolutePath,
            speedBytesPerSec = speed
        )
        ok
    }

    /**
     * Fetches a remote vault file into cacheDir/shared/ so it can be displayed reliably
     * (handling EXIF orientation cleanly via Coil) and opened in the phone's Gallery / Photos app.
     * Tries /api/vault/preview first, then automatically falls back to /api/vault/download
     * if the secondary phone runs an older APK or rejects the preview route.
     */
    suspend fun fetchVaultFileToCache(
        context: Context,
        host: String,
        port: Int,
        token: String,
        item: AuthorizedVaultItem
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val sharedDir = File(context.cacheDir, "shared").apply { mkdirs() }
            val safeName = item.name.substringAfterLast('/').substringAfterLast('\\')
                .replace(Regex("[^a-zA-Z0-9._-]"), "_")
                .take(80)
                .ifBlank { "media.bin" }
            val stableHash = "${item.entryId}:${item.docId}:${item.sizeBytes}:${item.lastModifiedMs}"
                .hashCode()
                .toUInt()
                .toString(16)
            val target = File(sharedDir, "preview_${stableHash}_$safeName")
            if (target.exists() && target.length() > 0L) {
                return@runCatching target
            }

            val qEntry = URLEncoder.encode(item.entryId, "UTF-8")
            val qDoc = URLEncoder.encode(item.docId, "UTF-8")
            val urlsToTry = listOf(
                "http://$host:$port/api/vault/preview?entryId=$qEntry&docId=$qDoc",
                "http://$host:$port/api/vault/download?entryId=$qEntry&docId=$qDoc"
            )

            var lastError: Throwable? = null
            for (urlStr in urlsToTry) {
                val tmp = File(sharedDir, "${target.name}.tmp")
                var conn: HttpURLConnection? = null
                try {
                    val url = URL(urlStr)
                    conn = (url.openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 8000
                        readTimeout = 30000
                        setRequestProperty("X-Vault-Token", token)
                    }
                    val code = conn.responseCode
                    if (code !in 200..299) {
                        val msg = conn.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
                        lastError = VaultHttpException(code, "HTTP $code${if (msg.isNotBlank()) ": $msg" else ""}")
                        // Auth failure won't succeed on fallback route either
                        if (code == 401 || code == 403) break
                        continue
                    }
                    conn.inputStream.use { input ->
                        FileOutputStream(tmp).use { fos ->
                            input.copyTo(fos, bufferSize = 32 * 1024)
                        }
                    }
                    if (tmp.exists() && tmp.length() > 0L) {
                        if (target.exists()) target.delete()
                        if (!tmp.renameTo(target)) {
                            tmp.copyTo(target, overwrite = true)
                            tmp.delete()
                        }
                        return@runCatching target
                    } else {
                        lastError = Exception("Resposta vazia do outro celular.")
                    }
                } catch (e: Throwable) {
                    lastError = e
                } finally {
                    runCatching { tmp.delete() }
                    runCatching { conn?.disconnect() }
                }
            }
            throw (lastError ?: Exception("Não foi possível carregar o arquivo."))
        }
    }

    /**
     * Opens a cached/local file via Android's app chooser so the user can pick
     * Google Fotos, Galeria Samsung, Fotos Motorola, VLC, PDF reader, etc.
     */
    fun openFileInExternalApp(
        context: Context,
        file: File,
        mimeType: String,
        title: String = "Abrir com…"
    ): Boolean {
        return runCatching {
            val uri = androidx.core.content.FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val viewIntent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType.ifBlank { "*/*" })
                clipData = android.content.ClipData.newRawUri(title, uri)
                addFlags(
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                )
            }
            val chooser = android.content.Intent.createChooser(viewIntent, title).apply {
                clipData = android.content.ClipData.newRawUri(title, uri)
                addFlags(
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                )
            }
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    suspend fun revokeRemoteToken(host: String, port: Int, token: String) =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = JSONObject().put("token", token)
                postJson("http://$host:$port/api/vault/revoke", payload)
            }
        }

    private fun postJson(urlStr: String, body: JSONObject): String {
        val url = URL(urlStr)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 7000
            readTimeout = 10000
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        conn.outputStream.use { it.write(body.toString().toByteArray(StandardCharsets.UTF_8)) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
        conn.disconnect()
        if (code !in 200..299) {
            throw VaultHttpException(code, "HTTP $code: $text")
        }
        return text
    }

    private fun getText(urlStr: String, headers: Map<String, String>): String {
        val url = URL(urlStr)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 7000
            readTimeout = 12000
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
        conn.disconnect()
        if (code !in 200..299) {
            throw VaultHttpException(code, "HTTP $code: $text")
        }
        return text
    }
}

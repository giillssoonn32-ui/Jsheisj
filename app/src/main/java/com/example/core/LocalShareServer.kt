package com.example.core

import android.content.Context
import android.os.Build
import com.example.data.AccessRequestStatus
import com.example.data.ActiveTransfer
import com.example.data.ApkShareSession
import com.example.data.PendingIncomingAccessRequest
import com.example.data.ShareSession
import com.example.data.TransferDirection
import com.example.data.TransferMethod
import com.example.data.TransferStatus
import com.example.data.TrustedPeerEntity
import com.example.data.VaultAccessMode
import com.example.data.VaultRootEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

interface ServerEventListener {
    fun onTransferProgress(transfer: ActiveTransfer)
    fun onTransferCompleted(
        fileName: String,
        mimeType: String,
        sizeBytes: Long,
        direction: TransferDirection,
        method: TransferMethod,
        peerName: String,
        status: TransferStatus,
        sha256Prefix: String,
        localPathOrUri: String,
        speedBytesPerSec: Double
    )
    fun onSessionTransferIncremented(token: String)
    fun onIncomingAccessRequest(request: PendingIncomingAccessRequest)
    fun onIncomingRequestUpdated(request: PendingIncomingAccessRequest)
    fun onVaultGrantRevoked(token: String)
    fun onApkDownloadIncremented(token: String)
    fun getVaultRootsSnapshot(): List<VaultRootEntity>
    fun getActiveGrantByToken(token: String): TrustedPeerEntity?
}

class LocalShareServer(
    private val context: Context,
    private val scope: CoroutineScope,
    private val listener: ServerEventListener
) {
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private val secureRandom = SecureRandom()

    private val accessRequests = ConcurrentHashMap<String, PendingIncomingAccessRequest>()

    @Volatile
    var listeningPort: Int = 0
        private set

    @Volatile
    var isRunning: Boolean = false
        private set

    @Volatile
    var deviceId: String = loadOrCreateDeviceId(context)

    private fun loadOrCreateDeviceId(ctx: Context): String {
        val prefs = ctx.getSharedPreferences("veloshare_identity", Context.MODE_PRIVATE)
        val existing = prefs.getString("device_id", null)
        if (!existing.isNullOrBlank()) return existing
        val created = UUID.randomUUID().toString()
        prefs.edit().putString("device_id", created).apply()
        return created
    }

    @Volatile
    var deviceName: String = Build.MODEL?.ifBlank { "Android" } ?: "Android"

    @Volatile
    var verifySha256: Boolean = true

    @Volatile
    var requireApprovalForVault: Boolean = true

    @Volatile
    var vaultDefaultExpiryMinutes: Int = 60

    @Volatile
    private var activeSession: ShareSession? = null

    @Volatile
    private var activeApkSession: ApkShareSession? = null

    fun setSession(session: ShareSession?) {
        activeSession = session
    }

    fun setApkSession(session: ApkShareSession?) {
        activeApkSession = session
    }

    fun approveAccessRequest(requestId: String, modeOverride: VaultAccessMode? = null) {
        val current = accessRequests[requestId] ?: return
        val updated = current.copy(
            status = AccessRequestStatus.APPROVED_AWAITING_PIN,
            requestedMode = modeOverride ?: current.requestedMode
        )
        accessRequests[requestId] = updated
        listener.onIncomingRequestUpdated(updated)
    }

    fun rejectAccessRequest(requestId: String) {
        val current = accessRequests[requestId] ?: return
        val updated = current.copy(status = AccessRequestStatus.REJECTED)
        accessRequests[requestId] = updated
        listener.onIncomingRequestUpdated(updated)
    }

    fun start(preferredPort: Int = 8765): Int {
        if (isRunning && listeningPort > 0) return listeningPort
        stop()

        var boundSocket: ServerSocket? = null
        for (candidatePort in preferredPort..(preferredPort + 10)) {
            boundSocket = runCatching {
                ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress("0.0.0.0", candidatePort))
                }
            }.getOrNull()
            if (boundSocket != null) break
        }
        val socket = boundSocket ?: ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress("0.0.0.0", 0))
        }

        serverSocket = socket
        listeningPort = socket.localPort
        isRunning = true

        acceptJob = scope.launch(Dispatchers.IO) {
            while (isActive && !socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                launch(Dispatchers.IO) {
                    runCatching { handleClient(client) }
                    runCatching { client.close() }
                }
            }
        }
        return listeningPort
    }

    fun stop() {
        isRunning = false
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        listeningPort = 0
    }

    private fun handleClient(socket: Socket) {
        socket.soTimeout = 30_000
        val input = BufferedInputStream(socket.getInputStream())
        val output = BufferedOutputStream(socket.getOutputStream())

        val requestLine = readAsciiLine(input) ?: return
        val parts = requestLine.split(" ")
        if (parts.size < 2) return
        val method = parts[0].uppercase()
        val rawPath = parts[1]

        val pathPart = rawPath.substringBefore("?")
        val queryPart = rawPath.substringAfter("?", "")
        val queryParams = parseQuery(queryPart)

        val headers = mutableMapOf<String, String>()
        while (true) {
            val line = readAsciiLine(input) ?: break
            if (line.isEmpty()) break
            val colonIdx = line.indexOf(':')
            if (colonIdx > 0) {
                val key = line.substring(0, colonIdx).trim().lowercase()
                val value = line.substring(colonIdx + 1).trim()
                headers[key] = value
            }
        }

        val remoteHost = socket.inetAddress?.hostAddress ?: "unknown"

        when {
            method == "GET" && (pathPart == "/" || pathPart == "/index.html") -> {
                val now = System.currentTimeMillis()
                val apk = activeApkSession?.takeIf { now <= it.expiresAtMs }
                val rec = activeSession?.takeIf { it.isActive && now <= it.expiresAtMs }
                sendHtml(
                    output,
                    200,
                    "OK",
                    WebPortalHtml.homePage(
                        deviceName = deviceName,
                        apkToken = apk?.token,
                        apkSizeBytes = apk?.apkSizeBytes ?: 0L,
                        receiveToken = rec?.token ?: apk?.token
                    )
                )
            }

            method == "GET" && pathPart == "/api/ping" -> {
                val json = JSONObject().apply {
                    put("app", "VeloShare")
                    put("id", deviceId)
                    put("name", deviceName)
                    put("platform", "Android")
                    put("port", listeningPort)
                    put("supportsVault", true)
                }.toString()
                sendJson(output, 200, "OK", json)
            }

            // -------- Consent-based Bidirectional Vault Endpoints --------
            method == "POST" && pathPart == "/api/vault/request-access" -> {
                val body = readBodyUtf8(input, headers["content-length"]?.toIntOrNull() ?: 0)
                handleVaultRequestAccess(output, body, remoteHost)
            }

            method == "GET" && pathPart.startsWith("/api/vault/request-status/") -> {
                val requestId = pathPart.removePrefix("/api/vault/request-status/").trim()
                handleVaultRequestStatus(output, requestId)
            }

            method == "POST" && pathPart == "/api/vault/verify-pin" -> {
                val body = readBodyUtf8(input, headers["content-length"]?.toIntOrNull() ?: 0)
                handleVaultVerifyPin(output, body)
            }

            method == "GET" && pathPart == "/api/vault/list" -> {
                handleVaultList(output, headers["x-vault-token"])
            }

            method == "GET" && pathPart == "/api/vault/download" -> {
                handleVaultDownload(output, headers["x-vault-token"], queryParams)
            }

            method == "GET" && pathPart == "/api/vault/preview" -> {
                handleVaultPreview(output, headers["x-vault-token"], queryParams)
            }

            method == "POST" && pathPart == "/api/vault/revoke" -> {
                val body = readBodyUtf8(input, headers["content-length"]?.toIntOrNull() ?: 0)
                val token = runCatching { JSONObject(body).optString("token") }.getOrDefault("")
                if (token.isNotBlank()) {
                    listener.onVaultGrantRevoked(token)
                }
                sendJson(output, 200, "OK", """{"status":"revoked"}""")
            }

            // -------- Direct APK Installer QR Portal (No USB) --------
            method == "GET" && pathPart.startsWith("/install/") -> {
                handleApkInstallRoute(output, pathPart, queryParams)
            }

            // -------- Direct LAN Transfer --------
            method == "POST" && pathPart == "/api/direct/send" -> {
                handleIncomingUpload(
                    input = input,
                    output = output,
                    headers = headers,
                    transferMethod = TransferMethod.DIRECT_LAN,
                    expectedPin = null
                )
            }

            // -------- Universal Cross-Platform QR / Web Portal --------
            method == "GET" && pathPart.startsWith("/s/") -> {
                val segments = pathPart.removePrefix("/s/").split("/").filter { it.isNotBlank() }
                val token = segments.getOrNull(0) ?: ""
                val session = activeSession
                if (session == null || !session.isActive || session.token != token ||
                    System.currentTimeMillis() > session.expiresAtMs
                ) {
                    sendHtml(output, 410, "Gone", WebPortalHtml.expiredPage())
                    return
                }
                val providedPin = queryParams["pin"] ?: headers["x-pin"]
                if (!session.pin.isNullOrBlank() && providedPin != session.pin) {
                    sendHtml(
                        output,
                        200,
                        "OK",
                        WebPortalHtml.pinPromptPage(deviceName, token, wrongPin = !providedPin.isNullOrBlank())
                    )
                    return
                }

                if (segments.size >= 3 && segments[1] == "file") {
                    val fileIdx = segments[2].toIntOrNull()
                    val selected = fileIdx?.let { session.files.getOrNull(it) }
                    if (selected == null) {
                        sendText(output, 404, "Not Found", "Arquivo não encontrado.")
                        return
                    }
                    streamFileDownload(output, selected, session.token)
                } else {
                    sendHtml(
                        output,
                        200,
                        "OK",
                        WebPortalHtml.downloadPortalPage(deviceName, session, providedPin)
                    )
                }
            }

            method == "GET" && pathPart.startsWith("/receive/") -> {
                val token = pathPart.removePrefix("/receive/").substringBefore("/")
                val session = activeSession
                val apkInvite = activeApkSession
                val now = System.currentTimeMillis()
                val pinRequired = when {
                    session != null && session.isActive && session.token == token && now <= session.expiresAtMs ->
                        !session.pin.isNullOrBlank()
                    apkInvite != null && apkInvite.token == token && now <= apkInvite.expiresAtMs ->
                        !apkInvite.pin.isNullOrBlank()
                    else -> {
                        sendHtml(output, 410, "Gone", WebPortalHtml.expiredPage())
                        return
                    }
                }
                sendHtml(
                    output,
                    200,
                    "OK",
                    WebPortalHtml.uploadPortalPage(deviceName, token, pinRequired)
                )
            }

            method == "POST" && pathPart.startsWith("/receive/") && pathPart.endsWith("/upload") -> {
                val token = pathPart.removePrefix("/receive/").substringBefore("/")
                val session = activeSession
                val apkInvite = activeApkSession
                val now = System.currentTimeMillis()
                val expectedPin = when {
                    session != null && session.isActive && session.token == token && now <= session.expiresAtMs ->
                        session.pin
                    apkInvite != null && apkInvite.token == token && now <= apkInvite.expiresAtMs ->
                        apkInvite.pin
                    else -> {
                        sendText(output, 410, "Gone", "Sessão expirada.")
                        return
                    }
                }
                handleIncomingUpload(
                    input = input,
                    output = output,
                    headers = headers,
                    transferMethod = TransferMethod.WEB_PORTAL,
                    expectedPin = expectedPin,
                    sessionToken = token
                )
            }

            else -> {
                sendText(output, 404, "Not Found", "VeloShare: rota não encontrada.")
            }
        }
    }

    private fun handleApkInstallRoute(
        output: BufferedOutputStream,
        pathPart: String,
        queryParams: Map<String, String>
    ) {
        val segments = pathPart.removePrefix("/install/").split("/").filter { it.isNotBlank() }
        val token = segments.getOrNull(0) ?: ""
        val session = activeApkSession
        if (session == null || session.token != token || System.currentTimeMillis() > session.expiresAtMs) {
            sendHtml(output, 410, "Gone", WebPortalHtml.expiredPage())
            return
        }

        val isDownload = segments.size >= 2 && segments[1].endsWith(".apk", ignoreCase = true)
        if (!isDownload) {
            sendHtml(
                output,
                200,
                "OK",
                WebPortalHtml.installApkPortalPage(
                    deviceName = deviceName,
                    token = token,
                    apkSizeBytes = session.apkSizeBytes,
                    sha256Prefix = session.sha256Prefix,
                    expiresAtMs = session.expiresAtMs,
                    pinRequired = !session.pin.isNullOrBlank()
                )
            )
            return
        }

        val providedPin = queryParams["pin"]
        if (!session.pin.isNullOrBlank() && providedPin != session.pin) {
            sendHtml(
                output,
                403,
                "Forbidden",
                WebPortalHtml.installApkPortalPage(
                    deviceName = deviceName,
                    token = token,
                    apkSizeBytes = session.apkSizeBytes,
                    sha256Prefix = session.sha256Prefix,
                    expiresAtMs = session.expiresAtMs,
                    pinRequired = true
                )
            )
            return
        }

        val apkFile = File(context.applicationInfo.sourceDir)
        if (!apkFile.exists()) {
            sendText(output, 404, "Not Found", "Instalador APK indisponível neste aparelho.")
            return
        }
        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: application/vnd.android.package-archive\r\n")
            append("Content-Length: ${apkFile.length()}\r\n")
            append("Content-Disposition: attachment; filename=\"VeloShare.apk\"\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(StandardCharsets.ISO_8859_1))

        val transferId = UUID.randomUUID().toString()
        val startMs = System.currentTimeMillis()
        var sent = 0L
        var lastReportMs = 0L
        val total = apkFile.length()
        apkFile.inputStream().use { input ->
            val buf = ByteArray(32 * 1024)
            var read: Int
            while (input.read(buf).also { read = it } != -1) {
                output.write(buf, 0, read)
                sent += read
                val now = System.currentTimeMillis()
                if (now - lastReportMs > 120L) {
                    val elapsedSec = ((now - startMs).coerceAtLeast(1L)) / 1000.0
                    listener.onTransferProgress(
                        ActiveTransfer(
                            id = transferId,
                            fileName = "VeloShare.apk",
                            peerName = "Novo celular",
                            direction = TransferDirection.SENT,
                            bytesTransferred = sent,
                            totalBytes = total,
                            speedBytesPerSec = sent / elapsedSec
                        )
                    )
                    lastReportMs = now
                }
            }
        }
        output.flush()
        val elapsedSec = ((System.currentTimeMillis() - startMs).coerceAtLeast(1L)) / 1000.0
        val speed = sent / elapsedSec
        listener.onTransferProgress(
            ActiveTransfer(
                id = transferId,
                fileName = "VeloShare.apk",
                peerName = "Novo celular",
                direction = TransferDirection.SENT,
                bytesTransferred = sent,
                totalBytes = total,
                speedBytesPerSec = speed,
                isFinished = true
            )
        )
        listener.onApkDownloadIncremented(token)
        listener.onTransferCompleted(
            fileName = "VeloShare.apk",
            mimeType = "application/vnd.android.package-archive",
            sizeBytes = sent,
            direction = TransferDirection.SENT,
            method = TransferMethod.QR_CODE,
            peerName = "Instalação via QR Code",
            status = TransferStatus.COMPLETED,
            sha256Prefix = session.sha256Prefix,
            localPathOrUri = "",
            speedBytesPerSec = speed
        )
    }

    private fun handleVaultRequestAccess(
        output: BufferedOutputStream,
        body: String,
        remoteHost: String
    ) {
        val json = runCatching { JSONObject(body) }.getOrNull() ?: run {
            sendJson(output, 400, "Bad Request", """{"error":"Requisição inválida"}""")
            return
        }
        val requesterId = json.optString("requesterId", remoteHost)
        val requesterName = json.optString("requesterName", "Dispositivo Android").take(36)
        val rawRequesterHost = json.optString("requesterHost", "").trim()
        val requesterHost = if (rawRequesterHost.isNotBlank() && rawRequesterHost != "127.0.0.1") {
            rawRequesterHost
        } else {
            remoteHost
        }
        val requesterPort = json.optInt("requesterPort", 8765)
        val mode = runCatching { VaultAccessMode.valueOf(json.optString("mode")) }
            .getOrDefault(VaultAccessMode.READ_ONLY)

        val requestId = UUID.randomUUID().toString().replace("-", "").take(16)
        val pin = String.format("%04d", secureRandom.nextInt(10000))
        val initialStatus = if (requireApprovalForVault) {
            AccessRequestStatus.PENDING_OWNER_APPROVAL
        } else {
            AccessRequestStatus.APPROVED_AWAITING_PIN
        }

        val req = PendingIncomingAccessRequest(
            requestId = requestId,
            requesterId = requesterId,
            requesterName = requesterName,
            requesterHost = requesterHost,
            requesterPort = requesterPort,
            requestedMode = mode,
            generatedPin = pin,
            createdAtMs = System.currentTimeMillis(),
            status = initialStatus
        )
        accessRequests[requestId] = req
        listener.onIncomingAccessRequest(req)

        val resp = JSONObject().apply {
            put("requestId", requestId)
            put("peerName", deviceName)
            put("status", initialStatus.name)
        }.toString()
        sendJson(output, 200, "OK", resp)
    }

    private fun handleVaultRequestStatus(output: BufferedOutputStream, requestId: String) {
        val req = accessRequests[requestId] ?: run {
            sendJson(output, 404, "Not Found", """{"status":"EXPIRED"}""")
            return
        }
        if (System.currentTimeMillis() - req.createdAtMs > 5 * 60_000L && req.status != AccessRequestStatus.VERIFIED) {
            val expired = req.copy(status = AccessRequestStatus.EXPIRED)
            accessRequests[requestId] = expired
            listener.onIncomingRequestUpdated(expired)
            sendJson(output, 200, "OK", """{"status":"EXPIRED"}""")
            return
        }
        val resp = JSONObject().apply {
            put("status", req.status.name)
        }.toString()
        sendJson(output, 200, "OK", resp)
    }

    private fun handleVaultVerifyPin(output: BufferedOutputStream, body: String) {
        val json = runCatching { JSONObject(body) }.getOrNull() ?: run {
            sendJson(output, 400, "Bad Request", """{"error":"Corpo inválido"}""")
            return
        }
        val requestId = json.optString("requestId", "")
        val submittedPin = json.optString("pin", "").trim()
        val req = accessRequests[requestId] ?: run {
            sendJson(output, 404, "Not Found", """{"error":"Pedido expirado ou inexistente"}""")
            return
        }
        if (req.status == AccessRequestStatus.REJECTED) {
            sendJson(output, 403, "Forbidden", """{"error":"Acesso recusado pelo dono do dispositivo"}""")
            return
        }
        if (req.status == AccessRequestStatus.PENDING_OWNER_APPROVAL) {
            sendJson(output, 409, "Conflict", """{"error":"Aguardando aceite no outro celular"}""")
            return
        }
        if (req.failedPinAttempts >= 5) {
            val locked = req.copy(status = AccessRequestStatus.REJECTED)
            accessRequests[requestId] = locked
            listener.onIncomingRequestUpdated(locked)
            sendJson(output, 403, "Forbidden", """{"error":"Muitas tentativas incorretas. Pedido bloqueado."}""")
            return
        }
        if (submittedPin != req.generatedPin) {
            val updated = req.copy(failedPinAttempts = req.failedPinAttempts + 1)
            accessRequests[requestId] = updated
            listener.onIncomingRequestUpdated(updated)
            val left = (5 - updated.failedPinAttempts).coerceAtLeast(0)
            sendJson(output, 403, "Forbidden", """{"error":"PIN incorreto ($left tentativa(s) restante(s))."}""")
            return
        }

        val tokenBytes = ByteArray(16).also { secureRandom.nextBytes(it) }
        val vaultToken = tokenBytes.joinToString("") { "%02x".format(it) }
        val expiresAtMs = if (vaultDefaultExpiryMinutes > 0) {
            System.currentTimeMillis() + vaultDefaultExpiryMinutes * 60_000L
        } else {
            0L
        }
        val verified = req.copy(
            status = AccessRequestStatus.VERIFIED,
            issuedToken = vaultToken,
            expiresAtMs = expiresAtMs
        )
        accessRequests[requestId] = verified
        listener.onIncomingRequestUpdated(verified)

        val resp = JSONObject().apply {
            put("token", vaultToken)
            put("peerId", deviceId)
            put("peerName", deviceName)
            put("mode", verified.requestedMode.name)
            put("expiresAtMs", expiresAtMs)
        }.toString()
        sendJson(output, 200, "OK", resp)
    }

    private fun validateVaultToken(token: String?): TrustedPeerEntity? {
        if (token.isNullOrBlank()) return null
        val grant = listener.getActiveGrantByToken(token) ?: return null
        if (grant.isRevoked) return null
        if (grant.expiresAtMs > 0L && System.currentTimeMillis() > grant.expiresAtMs) {
            listener.onVaultGrantRevoked(token)
            return null
        }
        return grant
    }

    private fun handleVaultList(output: BufferedOutputStream, token: String?) {
        val grant = validateVaultToken(token) ?: run {
            sendJson(output, 401, "Unauthorized", """{"error":"Acesso não autorizado ou revogado"}""")
            return
        }
        val roots = listener.getVaultRootsSnapshot()
        val accessibleRoots = roots.count { VaultStorageHelper.isRootAccessible(context, it) }
        val items = VaultStorageHelper.listAuthorizedItems(context, roots)
        val arr = JSONArray()
        for (item in items) {
            arr.put(
                JSONObject().apply {
                    put("entryId", item.entryId)
                    put("docId", item.docId)
                    put("name", item.name)
                    put("mimeType", item.mimeType)
                    put("sizeBytes", item.sizeBytes)
                    put("isFolder", item.isFolder)
                    put("rootLabel", item.rootLabel)
                    put("lastModifiedMs", item.lastModifiedMs)
                }
            )
        }
        val resp = JSONObject().apply {
            put("deviceName", deviceName)
            put("mode", grant.accessMode)
            put("rootCount", roots.size)
            put("accessibleRoots", accessibleRoots)
            put("items", arr)
        }.toString()
        sendJson(output, 200, "OK", resp)
    }

    private fun handleVaultPreview(
        output: BufferedOutputStream,
        token: String?,
        queryParams: Map<String, String>
    ) {
        if (validateVaultToken(token) == null) {
            sendText(output, 401, "Unauthorized", "Acesso revogado ou inválido.")
            return
        }
        val entryId = queryParams["entryId"] ?: ""
        val docId = queryParams["docId"] ?: ""
        val wantThumb = queryParams["thumb"] == "1"
        val roots = listener.getVaultRootsSnapshot()

        if (wantThumb) {
            val thumbBytes = VaultStorageHelper.loadPreviewThumbnailBytes(
                context = context,
                roots = roots,
                entryId = entryId,
                docId = docId,
                sizePx = 360
            )
            if (thumbBytes != null && thumbBytes.isNotEmpty()) {
                val headers = buildString {
                    append("HTTP/1.1 200 OK\r\n")
                    append("Content-Type: image/jpeg\r\n")
                    append("Content-Length: ${thumbBytes.size}\r\n")
                    append("Cache-Control: private, max-age=300\r\n")
                    append("Connection: close\r\n\r\n")
                }
                output.write(headers.toByteArray(StandardCharsets.ISO_8859_1))
                output.write(thumbBytes)
                output.flush()
                return
            }
            sendText(output, 404, "Not Found", "Miniatura indisponível.")
            return
        }

        val opened = VaultStorageHelper.openAuthorizedFile(context, roots, entryId, docId) ?: run {
            sendText(output, 404, "Not Found", "Arquivo não está autorizado no cofre.")
            return
        }
        val headers = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: ${opened.mimeType.ifBlank { "application/octet-stream" }}\r\n")
            if (opened.sizeBytes > 0L) append("Content-Length: ${opened.sizeBytes}\r\n")
            append("Accept-Ranges: none\r\n")
            append("Cache-Control: private, max-age=120\r\n")
            append("Connection: close\r\n\r\n")
        }
        runCatching {
            output.write(headers.toByteArray(StandardCharsets.ISO_8859_1))
            opened.stream.use { input ->
                val buf = ByteArray(32 * 1024)
                var read: Int
                while (input.read(buf).also { read = it } != -1) {
                    output.write(buf, 0, read)
                }
            }
            output.flush()
        }
    }

    private fun handleVaultDownload(
        output: BufferedOutputStream,
        token: String?,
        queryParams: Map<String, String>
    ) {
        val grant = validateVaultToken(token) ?: run {
            sendText(output, 401, "Unauthorized", "Acesso revogado ou inválido.")
            return
        }
        val entryId = queryParams["entryId"] ?: ""
        val docId = queryParams["docId"] ?: ""
        val roots = listener.getVaultRootsSnapshot()
        val opened = VaultStorageHelper.openAuthorizedFile(context, roots, entryId, docId) ?: run {
            sendText(output, 404, "Not Found", "Arquivo não está autorizado no cofre.")
            return
        }

        val encodedName = URLEncoder.encode(opened.displayName, "UTF-8").replace("+", "%20")
        val safeAscii = opened.displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val headerBuilder = StringBuilder()
        headerBuilder.append("HTTP/1.1 200 OK\r\n")
        headerBuilder.append("Content-Type: ${opened.mimeType}\r\n")
        if (opened.sizeBytes > 0L) {
            headerBuilder.append("Content-Length: ${opened.sizeBytes}\r\n")
        }
        headerBuilder.append("Content-Disposition: attachment; filename=\"$safeAscii\"; filename*=UTF-8''$encodedName\r\n")
        headerBuilder.append("Cache-Control: no-store\r\n")
        headerBuilder.append("Connection: close\r\n\r\n")
        output.write(headerBuilder.toString().toByteArray(StandardCharsets.ISO_8859_1))

        val transferId = UUID.randomUUID().toString()
        val startMs = System.currentTimeMillis()
        var sent = 0L
        var lastReportMs = 0L
        opened.stream.use { input ->
            val buf = ByteArray(32 * 1024)
            var read: Int
            while (input.read(buf).also { read = it } != -1) {
                output.write(buf, 0, read)
                sent += read
                val now = System.currentTimeMillis()
                if (now - lastReportMs > 120L) {
                    val elapsedSec = ((now - startMs).coerceAtLeast(1L)) / 1000.0
                    listener.onTransferProgress(
                        ActiveTransfer(
                            id = transferId,
                            fileName = opened.displayName,
                            peerName = grant.peerName,
                            direction = TransferDirection.SENT,
                            bytesTransferred = sent,
                            totalBytes = if (opened.sizeBytes > 0L) opened.sizeBytes else sent,
                            speedBytesPerSec = sent / elapsedSec
                        )
                    )
                    lastReportMs = now
                }
            }
        }
        output.flush()
        val elapsedSec = ((System.currentTimeMillis() - startMs).coerceAtLeast(1L)) / 1000.0
        val speed = sent / elapsedSec
        listener.onTransferProgress(
            ActiveTransfer(
                id = transferId,
                fileName = opened.displayName,
                peerName = grant.peerName,
                direction = TransferDirection.SENT,
                bytesTransferred = sent,
                totalBytes = maxOf(sent, opened.sizeBytes),
                speedBytesPerSec = speed,
                isFinished = true
            )
        )
        listener.onTransferCompleted(
            fileName = opened.displayName,
            mimeType = opened.mimeType,
            sizeBytes = maxOf(sent, opened.sizeBytes),
            direction = TransferDirection.SENT,
            method = TransferMethod.VAULT_PULL,
            peerName = grant.peerName,
            status = TransferStatus.COMPLETED,
            sha256Prefix = "verif.",
            localPathOrUri = "",
            speedBytesPerSec = speed
        )
    }

    private fun streamFileDownload(
        output: BufferedOutputStream,
        file: com.example.data.SelectedFile,
        token: String
    ) {
        val stream = context.contentResolver.openInputStream(file.uri) ?: run {
            sendText(output, 404, "Not Found", "Não foi possível abrir o arquivo.")
            return
        }
        val encodedName = URLEncoder.encode(file.displayName, "UTF-8").replace("+", "%20")
        val safeAscii = file.displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val headerBuilder = StringBuilder()
        headerBuilder.append("HTTP/1.1 200 OK\r\n")
        headerBuilder.append("Content-Type: ${file.mimeType}\r\n")
        if (file.sizeBytes > 0L) {
            headerBuilder.append("Content-Length: ${file.sizeBytes}\r\n")
        }
        headerBuilder.append("Content-Disposition: attachment; filename=\"$safeAscii\"; filename*=UTF-8''$encodedName\r\n")
        headerBuilder.append("Cache-Control: no-store\r\n")
        headerBuilder.append("Connection: close\r\n\r\n")
        output.write(headerBuilder.toString().toByteArray(StandardCharsets.ISO_8859_1))

        val transferId = UUID.randomUUID().toString()
        val startMs = System.currentTimeMillis()
        var sent = 0L
        var lastReportMs = 0L
        stream.use { input ->
            val buf = ByteArray(32 * 1024)
            var read: Int
            while (input.read(buf).also { read = it } != -1) {
                output.write(buf, 0, read)
                sent += read
                val now = System.currentTimeMillis()
                if (now - lastReportMs > 120L) {
                    val elapsedSec = ((now - startMs).coerceAtLeast(1L)) / 1000.0
                    listener.onTransferProgress(
                        ActiveTransfer(
                            id = transferId,
                            fileName = file.displayName,
                            peerName = "Navegador externo",
                            direction = TransferDirection.SENT,
                            bytesTransferred = sent,
                            totalBytes = if (file.sizeBytes > 0L) file.sizeBytes else sent,
                            speedBytesPerSec = sent / elapsedSec
                        )
                    )
                    lastReportMs = now
                }
            }
        }
        output.flush()
        val elapsedSec = ((System.currentTimeMillis() - startMs).coerceAtLeast(1L)) / 1000.0
        val speed = sent / elapsedSec
        listener.onTransferProgress(
            ActiveTransfer(
                id = transferId,
                fileName = file.displayName,
                peerName = "Navegador externo",
                direction = TransferDirection.SENT,
                bytesTransferred = sent,
                totalBytes = sent,
                speedBytesPerSec = speed,
                isFinished = true
            )
        )
        listener.onSessionTransferIncremented(token)
        listener.onTransferCompleted(
            fileName = file.displayName,
            mimeType = file.mimeType,
            sizeBytes = sent,
            direction = TransferDirection.SENT,
            method = TransferMethod.QR_CODE,
            peerName = "Navegador / Link QR",
            status = TransferStatus.COMPLETED,
            sha256Prefix = file.sha256Prefix ?: "ok",
            localPathOrUri = file.uri.toString(),
            speedBytesPerSec = speed
        )
    }

    private fun handleIncomingUpload(
        input: BufferedInputStream,
        output: BufferedOutputStream,
        headers: Map<String, String>,
        transferMethod: TransferMethod,
        expectedPin: String?,
        sessionToken: String? = null
    ) {
        if (!expectedPin.isNullOrBlank() && headers["x-pin"] != expectedPin) {
            sendText(output, 403, "Forbidden", "PIN inválido.")
            return
        }

        val rawName = headers["x-file-name"]?.let {
            runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it)
        } ?: "recebido_${System.currentTimeMillis()}"
        val safeName = rawName.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[<>:\"/\\\\|?*]"), "_")
            .take(120)
            .ifBlank { "recebido_${System.currentTimeMillis()}" }
        val mimeType = headers["x-mime-type"] ?: headers["content-type"] ?: "application/octet-stream"
        val peerName = headers["x-sender-name"]?.let {
            runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it)
        } ?: if (transferMethod == TransferMethod.WEB_PORTAL) "Navegador Web" else "Dispositivo Wi-Fi"
        val declaredSize = headers["content-length"]?.toLongOrNull()
            ?: headers["x-file-size"]?.toLongOrNull()
            ?: 0L

        val receivedDir = File(context.filesDir, "received").apply { mkdirs() }
        var target = File(receivedDir, safeName)
        if (target.exists()) {
            val base = safeName.substringBeforeLast('.')
            val ext = safeName.substringAfterLast('.', "")
            val suffix = "_${System.currentTimeMillis() % 10000}"
            target = File(receivedDir, if (ext.isNotEmpty() && ext != safeName) "$base$suffix.$ext" else "$safeName$suffix")
        }

        val transferId = UUID.randomUUID().toString()
        val startMs = System.currentTimeMillis()
        var received = 0L
        var lastReportMs = 0L

        val ok = runCatching {
            FileOutputStream(target).use { fos ->
                val buf = ByteArray(32 * 1024)
                var remaining = if (declaredSize > 0L) declaredSize else Long.MAX_VALUE
                while (remaining > 0L) {
                    val toRead = minOf(buf.size.toLong(), remaining).toInt()
                    val read = input.read(buf, 0, toRead)
                    if (read == -1) break
                    fos.write(buf, 0, read)
                    received += read
                    if (declaredSize > 0L) remaining -= read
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
                                totalBytes = if (declaredSize > 0L) declaredSize else received,
                                speedBytesPerSec = received / elapsedSec
                            )
                        )
                        lastReportMs = now
                    }
                }
            }
            true
        }.getOrDefault(false)

        val elapsedSec = ((System.currentTimeMillis() - startMs).coerceAtLeast(1L)) / 1000.0
        val speed = received / elapsedSec
        val hash = if (ok && verifySha256) FormatUtils.computeFileSha256Prefix(target) else "verif."

        listener.onTransferProgress(
            ActiveTransfer(
                id = transferId,
                fileName = target.name,
                peerName = peerName,
                direction = TransferDirection.RECEIVED,
                bytesTransferred = received,
                totalBytes = received,
                speedBytesPerSec = speed,
                isFinished = true
            )
        )
        if (ok) {
            if (sessionToken != null) listener.onSessionTransferIncremented(sessionToken)
            listener.onTransferCompleted(
                fileName = target.name,
                mimeType = mimeType,
                sizeBytes = received,
                direction = TransferDirection.RECEIVED,
                method = transferMethod,
                peerName = peerName,
                status = TransferStatus.COMPLETED,
                sha256Prefix = hash,
                localPathOrUri = target.absolutePath,
                speedBytesPerSec = speed
            )
            sendJson(output, 200, "OK", """{"status":"ok","sha256":"$hash"}""")
        } else {
            runCatching { target.delete() }
            sendText(output, 500, "Internal Server Error", "Falha ao gravar arquivo.")
        }
    }

    private fun readBodyUtf8(input: BufferedInputStream, contentLength: Int): String {
        if (contentLength <= 0 || contentLength > 512 * 1024) return ""
        val buf = ByteArray(contentLength)
        var readTotal = 0
        while (readTotal < contentLength) {
            val r = input.read(buf, readTotal, contentLength - readTotal)
            if (r == -1) break
            readTotal += r
        }
        return String(buf, 0, readTotal, StandardCharsets.UTF_8)
    }

    private fun readAsciiLine(input: BufferedInputStream): String? {
        val baos = ByteArrayOutputStream()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (baos.size() == 0) null else baos.toString("ISO-8859-1")
            }
            if (b == '\n'.code) {
                val bytes = baos.toByteArray()
                val len = if (prev == '\r'.code && bytes.isNotEmpty()) bytes.size - 1 else bytes.size
                return String(bytes, 0, len, StandardCharsets.ISO_8859_1)
            }
            baos.write(b)
            prev = b
        }
    }

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        return query.split("&").mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) return@mapNotNull null
            val k = runCatching { URLDecoder.decode(pair.substring(0, idx), "UTF-8") }.getOrNull() ?: return@mapNotNull null
            val v = runCatching { URLDecoder.decode(pair.substring(idx + 1), "UTF-8") }.getOrNull() ?: ""
            k to v
        }.toMap()
    }

    private fun sendJson(output: BufferedOutputStream, code: Int, status: String, json: String) {
        sendBytes(output, code, status, "application/json; charset=utf-8", json.toByteArray(StandardCharsets.UTF_8))
    }

    private fun sendHtml(output: BufferedOutputStream, code: Int, status: String, html: String) {
        sendBytes(output, code, status, "text/html; charset=utf-8", html.toByteArray(StandardCharsets.UTF_8))
    }

    private fun sendText(output: BufferedOutputStream, code: Int, status: String, text: String) {
        sendBytes(output, code, status, "text/plain; charset=utf-8", text.toByteArray(StandardCharsets.UTF_8))
    }

    private fun sendBytes(
        output: BufferedOutputStream,
        code: Int,
        status: String,
        contentType: String,
        body: ByteArray
    ) {
        val headers = buildString {
            append("HTTP/1.1 $code $status\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(headers.toByteArray(StandardCharsets.ISO_8859_1))
        output.write(body)
        output.flush()
    }
}

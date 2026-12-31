package com.example.data

import android.net.Uri
import android.os.Build

object QuotaConstants {
    const val MAX_FILES_PER_SESSION = 1000
    const val MAX_FILE_SIZE_BYTES = 10L * 1024L * 1024L * 1024L // 10 GB
    const val MAX_DAILY_BYTES = 10L * 1024L * 1024L * 1024L // 10 GB
}

enum class VisibilityMode(val label: String, val shortLabel: String) {
    EVERYONE("Todos os dispositivos próximos", "Todos"),
    LINK_ONLY("Somente por QR Code ou link", "Só link"),
    HIDDEN("Oculto na rede local", "Oculto")
}

enum class TransferDirection(val label: String) {
    SENT("Enviado"),
    RECEIVED("Recebido")
}

enum class TransferMethod(val label: String) {
    DIRECT_LAN("Direta Wi-Fi"),
    QR_CODE("QR Code"),
    WEB_PORTAL("Portal Web"),
    SHARE_SHEET("Compartilhar"),
    VAULT_PULL("Cofre Remoto")
}

enum class TransferStatus(val label: String) {
    COMPLETED("Concluído"),
    FAILED("Falhou"),
    EXPIRED("Expirado")
}

enum class VaultAccessMode(val label: String, val shortLabel: String) {
    READ_ONLY("Somente leitura (baixar arquivos)", "Leitura"),
    BIDIRECTIONAL("Bidirecional (enviar e baixar)", "Bidirecional")
}

enum class AccessRequestStatus {
    PENDING_OWNER_APPROVAL,
    APPROVED_AWAITING_PIN,
    VERIFIED,
    REJECTED,
    EXPIRED
}

data class PendingIncomingAccessRequest(
    val requestId: String,
    val requesterId: String,
    val requesterName: String,
    val requesterHost: String,
    val requesterPort: Int,
    val requestedMode: VaultAccessMode,
    val generatedPin: String,
    val createdAtMs: Long = System.currentTimeMillis(),
    val status: AccessRequestStatus = AccessRequestStatus.PENDING_OWNER_APPROVAL,
    val failedPinAttempts: Int = 0,
    val issuedToken: String? = null,
    val expiresAtMs: Long = 0L
)

data class OutgoingAccessRequest(
    val peerName: String,
    val host: String,
    val port: Int,
    val requestId: String,
    val mode: VaultAccessMode,
    val status: AccessRequestStatus,
    val errorMessage: String? = null,
    val isSubmitting: Boolean = false
)

data class AuthorizedVaultItem(
    val entryId: String,
    val docId: String,
    val name: String,
    val mimeType: String,
    val sizeBytes: Long,
    val isFolder: Boolean,
    val rootLabel: String,
    val lastModifiedMs: Long
)

data class RemoteVaultBrowserState(
    val peerId: String,
    val peerName: String,
    val host: String,
    val port: Int,
    val token: String,
    val accessMode: VaultAccessMode,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val items: List<AuthorizedVaultItem> = emptyList(),
    val activeDownloads: Set<String> = emptySet(),
    val completedDownloads: Set<String> = emptySet()
)

enum class LinkPortalMode {
    SEND_FILES,
    RECEIVE_WEB
}

data class SelectedFile(
    val id: String,
    val uri: Uri,
    val displayName: String,
    val sizeBytes: Long,
    val mimeType: String,
    val sha256Prefix: String? = null
)

data class NearbyPeer(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val platform: String = "Android",
    val lastSeenMs: Long = System.currentTimeMillis()
)

data class ActiveTransfer(
    val id: String,
    val fileName: String,
    val peerName: String,
    val direction: TransferDirection,
    val bytesTransferred: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Double,
    val isFinished: Boolean = false
) {
    val progress: Float
        get() = if (totalBytes > 0L) (bytesTransferred.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

data class ShareSession(
    val mode: LinkPortalMode,
    val token: String,
    val url: String,
    val pin: String?,
    val createdAtMs: Long,
    val expiresAtMs: Long,
    val files: List<SelectedFile>,
    val transferCount: Int = 0,
    val isActive: Boolean = true
) {
    val totalBytes: Long get() = files.sumOf { it.sizeBytes }
}

data class NetworkStatus(
    val ipAddress: String = "",
    val interfaceName: String = "",
    val isConnected: Boolean = false,
    val serverPort: Int = 0,
    val isServerRunning: Boolean = false,
    val isAdvertising: Boolean = false,
    val isDiscovering: Boolean = false
)

data class ApkShareSession(
    val token: String,
    val url: String,
    val apkSizeBytes: Long,
    val sha256Prefix: String,
    val pin: String?,
    val expiresAtMs: Long,
    val downloadCount: Int = 0
)

data class BleNearbySignal(
    val address: String,
    val name: String,
    val rssi: Int,
    val lastSeenMs: Long = System.currentTimeMillis()
) {
    val proximityLabel: String
        get() = when {
            rssi >= -58 -> "Muito perto"
            rssi >= -72 -> "Perto"
            else -> "Alcance médio"
        }
}

data class WifiDirectPeer(
    val deviceAddress: String,
    val deviceName: String,
    val statusCode: Int
)

data class WifiDirectState(
    val isEnabled: Boolean = false,
    val isDiscovering: Boolean = false,
    val isConnected: Boolean = false,
    val isGroupOwner: Boolean = false,
    val groupOwnerIp: String = "",
    val peers: List<WifiDirectPeer> = emptyList(),
    val statusMessage: String = "Desativado"
)

data class DeviceSettings(
    val deviceName: String = Build.MODEL.ifBlank { "Android" },
    val visibility: VisibilityMode = VisibilityMode.EVERYONE,
    val verifySha256: Boolean = true,
    val requirePinByDefault: Boolean = true,
    val requireApprovalForVault: Boolean = true,
    val vaultDefaultExpiryMinutes: Int = 60,
    val defaultExpiryMinutes: Int = 60,
    val darkTheme: Boolean = true,
    val secondaryTempModeEnabled: Boolean = false,
    val secondaryTempExpiresAtMs: Long = 0L
)

enum class FileCategory {
    IMAGE, VIDEO, AUDIO, PDF, ARCHIVE, DOC, OTHER
}

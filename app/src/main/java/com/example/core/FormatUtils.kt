package com.example.core

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.FileCategory
import com.example.data.SelectedFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

object FormatUtils {
    private val ptBr = Locale("pt", "BR")

    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "0 B"
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(ptBr, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(ptBr, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(ptBr, "%.2f GB", gb)
    }

    fun formatSpeed(bytesPerSec: Double): String {
        if (bytesPerSec <= 0.0) return "0 KB/s"
        val kb = bytesPerSec / 1024.0
        if (kb < 1024.0) return String.format(ptBr, "%.0f KB/s", kb)
        val mb = kb / 1024.0
        return String.format(ptBr, "%.1f MB/s", mb)
    }

    fun formatCountdown(remainingMs: Long): String {
        if (remainingMs <= 0L) return "Expirado"
        val totalSeconds = remainingMs / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(ptBr, "%dh %02dm %02ds", hours, minutes, seconds)
        } else {
            String.format(ptBr, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatRelativeTime(timestampMs: Long): String {
        val now = System.currentTimeMillis()
        val diff = now - timestampMs
        if (diff < 60_000L) return "Agora mesmo"
        if (diff < 3_600_000L) return "Há ${diff / 60_000L} min"

        val calNow = Calendar.getInstance()
        val calTarget = Calendar.getInstance().apply { timeInMillis = timestampMs }
        val timeFmt = SimpleDateFormat("HH:mm", ptBr)
        return when {
            calNow.get(Calendar.YEAR) == calTarget.get(Calendar.YEAR) &&
                calNow.get(Calendar.DAY_OF_YEAR) == calTarget.get(Calendar.DAY_OF_YEAR) ->
                "Hoje, ${timeFmt.format(Date(timestampMs))}"
            calNow.get(Calendar.YEAR) == calTarget.get(Calendar.YEAR) &&
                calNow.get(Calendar.DAY_OF_YEAR) - calTarget.get(Calendar.DAY_OF_YEAR) == 1 ->
                "Ontem, ${timeFmt.format(Date(timestampMs))}"
            else -> SimpleDateFormat("dd/MM/yy • HH:mm", ptBr).format(Date(timestampMs))
        }
    }

    fun formatExpiryTime(expiresAtMs: Long): String {
        if (expiresAtMs <= 0L) return "Ativo até revogar"
        val remaining = expiresAtMs - System.currentTimeMillis()
        if (remaining <= 0L) return "Expirado"
        val totalMinutes = remaining / 60_000L
        return when {
            totalMinutes < 1L -> "Expira em < 1 min"
            totalMinutes < 60L -> "Expira em $totalMinutes min"
            totalMinutes < 24L * 60L -> {
                val hours = totalMinutes / 60L
                val mins = totalMinutes % 60L
                if (mins > 0L) "Expira em ${hours}h ${mins}m" else "Expira em ${hours}h"
            }
            else -> "Expira em ${SimpleDateFormat("dd/MM • HH:mm", ptBr).format(Date(expiresAtMs))}"
        }
    }

    fun startOfTodayMillis(): Long {
        return Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    fun categoryForMime(mimeType: String, fileName: String = ""): FileCategory {
        val lowerMime = mimeType.lowercase(Locale.ROOT)
        val lowerName = fileName.lowercase(Locale.ROOT)
        return when {
            lowerMime.startsWith("image/") -> FileCategory.IMAGE
            lowerMime.startsWith("video/") -> FileCategory.VIDEO
            lowerMime.startsWith("audio/") -> FileCategory.AUDIO
            lowerMime == "application/pdf" || lowerName.endsWith(".pdf") -> FileCategory.PDF
            lowerName.endsWith(".zip") || lowerName.endsWith(".rar") ||
                lowerName.endsWith(".7z") || lowerName.endsWith(".tar") ||
                lowerMime.contains("zip") || lowerMime.contains("compressed") -> FileCategory.ARCHIVE
            lowerMime.startsWith("text/") || lowerName.endsWith(".doc") ||
                lowerName.endsWith(".docx") || lowerName.endsWith(".xls") ||
                lowerName.endsWith(".xlsx") || lowerName.endsWith(".ppt") ||
                lowerName.endsWith(".pptx") || lowerName.endsWith(".txt") -> FileCategory.DOC
            else -> FileCategory.OTHER
        }
    }

    fun resolveSelectedFile(context: Context, uri: Uri): SelectedFile? {
        return runCatching {
            var name = "arquivo_${System.currentTimeMillis()}"
            var size = 0L
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        name = cursor.getString(nameIdx)
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        size = cursor.getLong(sizeIdx)
                    }
                }
            }
            val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
            SelectedFile(
                id = UUID.randomUUID().toString(),
                uri = uri,
                displayName = name,
                sizeBytes = size,
                mimeType = mime
            )
        }.getOrNull()
    }

    suspend fun computeSha256Prefix(context: Context, uri: Uri): String =
        withContext(Dispatchers.IO) {
            runCatching {
                val digest = MessageDigest.getInstance("SHA-256")
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val buffer = ByteArray(16 * 1024)
                    var read: Int
                    var total = 0L
                    // Cap fast preview hashing at 64 MB so huge videos stay snappy
                    val maxHashBytes = 64L * 1024L * 1024L
                    while (stream.read(buffer).also { read = it } != -1 && total < maxHashBytes) {
                        digest.update(buffer, 0, read)
                        total += read
                    }
                } ?: return@runCatching "indisponivel"
                digest.digest().take(6).joinToString("") { "%02x".format(it) }
            }.getOrDefault("erro")
        }

    fun computeFileSha256Prefix(file: File): String {
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { stream ->
                val buffer = ByteArray(16 * 1024)
                var read: Int
                var total = 0L
                val maxHashBytes = 64L * 1024L * 1024L
                while (stream.read(buffer).also { read = it } != -1 && total < maxHashBytes) {
                    digest.update(buffer, 0, read)
                    total += read
                }
            }
            digest.digest().take(6).joinToString("") { "%02x".format(it) }
        }.getOrDefault("erro")
    }
}

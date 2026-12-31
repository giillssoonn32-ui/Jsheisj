package com.example.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

object UninstallHelper {
    /**
     * Opens Android's official uninstall confirmation dialog for VeloShare itself.
     * Note: Android prohibits normal apps from silently uninstalling without user confirmation.
     * Using ACTION_DELETE on the app's own package requires no extra manifest permission.
     */
    fun openUninstallPrompt(context: Context): Boolean {
        val pkgUri = Uri.parse("package:${context.packageName}")
        val deleteIntent = Intent(Intent.ACTION_DELETE, pkgUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(deleteIntent) }.isSuccess) {
            return true
        }
        val appDetailsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(appDetailsIntent) }.isSuccess
    }

    fun daysRemaining(expiresAtMs: Long, nowMs: Long = System.currentTimeMillis()): Int {
        if (expiresAtMs <= 0L) return 0
        val diff = expiresAtMs - nowMs
        if (diff <= 0L) return 0
        return ((diff + 86_400_000L - 1L) / 86_400_000L).toInt().coerceAtLeast(1)
    }
}

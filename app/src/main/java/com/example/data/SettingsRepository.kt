package com.example.data

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.veloSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "veloshare_settings"
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val DEVICE_NAME = stringPreferencesKey("device_name")
        val VISIBILITY = stringPreferencesKey("visibility_mode")
        val VERIFY_SHA256 = booleanPreferencesKey("verify_sha256")
        val REQUIRE_PIN = booleanPreferencesKey("require_pin_default")
        val REQUIRE_APPROVAL_VAULT = booleanPreferencesKey("require_approval_vault")
        val VAULT_DEFAULT_EXPIRY = intPreferencesKey("vault_default_expiry_minutes")
        val DEFAULT_EXPIRY = intPreferencesKey("default_expiry_minutes")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val SECONDARY_TEMP_MODE = booleanPreferencesKey("secondary_temp_mode")
        val SECONDARY_TEMP_EXPIRES_AT = longPreferencesKey("secondary_temp_expires_at_ms")
    }

    private val fallbackDeviceName: String =
        Build.MODEL?.takeIf { it.isNotBlank() } ?: "Android VeloShare"

    val settingsFlow: Flow<DeviceSettings> = context.veloSettingsDataStore.data.map { prefs ->
        val visName = prefs[Keys.VISIBILITY] ?: VisibilityMode.EVERYONE.name
        val visibility = runCatching { VisibilityMode.valueOf(visName) }
            .getOrDefault(VisibilityMode.EVERYONE)

        DeviceSettings(
            deviceName = prefs[Keys.DEVICE_NAME]?.takeIf { it.isNotBlank() } ?: fallbackDeviceName,
            visibility = visibility,
            verifySha256 = prefs[Keys.VERIFY_SHA256] ?: true,
            requirePinByDefault = prefs[Keys.REQUIRE_PIN] ?: true,
            requireApprovalForVault = prefs[Keys.REQUIRE_APPROVAL_VAULT] ?: true,
            vaultDefaultExpiryMinutes = prefs[Keys.VAULT_DEFAULT_EXPIRY] ?: 60,
            defaultExpiryMinutes = prefs[Keys.DEFAULT_EXPIRY] ?: 60,
            darkTheme = prefs[Keys.DARK_THEME] ?: true,
            secondaryTempModeEnabled = prefs[Keys.SECONDARY_TEMP_MODE] ?: false,
            secondaryTempExpiresAtMs = prefs[Keys.SECONDARY_TEMP_EXPIRES_AT] ?: 0L
        )
    }

    suspend fun updateDeviceName(name: String) {
        val sanitized = name.trim().take(32).ifBlank { fallbackDeviceName }
        context.veloSettingsDataStore.edit { it[Keys.DEVICE_NAME] = sanitized }
    }

    suspend fun updateVisibility(mode: VisibilityMode) {
        context.veloSettingsDataStore.edit { it[Keys.VISIBILITY] = mode.name }
    }

    suspend fun updateVerifySha256(enabled: Boolean) {
        context.veloSettingsDataStore.edit { it[Keys.VERIFY_SHA256] = enabled }
    }

    suspend fun updateRequirePin(enabled: Boolean) {
        context.veloSettingsDataStore.edit { it[Keys.REQUIRE_PIN] = enabled }
    }

    suspend fun updateRequireApprovalForVault(enabled: Boolean) {
        context.veloSettingsDataStore.edit { it[Keys.REQUIRE_APPROVAL_VAULT] = enabled }
    }

    suspend fun updateVaultDefaultExpiry(minutes: Int) {
        context.veloSettingsDataStore.edit { it[Keys.VAULT_DEFAULT_EXPIRY] = minutes }
    }

    suspend fun updateDefaultExpiry(minutes: Int) {
        context.veloSettingsDataStore.edit { it[Keys.DEFAULT_EXPIRY] = minutes }
    }

    suspend fun updateDarkTheme(enabled: Boolean) {
        context.veloSettingsDataStore.edit { it[Keys.DARK_THEME] = enabled }
    }

    suspend fun enableSecondaryTempMode(days: Int = 30) {
        val expiresAt = System.currentTimeMillis() + days * 86_400_000L
        context.veloSettingsDataStore.edit {
            it[Keys.SECONDARY_TEMP_MODE] = true
            it[Keys.SECONDARY_TEMP_EXPIRES_AT] = expiresAt
        }
    }

    suspend fun disableSecondaryTempMode() {
        context.veloSettingsDataStore.edit {
            it[Keys.SECONDARY_TEMP_MODE] = false
            it[Keys.SECONDARY_TEMP_EXPIRES_AT] = 0L
        }
    }
}

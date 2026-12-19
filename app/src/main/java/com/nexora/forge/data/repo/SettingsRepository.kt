package com.nexora.forge.data.repo

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.nexora.forge.data.model.AppSettings
import com.nexora.forge.data.model.ProviderConfig
import com.nexora.forge.data.model.defaultProviders
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.settingsDataStore by preferencesDataStore(name = "forge_settings")

class SettingsRepository(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    private val settingsKey = stringPreferencesKey("settings_json")

    private val masterKey by lazy {
        MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
    }

    private val securePrefs by lazy {
        try {
            EncryptedSharedPreferences.create(
                context,
                "forge_secure_prefs",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (_: Exception) {
            // Fallback to regular prefs if encrypted prefs are unavailable on this device.
            context.getSharedPreferences("forge_secure_prefs_fallback", Context.MODE_PRIVATE)
        }
    }

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        val raw = prefs[settingsKey]
        val base = if (raw.isNullOrBlank()) {
            AppSettings()
        } else {
            runCatching { json.decodeFromString<AppSettings>(raw) }.getOrElse { AppSettings() }
        }
        mergeSecrets(base)
    }

    suspend fun getSettings(): AppSettings {
        return settingsFlow.first()
    }

    suspend fun saveSettings(settings: AppSettings) {
        // Save secrets
        val secureEditor = securePrefs.edit()
        // Clear old provider keys
        val existing = securePrefs.all.keys.filter { it.startsWith("provider_key_") }
        existing.forEach { secureEditor.remove(it) }
        settings.providers.forEach { p ->
            secureEditor.putString("provider_key_${p.id}", p.apiKey)
        }
        secureEditor.putString("github_token", settings.githubToken)
        secureEditor.apply()

        // Save non-secret settings
        val sanitized = settings.copy(
            githubToken = "",
            providers = settings.providers.map { it.copy(apiKey = "") }
        )
        context.settingsDataStore.edit { prefs ->
            prefs[settingsKey] = json.encodeToString(sanitized)
        }
    }

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val current = getSettings()
        saveSettings(transform(current))
    }

    private fun mergeSecrets(settings: AppSettings): AppSettings {
        val githubToken = securePrefs.getString("github_token", "") ?: ""
        val providers = settings.providers.map { p ->
            val key = securePrefs.getString("provider_key_${p.id}", "") ?: ""
            p.copy(apiKey = key)
        }
        // Ensure there's at least one provider
        val safeProviders = providers.ifEmpty { defaultProviders() }
        val activeId = if (safeProviders.any { it.id == settings.activeProviderId }) {
            settings.activeProviderId
        } else {
            safeProviders.first().id
        }
        return settings.copy(
            githubToken = githubToken,
            providers = safeProviders,
            activeProviderId = activeId
        )
    }

    fun getApiKey(providerId: String): String {
        return securePrefs.getString("provider_key_$providerId", "") ?: ""
    }

    fun getGithubToken(): String {
        return securePrefs.getString("github_token", "") ?: ""
    }
}

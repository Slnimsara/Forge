package com.nexora.forge.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.nexora.forge.ai.AiClient
import com.nexora.forge.data.model.AnimationLevel
import com.nexora.forge.data.model.AppSettings
import com.nexora.forge.data.model.ProviderConfig
import com.nexora.forge.data.model.ProviderType
import com.nexora.forge.data.model.ThemeMode
import com.nexora.forge.data.repo.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsViewModel(
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    val settings: StateFlow<AppSettings> = settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    fun updateProvider(provider: ProviderConfig) {
        viewModelScope.launch {
            settingsRepository.updateSettings { current ->
                val list = current.providers.map { if (it.id == provider.id) provider else it }
                current.copy(providers = list)
            }
        }
    }

    fun addProvider(provider: ProviderConfig) {
        viewModelScope.launch {
            settingsRepository.updateSettings { current ->
                current.copy(providers = current.providers + provider)
            }
        }
    }

    fun deleteProvider(providerId: String) {
        viewModelScope.launch {
            settingsRepository.updateSettings { current ->
                val remaining = current.providers.filterNot { it.id == providerId }
                val safe = remaining.ifEmpty { current.providers }
                val active = if (safe.any { it.id == current.activeProviderId }) current.activeProviderId else safe.first().id
                current.copy(providers = safe, activeProviderId = active)
            }
        }
    }

    fun setActiveProvider(id: String) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(activeProviderId = id) }
        }
    }

    fun updateGithub(token: String, owner: String) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(githubToken = token.trim(), githubOwner = owner.trim()) }
        }
    }

    fun updateStepLimit(limit: Int) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(agentStepLimit = limit.coerceIn(1, 100)) }
        }
    }

    fun updatePhoneControlEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(phoneControlEnabled = enabled) }
        }
    }

    fun updateAnimationLevel(level: AnimationLevel) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(animationLevel = level) }
        }
    }

    fun updateTheme(mode: ThemeMode) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(themeMode = mode) }
        }
    }

    suspend fun testConnection(provider: ProviderConfig): String {
        return withContext(Dispatchers.IO) {
            AiClient().testConnection(provider).fold(
                onSuccess = { it },
                onFailure = { "Connection failed: ${it.message}" }
            )
        }
    }

    companion object {
        fun factory(settingsRepository: SettingsRepository): ViewModelProvider.Factory {
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return SettingsViewModel(settingsRepository) as T
                }
            }
        }
    }
}

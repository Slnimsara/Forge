package com.nexora.forge.ui.screens.settings

import android.content.Intent
import android.provider.Settings
import android.view.View
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nexora.forge.ForgeApp
import com.nexora.forge.data.model.AnimationLevel
import com.nexora.forge.data.model.ProviderConfig
import com.nexora.forge.data.model.ProviderType
import com.nexora.forge.data.model.ThemeMode
import com.nexora.forge.data.model.defaultProviders
import com.nexora.forge.ui.components.hapticConfirm
import kotlinx.coroutines.launch
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    app: ForgeApp,
    onBack: () -> Unit,
    onHaptic: (View) -> Unit
) {
    val vm: SettingsViewModel = viewModel(factory = SettingsViewModel.factory(app.settingsRepository))
    val settings by vm.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var editingProvider by remember { mutableStateOf<ProviderConfig?>(null) }
    var testResult by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            SectionTitle("AI providers")
            Text(
                "Choose a provider, add your API key, and pick the active model.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            settings.providers.forEach { provider ->
                val isActive = provider.id == settings.activeProviderId
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isActive) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(provider.name, style = MaterialTheme.typography.titleMedium)
                                Text(provider.model, style = MaterialTheme.typography.bodySmall)
                            }
                            if (isActive) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = "Active", tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { editingProvider = provider }) { Text("Edit") }
                            OutlinedButton(onClick = { vm.setActiveProvider(provider.id) }) { Text("Set active") }
                            OutlinedButton(onClick = {
                                testing = true
                                testResult = null
                                scope.launch {
                                    testResult = vm.testConnection(provider)
                                    testing = false
                                }
                            }) {
                                Icon(Icons.Rounded.Science, contentDescription = null)
                                Spacer(modifier = Modifier.padding(horizontal = 2.dp))
                                Text("Test")
                            }
                            if (!provider.isPreset) {
                                IconButton(onClick = { vm.deleteProvider(provider.id) }) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete")
                                }
                            }
                        }
                    }
                }
            }

            OutlinedButton(onClick = {
                editingProvider = ProviderConfig(
                    id = UUID.randomUUID().toString(),
                    name = "Custom provider",
                    baseUrl = "https://api.example.com/v1",
                    model = "model-name",
                    type = ProviderType.OPENAI,
                    isPreset = false
                )
            }) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Spacer(modifier = Modifier.padding(horizontal = 4.dp))
                Text("Add provider")
            }

            if (testing) {
                Text("Testing connection...", style = MaterialTheme.typography.bodySmall)
            }
            if (testResult != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text(
                        testResult!!,
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            SectionTitle("GitHub")
            OutlinedTextField(
                value = settings.githubToken,
                onValueChange = { vm.updateGithub(it, settings.githubOwner) },
                label = { Text("GitHub token") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                shape = RoundedCornerShape(16.dp)
            )
            OutlinedTextField(
                value = settings.githubOwner,
                onValueChange = { vm.updateGithub(settings.githubToken, it) },
                label = { Text("GitHub owner (username or org)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(16.dp)
            )
            Text(
                "Token needs repo access so Forge can create repos, push code, read build logs, and download release APKs.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(8.dp))
            SectionTitle("Agent")
            OutlinedTextField(
                value = settings.agentStepLimit.toString(),
                onValueChange = { value ->
                    val n = value.filter { it.isDigit() }.toIntOrNull() ?: 30
                    vm.updateStepLimit(n)
                },
                label = { Text("Agent step limit") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(16.dp)
            )

            Spacer(modifier = Modifier.height(8.dp))
            SectionTitle("Phone control")
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Enable phone control")
                    Text(
                        "Lets the AI tap, type, scroll, and read your screen when you ask.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = settings.phoneControlEnabled,
                    onCheckedChange = { vm.updatePhoneControlEnabled(it) }
                )
            }
            OutlinedButton(onClick = {
                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) {
                Icon(Icons.Rounded.OpenInNew, contentDescription = null)
                Spacer(modifier = Modifier.padding(horizontal = 4.dp))
                Text("Open Accessibility settings")
            }

            Spacer(modifier = Modifier.height(8.dp))
            SectionTitle("Animation level")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                AnimationLevel.entries.forEach { level ->
                    FilterChip(
                        selected = settings.animationLevel == level,
                        onClick = { vm.updateAnimationLevel(level) },
                        label = { Text(level.name.lowercase().replaceFirstChar { it.uppercase() }) }
                    )
                }
            }
            Text(
                "Auto picks a level based on your device. Reduced keeps motion light on lower-end phones.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(8.dp))
            SectionTitle("Theme")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeMode.entries.forEach { mode ->
                    FilterChip(
                        selected = settings.themeMode == mode,
                        onClick = { vm.updateTheme(mode) },
                        label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    if (editingProvider != null) {
        val provider = editingProvider!!
        ProviderEditDialog(
            provider = provider,
            onDismiss = { editingProvider = null },
            onSave = { updated ->
                val exists = settings.providers.any { it.id == updated.id }
                if (exists) vm.updateProvider(updated) else vm.addProvider(updated)
                editingProvider = null
            }
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun ProviderEditDialog(
    provider: ProviderConfig,
    onDismiss: () -> Unit,
    onSave: (ProviderConfig) -> Unit
) {
    var name by rememberSaveable { mutableStateOf(provider.name) }
    var baseUrl by rememberSaveable { mutableStateOf(provider.baseUrl) }
    var apiKey by rememberSaveable { mutableStateOf(provider.apiKey) }
    var model by rememberSaveable { mutableStateOf(provider.model) }
    var type by rememberSaveable { mutableStateOf(provider.type.name) }
    var models by remember { mutableStateOf<List<String>>(emptyList()) }
    var modelFilter by rememberSaveable { mutableStateOf("") }
    var loadingModels by remember { mutableStateOf(false) }
    var modelsError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Provider") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(value = baseUrl, onValueChange = { baseUrl = it }, label = { Text("Base URL") }, singleLine = true)
                OutlinedTextField(value = apiKey, onValueChange = { apiKey = it }, label = { Text("API key") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                OutlinedTextField(value = model, onValueChange = { model = it }, label = { Text("Model") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        loadingModels = true
                        modelsError = null
                        scope.launch {
                            val p = provider.copy(name = name, baseUrl = baseUrl.trim(), apiKey = apiKey.trim(), model = model.trim(), type = runCatching { ProviderType.valueOf(type) }.getOrElse { ProviderType.OPENAI })
                            val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.nexora.forge.ai.AiClient().listModels(p) }
                            loadingModels = false
                            res.fold(onSuccess = { models = it }, onFailure = { modelsError = it.message ?: "Failed to load models" })
                        }
                    }) { Text(if (loadingModels) "Loading..." else "Fetch models") }
                }
                if (modelsError != null) {
                    Text(modelsError!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                if (models.isNotEmpty()) {
                    OutlinedTextField(value = modelFilter, onValueChange = { modelFilter = it }, label = { Text("Filter models") }, singleLine = true)
                    Column(modifier = Modifier.height(160.dp).verticalScroll(rememberScrollState())) {
                        models.filter { modelFilter.isBlank() || it.contains(modelFilter, ignoreCase = true) }.take(60).forEach { m ->
                            TextButton(onClick = { model = m }) { Text(m) }
                        }
                    }
                }
                Text("Type", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = type == "OPENAI", onClick = { type = "OPENAI" }, label = { Text("OpenAI") })
                    FilterChip(selected = type == "ANTHROPIC", onClick = { type = "ANTHROPIC" }, label = { Text("Anthropic") })
                }
                Text(
                    "Use OpenAI for OpenAI-compatible APIs (OpenAI, Gemini OpenAI endpoint, OpenRouter, DeepSeek, Groq, custom).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(
                    provider.copy(
                        name = name.trim().ifBlank { provider.name },
                        baseUrl = baseUrl.trim().trimEnd('/'),
                        apiKey = apiKey.trim(),
                        model = model.trim().ifBlank { provider.model },
                        type = runCatching { ProviderType.valueOf(type) }.getOrElse { ProviderType.OPENAI }
                    )
                )
            }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

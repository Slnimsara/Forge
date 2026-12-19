package com.nexora.forge.ui.screens.chat

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.nexora.forge.ai.AgentEvent
import com.nexora.forge.ai.AgentLoop
import com.nexora.forge.ai.AiClient
import com.nexora.forge.ai.ChatTurn
import com.nexora.forge.ai.ToolExecutor
import com.nexora.forge.data.model.Agent
import com.nexora.forge.data.model.BuildStatus
import com.nexora.forge.data.model.ChatMessage
import com.nexora.forge.data.model.ChatRole
import com.nexora.forge.data.model.Project
import com.nexora.forge.data.model.ProviderConfig
import com.nexora.forge.data.model.ToolStep
import com.nexora.forge.data.model.builtInAgents
import com.nexora.forge.data.repo.AgentRepository
import com.nexora.forge.data.repo.ChatRepository
import com.nexora.forge.data.repo.ProjectRepository
import com.nexora.forge.data.repo.SettingsRepository
import com.nexora.forge.github.GitHubClient
import com.nexora.forge.phone.PhoneController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

data class ChatUiState(
    val isRunning: Boolean = false,
    val status: String = "",
    val streamingText: String = "",
    val pendingDeleteConfirmation: PendingConfirmation? = null,
    val pendingPhoneConfirmation: Boolean = false,
    val error: String? = null,
    val previewLogs: String = "",
    val previewHtml: String = "",
    val buildLogs: String = "",
    val lastUsage: String = ""
)

data class PendingConfirmation(
    val title: String,
    val detail: String,
    val onResult: (Boolean) -> Unit
)

class ChatViewModel(
    private val appContext: Context,
    private val projectId: String,
    private val projectRepository: ProjectRepository,
    private val chatRepository: ChatRepository,
    private val settingsRepository: SettingsRepository,
    private val agentRepository: AgentRepository
) : ViewModel() {

    val project: StateFlow<Project?> = projectRepository.observeProject(projectId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val messages: StateFlow<List<ChatMessage>> = chatRepository.observeMessages(projectId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val agents: StateFlow<List<Agent>> = agentRepository.observeAgents()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), builtInAgents())

    private val _ui = MutableStateFlow(ChatUiState())
    val ui: StateFlow<ChatUiState> = _ui.asStateFlow()

    private val aiClient = AiClient()
    private val phoneController = PhoneController(appContext)

    @Volatile
    private var stopRequested = false
    private var runJob: Job? = null

    fun clearError() { _ui.value = _ui.value.copy(error = null) }

    fun stop() {
        stopRequested = true
        _ui.value = _ui.value.copy(status = "Stopping...")
    }

    fun updatePreviewHtml() {
        viewModelScope.launch(Dispatchers.IO) {
            val p = projectRepository.getProject(projectId) ?: return@launch
            val dir = projectRepository.projectDir(p)
            val index = File(dir, "index.html")
            val html = if (index.exists()) index.readText() else "<html><body><p>No index.html yet.</p></body></html>"
            _ui.value = _ui.value.copy(previewHtml = html)
        }
    }

    fun appendPreviewLog(line: String) {
        val current = _ui.value.previewLogs
        val next = (current + "\n" + line).takeLast(8000)
        _ui.value = _ui.value.copy(previewLogs = next.trim())
    }

    fun clearPreviewLogs() { _ui.value = _ui.value.copy(previewLogs = "") }

    fun resolveDeleteConfirmation(allowed: Boolean) {
        val pending = _ui.value.pendingDeleteConfirmation ?: return
        _ui.value = _ui.value.copy(pendingDeleteConfirmation = null)
        pending.onResult(allowed)
    }

    fun resolvePhoneConfirmation(allowed: Boolean) {
        _ui.value = _ui.value.copy(pendingPhoneConfirmation = false)
        phoneConfirmationResult?.invoke(allowed)
        phoneConfirmationResult = null
    }

    private var phoneConfirmationResult: ((Boolean) -> Unit)? = null

    fun sendMessage(userText: String, activeProvider: ProviderConfig, stepLimit: Int, agent: Agent) {
        if (userText.isBlank() || _ui.value.isRunning) return
        val p = project.value ?: return
        stopRequested = false

        val userMsg = ChatMessage(projectId = projectId, role = ChatRole.USER, content = userText.trim())
        runJob = viewModelScope.launch {
            chatRepository.saveMessage(userMsg)
            _ui.value = _ui.value.copy(isRunning = true, status = "Starting...", streamingText = "", error = null)

            val history = buildHistory()
            val totalSteps = AtomicInteger(0)

            fun makeExecutor(currentAgent: Agent, depth: Int): ToolExecutor {
                return ToolExecutor(
                    context = appContext,
                    projectRepository = projectRepository,
                    settingsRepository = settingsRepository,
                    phoneController = phoneController,
                    onPreviewRequested = {
                        updatePreviewHtml()
                        val logs = _ui.value.previewLogs
                        if (logs.isBlank()) "Preview refreshed. No console logs yet." else "Preview refreshed. Console logs:\n$logs"
                    },
                    onInstallApkRequested = { owner, repo, token -> installApk(owner, repo, token) },
                    onConfirmDestructive = { title, detail -> waitForDeleteConfirmation(title, detail) },
                    onConfirmPhoneControl = { waitForPhoneConfirmation() },
                    allowedTools = currentAgent.allowedTools.toSet(),
                    delegateHandler = { agentName, task ->
                        if (depth >= 2) {
                            "Delegation blocked: max nesting depth (2) reached."
                        } else if (totalSteps.get() >= 30) {
                            "Delegation blocked: total step limit (30) reached."
                        } else {
                            val target = agentRepository.getAgentByName(agentName)
                                ?: return@ToolExecutor "Unknown agent: $agentName"
                            val subBuffer = StringBuilder()
                            val subSteps = mutableListOf<ToolStep>()
                            val subMsgId = UUID.randomUUID().toString()
                            val subExecutor = makeExecutor(target, depth + 1)
                            val subLoop = AgentLoop(aiClient, subExecutor)
                            val subProvider = resolveProviderForAgent(target, activeProvider)
                            val remaining = (30 - totalSteps.get()).coerceAtLeast(1).coerceAtMost(target.maxSteps)
                            subLoop.run(
                                project = p,
                                userMessage = task,
                                history = emptyList(),
                                provider = subProvider,
                                maxSteps = remaining,
                                shouldStop = { stopRequested || totalSteps.get() >= 30 },
                                onEvent = { event ->
                                    when (event) {
                                        is AgentEvent.Status -> _ui.value = _ui.value.copy(status = event.message)
                                        is AgentEvent.AssistantText -> { subBuffer.clear(); subBuffer.append(event.text) }
                                        is AgentEvent.ToolStarted -> { totalSteps.incrementAndGet(); subSteps.add(event.step.copy(name = "${target.name}: ${event.step.name}")) }
                                        is AgentEvent.ToolFinished -> {
                                            val idx = subSteps.indexOfFirst { it.id == event.step.id }
                                            val labeled = event.step.copy(name = "${target.name}: ${event.step.name}", summary = "[${target.name}] ${event.step.summary}")
                                            if (idx >= 0) subSteps[idx] = labeled else subSteps.add(labeled)
                                            chatRepository.saveMessage(ChatMessage(id = subMsgId, projectId = projectId, role = ChatRole.ASSISTANT, content = subBuffer.toString().trim(), toolSteps = subSteps.toList(), agentName = target.name, agentIcon = target.icon))
                                        }
                                        is AgentEvent.Error -> subBuffer.append("\n[${target.name} error] ${event.message}")
                                        is AgentEvent.Usage -> {
                                            val est = estimateCostUsd(event.totalTokens)
                                            _ui.value = _ui.value.copy(lastUsage = "Tokens: ${event.totalTokens} (in ${event.promptTokens} / out ${event.completionTokens})${if (est.isNotBlank()) " • est. $est" else ""}")
                                        }
                                        is AgentEvent.Done -> {}
                                        is AgentEvent.TextDelta -> {}
                                    }
                                },
                                agentName = target.name,
                                agentPrompt = target.systemPrompt,
                                allowedTools = target.allowedTools,
                                depth = depth + 1
                            )
                            subExecutor.endPhoneSessionIfNeeded()
                            val out = subBuffer.toString().trim().ifBlank { "(no text response)" }
                            "Agent ${target.name} result:\n$out"
                        }
                    }
                )
            }

            val toolExecutor = makeExecutor(agent, 0)
            val loop = AgentLoop(aiClient, toolExecutor)
            var assistantBuffer = StringBuilder()
            val toolSteps = mutableListOf<ToolStep>()
            var assistantMessageId = UUID.randomUUID().toString()

            fun flushAssistant() {
                val text = assistantBuffer.toString().trim()
                if (text.isEmpty() && toolSteps.isEmpty()) return
                val msg = ChatMessage(
                    id = assistantMessageId,
                    projectId = projectId,
                    role = ChatRole.ASSISTANT,
                    content = text,
                    toolSteps = toolSteps.toList(),
                    createdAt = System.currentTimeMillis(),
                    agentName = agent.name,
                    agentIcon = agent.icon
                )
                viewModelScope.launch { chatRepository.saveMessage(msg) }
            }

            try {
                val provider = resolveProviderForAgent(agent, activeProvider)
                loop.run(
                    project = p,
                    userMessage = userText.trim(),
                    history = history,
                    provider = provider,
                    maxSteps = minOf(stepLimit.coerceIn(1, 30), agent.maxSteps.coerceIn(1, 30), (30 - totalSteps.get()).coerceAtLeast(1)),
                    shouldStop = { stopRequested || totalSteps.get() >= 30 },
                    onEvent = { event ->
                        when (event) {
                            is AgentEvent.Status -> _ui.value = _ui.value.copy(status = event.message)
                            is AgentEvent.TextDelta -> {
                                assistantBuffer.append(event.text)
                                _ui.value = _ui.value.copy(streamingText = assistantBuffer.toString())
                            }
                            is AgentEvent.AssistantText -> {
                                assistantBuffer = StringBuilder(event.text)
                                _ui.value = _ui.value.copy(streamingText = assistantBuffer.toString())
                                flushAssistant()
                            }
                            is AgentEvent.ToolStarted -> { totalSteps.incrementAndGet(); toolSteps.add(event.step); flushAssistant() }
                            is AgentEvent.ToolFinished -> {
                                val idx = toolSteps.indexOfFirst { it.id == event.step.id }
                                if (idx >= 0) toolSteps[idx] = event.step else toolSteps.add(event.step)
                                _ui.value = _ui.value.copy(status = event.step.summary)
                                flushAssistant()
                            }
                            is AgentEvent.Error -> {
                                _ui.value = _ui.value.copy(error = event.message, status = "")
                                chatRepository.saveMessage(ChatMessage(projectId = projectId, role = ChatRole.ASSISTANT, content = event.message, agentName = agent.name, agentIcon = agent.icon))
                            }
                            is AgentEvent.Usage -> {
                                val est = estimateCostUsd(event.totalTokens)
                                _ui.value = _ui.value.copy(lastUsage = "Tokens: ${event.totalTokens} (in ${event.promptTokens} / out ${event.completionTokens})${if (est.isNotBlank()) " • est. $est" else ""}")
                            }
                            is AgentEvent.Done -> _ui.value = _ui.value.copy(status = event.summary)
                        }
                    },
                    agentName = agent.name,
                    agentPrompt = agent.systemPrompt,
                    allowedTools = agent.allowedTools,
                    depth = 0
                )
            } finally {
                toolExecutor.endPhoneSessionIfNeeded()
                _ui.value = _ui.value.copy(isRunning = false, streamingText = "")
                projectRepository.updateProject(p)
            }
        }
    }

    private suspend fun resolveProviderForAgent(agent: Agent, fallback: ProviderConfig): ProviderConfig {
        val settings = settingsRepository.getSettings()
        val byId = settings.providers.firstOrNull { it.id == agent.providerId }
        val chosen = byId ?: fallback
        return if (agent.model.isNotBlank()) chosen.copy(model = agent.model) else chosen
    }

    private suspend fun buildHistory(): List<ChatTurn> {
        val msgs = chatRepository.getMessages(projectId)
        val recent = msgs.takeLast(40)
        val turns = mutableListOf<ChatTurn>()
        for (m in recent) {
            when (m.role) {
                ChatRole.USER -> turns.add(ChatTurn(role = "user", text = m.content))
                ChatRole.ASSISTANT -> {
                    if (m.content.isNotBlank()) turns.add(ChatTurn(role = "assistant", text = m.content))
                    if (m.toolSteps.isNotEmpty() && m.content.isBlank()) {
                        val summary = m.toolSteps.joinToString("\n") { "- ${it.summary}${if (it.isError) " (error)" else ""}" }
                        turns.add(ChatTurn(role = "assistant", text = "Tool actions:\n$summary"))
                    }
                }
                else -> {}
            }
        }
        return turns
    }

    private suspend fun waitForDeleteConfirmation(title: String, detail: String): Boolean {
        return suspendCancellableCoroutine { cont ->
            _ui.value = _ui.value.copy(
                pendingDeleteConfirmation = PendingConfirmation(title, detail) { allowed ->
                    if (cont.isActive) cont.resume(allowed)
                }
            )
        }
    }

    private suspend fun waitForPhoneConfirmation(): Boolean {
        val settings = settingsRepository.getSettings()
        if (!settings.hasSeenPhoneControlDisclaimer) {
            settingsRepository.updateSettings { it.copy(hasSeenPhoneControlDisclaimer = true) }
        }
        return suspendCancellableCoroutine { cont ->
            phoneConfirmationResult = { allowed -> if (cont.isActive) cont.resume(allowed) }
            _ui.value = _ui.value.copy(pendingPhoneConfirmation = true)
        }
    }

    private suspend fun installApk(owner: String, repo: String, token: String): String {
        return withContext(Dispatchers.IO) {
            try {
                val client = GitHubClient(token)
                val url = client.getLatestReleaseApkUrl(owner, repo).getOrThrow()
                val apksDir = File(appContext.cacheDir, "apks")
                apksDir.mkdirs()
                val outFile = File(apksDir, "forge-latest.apk")
                client.downloadToFile(url, outFile).getOrThrow()
                withContext(Dispatchers.Main) {
                    val uri = androidx.core.content.FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", outFile)
                    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, "application/vnd.android.package-archive")
                        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    appContext.startActivity(intent)
                }
                "Installer opened for the latest APK."
            } catch (t: Throwable) {
                "Install failed: ${t.message}"
            }
        }
    }

    fun installLatestApk() {
        viewModelScope.launch {
            val p = projectRepository.getProject(projectId) ?: return@launch
            val settings = settingsRepository.getSettings()
            val token = settings.githubToken
            if (token.isBlank()) { _ui.value = _ui.value.copy(buildLogs = "GitHub token is missing. Add it in Settings."); return@launch }
            val owner = settings.githubOwner.ifBlank {
                GitHubClient(token).getAuthenticatedUser().getOrElse { _ui.value = _ui.value.copy(buildLogs = "Could not determine GitHub owner: ${it.message}"); return@launch }
            }
            val repo = p.githubRepoName.ifBlank { com.nexora.forge.data.repo.ProjectRepository.sanitizeName(p.name) }
            _ui.value = _ui.value.copy(buildLogs = "Downloading latest APK...")
            val result = installApk(owner, repo, token)
            _ui.value = _ui.value.copy(buildLogs = result)
        }
    }

    fun refreshBuildStatus() {
        viewModelScope.launch(Dispatchers.IO) {
            val p = projectRepository.getProject(projectId) ?: return@launch
            val settings = settingsRepository.getSettings()
            val token = settings.githubToken
            if (token.isBlank()) { _ui.value = _ui.value.copy(buildLogs = "GitHub token is missing. Add it in Settings."); return@launch }
            val owner = settings.githubOwner.ifBlank {
                GitHubClient(token).getAuthenticatedUser().getOrElse { _ui.value = _ui.value.copy(buildLogs = "Could not determine GitHub owner: ${it.message}"); return@launch }
            }
            val repo = p.githubRepoName.ifBlank { com.nexora.forge.data.repo.ProjectRepository.sanitizeName(p.name) }
            val result = GitHubClient(token).getLatestBuildStatus(owner, repo)
            result.fold(
                onSuccess = { info ->
                    val status = when {
                        info.status == "no_runs" -> BuildStatus.NOT_STARTED
                        info.conclusion == "success" -> BuildStatus.SUCCESS
                        info.conclusion == "failure" -> BuildStatus.FAILED
                        info.status == "in_progress" || info.status == "queued" -> BuildStatus.BUILDING
                        else -> p.buildStatus
                    }
                    projectRepository.updateBuildStatus(projectId, status, info.conclusion.ifBlank { info.status })
                    val log = buildString {
                        append("Status: ${info.status}")
                        if (info.conclusion.isNotBlank()) append("\nConclusion: ${info.conclusion}")
                        if (info.htmlUrl.isNotBlank()) append("\nRun: ${info.htmlUrl}")
                        if (info.failureLog.isNotBlank()) append("\n\n${info.failureLog}")
                    }
                    _ui.value = _ui.value.copy(buildLogs = log)
                },
                onFailure = { _ui.value = _ui.value.copy(buildLogs = "Failed to fetch build status: ${it.message}") }
            )
        }
    }

    companion object {
        fun factory(
            appContext: Context,
            projectId: String,
            projectRepository: ProjectRepository,
            chatRepository: ChatRepository,
            settingsRepository: SettingsRepository,
            agentRepository: AgentRepository
        ): ViewModelProvider.Factory {
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return ChatViewModel(appContext, projectId, projectRepository, chatRepository, settingsRepository, agentRepository) as T
                }
            }
        }
    }
}

private fun estimateCostUsd(totalTokens: Int): String {
    if (totalTokens <= 0) return ""
    // Rough generic estimate when provider does not return pricing; shown as estimate only.
    val usd = (totalTokens / 1000.0) * 0.002
    return "$" + String.format("%.4f", usd)
}

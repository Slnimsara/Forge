package com.nexora.forge.ui.screens.build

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
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.nexora.forge.ForgeApp
import com.nexora.forge.data.model.BuildStatus
import com.nexora.forge.data.model.Project
import com.nexora.forge.github.GitHubClient
import com.nexora.forge.ui.components.BuildStatusChip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BuildScreen(
    app: ForgeApp,
    projectId: String,
    onBack: () -> Unit,
    onHaptic: (android.view.View) -> Unit
) {
    val scope = rememberCoroutineScope()
    var project by remember { mutableStateOf<Project?>(null) }
    var logs by remember { mutableStateOf("") }

    suspend fun loadProject() {
        project = app.projectRepository.getProject(projectId)
    }

    androidx.compose.runtime.LaunchedEffect(projectId) { loadProject() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Build") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = {
                        scope.launch {
                            loadProject()
                            val p = project ?: return@launch
                            val settings = app.settingsRepository.getSettings()
                            val token = settings.githubToken
                            if (token.isBlank()) { logs = "GitHub token is missing. Add it in Settings."; return@launch }
                            val owner = settings.githubOwner.ifBlank {
                                GitHubClient(token).getAuthenticatedUser().getOrElse {
                                    logs = "Could not determine GitHub owner: ${it.message}"
                                    return@launch
                                }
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
                                    app.projectRepository.updateBuildStatus(projectId, status, info.conclusion.ifBlank { info.status })
                                    logs = buildString {
                                        append("Status: ${info.status}")
                                        if (info.conclusion.isNotBlank()) append("\nConclusion: ${info.conclusion}")
                                        if (info.htmlUrl.isNotBlank()) append("\nRun: ${info.htmlUrl}")
                                        if (info.failureLog.isNotBlank()) append("\n\n${info.failureLog}")
                                    }
                                    loadProject()
                                },
                                onFailure = { logs = "Failed to fetch build status: ${it.message}" }
                            )
                        }
                    }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh status")
                    }
                }
            )
        }
    ) { padding ->
        BuildPanel(
            project = project,
            buildLogs = logs,
            onRefresh = {
                scope.launch {
                    loadProject()
                    val p = project ?: return@launch
                    val settings = app.settingsRepository.getSettings()
                    val token = settings.githubToken
                    if (token.isBlank()) { logs = "GitHub token is missing. Add it in Settings."; return@launch }
                    val owner = settings.githubOwner.ifBlank {
                        GitHubClient(token).getAuthenticatedUser().getOrElse {
                            logs = "Could not determine GitHub owner: ${it.message}"
                            return@launch
                        }
                    }
                    val repo = p.githubRepoName.ifBlank { com.nexora.forge.data.repo.ProjectRepository.sanitizeName(p.name) }
                    val result = GitHubClient(token).getLatestBuildStatus(owner, repo)
                    result.fold(
                        onSuccess = { info ->
                            logs = buildString {
                                append("Status: ${info.status}")
                                if (info.conclusion.isNotBlank()) append("\nConclusion: ${info.conclusion}")
                                if (info.htmlUrl.isNotBlank()) append("\nRun: ${info.htmlUrl}")
                                if (info.failureLog.isNotBlank()) append("\n\n${info.failureLog}")
                            }
                            val status = when {
                                info.status == "no_runs" -> BuildStatus.NOT_STARTED
                                info.conclusion == "success" -> BuildStatus.SUCCESS
                                info.conclusion == "failure" -> BuildStatus.FAILED
                                info.status == "in_progress" || info.status == "queued" -> BuildStatus.BUILDING
                                else -> p.buildStatus
                            }
                            app.projectRepository.updateBuildStatus(projectId, status, info.conclusion.ifBlank { info.status })
                            loadProject()
                        },
                        onFailure = { logs = "Failed to fetch build status: ${it.message}" }
                    )
                }
            },
            onInstall = {
                scope.launch {
                    val p = project ?: return@launch
                    val settings = app.settingsRepository.getSettings()
                    val token = settings.githubToken
                    if (token.isBlank()) { logs = "GitHub token is missing. Add it in Settings."; return@launch }
                    val owner = settings.githubOwner.ifBlank {
                        GitHubClient(token).getAuthenticatedUser().getOrElse {
                            logs = "Could not determine GitHub owner: ${it.message}"
                            return@launch
                        }
                    }
                    val repo = p.githubRepoName.ifBlank { com.nexora.forge.data.repo.ProjectRepository.sanitizeName(p.name) }
                    logs = "Downloading latest APK..."
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            val client = GitHubClient(token)
                            val url = client.getLatestReleaseApkUrl(owner, repo).getOrThrow()
                            val apksDir = java.io.File(app.cacheDir, "apks")
                            apksDir.mkdirs()
                            val outFile = java.io.File(apksDir, "forge-latest.apk")
                            client.downloadToFile(url, outFile).getOrThrow()
                            val uri = androidx.core.content.FileProvider.getUriForFile(
                                app,
                                "${app.packageName}.fileprovider",
                                outFile
                            )
                            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                                setDataAndType(uri, "application/vnd.android.package-archive")
                                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            app.startActivity(intent)
                            "Installer opened for the latest APK."
                        }.getOrElse { "Install failed: ${it.message}" }
                    }
                    logs = result
                }
            },
            modifier = Modifier.padding(padding).fillMaxSize()
        )
    }
}

@Composable
fun BuildPanel(
    project: Project?,
    buildLogs: String,
    onRefresh: () -> Unit,
    onInstall: () -> Unit,
    modifier: Modifier = Modifier
) {
    val status = project?.buildStatus ?: BuildStatus.NOT_STARTED
    Column(
        modifier = modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState())
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Build status", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = onRefresh) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh")
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        BuildStatusChip(status = status)

        Spacer(modifier = Modifier.height(16.dp))
        BuildStepRow("Pushed", done = status != BuildStatus.NOT_STARTED, active = status == BuildStatus.PUSHING)
        BuildStepRow("Building", done = status == BuildStatus.SUCCESS || status == BuildStatus.FAILED, active = status == BuildStatus.BUILDING)
        BuildStepRow("Done", done = status == BuildStatus.SUCCESS, active = false, isError = status == BuildStatus.FAILED)

        Spacer(modifier = Modifier.height(16.dp))
        if (status == BuildStatus.SUCCESS) {
            Button(onClick = onInstall, shape = RoundedCornerShape(16.dp)) {
                Icon(Icons.Rounded.Download, contentDescription = null)
                Spacer(modifier = Modifier.padding(horizontal = 4.dp))
                Text("Install APK")
            }
            Spacer(modifier = Modifier.height(12.dp))
        }

        Text("Details", style = MaterialTheme.typography.labelLarge)
        Spacer(modifier = Modifier.height(8.dp))
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = buildLogs.ifBlank { "No build logs yet. Push a project to GitHub to start a build." },
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.padding(12.dp)
            )
        }
    }
}

@Composable
private fun BuildStepRow(label: String, done: Boolean, active: Boolean, isError: Boolean = false) {
    val color = when {
        isError -> MaterialTheme.colorScheme.error
        done -> MaterialTheme.colorScheme.primary
        active -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.outline
    }
    Row(
        modifier = Modifier.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(color = color, shape = RoundedCornerShape(8.dp)) {
            Text(
                text = when {
                    isError -> "!"
                    done -> "OK"
                    active -> "..."
                    else -> " "
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (done || active || isError) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
        Spacer(modifier = Modifier.padding(horizontal = 6.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = if (done || active || isError) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

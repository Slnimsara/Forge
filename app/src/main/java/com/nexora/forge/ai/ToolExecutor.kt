package com.nexora.forge.ai

import android.content.Context
import com.nexora.forge.data.model.Project
import com.nexora.forge.data.repo.ProjectRepository
import com.nexora.forge.data.repo.SettingsRepository
import com.nexora.forge.github.GitHubClient
import com.nexora.forge.phone.PhoneController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class ToolExecutor(
    private val context: Context,
    private val projectRepository: ProjectRepository,
    private val settingsRepository: SettingsRepository,
    private val phoneController: PhoneController,
    private val onPreviewRequested: suspend () -> String,
    private val onInstallApkRequested: suspend (owner: String, repo: String, token: String) -> String,
    private val onConfirmDestructive: suspend (action: String, detail: String) -> Boolean,
    private val onConfirmPhoneControl: suspend () -> Boolean,
    private val allowedTools: Set<String>? = null,
    private val delegateHandler: (suspend (agentName: String, task: String) -> String)? = null
) {
    private var phoneSessionStarted = false
    private var phoneControlConfirmedThisSession = false

    private val writeTools = setOf("write_file", "delete_file", "github_push")
    private val phoneTools = setOf("phone_open_app","phone_tap","phone_tap_text","phone_type","phone_scroll","phone_back","phone_home","phone_read_screen")

    suspend fun execute(
        project: Project,
        toolName: String,
        args: Map<String, String>
    ): String = withContext(Dispatchers.IO) {
        if (allowedTools != null && toolName !in allowedTools) {
            return@withContext "Tool not allowed for this agent: $toolName"
        }
        // Hard safety: read-only enforcement based on agent policy (no write/phone)
        if (allowedTools != null) {
            val readOnly = allowedTools.none { it in writeTools || it in phoneTools || it == "install_latest_apk" }
            if (readOnly && (toolName in writeTools || toolName in phoneTools || toolName == "install_latest_apk")) {
                return@withContext "Blocked: read-only agent cannot use $toolName"
            }
        }
        when (toolName) {
            "write_file" -> writeFile(project, args["path"].orEmpty(), args["content"] ?: "")
            "read_file" -> readFile(project, args["path"].orEmpty())
            "list_files" -> listFiles(project)
            "delete_file" -> deleteFile(project, args["path"].orEmpty())
            "run_preview" -> runPreview()
            "github_push" -> githubPush(project, args["message"].orEmpty().ifBlank { "Update from Forge" })
            "github_build_status" -> githubBuildStatus(project)
            "install_latest_apk" -> installLatestApk(project)
            "phone_open_app" -> phoneAction { phoneController.openAppByName(args["name"].orEmpty()) }
            "phone_tap" -> phoneAction {
                val x = args["x"]?.toFloatOrNull() ?: return@phoneAction Result.failure(IllegalArgumentException("Missing x"))
                val y = args["y"]?.toFloatOrNull() ?: return@phoneAction Result.failure(IllegalArgumentException("Missing y"))
                phoneController.tap(x, y)
            }
            "phone_tap_text" -> phoneAction { phoneController.tapText(args["text"].orEmpty()) }
            "phone_type" -> phoneAction { phoneController.type(args["text"].orEmpty()) }
            "phone_scroll" -> phoneAction { phoneController.scroll(args["direction"].orEmpty().ifBlank { "down" }) }
            "phone_back" -> phoneAction { phoneController.back() }
            "phone_home" -> phoneAction { phoneController.home() }
            "phone_read_screen" -> phoneAction { phoneController.readScreen() }
            "delegate_to_agent" -> {
                val name = args["agentName"].orEmpty().trim()
                val task = args["task"].orEmpty().trim()
                if (name.isBlank() || task.isBlank()) return@withContext "agentName and task are required."
                val handler = delegateHandler ?: return@withContext "Delegation is not available."
                handler(name, task)
            }
            else -> "Unknown tool: $toolName"
        }
    }

    fun endPhoneSessionIfNeeded() {
        if (phoneSessionStarted) {
            phoneController.endSession()
            phoneSessionStarted = false
        }
    }

    private suspend fun writeFile(project: Project, path: String, content: String): String {
        val file = resolveProjectFile(project, path) ?: return "Invalid path."
        file.parentFile?.mkdirs()
        file.writeText(content)
        projectRepository.updateProject(project)
        return "Wrote ${relativePath(project, file)} (${content.length} chars)"
    }

    private suspend fun readFile(project: Project, path: String): String {
        val file = resolveProjectFile(project, path) ?: return "Invalid path."
        if (!file.exists() || !file.isFile) return "File not found: $path"
        val text = file.readText()
        return if (text.length > 12000) text.take(12000) + "\n...(truncated)" else text
    }

    private fun listFiles(project: Project): String {
        val dir = projectRepository.projectDir(project)
        if (!dir.exists()) return "(no files)"
        val files = dir.walkTopDown()
            .filter { it.isFile }
            .filter { !it.absolutePath.contains("/.git/") }
            .map { relativePath(project, it) }
            .sorted()
            .toList()
        if (files.isEmpty()) return "(no files)"
        return files.joinToString("\n")
    }

    private suspend fun deleteFile(project: Project, path: String): String {
        val file = resolveProjectFile(project, path) ?: return "Invalid path."
        if (!file.exists()) return "File not found: $path"
        val rel = relativePath(project, file)
        val allowed = onConfirmDestructive("Delete file", "Delete $rel from this project?")
        if (!allowed) return "Delete cancelled by user."
        val ok = if (file.isDirectory) file.deleteRecursively() else file.delete()
        if (!ok) return "Failed to delete $rel"
        projectRepository.updateProject(project)
        return "Deleted $rel"
    }

    private suspend fun runPreview(): String {
        return onPreviewRequested()
    }

    private suspend fun githubPush(project: Project, message: String): String {
        val settings = settingsRepository.getSettings()
        val token = settings.githubToken
        if (token.isBlank()) return "GitHub token is missing. Add it in Settings."
        val owner = settings.githubOwner.ifBlank {
            GitHubClient(token).getAuthenticatedUser().getOrElse {
                return "Could not determine GitHub owner: ${it.message}"
            }
        }
        val repo = project.githubRepoName.ifBlank { ProjectRepository.sanitizeName(project.name) }
        val dir = projectRepository.projectDir(project)
        return GitHubClient(token).pushProject(owner, repo, dir, message).fold(
            onSuccess = { it },
            onFailure = { "GitHub push failed: ${it.message}" }
        )
    }

    private suspend fun githubBuildStatus(project: Project): String {
        val settings = settingsRepository.getSettings()
        val token = settings.githubToken
        if (token.isBlank()) return "GitHub token is missing. Add it in Settings."
        val owner = settings.githubOwner.ifBlank {
            GitHubClient(token).getAuthenticatedUser().getOrElse {
                return "Could not determine GitHub owner: ${it.message}"
            }
        }
        val repo = project.githubRepoName.ifBlank { ProjectRepository.sanitizeName(project.name) }
        return GitHubClient(token).getLatestBuildStatus(owner, repo).fold(
            onSuccess = { info ->
                buildString {
                    append("Status: ${info.status}")
                    if (info.conclusion.isNotBlank()) append(", conclusion: ${info.conclusion}")
                    if (info.htmlUrl.isNotBlank()) append("\nRun: ${info.htmlUrl}")
                    if (info.failureLog.isNotBlank()) {
                        append("\n\nFailure log (tail):\n")
                        append(info.failureLog)
                    }
                }
            },
            onFailure = { "Failed to get build status: ${it.message}" }
        )
    }

    private suspend fun installLatestApk(project: Project): String {
        val settings = settingsRepository.getSettings()
        val token = settings.githubToken
        if (token.isBlank()) return "GitHub token is missing. Add it in Settings."
        val owner = settings.githubOwner.ifBlank {
            GitHubClient(token).getAuthenticatedUser().getOrElse {
                return "Could not determine GitHub owner: ${it.message}"
            }
        }
        val repo = project.githubRepoName.ifBlank { ProjectRepository.sanitizeName(project.name) }
        return onInstallApkRequested(owner, repo, token)
    }

    private suspend fun phoneAction(action: suspend () -> Result<String>): String {
        val settings = settingsRepository.getSettings()
        val readyError = phoneController.ensureReady(settings.phoneControlEnabled)
        if (readyError != null) return readyError

        if (!phoneControlConfirmedThisSession) {
            val ok = onConfirmPhoneControl()
            if (!ok) return "Phone control cancelled by user."
            phoneControlConfirmedThisSession = true
        }

        if (!phoneSessionStarted) {
            phoneController.beginSession()
            phoneSessionStarted = true
        }

        return action().fold(
            onSuccess = { it },
            onFailure = { "Phone action failed: ${it.message}" }
        )
    }

    private fun resolveProjectFile(project: Project, path: String): File? {
        val clean = path.trim().removePrefix("/").replace("\\", "/")
        if (clean.isBlank()) return null
        if (clean.contains("..")) return null
        val root = projectRepository.projectDir(project)
        val file = File(root, clean).canonicalFile
        val rootCanonical = root.canonicalFile
        return if (file.path.startsWith(rootCanonical.path)) file else null
    }

    private fun relativePath(project: Project, file: File): String {
        val root = projectRepository.projectDir(project).canonicalFile
        return root.toPath().relativize(file.canonicalFile.toPath()).toString().replace('\\', '/')
    }
}

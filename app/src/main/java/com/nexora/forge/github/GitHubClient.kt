package com.nexora.forge.github

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.util.Base64
import java.util.concurrent.TimeUnit

class GitHubClient(
    private val token: String
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; explicitNulls = false }
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val api = "https://api.github.com"

    fun getAuthenticatedUser(): Result<String> = runCatching {
        val req = Request.Builder()
            .url("$api/user")
            .addHeader("Authorization", "Bearer $token")
            .addHeader("Accept", "application/vnd.github+json")
            .build()
        client.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) throw IOException("GitHub user lookup failed (${res.code}): ${body.take(300)}")
            val obj = json.parseToJsonElement(body).jsonObject
            obj["login"]?.jsonPrimitive?.contentOrNull ?: throw IOException("Could not determine GitHub user")
        }
    }

    fun ensureRepo(owner: String, repo: String): Result<String> = runCatching {
        // Check if exists
        val check = Request.Builder()
            .url("$api/repos/$owner/$repo")
            .addHeader("Authorization", "Bearer $token")
            .addHeader("Accept", "application/vnd.github+json")
            .build()
        client.newCall(check).execute().use { res ->
            if (res.isSuccessful) return@runCatching "Repo exists: $owner/$repo"
        }

        // Create
        val payload = json.encodeToString(
            CreateRepoRequest.serializer(),
            CreateRepoRequest(name = repo, private = false, autoInit = true, description = "Built with Forge")
        )
        val req = Request.Builder()
            .url("$api/user/repos")
            .addHeader("Authorization", "Bearer $token")
            .addHeader("Accept", "application/vnd.github+json")
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful && res.code != 422) {
                throw IOException("Failed to create repo (${res.code}): ${body.take(300)}")
            }
        }
        "Created repo: $owner/$repo"
    }

    fun pushProject(owner: String, repo: String, projectDir: File, message: String): Result<String> = runCatching {
        ensureRepo(owner, repo).getOrThrow()

        val defaultBranch = getDefaultBranch(owner, repo).getOrElse { "main" }
        val latestCommitSha = getLatestCommitSha(owner, repo, defaultBranch).getOrNull()
        val baseTreeSha = if (latestCommitSha != null) getCommitTreeSha(owner, repo, latestCommitSha).getOrNull() else null

        val files = collectFiles(projectDir)
        if (files.isEmpty()) throw IOException("No files to push")

        val treeEntries = mutableListOf<TreeEntry>()
        for ((path, file) in files) {
            val bytes = file.readBytes()
            val blobSha = createBlob(owner, repo, bytes).getOrThrow()
            treeEntries.add(TreeEntry(path = path, mode = "100644", type = "blob", sha = blobSha))
        }

        val treeSha = createTree(owner, repo, treeEntries, baseTreeSha).getOrThrow()
        val commitSha = createCommit(owner, repo, message, treeSha, latestCommitSha).getOrThrow()
        updateRef(owner, repo, defaultBranch, commitSha, latestCommitSha != null).getOrThrow()

        "Pushed ${files.size} files to $owner/$repo@$defaultBranch ($commitSha)"
    }

    private fun collectFiles(root: File): List<Pair<String, File>> {
        if (!root.exists()) return emptyList()
        return root.walkTopDown()
            .filter { it.isFile }
            .filter { !it.absolutePath.contains("/.git/") }
            .filter { !it.absolutePath.contains("/node_modules/") }
            .filter { !it.absolutePath.contains("/android/build/") }
            .filter { !it.absolutePath.contains("/android/.gradle/") }
            .map { file ->
                val rel = root.toPath().relativize(file.toPath()).toString().replace('\\', '/')
                rel to file
            }
            .sortedBy { it.first }
            .toList()
    }

    private fun getDefaultBranch(owner: String, repo: String): Result<String> = runCatching {
        val req = Request.Builder()
            .url("$api/repos/$owner/$repo")
            .addHeader("Authorization", "Bearer $token")
            .addHeader("Accept", "application/vnd.github+json")
            .build()
        client.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) throw IOException("Failed to get repo (${res.code})")
            val obj = json.parseToJsonElement(body).jsonObject
            obj["default_branch"]?.jsonPrimitive?.contentOrNull ?: "main"
        }
    }

    private fun getLatestCommitSha(owner: String, repo: String, branch: String): Result<String> = runCatching {
        val req = Request.Builder()
            .url("$api/repos/$owner/$repo/git/ref/heads/${URLEncoder.encode(branch, "UTF-8")}")
            .addHeader("Authorization", "Bearer $token")
            .addHeader("Accept", "application/vnd.github+json")
            .build()
        client.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) throw IOException("No ref: ${res.code}")
            val obj = json.parseToJsonElement(body).jsonObject
            obj["object"]?.jsonObject?.get("sha")?.jsonPrimitive?.contentOrNull
                ?: throw IOException("No SHA")
        }
    }

    private fun getCommitTreeSha(owner: String, repo: String, commitSha: String): Result<String> = runCatching {
        val req = Request.Builder()
            .url("$api/repos/$owner/$repo/git/commits/$commitSha")
            .addHeader("Authorization", "Bearer $token")
            .addHeader("Accept", "application/vnd.github+json")
            .build()
        client.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) throw IOException("Failed to get commit (${res.code})")
            val obj = json.parseToJsonElement(body).jsonObject
            obj["tree"]?.jsonObject?.get("sha")?.jsonPrimitive?.contentOrNull
                ?: throw IOException("No tree sha")
        }
    }

    private fun createBlob(owner: String, repo: String, bytes: ByteArray): Result<String> = runCatching {
        val payload = json.encodeToString(
            CreateBlobRequest.serializer(),
            CreateBlobRequest(
                content = Base64.getEncoder().encodeToString(bytes),
                encoding = "base64"
            )
        )
        val req = Request.Builder()
            .url("$api/repos/$owner/$repo/git/blobs")
            .addHeader("Authorization", "Bearer $token")
            .addHeader("Accept", "application/vnd.github+json")
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) throw IOException("Blob create failed (${res.code}): ${body.take(300)}")
            json.parseToJsonElement(body).jsonObject["sha"]?.jsonPrimitive?.contentOrNull
                ?: throw IOException("No blob sha")
        }
    }

    private fun createTree(owner: String, repo: String, entries: List<TreeEntry>, baseTree: String?): Result<String> = runCatching {
        val treeJson = buildString {
            append("{")
            if (baseTree != null) {
                append("\"base_tree\":\"")
                append(baseTree)
                append("\",")
            }
            append("\"tree\":[")
            entries.forEachIndexed { i, e ->
                if (i > 0) append(",")
                append("{\"path\":\"")
                append(escapeJson(e.path))
                append("\",\"mode\":\"100644\",\"type\":\"blob\",\"sha\":\"")
                append(e.sha)
                append("\"}")
            }
            append("]}")
        }
        val req = Request.Builder()
            .url("$api/repos/$owner/$repo/git/trees")
            .addHeader("Authorization", "Bearer $token")
            .addHeader("Accept", "application/vnd.github+json")
            .post(treeJson.toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) throw IOException("Tree create failed (${res.code}): ${body.take(300)}")
            json.parseToJsonElement(body).jsonObject["sha"]?.jsonPrimitive?.contentOrNull
                ?: throw IOException("No tree sha")
        }
    }

    private fun createCommit(owner: String, repo: String, message: String, treeSha: String, parentSha: String?): Result<String> = runCatching {
        val payload = buildString {
            append("{")
            append("\"message\":\"").append(escapeJson(message)).append("\",")
            append("\"tree\":\"").append(treeSha).append("\"")
            if (parentSha != null) {
                append(",\"parents\":[\"").append(parentSha).append("\"]")
            }
            append("}")
        }
        val req = Request.Builder()
            .url("$api/repos/$owner/$repo/git/commits")
            .addHeader("Authorization", "Bearer $token")
            .addHeader("Accept", "application/vnd.github+json")
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) throw IOException("Commit create failed (${res.code}): ${body.take(300)}")
            json.parseToJsonElement(body).jsonObject["sha"]?.jsonPrimitive?.contentOrNull
                ?: throw IOException("No commit sha")
        }
    }

    private fun updateRef(owner: String, repo: String, branch: String, commitSha: String, exists: Boolean): Result<Unit> = runCatching {
        val payload = "{\"sha\":\"$commitSha\",\"force\":true}"
        if (exists) {
            val req = Request.Builder()
                .url("$api/repos/$owner/$repo/git/refs/heads/${URLEncoder.encode(branch, "UTF-8")}")
                .addHeader("Authorization", "Bearer $token")
                .addHeader("Accept", "application/vnd.github+json")
                .patch(payload.toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) throw IOException("Ref update failed (${res.code}): ${body.take(300)}")
            }
        } else {
            val createPayload = "{\"ref\":\"refs/heads/$branch\",\"sha\":\"$commitSha\"}"
            val req = Request.Builder()
                .url("$api/repos/$owner/$repo/git/refs")
                .addHeader("Authorization", "Bearer $token")
                .addHeader("Accept", "application/vnd.github+json")
                .post(createPayload.toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) {
                    // If ref already exists, fall back to PATCH
                    val patchReq = Request.Builder()
                        .url("$api/repos/$owner/$repo/git/refs/heads/${URLEncoder.encode(branch, "UTF-8")}")
                        .addHeader("Authorization", "Bearer $token")
                        .addHeader("Accept", "application/vnd.github+json")
                        .patch(payload.toRequestBody("application/json".toMediaType()))
                        .build()
                    client.newCall(patchReq).execute().use { patchRes ->
                        val patchBody = patchRes.body?.string().orEmpty()
                        if (!patchRes.isSuccessful) {
                            throw IOException("Ref update failed (${res.code}/${patchRes.code}): ${patchBody.take(300)}")
                        }
                    }
                }
            }
        }
    }

    fun getLatestBuildStatus(owner: String, repo: String): Result<BuildInfo> = runCatching {
        val req = Request.Builder()
            .url("$api/repos/$owner/$repo/actions/runs?per_page=1")
            .addHeader("Authorization", "Bearer $token")
            .addHeader("Accept", "application/vnd.github+json")
            .build()
        client.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) throw IOException("Failed to get build status (${res.code}): ${body.take(300)}")
            val obj = json.parseToJsonElement(body).jsonObject
            val runs = obj["workflow_runs"]?.jsonArray ?: throw IOException("No workflow_runs in response")
            if (runs.isEmpty()) return@runCatching BuildInfo(
                status = "no_runs",
                conclusion = "",
                htmlUrl = "",
                runId = 0L,
                failureLog = ""
            )
            val run = runs[0].jsonObject
            val runId = run["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
            val status = run["status"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val conclusion = run["conclusion"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val htmlUrl = run["html_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
            var failureLog = ""
            if (conclusion == "failure" && runId > 0L) {
                failureLog = getFailedJobLog(owner, repo, runId).getOrElse { "Could not fetch logs: ${it.message}" }
            }
            BuildInfo(status = status, conclusion = conclusion, htmlUrl = htmlUrl, runId = runId, failureLog = failureLog)
        }
    }

    private fun getFailedJobLog(owner: String, repo: String, runId: Long): Result<String> = runCatching {
        val req = Request.Builder()
            .url("$api/repos/$owner/$repo/actions/runs/$runId/jobs?per_page=10")
            .addHeader("Authorization", "Bearer $token")
            .addHeader("Accept", "application/vnd.github+json")
            .build()
        client.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) throw IOException("Failed to get jobs (${res.code})")
            val obj = json.parseToJsonElement(body).jsonObject
            val jobs = obj["jobs"]?.jsonArray ?: return@runCatching "No jobs found."
            val failed = jobs.map { it.jsonObject }.firstOrNull { job ->
                job["conclusion"]?.jsonPrimitive?.contentOrNull == "failure"
            } ?: jobs.map { it.jsonObject }.firstOrNull() ?: return@runCatching "No failed job found."
            val jobId = failed["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: return@runCatching "No job id."
            // Try to get logs (this endpoint redirects to a zip or returns text)
            val logReq = Request.Builder()
                .url("$api/repos/$owner/$repo/actions/jobs/$jobId/logs")
                .addHeader("Authorization", "Bearer $token")
                .addHeader("Accept", "application/vnd.github+json")
                .build()
            client.newCall(logReq).execute().use { logRes ->
                if (!logRes.isSuccessful) return@runCatching "Could not download logs (${logRes.code})."
                val text = logRes.body?.string().orEmpty()
                // Return tail of log, trimmed
                val lines = text.lines()
                val tail = if (lines.size > 200) lines.takeLast(200) else lines
                tail.joinToString("\n").take(12000)
            }
        }
    }

    fun getLatestReleaseApkUrl(owner: String, repo: String): Result<String> = runCatching {
        val req = Request.Builder()
            .url("$api/repos/$owner/$repo/releases/latest")
            .addHeader("Authorization", "Bearer $token")
            .addHeader("Accept", "application/vnd.github+json")
            .build()
        client.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) throw IOException("Failed to get latest release (${res.code}): ${body.take(300)}")
            val obj = json.parseToJsonElement(body).jsonObject
            val assets = obj["assets"]?.jsonArray ?: throw IOException("No assets in latest release")
            val apk = assets.map { it.jsonObject }.firstOrNull { asset ->
                val name = asset["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                name.endsWith(".apk")
            } ?: throw IOException("No APK asset found in latest release")
            apk["browser_download_url"]?.jsonPrimitive?.contentOrNull
                ?: throw IOException("No download URL for APK asset")
        }
    }

    fun downloadToFile(url: String, dest: File, onProgress: (Int) -> Unit = {}): Result<File> = runCatching {
        dest.parentFile?.mkdirs()
        val req = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $token")
            .addHeader("Accept", "application/octet-stream")
            .build()
        client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw IOException("Download failed (${res.code})")
            val body = res.body ?: throw IOException("Empty download body")
            val total = body.contentLength()
            body.byteStream().use { input ->
                dest.outputStream().use { output ->
                    val buf = ByteArray(8 * 1024)
                    var read: Int
                    var copied = 0L
                    while (input.read(buf).also { read = it } != -1) {
                        output.write(buf, 0, read)
                        copied += read
                        if (total > 0) {
                            onProgress(((copied * 100) / total).toInt().coerceIn(0, 100))
                        }
                    }
                    output.flush()
                }
            }
            dest
        }
    }

    private fun escapeJson(s: String): String {
        return s.replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t")
    }

    @Serializable
    private data class CreateRepoRequest(
        val name: String,
        val private: Boolean = false,
        @SerialName("auto_init") val autoInit: Boolean = true,
        val description: String = ""
    )

    @Serializable
    private data class CreateBlobRequest(
        val content: String,
        val encoding: String
    )

    private data class TreeEntry(
        val path: String,
        val mode: String,
        val type: String,
        val sha: String
    )
}

data class BuildInfo(
    val status: String,
    val conclusion: String,
    val htmlUrl: String,
    val runId: Long,
    val failureLog: String
)

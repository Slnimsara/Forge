package com.nexora.forge.data.repo

import android.content.Context
import com.nexora.forge.data.db.AppDatabase
import com.nexora.forge.data.db.ProjectEntity
import com.nexora.forge.data.model.BuildStatus
import com.nexora.forge.data.model.Project
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.File

class ProjectRepository(
    private val context: Context,
    private val db: AppDatabase
) {
    private val dao = db.projectDao()

    fun observeProjects(): Flow<List<Project>> = dao.observeProjects().map { list ->
        list.map { it.toModel() }
    }

    fun observeProject(id: String): Flow<Project?> = dao.observeProject(id).map { it?.toModel() }

    suspend fun getProject(id: String): Project? = dao.getProject(id)?.toModel()

    suspend fun createProject(name: String): Project {
        val safeName = sanitizeName(name)
        val project = Project(
            name = name,
            githubRepoName = safeName
        )
        dao.upsert(project.toEntity())
        projectDir(project).mkdirs()
        seedProjectFiles(project)
        return project
    }

    suspend fun updateProject(project: Project) {
        dao.upsert(project.copy(updatedAt = System.currentTimeMillis()).toEntity())
    }

    suspend fun updateBuildStatus(projectId: String, status: BuildStatus, message: String = "") {
        val existing = dao.getProject(projectId) ?: return
        dao.upsert(
            existing.copy(
                buildStatus = status.name,
                lastBuildMessage = message,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteProject(projectId: String) {
        val project = dao.getProject(projectId) ?: return
        dao.delete(projectId)
        db.messageDao().deleteForProject(projectId)
        val dir = File(context.filesDir, "projects/${project.githubRepoName.ifBlank { sanitizeName(project.name) }}")
        if (dir.exists()) dir.deleteRecursively()
    }

    fun projectDir(project: Project): File {
        val folder = project.githubRepoName.ifBlank { sanitizeName(project.name) }
        return File(context.filesDir, "projects/$folder")
    }

    fun projectDirByName(name: String): File {
        return File(context.filesDir, "projects/${sanitizeName(name)}")
    }

    private fun seedProjectFiles(project: Project) {
        val dir = projectDir(project)
        dir.mkdirs()
        val index = File(dir, "index.html")
        if (!index.exists()) {
            index.writeText(
                """
                <!DOCTYPE html>
                <html lang="en">
                <head>
                  <meta charset="UTF-8" />
                  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
                  <title>${project.name}</title>
                  <style>
                    body { margin: 0; font-family: system-ui, sans-serif; background: #f6fafb; color: #102227; display: grid; place-items: center; min-height: 100vh; }
                    main { padding: 32px; text-align: center; }
                    h1 { font-size: 2rem; margin-bottom: 0.5rem; }
                    p { color: #3f5b61; }
                  </style>
                </head>
                <body>
                  <main>
                    <h1>${project.name}</h1>
                    <p>Your new project is ready. Ask Forge to build something.</p>
                  </main>
                </body>
                </html>
                """.trimIndent()
            )
        }

        val capacitorConfig = File(dir, "capacitor.config.json")
        if (!capacitorConfig.exists()) {
            capacitorConfig.writeText(
                """
                {
                  "appId": "com.nexora.${sanitizePackage(project.name)}",
                  "appName": "${project.name.replace("\"", "\\\"")}",
                  "webDir": "www",
                  "bundledWebRuntime": false
                }
                """.trimIndent()
            )
        }

        val pkg = File(dir, "package.json")
        if (!pkg.exists()) {
            pkg.writeText(
                """
                {
                  "name": "${sanitizeName(project.name)}",
                  "version": "1.0.0",
                  "private": true,
                  "description": "A project built with Forge",
                  "scripts": {
                    "build": "rm -rf www && mkdir -p www && cp -r index.html *.css *.js assets www/ 2>/dev/null || cp index.html www/index.html"
                  },
                  "dependencies": {
                    "@capacitor/android": "^6.1.2",
                    "@capacitor/cli": "^6.1.2",
                    "@capacitor/core": "^6.1.2"
                  }
                }
                """.trimIndent()
            )
        }

        val workflowDir = File(dir, ".github/workflows")
        workflowDir.mkdirs()
        val workflow = File(workflowDir, "build-apk.yml")
        if (!workflow.exists()) {
            workflow.writeText(projectWorkflowYaml())
        }

        // Minimal android scaffold note: CI runs cap sync which generates/updates android project.
        // We also include a minimal android folder marker by ensuring www exists for cap copy.
        val www = File(dir, "www")
        www.mkdirs()
        val wwwIndex = File(www, "index.html")
        if (!wwwIndex.exists()) {
            wwwIndex.writeText(index.readText())
        }
    }

    companion object {
        fun sanitizeName(name: String): String {
            val cleaned = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
            return cleaned.ifBlank { "forge-project" }
        }

        fun sanitizePackage(name: String): String {
            val cleaned = name.lowercase().replace(Regex("[^a-z0-9]+"), "")
            return cleaned.ifBlank { "forgeapp" }
        }

        fun projectWorkflowYaml(): String = """
name: Build APK

on:
  push:
    branches: [ "main" ]
  workflow_dispatch:

permissions:
  contents: write

jobs:
  build:
    runs-on: ubuntu-latest

    steps:
      - name: Checkout
        uses: actions/checkout@v4

      - name: Set up Node.js
        uses: actions/setup-node@v4
        with:
          node-version: '20'

      - name: Set up JDK 17
        uses: actions/setup-java@v4
        with:
          distribution: 'temurin'
          java-version: '17'

      - name: Install Android SDK components
        run: |
          yes | "${'$'}ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --licenses || true
          "${'$'}ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" "platform-tools" "platforms;android-35" "build-tools;35.0.0"

      - name: Install dependencies
        run: npm install

      - name: Prepare web assets
        run: |
          mkdir -p www
          cp index.html www/index.html
          if ls *.css >/dev/null 2>&1; then cp *.css www/; fi
          if ls *.js >/dev/null 2>&1; then cp *.js www/; fi
          if [ -d assets ]; then cp -r assets www/; fi

      - name: Sync Capacitor Android
        run: |
          npx cap add android || true
          npx cap sync android

      - name: Build debug APK
        working-directory: android
        run: chmod +x gradlew && ./gradlew assembleDebug

      - name: Upload APK artifact
        uses: actions/upload-artifact@v4
        with:
          name: app-debug
          path: android/app/build/outputs/apk/debug/app-debug.apk

      - name: Publish APK to GitHub Release
        uses: softprops/action-gh-release@v2
        with:
          tag_name: build-${'$'}{{ github.run_number }}
          name: Build ${'$'}{{ github.run_number }}
          files: android/app/build/outputs/apk/debug/app-debug.apk
        env:
          GITHUB_TOKEN: ${'$'}{{ secrets.GITHUB_TOKEN }}
""".trimIndent()
    }
}

private fun ProjectEntity.toModel(): Project = Project(
    id = id,
    name = name,
    createdAt = createdAt,
    updatedAt = updatedAt,
    buildStatus = runCatching { BuildStatus.valueOf(buildStatus) }.getOrElse { BuildStatus.NOT_STARTED },
    lastBuildMessage = lastBuildMessage,
    githubRepoName = githubRepoName
)

private fun Project.toEntity(): ProjectEntity = ProjectEntity(
    id = id,
    name = name,
    createdAt = createdAt,
    updatedAt = updatedAt,
    buildStatus = buildStatus.name,
    lastBuildMessage = lastBuildMessage,
    githubRepoName = githubRepoName
)

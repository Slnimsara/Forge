# Forge

Forge is a native Android app (Kotlin + Jetpack Compose) that acts as an AI coding and phone-control agent. You paste an AI API key, tell Forge what to build, and it can write code, preview it, push to GitHub, build a real APK with GitHub Actions, and install it on your phone.

## Project details

- Package: `com.nexora.forge`
- Min SDK: 26 (Android 8.0)
- Target SDK: 35
- UI: Jetpack Compose + Material 3

## Build Forge's APK (no Android Studio required)

This repo includes a GitHub Actions workflow that builds Forge itself.

1. Push this project to a GitHub repository.
2. Make sure the default branch is `main`.
3. Open the **Actions** tab in GitHub and run **Build Forge APK** (or push to `main`).
4. When the workflow finishes, download the APK from:
   - the workflow **Artifacts** section, or
   - the **Releases** page (tagged `forge-build-<run number>`).

## Install the APK on your phone

1. Download `app-debug.apk` to your Android phone.
2. Open it from Files/Downloads.
3. If Android asks, allow installs from that app/source.
4. Tap **Install**.

## Create a GitHub token (for Forge's GitHub tools)

Forge uses a GitHub token to create repos, push project files, read Actions build logs, and download release APKs.

1. Sign in to GitHub.
2. Go to **Settings** → **Developer settings** → **Personal access tokens**.
3. Create a **Fine-grained token** (recommended) or a classic token.
4. Fine-grained token settings:
   - Repository access: **All repositories** (or select the repos you want Forge to use)
   - Permissions (Repository):
     - **Contents**: Read and write
     - **Actions**: Read
     - **Metadata**: Read
     - **Workflows**: Read and write (needed to push `.github/workflows/build-apk.yml`)
5. Copy the token.

## Where to paste the token in Forge

1. Open Forge.
2. Tap the **Settings** (gear) icon on the Home screen.
3. In the **GitHub** section:
   - Paste the token into **GitHub token**.
   - Enter your GitHub username/org in **GitHub owner** (optional but recommended).
4. Go back and start a project.

## Add an AI provider key

1. Open **Settings**.
2. In **AI providers**, pick a provider (OpenAI, Anthropic, Gemini, OpenRouter, DeepSeek, Groq, or Custom OpenAI-compatible).
3. Tap **Edit**.
4. Paste your API key and confirm the model name/base URL.
5. Tap **Save**, then **Test**.
6. Tap **Set active** on the provider you want to use.

## How to use Forge

1. Create a **New project**.
2. In chat, tell Forge what to build (example: "Make a simple calculator web app").
3. Forge will plan, write files, and show tool steps.
4. Open the **Files / Preview / Build** sheet to inspect results.
5. Ask Forge to push and build the APK. It will:
   - push files to GitHub,
   - trigger the GitHub Actions workflow,
   - check build status/logs,
   - download and open the latest APK installer when ready.

## Phone control setup (optional)

Phone control is off by default.

1. In Forge **Settings**, turn on **Enable phone control**.
2. Tap **Open Accessibility settings**.
3. Enable **Forge phone control**.
4. Return to Forge and ask for a phone action.

Forge shows a floating "AI is controlling your phone" pill with a **Stop** button while phone actions run.

## Notes

- API keys and the GitHub token are stored encrypted on-device (EncryptedSharedPreferences).
- Project files are stored in app internal storage under `files/projects/<name>/`.
- Generated project APK builds are handled by GitHub Actions (`.github/workflows/build-apk.yml` in the generated project).

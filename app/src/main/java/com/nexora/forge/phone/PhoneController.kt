package com.nexora.forge.phone

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings

class PhoneController(private val context: Context) {

    fun isAccessibilityEnabled(): Boolean {
        return ForgeAccessibilityService.isConnected()
    }

    fun openAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun ensureReady(phoneControlEnabled: Boolean): String? {
        if (!phoneControlEnabled) {
            return "Phone control is disabled in Settings. Turn it on and enable the Forge accessibility service."
        }
        if (!ForgeAccessibilityService.isConnected()) {
            return "Forge accessibility service is not enabled. Open Settings > Accessibility > Forge phone control and turn it on."
        }
        val svc = ForgeAccessibilityService.instance ?: return "Accessibility service is not available."
        if (svc.isStopRequested()) {
            return "Phone control was stopped by the user."
        }
        return null
    }

    fun beginSession() {
        val svc = ForgeAccessibilityService.instance ?: return
        svc.clearStop()
        svc.showOverlay()
    }

    fun endSession() {
        val svc = ForgeAccessibilityService.instance ?: return
        svc.removeOverlay()
    }

    fun openAppByName(name: String): Result<String> = runCatching {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val apps = pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        val match = apps.firstOrNull { resolveInfo ->
            val label = resolveInfo.loadLabel(pm).toString()
            label.equals(name, ignoreCase = true)
        } ?: apps.firstOrNull { resolveInfo ->
            val label = resolveInfo.loadLabel(pm).toString()
            label.contains(name, ignoreCase = true)
        } ?: throw IllegalStateException("No app found matching \"$name\"")

        val launch = pm.getLaunchIntentForPackage(match.activityInfo.packageName)
            ?: throw IllegalStateException("App \"${match.loadLabel(pm)}\" cannot be launched")
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launch)
        "Opened ${match.loadLabel(pm)}"
    }

    fun tap(x: Float, y: Float): Result<String> = runCatching {
        val svc = ForgeAccessibilityService.instance ?: throw IllegalStateException("Accessibility service not connected")
        if (svc.isStopRequested()) throw IllegalStateException("Stopped by user")
        val ok = svc.performTap(x, y)
        if (!ok) throw IllegalStateException("Tap gesture failed")
        "Tapped ($x, $y)"
    }

    fun tapText(text: String): Result<String> = runCatching {
        val svc = ForgeAccessibilityService.instance ?: throw IllegalStateException("Accessibility service not connected")
        if (svc.isStopRequested()) throw IllegalStateException("Stopped by user")
        val ok = svc.tapText(text)
        if (!ok) throw IllegalStateException("Could not find or tap \"$text\"")
        "Tapped text \"$text\""
    }

    fun type(text: String): Result<String> = runCatching {
        val svc = ForgeAccessibilityService.instance ?: throw IllegalStateException("Accessibility service not connected")
        if (svc.isStopRequested()) throw IllegalStateException("Stopped by user")
        val ok = svc.typeText(text)
        if (!ok) throw IllegalStateException("Could not type into focused field")
        "Typed text"
    }

    fun scroll(direction: String): Result<String> = runCatching {
        val svc = ForgeAccessibilityService.instance ?: throw IllegalStateException("Accessibility service not connected")
        if (svc.isStopRequested()) throw IllegalStateException("Stopped by user")
        val ok = svc.performScroll(direction)
        if (!ok) throw IllegalStateException("Scroll failed")
        "Scrolled $direction"
    }

    fun back(): Result<String> = runCatching {
        val svc = ForgeAccessibilityService.instance ?: throw IllegalStateException("Accessibility service not connected")
        if (svc.isStopRequested()) throw IllegalStateException("Stopped by user")
        val ok = svc.performBack()
        if (!ok) throw IllegalStateException("Back action failed")
        "Pressed back"
    }

    fun home(): Result<String> = runCatching {
        val svc = ForgeAccessibilityService.instance ?: throw IllegalStateException("Accessibility service not connected")
        if (svc.isStopRequested()) throw IllegalStateException("Stopped by user")
        val ok = svc.performHome()
        if (!ok) throw IllegalStateException("Home action failed")
        "Pressed home"
    }

    fun readScreen(): Result<String> = runCatching {
        val svc = ForgeAccessibilityService.instance ?: throw IllegalStateException("Accessibility service not connected")
        if (svc.isStopRequested()) throw IllegalStateException("Stopped by user")
        svc.readScreen()
    }
}

package com.nexora.forge

import android.os.Build
import android.os.Bundle
import android.view.HapticFeedbackConstants
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexora.forge.data.model.AnimationLevel
import com.nexora.forge.ui.navigation.ForgeNav
import com.nexora.forge.ui.theme.ForgeTheme
import com.nexora.forge.util.DeviceTier

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as ForgeApp
        val tier = DeviceTier.detect(this)
        if (tier == DeviceTier.HIGH) {
            requestHighestRefreshRate()
        }

        setContent {
            val settings by app.settingsRepository.settingsFlow.collectAsStateWithLifecycle(
                initialValue = com.nexora.forge.data.model.AppSettings()
            )
            val effectiveAnimations = resolveAnimationLevel(settings.animationLevel, tier)
            ForgeTheme(themeMode = settings.themeMode) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    ForgeNav(
                        app = app,
                        settings = settings,
                        animationsEnabled = effectiveAnimations,
                        onHaptic = { view -> view.performHapticFeedback(HapticFeedbackConstants.CONFIRM) }
                    )
                }
            }
        }
    }

    private fun requestHighestRefreshRate() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val d = display ?: return
            val modes = d.supportedModes
            val best = modes.maxByOrNull { it.refreshRate } ?: return
            window.attributes = window.attributes.apply {
                preferredDisplayModeId = best.modeId
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            @Suppress("DEPRECATION")
            val d = windowManager.defaultDisplay
            val modes = d.supportedModes
            val best = modes.maxByOrNull { it.refreshRate } ?: return
            window.attributes = window.attributes.apply {
                preferredDisplayModeId = best.modeId
            }
        }
    }
}

fun resolveAnimationLevel(level: AnimationLevel, tier: DeviceTier): Boolean {
    return when (level) {
        AnimationLevel.FULL -> true
        AnimationLevel.REDUCED -> true
        AnimationLevel.OFF -> false
        AnimationLevel.AUTO -> tier != DeviceTier.LOW
    }
}

fun resolveAnimationFull(level: AnimationLevel, tier: DeviceTier): Boolean {
    return when (level) {
        AnimationLevel.FULL -> true
        AnimationLevel.REDUCED -> false
        AnimationLevel.OFF -> false
        AnimationLevel.AUTO -> tier == DeviceTier.HIGH
    }
}

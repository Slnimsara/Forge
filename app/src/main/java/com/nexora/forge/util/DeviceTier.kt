package com.nexora.forge.util

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.provider.Settings

enum class DeviceTier {
    HIGH,
    MID,
    LOW;

    companion object {
        fun detect(context: Context): DeviceTier {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val isLowRam = am.isLowRamDevice
            val memInfo = ActivityManager.MemoryInfo()
            am.getMemoryInfo(memInfo)
            val totalRamGb = memInfo.totalMem / (1024.0 * 1024.0 * 1024.0)
            val cpuCores = Runtime.getRuntime().availableProcessors()

            val refreshRate = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                context.display?.refreshRate ?: 60f
            } else {
                @Suppress("DEPRECATION")
                val wm = context.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager
                @Suppress("DEPRECATION")
                wm.defaultDisplay?.refreshRate ?: 60f
            }

            return when {
                isLowRam || totalRamGb < 4.0 || cpuCores <= 4 -> LOW
                totalRamGb >= 6.0 && refreshRate >= 90f && cpuCores >= 6 -> HIGH
                else -> MID
            }
        }

        fun systemAnimationsDisabled(context: Context): Boolean {
            val scale = Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            )
            return scale == 0f
        }
    }
}

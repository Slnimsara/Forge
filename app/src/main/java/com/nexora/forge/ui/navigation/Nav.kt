package com.nexora.forge.ui.navigation

import android.view.View
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.nexora.forge.ForgeApp
import com.nexora.forge.data.model.AppSettings
import com.nexora.forge.resolveAnimationFull
import com.nexora.forge.ui.screens.build.BuildScreen
import com.nexora.forge.ui.screens.chat.ChatScreen
import com.nexora.forge.ui.screens.files.FilesScreen
import com.nexora.forge.ui.screens.home.HomeScreen
import com.nexora.forge.ui.screens.preview.PreviewScreen
import com.nexora.forge.ui.screens.settings.SettingsScreen
import com.nexora.forge.ui.screens.settings.AgentsScreen
import com.nexora.forge.util.DeviceTier

object Routes {
    const val HOME = "home"
    const val SETTINGS = "settings"
    const val AGENTS = "agents"
    const val BUILDER = "builder/{projectId}"
    const val FILES = "files/{projectId}"
    const val PREVIEW = "preview/{projectId}"
    const val BUILD = "build/{projectId}"

    fun builder(projectId: String) = "builder/$projectId"
    fun files(projectId: String) = "files/$projectId"
    fun preview(projectId: String) = "preview/$projectId"
    fun build(projectId: String) = "build/$projectId"
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun ForgeNav(
    app: ForgeApp,
    settings: AppSettings,
    animationsEnabled: Boolean,
    onHaptic: (View) -> Unit
) {
    val navController = rememberNavController()
    val context = LocalContext.current
    val tier = remember { DeviceTier.detect(context) }
    val systemAnimationsOff = remember { DeviceTier.systemAnimationsDisabled(context) }
    val fullAnimations = resolveAnimationFull(settings.animationLevel, tier) && !systemAnimationsOff

    SharedTransitionLayout {
        NavHost(
            navController = navController,
            startDestination = Routes.HOME
        ) {
            composable(Routes.HOME) {
                HomeScreen(
                    app = app,
                    settings = settings,
                    sharedTransitionScope = this@SharedTransitionLayout,
                    animatedVisibilityScope = this@composable,
                    fullAnimations = fullAnimations,
                    onOpenProject = { id -> navController.navigate(Routes.builder(id)) },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                    onOpenAgents = { navController.navigate(Routes.AGENTS) },
                    onHaptic = onHaptic
                )
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    app = app,
                    onBack = { navController.popBackStack() },
                    onHaptic = onHaptic
                )
            }
            composable(Routes.AGENTS) {
                AgentsScreen(
                    app = app,
                    onBack = { navController.popBackStack() }
                )
            }
            composable(
                route = Routes.BUILDER,
                arguments = listOf(navArgument("projectId") { type = NavType.StringType })
            ) { backStackEntry ->
                val projectId = backStackEntry.arguments?.getString("projectId").orEmpty()
                ChatScreen(
                    app = app,
                    settings = settings,
                    projectId = projectId,
                    sharedTransitionScope = this@SharedTransitionLayout,
                    animatedVisibilityScope = this@composable,
                    fullAnimations = fullAnimations,
                    onBack = { navController.popBackStack() },
                    onOpenFiles = { navController.navigate(Routes.files(projectId)) },
                    onOpenPreview = { navController.navigate(Routes.preview(projectId)) },
                    onOpenBuild = { navController.navigate(Routes.build(projectId)) },
                    onHaptic = onHaptic
                )
            }
            composable(
                route = Routes.FILES,
                arguments = listOf(navArgument("projectId") { type = NavType.StringType })
            ) { backStackEntry ->
                val projectId = backStackEntry.arguments?.getString("projectId").orEmpty()
                FilesScreen(
                    app = app,
                    projectId = projectId,
                    onBack = { navController.popBackStack() }
                )
            }
            composable(
                route = Routes.PREVIEW,
                arguments = listOf(navArgument("projectId") { type = NavType.StringType })
            ) { backStackEntry ->
                val projectId = backStackEntry.arguments?.getString("projectId").orEmpty()
                PreviewScreen(
                    app = app,
                    projectId = projectId,
                    onBack = { navController.popBackStack() }
                )
            }
            composable(
                route = Routes.BUILD,
                arguments = listOf(navArgument("projectId") { type = NavType.StringType })
            ) { backStackEntry ->
                val projectId = backStackEntry.arguments?.getString("projectId").orEmpty()
                BuildScreen(
                    app = app,
                    projectId = projectId,
                    onBack = { navController.popBackStack() },
                    onHaptic = onHaptic
                )
            }
        }
    }
}

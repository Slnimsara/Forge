package com.nexora.forge.ui.screens.chat

import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberStandardBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nexora.forge.ForgeApp
import com.nexora.forge.data.model.AppSettings
import com.nexora.forge.data.model.ChatMessage
import com.nexora.forge.data.model.ChatRole
import com.nexora.forge.data.model.ToolStep
import com.nexora.forge.ui.components.BuildStatusChip
import com.nexora.forge.ui.components.hapticConfirm
import com.nexora.forge.ui.components.hapticTap
import com.nexora.forge.ui.screens.build.BuildPanel
import com.nexora.forge.ui.screens.files.FilesPanel
import com.nexora.forge.ui.screens.preview.PreviewPanel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
fun ChatScreen(
    app: ForgeApp,
    settings: AppSettings,
    projectId: String,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    fullAnimations: Boolean,
    onBack: () -> Unit,
    onOpenFiles: () -> Unit,
    onOpenPreview: () -> Unit,
    onOpenBuild: () -> Unit,
    onHaptic: (View) -> Unit
) {
    val vm: ChatViewModel = viewModel(
        factory = ChatViewModel.factory(
            app.applicationContext,
            projectId,
            app.projectRepository,
            app.chatRepository,
            app.settingsRepository,
            app.agentRepository
        )
    )
    val project by vm.project.collectAsStateWithLifecycle()
    val messages by vm.messages.collectAsStateWithLifecycle()
    val agents by vm.agents.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val view = LocalView.current

    var input by rememberSaveable { mutableStateOf("") }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf("Files", "Preview", "Build")

    val sheetState = rememberStandardBottomSheetState(initialValue = androidx.compose.material3.SheetValue.PartiallyExpanded)
    val scaffoldState = rememberBottomSheetScaffoldState(bottomSheetState = sheetState)
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var showModelPicker by remember { mutableStateOf(false) }
    var showAgentPicker by remember { mutableStateOf(false) }

    val activeProvider = settings.providers.firstOrNull { it.id == settings.activeProviderId } ?: settings.providers.firstOrNull()
    val activeAgent = agents.firstOrNull { it.id == settings.activeAgentId } ?: agents.firstOrNull()

    LaunchedEffect(messages.size, ui.streamingText) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem((messages.size - 1).coerceAtLeast(0))
        }
    }

    LaunchedEffect(projectId) {
        vm.updatePreviewHtml()
    }

    BottomSheetScaffold(
        scaffoldState = scaffoldState,
        topBar = {
            TopAppBar(
                title = {
                    with(sharedTransitionScope) {
                        Column(
                            modifier = Modifier.sharedBounds(
                                sharedContentState = rememberSharedContentState(key = "project-$projectId"),
                                animatedVisibilityScope = animatedVisibilityScope
                            )
                        ) {
                            Text(
                                text = project?.name ?: "Project",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (activeProvider != null) {
                                Text(
                                    text = activeProvider.model + "  (tap to switch)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.clickable { showModelPicker = true }
                                )
                            }
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (project != null) {
                        BuildStatusChip(status = project!!.buildStatus, modifier = Modifier.padding(end = 8.dp))
                    }
                }
            )
        },
        sheetPeekHeight = 120.dp,
        sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        sheetContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        sheetContent = {
            Column(modifier = Modifier.fillMaxWidth().height(420.dp)) {
                PrimaryTabRow(selectedTabIndex = selectedTab) {
                    tabs.forEachIndexed { index, title ->
                        Tab(
                            selected = selectedTab == index,
                            onClick = { selectedTab = index },
                            text = { Text(title) },
                            icon = {
                                when (index) {
                                    0 -> Icon(Icons.Rounded.Code, contentDescription = null)
                                    1 -> Icon(Icons.Rounded.Visibility, contentDescription = null)
                                    else -> Icon(Icons.Rounded.Build, contentDescription = null)
                                }
                            }
                        )
                    }
                }
                when (selectedTab) {
                    0 -> FilesPanel(app = app, projectId = projectId)
                    1 -> PreviewPanel(
                        html = ui.previewHtml,
                        logs = ui.previewLogs,
                        onRefresh = {
                            vm.clearPreviewLogs()
                            vm.updatePreviewHtml()
                        },
                        onConsoleMessage = { vm.appendPreviewLog(it) },
                        baseDir = project?.let { app.projectRepository.projectDir(it) }
                    )
                    2 -> BuildPanel(
                        project = project,
                        buildLogs = ui.buildLogs,
                        onRefresh = { vm.refreshBuildStatus() },
                        onInstall = { vm.installLatestApk() }
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
        ) {
            if (activeProvider == null || activeProvider.apiKey.isBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth()
                ) {
                    Text(
                        text = "Add an API key in Settings to start building.",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(12.dp),
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }

            Row(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                AssistChip(
                    onClick = { showAgentPicker = true },
                    label = { Text("${activeAgent?.icon ?: "🤖"} ${activeAgent?.name ?: "Agent"}") }
                )
            }

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                state = listState,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (messages.isEmpty()) {
                    item {
                        EmptyChatHint(projectName = project?.name ?: "your project")
                    }
                }
                items(messages, key = { it.id }) { msg ->
                    MessageBubble(message = msg, fullAnimations = fullAnimations)
                }
                if (ui.isRunning) {
                    item {
                        RunningIndicator(status = ui.status)
                    }
                }
            }

            if (ui.lastUsage.isNotBlank() && !ui.isRunning) {
                Text(
                    text = ui.lastUsage,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                )
            }
            if (ui.error != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth()
                ) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = ui.error ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { vm.clearError() }) { Text("Dismiss") }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Tell Forge what to build...") },
                    shape = RoundedCornerShape(24.dp),
                    maxLines = 5
                )
                Spacer(modifier = Modifier.width(8.dp))
                if (ui.isRunning) {
                    FilledIconButton(
                        onClick = {
                            view.hapticConfirm()
                            vm.stop()
                        }
                    ) {
                        Icon(Icons.Rounded.Stop, contentDescription = "Stop")
                    }
                } else {
                    FilledIconButton(
                        onClick = {
                            val text = input.trim()
                            if (text.isNotBlank() && activeProvider != null && activeAgent != null) {
                                view.hapticConfirm()
                                vm.sendMessage(text, activeProvider, settings.agentStepLimit, activeAgent)
                                input = ""
                            }
                        }
                    ) {
                        Icon(Icons.Rounded.Send, contentDescription = "Send")
                    }
                }
            }
        }
    }

    if (ui.pendingDeleteConfirmation != null) {
        val c = ui.pendingDeleteConfirmation!!
        AlertDialog(
            onDismissRequest = { vm.resolveDeleteConfirmation(false) },
            title = { Text(c.title) },
            text = { Text(c.detail) },
            confirmButton = { TextButton(onClick = { vm.resolveDeleteConfirmation(true) }) { Text("Allow") } },
            dismissButton = { TextButton(onClick = { vm.resolveDeleteConfirmation(false) }) { Text("Cancel") } }
        )
    }

    if (ui.pendingPhoneConfirmation) {
        AlertDialog(
            onDismissRequest = { vm.resolvePhoneConfirmation(false) },
            title = { Text("Allow phone control?") },
            text = { Text("Forge can tap, type, scroll, and read your screen to complete this action. You can stop it at any time from the floating Stop button.") },
            confirmButton = { TextButton(onClick = { vm.resolvePhoneConfirmation(true) }) { Text("Allow") } },
            dismissButton = { TextButton(onClick = { vm.resolvePhoneConfirmation(false) }) { Text("Cancel") } }
        )
    }

    if (showModelPicker) {
        AlertDialog(
            onDismissRequest = { showModelPicker = false },
            title = { Text("Switch model") },
            text = {
                Column {
                    settings.providers.forEach { p ->
                        val selected = p.id == settings.activeProviderId
                        Surface(
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable {
                                scope.launch {
                                    app.settingsRepository.updateSettings { s -> s.copy(activeProviderId = p.id) }
                                }
                                showModelPicker = false
                            }
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(p.name, style = MaterialTheme.typography.bodyLarge)
                                Text(p.model, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showModelPicker = false }) { Text("Close") } }
        )
    }

    if (showAgentPicker) {
        AlertDialog(
            onDismissRequest = { showAgentPicker = false },
            title = { Text("Switch agent") },
            text = {
                Column {
                    agents.forEach { a ->
                        val selected = a.id == settings.activeAgentId
                        Surface(
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable {
                                scope.launch { app.settingsRepository.updateSettings { s -> s.copy(activeAgentId = a.id) } }
                                showAgentPicker = false
                            }
                        ) {
                            Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(a.icon, modifier = Modifier.padding(end = 10.dp))
                                Column {
                                    Text(a.name, style = MaterialTheme.typography.bodyLarge)
                                    Text(if (a.model.isNotBlank()) a.model else "Uses active provider model", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showAgentPicker = false }) { Text("Close") } }
        )
    }
}

@Composable
private fun EmptyChatHint(projectName: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text("Start building", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                "Tell Forge what to make in \"$projectName\". For example: \"Make a simple timer app with start and reset buttons.\"",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun MessageBubble(message: ChatMessage, fullAnimations: Boolean) {
    val isUser = message.role == ChatRole.USER
    val bubbleColor = if (isUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
    val contentColor = if (isUser) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    val align = if (isUser) Alignment.End else Alignment.Start
    val shape = if (isUser) {
        RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp)
    } else {
        RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp)
    }

    Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = align) {
        if (!isUser && (message.agentName.isNotBlank() || message.agentIcon.isNotBlank())) {
            Text(
                text = "${message.agentIcon.ifBlank { "🤖" }} ${message.agentName.ifBlank { "Agent" }}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 4.dp, start = 4.dp)
            )
        }
        if (message.content.isNotBlank()) {
            Surface(
                color = bubbleColor,
                contentColor = contentColor,
                shape = shape,
                modifier = Modifier.fillMaxWidth(0.88f)
            ) {
                Text(
                    text = message.content,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }

        if (message.toolSteps.isNotEmpty()) {
            Spacer(modifier = Modifier.height(6.dp))
            Column(
                modifier = Modifier.fillMaxWidth(0.92f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                message.toolSteps.forEach { step ->
                    ToolStepCard(step = step, fullAnimations = fullAnimations)
                }
            }
        }
    }
}

@Composable
private fun ToolStepCard(step: ToolStep, fullAnimations: Boolean) {
    var expanded by rememberSaveable(step.id) { mutableStateOf(false) }
    Surface(
        color = if (step.isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().animateContentSize(
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioLowBouncy)
        )
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().clickable(enabled = step.detail.isNotBlank()) { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically
            ) {
                val dot = if (!step.isDone) "..." else if (step.isError) "!" else "OK"
                Surface(
                    color = if (step.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = dot,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (step.isError) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = step.summary,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                    color = if (step.isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface
                )
                if (step.detail.isNotBlank()) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            AnimatedVisibility(
                visible = expanded && step.detail.isNotBlank(),
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Text(
                    text = step.detail,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.padding(top = 8.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun RunningIndicator(status: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = status.ifBlank { "Working..." },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

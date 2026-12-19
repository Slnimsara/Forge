package com.nexora.forge.ui.screens.settings

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nexora.forge.ForgeApp
import com.nexora.forge.data.model.Agent
import kotlinx.coroutines.launch
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentsScreen(app: ForgeApp, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val agents by app.agentRepository.observeAgents().collectAsState(initial = emptyList())
    var editing by remember { mutableStateOf<Agent?>(null) }
    var showNew by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Agents") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") } }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showNew = true },
                icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                text = { Text("New agent") },
                shape = RoundedCornerShape(20.dp)
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(agents, key = { it.id }) { agent ->
                Card(
                    shape = RoundedCornerShape(28.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth().animateContentSize()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("${agent.icon} ${agent.name}", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(agent.systemPrompt, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Model: ${agent.model.ifBlank { "Active provider model" }} • Steps: ${agent.maxSteps}", style = MaterialTheme.typography.labelSmall)
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { editing = agent }) { Text("Edit") }
                            if (agent.isBuiltIn) {
                                TextButton(onClick = { scope.launch { app.agentRepository.resetBuiltIn(agent.id) } }) { Text("Reset to default") }
                            } else {
                                TextButton(onClick = { scope.launch { app.agentRepository.deleteAgent(agent.id) } }) { Text("Delete") }
                            }
                        }
                    }
                }
            }
            item { Spacer(modifier = Modifier.height(80.dp)) }
        }
    }

    val toEdit = editing
    if (toEdit != null) {
        AgentEditDialog(
            initial = toEdit,
            onDismiss = { editing = null },
            onSave = { updated -> scope.launch { app.agentRepository.saveAgent(updated) }; editing = null }
        )
    }
    if (showNew) {
        AgentEditDialog(
            initial = Agent(
                id = UUID.randomUUID().toString(),
                name = "New Agent",
                icon = "🤖",
                systemPrompt = "You are a helpful agent.",
                allowedTools = listOf("read_file", "list_files"),
                maxSteps = 10,
                isBuiltIn = false
            ),
            onDismiss = { showNew = false },
            onSave = { updated -> scope.launch { app.agentRepository.saveAgent(updated) }; showNew = false }
        )
    }
}

@Composable
private fun AgentEditDialog(initial: Agent, onDismiss: () -> Unit, onSave: (Agent) -> Unit) {
    var name by remember { mutableStateOf(initial.name) }
    var icon by remember { mutableStateOf(initial.icon) }
    var prompt by remember { mutableStateOf(initial.systemPrompt) }
    var model by remember { mutableStateOf(initial.model) }
    var maxSteps by remember { mutableStateOf(initial.maxSteps.toString()) }
    var tools by remember { mutableStateOf(initial.allowedTools.toSet()) }

    val allTools = listOf(
        "write_file","read_file","list_files","delete_file","run_preview",
        "github_push","github_build_status","install_latest_apk",
        "phone_open_app","phone_tap","phone_tap_text","phone_type","phone_scroll","phone_back","phone_home","phone_read_screen",
        "delegate_to_agent"
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.isBuiltIn) "Edit agent" else "Agent") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item { OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true) }
                item { OutlinedTextField(value = icon, onValueChange = { icon = it }, label = { Text("Icon (emoji)") }, singleLine = true) }
                item { OutlinedTextField(value = model, onValueChange = { model = it }, label = { Text("Model (optional, overrides provider)") }, singleLine = true) }
                item { OutlinedTextField(value = maxSteps, onValueChange = { maxSteps = it.filter(Char::isDigit) }, label = { Text("Max steps") }, singleLine = true) }
                item { OutlinedTextField(value = prompt, onValueChange = { prompt = it }, label = { Text("Instructions") }, minLines = 3) }
                item { Text("Allowed tools", style = MaterialTheme.typography.labelLarge) }
                item {
                    Column {
                        allTools.forEach { tool ->
                            val selected = tool in tools
                            FilterChip(
                                selected = selected,
                                onClick = { tools = if (selected) tools - tool else tools + tool },
                                label = { Text(tool) },
                                modifier = Modifier.padding(vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(initial.copy(
                    name = name.trim().ifBlank { initial.name },
                    icon = icon.ifBlank { "🤖" },
                    systemPrompt = prompt.trim(),
                    model = model.trim(),
                    maxSteps = maxSteps.toIntOrNull()?.coerceIn(1, 30) ?: initial.maxSteps,
                    allowedTools = tools.toList()
                ))
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

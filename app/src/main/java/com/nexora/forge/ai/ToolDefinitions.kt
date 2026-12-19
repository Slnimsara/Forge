package com.nexora.forge.ai

import com.nexora.forge.data.model.AnthropicTool
import com.nexora.forge.data.model.OpenAiFunctionDef
import com.nexora.forge.data.model.OpenAiTool
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

object ToolDefinitions {

    data class ToolSpec(
        val name: String,
        val description: String,
        val parameters: JsonObject
    )

    val all: List<ToolSpec> = listOf(
        ToolSpec(
            name = "write_file",
            description = "Create or overwrite a file in the current project. Use relative paths like index.html or css/style.css.",
            parameters = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {
                    putJsonObject("path") {
                        put("type", "string")
                        put("description", "Relative file path inside the project")
                    }
                    putJsonObject("content") {
                        put("type", "string")
                        put("description", "Full file content")
                    }
                }
                putJsonArray("required") {
                    add(JsonPrimitive("path"))
                    add(JsonPrimitive("content"))
                }
            }
        ),
        ToolSpec(
            name = "read_file",
            description = "Read a file from the current project.",
            parameters = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {
                    putJsonObject("path") {
                        put("type", "string")
                        put("description", "Relative file path inside the project")
                    }
                }
                putJsonArray("required") { add(JsonPrimitive("path")) }
            }
        ),
        ToolSpec(
            name = "list_files",
            description = "List all files in the current project.",
            parameters = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {}
            }
        ),
        ToolSpec(
            name = "delete_file",
            description = "Delete a file from the current project. Use only when necessary.",
            parameters = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {
                    putJsonObject("path") {
                        put("type", "string")
                        put("description", "Relative file path inside the project")
                    }
                }
                putJsonArray("required") { add(JsonPrimitive("path")) }
            }
        ),
        ToolSpec(
            name = "run_preview",
            description = "Open the project in the in-app preview and return console logs and errors.",
            parameters = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {}
            }
        ),
        ToolSpec(
            name = "github_push",
            description = "Commit and push all project files to the configured GitHub repository. Creates the repo if it does not exist.",
            parameters = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {
                    putJsonObject("message") {
                        put("type", "string")
                        put("description", "Commit message")
                    }
                }
                putJsonArray("required") { add(JsonPrimitive("message")) }
            }
        ),
        ToolSpec(
            name = "github_build_status",
            description = "Check the latest GitHub Actions build status for the project repo and return logs if failed.",
            parameters = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {}
            }
        ),
        ToolSpec(
            name = "install_latest_apk",
            description = "Download the latest APK from the project's GitHub Releases and open the Android installer.",
            parameters = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {}
            }
        ),
        ToolSpec(
            name = "phone_open_app",
            description = "Open an app on the user's phone by name.",
            parameters = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {
                    putJsonObject("name") {
                        put("type", "string")
                        put("description", "App name to open")
                    }
                }
                putJsonArray("required") { add(JsonPrimitive("name")) }
            }
        ),
        ToolSpec(
            name = "phone_tap",
            description = "Tap a screen position by coordinates.",
            parameters = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {
                    putJsonObject("x") { put("type", "number"); put("description", "X coordinate") }
                    putJsonObject("y") { put("type", "number"); put("description", "Y coordinate") }
                }
                putJsonArray("required") { add(JsonPrimitive("x")); add(JsonPrimitive("y")) }
            }
        ),
        ToolSpec(
            name = "phone_tap_text",
            description = "Tap the first visible element containing this text on screen.",
            parameters = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {
                    putJsonObject("text") { put("type", "string"); put("description", "Text to find and tap") }
                }
                putJsonArray("required") { add(JsonPrimitive("text")) }
            }
        ),
        ToolSpec(
            name = "phone_type",
            description = "Type text into the focused field on the phone.",
            parameters = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {
                    putJsonObject("text") { put("type", "string"); put("description", "Text to type") }
                }
                putJsonArray("required") { add(JsonPrimitive("text")) }
            }
        ),
        ToolSpec(
            name = "phone_scroll",
            description = "Scroll the screen.",
            parameters = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {
                    putJsonObject("direction") {
                        put("type", "string")
                        put("description", "One of: up, down, left, right")
                    }
                }
                putJsonArray("required") { add(JsonPrimitive("direction")) }
            }
        ),
        ToolSpec(
            name = "phone_back",
            description = "Press the system Back action.",
            parameters = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {}
            }
        ),
        ToolSpec(
            name = "phone_home",
            description = "Press the system Home action.",
            parameters = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {}
            }
        ),
        ToolSpec(
            name = "phone_read_screen",
            description = "Read the current screen content and UI elements.",
            parameters = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {}
            }
        ),
        ToolSpec(
            name = "delegate_to_agent",
            description = "Delegate a focused task to another named agent and wait for the result. Use when another specialist agent is better suited.",
            parameters = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {
                    putJsonObject("agentName") {
                        put("type", "string")
                        put("description", "Name of the agent to delegate to (Builder, Planner, Debugger, Reviewer, or a custom agent name)")
                    }
                    putJsonObject("task") {
                        put("type", "string")
                        put("description", "The task for the other agent to perform")
                    }
                }
                putJsonArray("required") {
                    add(JsonPrimitive("agentName"))
                    add(JsonPrimitive("task"))
                }
            }
        )
    )

    fun specsFor(allowed: List<String>?): List<ToolSpec> {
        if (allowed.isNullOrEmpty()) return all
        val set = allowed.toSet()
        return all.filter { it.name in set }
    }

    fun openAiTools(allowed: List<String>? = null): List<OpenAiTool> = specsFor(allowed).map { spec ->
        OpenAiTool(
            function = OpenAiFunctionDef(
                name = spec.name,
                description = spec.description,
                parameters = spec.parameters
            )
        )
    }

    fun anthropicTools(allowed: List<String>? = null): List<AnthropicTool> = specsFor(allowed).map { spec ->
        AnthropicTool(
            name = spec.name,
            description = spec.description,
            inputSchema = spec.parameters
        )
    }
}

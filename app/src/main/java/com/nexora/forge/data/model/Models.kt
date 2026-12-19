package com.nexora.forge.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.UUID

enum class ProviderType {
    OPENAI,
    ANTHROPIC
}

enum class AnimationLevel {
    AUTO,
    FULL,
    REDUCED,
    OFF
}

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK
}

@Serializable
data class ProviderConfig(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val baseUrl: String,
    val apiKey: String = "",
    val model: String,
    val type: ProviderType = ProviderType.OPENAI,
    val isPreset: Boolean = false
)

@Serializable
data class AppSettings(
    val providers: List<ProviderConfig> = defaultProviders(),
    val activeProviderId: String = defaultProviders().first().id,
    val githubToken: String = "",
    val githubOwner: String = "",
    val agentStepLimit: Int = 30,
    val phoneControlEnabled: Boolean = false,
    val animationLevel: AnimationLevel = AnimationLevel.AUTO,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val hasSeenPhoneControlDisclaimer: Boolean = false,
    val hasSeenDeleteConfirmation: Boolean = false
)

fun defaultProviders(): List<ProviderConfig> = listOf(
    ProviderConfig(
        id = "preset-openai",
        name = "OpenAI",
        baseUrl = "https://api.openai.com/v1",
        model = "gpt-4o-mini",
        type = ProviderType.OPENAI,
        isPreset = true
    ),
    ProviderConfig(
        id = "preset-anthropic",
        name = "Anthropic",
        baseUrl = "https://api.anthropic.com",
        model = "claude-sonnet-4-20250514",
        type = ProviderType.ANTHROPIC,
        isPreset = true
    ),
    ProviderConfig(
        id = "preset-gemini",
        name = "Google Gemini",
        baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
        model = "gemini-2.0-flash",
        type = ProviderType.OPENAI,
        isPreset = true
    ),
    ProviderConfig(
        id = "preset-openrouter",
        name = "OpenRouter",
        baseUrl = "https://openrouter.ai/api/v1",
        model = "openai/gpt-4o-mini",
        type = ProviderType.OPENAI,
        isPreset = true
    ),
    ProviderConfig(
        id = "preset-deepseek",
        name = "DeepSeek",
        baseUrl = "https://api.deepseek.com/v1",
        model = "deepseek-chat",
        type = ProviderType.OPENAI,
        isPreset = true
    ),
    ProviderConfig(
        id = "preset-groq",
        name = "Groq",
        baseUrl = "https://api.groq.com/openai/v1",
        model = "llama-3.3-70b-versatile",
        type = ProviderType.OPENAI,
        isPreset = true
    ),
    ProviderConfig(
        id = "preset-custom",
        name = "Custom (OpenAI-compatible)",
        baseUrl = "https://api.example.com/v1",
        model = "model-name",
        type = ProviderType.OPENAI,
        isPreset = true
    )
)

enum class BuildStatus {
    NOT_STARTED,
    PUSHING,
    BUILDING,
    SUCCESS,
    FAILED
}

data class Project(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val buildStatus: BuildStatus = BuildStatus.NOT_STARTED,
    val lastBuildMessage: String = "",
    val githubRepoName: String = ""
)

enum class ChatRole {
    USER,
    ASSISTANT,
    TOOL,
    SYSTEM
}

@Serializable
data class ToolStep(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val summary: String,
    val detail: String = "",
    val isError: Boolean = false,
    val isDone: Boolean = true
)

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val projectId: String,
    val role: ChatRole,
    val content: String = "",
    val toolSteps: List<ToolStep> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val isStreaming: Boolean = false
)

// ---- AI wire types ----

@Serializable
data class OpenAiMessage(
    val role: String,
    val content: String? = null,
    @SerialName("tool_calls") val toolCalls: List<OpenAiToolCall>? = null,
    @SerialName("tool_call_id") val toolCallId: String? = null,
    val name: String? = null
)

@Serializable
data class OpenAiToolCall(
    val id: String,
    val type: String = "function",
    val function: OpenAiFunctionCall
)

@Serializable
data class OpenAiFunctionCall(
    val name: String,
    val arguments: String
)

@Serializable
data class OpenAiTool(
    val type: String = "function",
    val function: OpenAiFunctionDef
)

@Serializable
data class OpenAiFunctionDef(
    val name: String,
    val description: String,
    val parameters: kotlinx.serialization.json.JsonObject
)

@Serializable
data class OpenAiRequest(
    val model: String,
    val messages: List<OpenAiMessage>,
    val tools: List<OpenAiTool>? = null,
    val stream: Boolean = false,
    val temperature: Double = 0.2
)

@Serializable
data class OpenAiResponse(
    val choices: List<OpenAiChoice> = emptyList(),
    val error: OpenAiError? = null
)

@Serializable
data class OpenAiChoice(
    val index: Int = 0,
    val message: OpenAiMessage? = null,
    @SerialName("finish_reason") val finishReason: String? = null
)

@Serializable
data class OpenAiError(
    val message: String? = null,
    val type: String? = null,
    val code: String? = null
)

// Streaming chunks
@Serializable
data class OpenAiStreamChunk(
    val choices: List<OpenAiStreamChoice> = emptyList()
)

@Serializable
data class OpenAiStreamChoice(
    val index: Int = 0,
    val delta: OpenAiDelta? = null,
    @SerialName("finish_reason") val finishReason: String? = null
)

@Serializable
data class OpenAiDelta(
    val role: String? = null,
    val content: String? = null,
    @SerialName("tool_calls") val toolCalls: List<OpenAiStreamToolCall>? = null
)

@Serializable
data class OpenAiStreamToolCall(
    val index: Int = 0,
    val id: String? = null,
    val type: String? = null,
    val function: OpenAiStreamFunction? = null
)

@Serializable
data class OpenAiStreamFunction(
    val name: String? = null,
    val arguments: String? = null
)

// Anthropic
@Serializable
data class AnthropicRequest(
    val model: String,
    @SerialName("max_tokens") val maxTokens: Int = 8096,
    val system: String? = null,
    val messages: List<AnthropicMessage>,
    val tools: List<AnthropicTool>? = null,
    val stream: Boolean = false
)

@Serializable
data class AnthropicMessage(
    val role: String,
    val content: kotlinx.serialization.json.JsonElement
)

@Serializable
data class AnthropicTool(
    val name: String,
    val description: String,
    @SerialName("input_schema") val inputSchema: kotlinx.serialization.json.JsonObject
)

@Serializable
data class AnthropicResponse(
    val id: String? = null,
    val content: List<AnthropicContentBlock> = emptyList(),
    @SerialName("stop_reason") val stopReason: String? = null,
    val error: AnthropicError? = null
)

@Serializable
data class AnthropicContentBlock(
    val type: String,
    val text: String? = null,
    val id: String? = null,
    val name: String? = null,
    val input: kotlinx.serialization.json.JsonObject? = null,
    @SerialName("tool_use_id") val toolUseId: String? = null,
    val content: String? = null
)

@Serializable
data class AnthropicError(
    val type: String? = null,
    val message: String? = null
)

@Serializable
data class AnthropicStreamEvent(
    val type: String,
    val index: Int = 0,
    val delta: AnthropicDelta? = null,
    @SerialName("content_block") val contentBlock: AnthropicContentBlock? = null,
    val message: AnthropicResponse? = null,
    val error: AnthropicError? = null
)

@Serializable
data class AnthropicDelta(
    val type: String? = null,
    val text: String? = null,
    @SerialName("partial_json") val partialJson: String? = null,
    @SerialName("stop_reason") val stopReason: String? = null
)

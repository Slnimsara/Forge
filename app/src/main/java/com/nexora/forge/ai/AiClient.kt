package com.nexora.forge.ai

import com.nexora.forge.data.model.AnthropicRequest
import com.nexora.forge.data.model.AnthropicResponse
import com.nexora.forge.data.model.AnthropicStreamEvent
import com.nexora.forge.data.model.OpenAiMessage
import com.nexora.forge.data.model.OpenAiRequest
import com.nexora.forge.data.model.OpenAiResponse
import com.nexora.forge.data.model.OpenAiStreamChunk
import com.nexora.forge.data.model.ProviderConfig
import com.nexora.forge.data.model.ProviderType
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.BufferedReader
import java.io.IOException
import java.util.concurrent.TimeUnit

data class ToolCall(
    val id: String,
    val name: String,
    val argumentsJson: String
)

data class AiUsage(val promptTokens: Int = 0, val completionTokens: Int = 0, val totalTokens: Int = 0)

data class AiResult(
    val text: String,
    val toolCalls: List<ToolCall>,
    val finishReason: String? = null,
    val usage: AiUsage? = null
)

class AiClient {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    fun testConnection(provider: ProviderConfig): Result<String> {
        return runCatching {
            val result = complete(
                provider = provider,
                messages = listOf(
                    ChatTurn(role = "user", text = "Reply with the word OK only.")
                ),
                tools = emptyList(),
                stream = false,
                onTextDelta = {}
            ).getOrThrow()
            val text = result.text.trim().ifBlank { "(connected, empty response)" }
            "Connected. Model replied: ${text.take(80)}"
        }
    }

    fun listModels(provider: ProviderConfig): Result<List<String>> = runCatching {
        val url = when (provider.type) {
            ProviderType.OPENAI -> provider.baseUrl.trimEnd('/') + "/models"
            ProviderType.ANTHROPIC -> provider.baseUrl.trimEnd('/') + "/v1/models"
        }
        val reqBuilder = Request.Builder().url(url).get()
        when (provider.type) {
            ProviderType.OPENAI -> reqBuilder.addHeader("Authorization", "Bearer ${provider.apiKey}")
            ProviderType.ANTHROPIC -> reqBuilder.addHeader("x-api-key", provider.apiKey).addHeader("anthropic-version", "2023-06-01")
        }
        client.newCall(reqBuilder.build()).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException(parseApiError(body, response.code))
            val root = json.parseToJsonElement(body).jsonObject
            val data = root["data"] as? JsonArray
            val ids = data?.mapNotNull { el ->
                runCatching { el.jsonObject["id"]?.jsonPrimitive?.contentOrNull }.getOrNull()
            }?.filter { it.isNotBlank() }?.distinct()?.sorted() ?: emptyList()
            if (ids.isEmpty()) throw IOException("No models found in response")
            ids
        }
    }

    fun complete(
        provider: ProviderConfig,
        messages: List<ChatTurn>,
        tools: List<ToolDefinitions.ToolSpec>,
        stream: Boolean = true,
        onTextDelta: (String) -> Unit
    ): Result<AiResult> {
        return when (provider.type) {
            ProviderType.OPENAI -> completeOpenAi(provider, messages, tools, stream, onTextDelta)
            ProviderType.ANTHROPIC -> completeAnthropic(provider, messages, tools, stream, onTextDelta)
        }
    }

    private fun completeOpenAi(
        provider: ProviderConfig,
        messages: List<ChatTurn>,
        tools: List<ToolDefinitions.ToolSpec>,
        stream: Boolean,
        onTextDelta: (String) -> Unit
    ): Result<AiResult> = runCatching {
        val url = provider.baseUrl.trimEnd('/') + "/chat/completions"
        val bodyObj = buildJsonObject {
            put("model", provider.model)
            put("stream", stream)
            put("temperature", 0.2)
            put("messages", buildJsonArray {
                messages.forEach { m ->
                    add(m.toOpenAiJson())
                }
            })
            if (tools.isNotEmpty()) {
                put("tools", buildJsonArray {
                    tools.forEach { t ->
                        add(buildJsonObject {
                            put("type", "function")
                            put("function", buildJsonObject {
                                put("name", t.name)
                                put("description", t.description)
                                put("parameters", t.parameters)
                            })
                        })
                    }
                })
            }
        }
        val body = json.encodeToString(JsonObject.serializer(), bodyObj)
        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer ${provider.apiKey}")
            .addHeader("Content-Type", "application/json")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(request).execute().use { response ->
            val responseBody = response.body ?: throw IOException("Empty response body")
            if (!response.isSuccessful) {
                val err = responseBody.string()
                throw IOException(parseApiError(err, response.code))
            }

            if (stream) {
                parseOpenAiSse(responseBody.source().inputStream().bufferedReader(), onTextDelta)
            } else {
                val text = responseBody.string()
                val parsed = json.decodeFromString(OpenAiResponse.serializer(), text)
                parsed.error?.let { throw IOException(it.message ?: "API error") }
                val choice = parsed.choices.firstOrNull() ?: throw IOException("No choices returned")
                val msg = choice.message
                val toolCalls = msg?.toolCalls?.map { tc ->
                    ToolCall(tc.id, tc.function.name, tc.function.arguments)
                } ?: emptyList()
                val content = msg?.content.orEmpty()
                if (content.isNotEmpty()) onTextDelta(content)
                val usage = runCatching {
                    val root = json.parseToJsonElement(text).jsonObject
                    val u = root["usage"]?.jsonObject
                    if (u != null) AiUsage(
                        promptTokens = (u["prompt_tokens"]?.jsonPrimitive?.contentOrNull ?: "0").toIntOrNull() ?: 0,
                        completionTokens = (u["completion_tokens"]?.jsonPrimitive?.contentOrNull ?: "0").toIntOrNull() ?: 0,
                        totalTokens = (u["total_tokens"]?.jsonPrimitive?.contentOrNull ?: "0").toIntOrNull() ?: 0
                    ) else null
                }.getOrNull()
                AiResult(content, toolCalls, choice.finishReason, usage)
            }
        }
    }

    private fun parseOpenAiSse(reader: BufferedReader, onTextDelta: (String) -> Unit): AiResult {
        val text = StringBuilder()
        val toolCalls = linkedMapOf<Int, MutableToolCall>()
        var finishReason: String? = null

        reader.useLines { lines ->
            lines.forEach { rawLine ->
                val line = rawLine.trim()
                if (line.isEmpty() || !line.startsWith("data:")) return@forEach
                val data = line.removePrefix("data:").trim()
                if (data == "[DONE]") return@forEach
                val chunk = runCatching { json.decodeFromString(OpenAiStreamChunk.serializer(), data) }.getOrNull() ?: return@forEach
                val choice = chunk.choices.firstOrNull() ?: return@forEach
                if (choice.finishReason != null) finishReason = choice.finishReason
                val delta = choice.delta ?: return@forEach
                val content = delta.content
                if (!content.isNullOrEmpty()) {
                    text.append(content)
                    onTextDelta(content)
                }
                delta.toolCalls?.forEach { tc ->
                    val idx = tc.index
                    val existing = toolCalls.getOrPut(idx) { MutableToolCall() }
                    if (!tc.id.isNullOrBlank()) existing.id = tc.id
                    val fn = tc.function
                    if (fn != null) {
                        if (!fn.name.isNullOrBlank()) existing.name = fn.name
                        if (!fn.arguments.isNullOrEmpty()) existing.arguments.append(fn.arguments)
                    }
                }
            }
        }

        val finalCalls = toolCalls.values.filter { it.name.isNotBlank() }.map {
            ToolCall(id = it.id.ifBlank { "call_${System.nanoTime()}" }, name = it.name, argumentsJson = it.arguments.toString().ifBlank { "{}" })
        }
        return AiResult(text.toString(), finalCalls, finishReason)
    }

    private fun completeAnthropic(
        provider: ProviderConfig,
        messages: List<ChatTurn>,
        tools: List<ToolDefinitions.ToolSpec>,
        stream: Boolean,
        onTextDelta: (String) -> Unit
    ): Result<AiResult> = runCatching {
        val url = provider.baseUrl.trimEnd('/') + "/v1/messages"
        val (systemText, anthropicMessages) = toAnthropicMessages(messages)
        val bodyObj = buildJsonObject {
            put("model", provider.model)
            put("max_tokens", 8096)
            put("stream", stream)
            if (systemText.isNotBlank()) put("system", systemText)
            put("messages", anthropicMessages)
            if (tools.isNotEmpty()) {
                put("tools", buildJsonArray {
                    tools.forEach { t ->
                        add(buildJsonObject {
                            put("name", t.name)
                            put("description", t.description)
                            put("input_schema", t.parameters)
                        })
                    }
                })
            }
        }
        val body = json.encodeToString(JsonObject.serializer(), bodyObj)
        val request = Request.Builder()
            .url(url)
            .addHeader("x-api-key", provider.apiKey)
            .addHeader("anthropic-version", "2023-06-01")
            .addHeader("content-type", "application/json")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(request).execute().use { response ->
            val responseBody = response.body ?: throw IOException("Empty response body")
            if (!response.isSuccessful) {
                val err = responseBody.string()
                throw IOException(parseApiError(err, response.code))
            }
            if (stream) {
                parseAnthropicSse(responseBody.source().inputStream().bufferedReader(), onTextDelta)
            } else {
                val text = responseBody.string()
                val parsed = json.decodeFromString(AnthropicResponse.serializer(), text)
                parsed.error?.let { throw IOException(it.message ?: "API error") }
                val textOut = StringBuilder()
                val calls = mutableListOf<ToolCall>()
                parsed.content.forEach { block ->
                    when (block.type) {
                        "text" -> textOut.append(block.text.orEmpty())
                        "tool_use" -> calls.add(
                            ToolCall(
                                id = block.id.orEmpty(),
                                name = block.name.orEmpty(),
                                argumentsJson = block.input?.let { json.encodeToString(JsonObject.serializer(), it) } ?: "{}"
                            )
                        )
                    }
                }
                val finalText = textOut.toString()
                if (finalText.isNotEmpty()) onTextDelta(finalText)
                AiResult(finalText, calls, parsed.stopReason)
            }
        }
    }

    private fun parseAnthropicSse(reader: BufferedReader, onTextDelta: (String) -> Unit): AiResult {
        val text = StringBuilder()
        val toolCalls = linkedMapOf<Int, MutableToolCall>()
        var finishReason: String? = null

        reader.useLines { lines ->
            lines.forEach { rawLine ->
                val line = rawLine.trimEnd()
                if (!line.startsWith("data:")) return@forEach
                val data = line.removePrefix("data:").trim()
                if (data.isBlank() || data == "[DONE]") return@forEach
                val event = runCatching { json.decodeFromString(AnthropicStreamEvent.serializer(), data) }.getOrNull() ?: return@forEach
                when (event.type) {
                    "content_block_start" -> {
                        val block = event.contentBlock
                        if (block != null && block.type == "tool_use") {
                            val mt = toolCalls.getOrPut(event.index) { MutableToolCall() }
                            mt.id = block.id.orEmpty()
                            mt.name = block.name.orEmpty()
                        }
                    }
                    "content_block_delta" -> {
                        val delta = event.delta
                        if (delta != null) {
                            when (delta.type) {
                                "text_delta" -> {
                                    val t = delta.text.orEmpty()
                                    if (t.isNotEmpty()) {
                                        text.append(t)
                                        onTextDelta(t)
                                    }
                                }
                                "input_json_delta" -> {
                                    val mt = toolCalls.getOrPut(event.index) { MutableToolCall() }
                                    mt.arguments.append(delta.partialJson.orEmpty())
                                }
                            }
                        }
                    }
                    "message_delta" -> {
                        finishReason = event.delta?.stopReason ?: finishReason
                    }
                    "message_stop" -> {
                        // done
                    }
                    "error" -> {
                        throw IOException(event.error?.message ?: "Anthropic stream error")
                    }
                }
            }
        }

        val calls = toolCalls.values.filter { it.name.isNotBlank() }.map {
            ToolCall(id = it.id.ifBlank { "toolu_${System.nanoTime()}" }, name = it.name, argumentsJson = it.arguments.toString().ifBlank { "{}" })
        }
        return AiResult(text.toString(), calls, finishReason)
    }

    private fun parseApiError(body: String, code: Int): String {
        val trimmed = body.trim()
        if (trimmed.isBlank()) return "HTTP $code"
        // Try OpenAI style
        runCatching {
            val obj = json.parseToJsonElement(trimmed).jsonObject
            val err = obj["error"]
            if (err is JsonObject) {
                val msg = (err["message"] as? JsonPrimitive)?.contentOrNull
                if (!msg.isNullOrBlank()) return "HTTP $code: $msg"
            }
            val msg = (obj["message"] as? JsonPrimitive)?.contentOrNull
            if (!msg.isNullOrBlank()) return "HTTP $code: $msg"
        }
        return "HTTP $code: ${trimmed.take(300)}"
    }

    private fun toAnthropicMessages(messages: List<ChatTurn>): Pair<String, JsonArray> {
        val system = messages.filter { it.role == "system" }.joinToString("\n\n") { it.text }
        val nonSystem = messages.filter { it.role != "system" }
        val merged = mutableListOf<JsonObject>()
        var i = 0
        while (i < nonSystem.size) {
            val m = nonSystem[i]
            if (m.role == "tool") {
                // Group consecutive tool results into one user message
                val blocks = buildJsonArray {
                    var j = i
                    while (j < nonSystem.size && nonSystem[j].role == "tool") {
                        val t = nonSystem[j]
                        add(buildJsonObject {
                            put("type", "tool_result")
                            put("tool_use_id", t.toolCallId ?: "")
                            put("content", t.text)
                        })
                        j++
                    }
                }
                merged.add(buildJsonObject {
                    put("role", "user")
                    put("content", blocks)
                })
                while (i < nonSystem.size && nonSystem[i].role == "tool") i++
            } else {
                merged.add(m.toAnthropicJson())
                i++
            }
        }
        val out = buildJsonArray { merged.forEach { add(it) } }
        return system to out
    }

    private class MutableToolCall {
        var id: String = ""
        var name: String = ""
        val arguments: StringBuilder = StringBuilder()
    }
}

data class ChatTurn(
    val role: String,
    val text: String = "",
    val toolCalls: List<ToolCall> = emptyList(),
    val toolCallId: String? = null,
    val toolName: String? = null
) {
    fun toOpenAiJson(): JsonObject = buildJsonObject {
        put("role", role)
        when (role) {
            "tool" -> {
                put("content", text)
                if (toolCallId != null) put("tool_call_id", toolCallId)
            }
            "assistant" -> {
                if (text.isNotBlank() || toolCalls.isEmpty()) put("content", text)
                if (toolCalls.isNotEmpty()) {
                    put("tool_calls", buildJsonArray {
                        toolCalls.forEach { tc ->
                            add(buildJsonObject {
                                put("id", tc.id)
                                put("type", "function")
                                put("function", buildJsonObject {
                                    put("name", tc.name)
                                    put("arguments", tc.argumentsJson)
                                })
                            })
                        }
                    })
                }
            }
            else -> {
                put("content", text)
            }
        }
    }

    fun toAnthropicJson(): JsonObject = buildJsonObject {
        when (role) {
            "assistant" -> {
                put("role", "assistant")
                put("content", buildJsonArray {
                    if (text.isNotBlank()) {
                        add(buildJsonObject {
                            put("type", "text")
                            put("text", text)
                        })
                    }
                    toolCalls.forEach { tc ->
                        add(buildJsonObject {
                            put("type", "tool_use")
                            put("id", tc.id)
                            put("name", tc.name)
                            put("input", parseJsonObjectSafe(tc.argumentsJson))
                        })
                    }
                    if (text.isBlank() && toolCalls.isEmpty()) {
                        add(buildJsonObject {
                            put("type", "text")
                            put("text", "")
                        })
                    }
                })
            }
            "tool" -> {
                put("role", "user")
                put("content", buildJsonArray {
                    add(buildJsonObject {
                        put("type", "tool_result")
                        put("tool_use_id", toolCallId ?: "")
                        put("content", text)
                    })
                })
            }
            else -> {
                put("role", "user")
                put("content", text)
            }
        }
    }
}

fun parseJsonObjectSafe(raw: String): JsonObject {
    return runCatching {
        Json.parseToJsonElement(raw).jsonObject
    }.getOrElse { JsonObject(emptyMap()) }
}

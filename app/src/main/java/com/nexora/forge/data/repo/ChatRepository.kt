package com.nexora.forge.data.repo

import com.nexora.forge.data.db.AppDatabase
import com.nexora.forge.data.db.MessageEntity
import com.nexora.forge.data.model.ChatMessage
import com.nexora.forge.data.model.ChatRole
import com.nexora.forge.data.model.ToolStep
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class ChatRepository(db: AppDatabase) {
    private val dao = db.messageDao()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun observeMessages(projectId: String): Flow<List<ChatMessage>> =
        dao.observeMessages(projectId).map { list -> list.map { it.toModel(json) } }

    suspend fun getMessages(projectId: String): List<ChatMessage> =
        dao.getMessages(projectId).map { it.toModel(json) }

    suspend fun saveMessage(message: ChatMessage) {
        dao.upsert(message.toEntity(json))
    }

    suspend fun deleteMessage(id: String) {
        dao.delete(id)
    }

    suspend fun clearProject(projectId: String) {
        dao.deleteForProject(projectId)
    }
}

private fun MessageEntity.toModel(json: Json): ChatMessage = ChatMessage(
    id = id,
    projectId = projectId,
    role = runCatching { ChatRole.valueOf(role) }.getOrElse { ChatRole.ASSISTANT },
    content = content,
    toolSteps = runCatching { json.decodeFromString<List<ToolStep>>(toolStepsJson) }.getOrElse { emptyList() },
    createdAt = createdAt,
    isStreaming = false,
    agentName = agentName,
    agentIcon = agentIcon
)

private fun ChatMessage.toEntity(json: Json): MessageEntity = MessageEntity(
    id = id,
    projectId = projectId,
    role = role.name,
    content = content,
    toolStepsJson = json.encodeToString(toolSteps),
    createdAt = createdAt,
    agentName = agentName,
    agentIcon = agentIcon
)

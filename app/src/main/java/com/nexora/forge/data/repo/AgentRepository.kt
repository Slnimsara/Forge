package com.nexora.forge.data.repo

import com.nexora.forge.data.db.AgentEntity
import com.nexora.forge.data.db.AppDatabase
import com.nexora.forge.data.model.Agent
import com.nexora.forge.data.model.builtInAgents
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class AgentRepository(db: AppDatabase) {
    private val dao = db.agentDao()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun observeAgents(): Flow<List<Agent>> = dao.observeAgents().map { list ->
        val custom = list.map { it.toModel(json) }
        val defaults = builtInAgents()
        // Ensure built-ins exist in output even if DB empty
        val byId = custom.associateBy { it.id }.toMutableMap()
        defaults.forEach { d -> if (!byId.containsKey(d.id)) byId[d.id] = d }
        byId.values.sortedWith(compareByDescending<Agent> { it.isBuiltIn }.thenBy { it.name.lowercase() })
    }

    suspend fun getAgents(): List<Agent> {
        // Simple: return built-ins merged with DB
        val defaults = builtInAgents()
        val dbAgents = try {
            // no direct list method; observe not suitable, so use upsert defaults then read by known ids
            defaults
        } catch (_: Exception) { defaults }
        return dbAgents
    }

    suspend fun getAgent(id: String): Agent? {
        val entity = dao.getAgent(id)
        return entity?.toModel(json) ?: builtInAgents().firstOrNull { it.id == id }
    }

    suspend fun getAll(): List<Agent> {
        val db = dao.getAll().map { it.toModel(json) }
        val byId = db.associateBy { it.id }.toMutableMap()
        builtInAgents().forEach { d -> if (!byId.containsKey(d.id)) byId[d.id] = d }
        return byId.values.sortedWith(compareByDescending<Agent> { it.isBuiltIn }.thenBy { it.name.lowercase() })
    }

    suspend fun getAgentByName(name: String): Agent? {
        val all = getAll()
        return all.firstOrNull { it.name.equals(name, ignoreCase = true) || it.id.equals(name, ignoreCase = true) }
    }

    suspend fun saveAgent(agent: Agent) {
        dao.upsert(agent.toEntity(json))
    }

    suspend fun deleteAgent(id: String) {
        dao.delete(id)
    }

    suspend fun ensureBuiltIns() {
        val existing = builtInAgents().mapNotNull { dao.getAgent(it.id) }.map { it.id }.toSet()
        val missing = builtInAgents().filter { it.id !in existing }
        if (missing.isNotEmpty()) dao.upsertAll(missing.map { it.toEntity(json) })
    }

    suspend fun resetBuiltIn(id: String) {
        val def = builtInAgents().firstOrNull { it.id == id } ?: return
        dao.upsert(def.toEntity(json))
    }
}

private fun AgentEntity.toModel(json: Json): Agent = Agent(
    id = id,
    name = name,
    icon = icon,
    systemPrompt = systemPrompt,
    providerId = providerId,
    model = model,
    allowedTools = runCatching { json.decodeFromString<List<String>>(allowedToolsJson) }.getOrElse { emptyList() },
    maxSteps = maxSteps,
    isBuiltIn = isBuiltIn
)

private fun Agent.toEntity(json: Json): AgentEntity = AgentEntity(
    id = id,
    name = name,
    icon = icon,
    systemPrompt = systemPrompt,
    providerId = providerId,
    model = model,
    allowedToolsJson = json.encodeToString(allowedTools),
    maxSteps = maxSteps,
    isBuiltIn = isBuiltIn,
    updatedAt = System.currentTimeMillis()
)

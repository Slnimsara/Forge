package com.nexora.forge.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
    val buildStatus: String,
    val lastBuildMessage: String,
    val githubRepoName: String
)

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey val id: String,
    val projectId: String,
    val role: String,
    val content: String,
    val toolStepsJson: String,
    val createdAt: Long,
    val agentName: String = "",
    val agentIcon: String = ""
)

@Entity(tableName = "agents")
data class AgentEntity(
    @PrimaryKey val id: String,
    val name: String,
    val icon: String,
    val systemPrompt: String,
    val providerId: String,
    val model: String,
    val allowedToolsJson: String,
    val maxSteps: Int,
    val isBuiltIn: Boolean,
    val updatedAt: Long
)

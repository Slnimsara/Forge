package com.nexora.forge

import android.app.Application
import com.nexora.forge.data.db.AppDatabase
import com.nexora.forge.data.repo.AgentRepository
import com.nexora.forge.data.repo.ChatRepository
import com.nexora.forge.data.repo.ProjectRepository
import com.nexora.forge.data.repo.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ForgeApp : Application() {

    lateinit var database: AppDatabase
        private set
    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var projectRepository: ProjectRepository
        private set
    lateinit var chatRepository: ChatRepository
        private set
    lateinit var agentRepository: AgentRepository
        private set

    override fun onCreate() {
        super.onCreate()
        database = AppDatabase.get(this)
        settingsRepository = SettingsRepository(this)
        projectRepository = ProjectRepository(this, database)
        chatRepository = ChatRepository(database)
        agentRepository = AgentRepository(database)
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { agentRepository.ensureBuiltIns() }
        }
    }
}

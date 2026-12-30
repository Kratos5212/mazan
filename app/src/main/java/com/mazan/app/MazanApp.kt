package com.mazan.app

import android.app.Application
import com.mazan.app.ai.GeminiClient
import com.mazan.app.data.AppDatabase
import com.mazan.app.data.Repository
import com.mazan.app.data.SettingsRepository
import com.mazan.app.work.Notifications
import com.mazan.app.work.ReminderWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class AppContainer(app: Application) {
    val db = AppDatabase.create(app)
    val settings = SettingsRepository(app)
    val repository = Repository(db, settings)
    val gemini = GeminiClient(app.getSharedPreferences("gemini", android.content.Context.MODE_PRIVATE))
    val aiCache = com.mazan.app.ai.AiCache(java.io.File(app.filesDir, "ai_cache.json"))
    /** Files shared into the app (or picked) waiting for the import screen. */
    val pendingImports = kotlinx.coroutines.flow.MutableStateFlow<List<android.net.Uri>>(emptyList())
    /** A month the Pay tab should show next (set from Home's paycheck card). */
    val payMonth = kotlinx.coroutines.flow.MutableStateFlow<java.time.YearMonth?>(null)
    /** Month the Shifts tab should open at (set by Home's missing-days banner). */
    val shiftsMonth = kotlinx.coroutines.flow.MutableStateFlow<java.time.YearMonth?>(null)
}

class MazanApp : Application() {
    lateinit var container: AppContainer
        private set
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        Notifications.createChannels(this)

        // Keep the "shift running" notification in sync with the database.
        appScope.launch {
            var shown = emptySet<Long>()
            combine(container.repository.runningShifts, container.repository.jobs) { running, jobs ->
                val byId = jobs.associateBy { it.id }
                running.map { it to byId[it.jobId] }
            }.collect { shown = Notifications.showRunningShifts(this@MazanApp, it, shown) }
        }
        appScope.launch {
            container.settings.settings.map { it.reminderHour }.distinctUntilChanged().collect {
                runCatching { ReminderWorker.schedule(this@MazanApp, it) }
            }
        }
    }
}

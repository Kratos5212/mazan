package com.mazan.app.work

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.mazan.app.MainActivity
import com.mazan.app.MazanApp
import com.mazan.app.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Quick-settings tile: one tap to clock in/out of your main job. */
class ClockTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val repo get() = (application as MazanApp).container.repository

    override fun onStartListening() { refresh() }

    private fun refresh() = scope.launch {
        val running = withContext(Dispatchers.IO) { repo.running() }
        qsTile?.apply {
            state = if (running.isNotEmpty()) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            label = getString(if (running.isNotEmpty()) R.string.end_shift else R.string.start_shift)
            updateTile()
        }
    }

    override fun onClick() {
        scope.launch {
            val running = withContext(Dispatchers.IO) { repo.running() }
            if (running.isNotEmpty()) {
                withContext(Dispatchers.IO) { running.forEach { repo.clockOut(it.id) } }
            } else {
                val settings = repo.settingsRepo.current()
                val jobs = withContext(Dispatchers.IO) { (application as MazanApp).container.db.jobs().all() }
                val job = jobs.firstOrNull { it.id == settings.primaryJobId && !it.archived } ?: jobs.firstOrNull { !it.archived }
                if (job == null) { openApp(); return@launch }
                withContext(Dispatchers.IO) { repo.clockIn(job.id) }
            }
            refresh()
        }
    }

    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(intent)
        }
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}

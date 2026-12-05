package com.mazan.app.work

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.mazan.app.MazanApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class ShiftActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_END) return
        val id = intent.getLongExtra(EXTRA_SHIFT, -1)
        if (id < 0) return
        val pending = goAsync()
        val repo = (context.applicationContext as MazanApp).container.repository
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try { repo.clockOut(id) } finally { pending.finish() }
        }
    }

    companion object {
        const val ACTION_END = "com.mazan.app.END_SHIFT"
        const val EXTRA_SHIFT = "shift_id"
    }
}

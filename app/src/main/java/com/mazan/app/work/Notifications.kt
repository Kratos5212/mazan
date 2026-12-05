package com.mazan.app.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.mazan.app.MainActivity
import com.mazan.app.R
import com.mazan.app.data.JobEntity
import com.mazan.app.data.ShiftEntity

object Notifications {
    const val CH_SHIFT = "shift"
    const val CH_REMINDERS = "reminders"
    private const val SHIFT_BASE_ID = 10_000

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_SHIFT, context.getString(R.string.ch_shift), NotificationManager.IMPORTANCE_LOW),
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_REMINDERS, context.getString(R.string.ch_reminders), NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    fun canPost(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED ||
            android.os.Build.VERSION.SDK_INT < 33

    private fun openApp(context: Context, route: String? = null): PendingIntent {
        val i = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            route?.let { putExtra(MainActivity.EXTRA_ROUTE, it) }
        }
        return PendingIntent.getActivity(context, route.hashCode(), i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** One ongoing notification per running shift, with a live timer and an "End shift" action. */
    fun showRunningShifts(context: Context, running: List<Pair<ShiftEntity, JobEntity?>>, previousIds: Set<Long>): Set<Long> {
        if (!canPost(context)) return emptySet()
        val nm = NotificationManagerCompat.from(context)
        val ids = running.map { it.first.id }.toSet()
        (previousIds - ids).forEach { nm.cancel((SHIFT_BASE_ID + it).toInt()) }
        running.forEach { (s, job) ->
            val end = PendingIntent.getBroadcast(
                context, s.id.toInt(),
                Intent(context, ShiftActionReceiver::class.java).setAction(ShiftActionReceiver.ACTION_END).putExtra(ShiftActionReceiver.EXTRA_SHIFT, s.id),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val n = NotificationCompat.Builder(context, CH_SHIFT)
                .setSmallIcon(R.drawable.ic_stat_clock)
                .setContentTitle(context.getString(R.string.notif_shift_running, job?.name ?: ""))
                .setWhen(s.startMillis)
                .setUsesChronometer(true)
                .setShowWhen(true)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
                .setContentIntent(openApp(context))
                .addAction(0, context.getString(R.string.end_shift), end)
                .build()
            try { nm.notify((SHIFT_BASE_ID + s.id).toInt(), n) } catch (_: SecurityException) {}
        }
        return ids
    }

    fun reminder(context: Context, id: Int, title: String, text: String, route: String? = "payments") {
        if (!canPost(context)) return
        val n = NotificationCompat.Builder(context, CH_REMINDERS)
            .setSmallIcon(R.drawable.ic_stat_clock)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openApp(context, route))
            .build()
        try { NotificationManagerCompat.from(context).notify(id, n) } catch (_: SecurityException) {}
    }
}

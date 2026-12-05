package com.mazan.app.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.mazan.app.MazanApp
import com.mazan.app.R
import com.mazan.app.data.Cheques
import com.mazan.app.domain.IL_ZONE
import com.mazan.app.ui.formatMoney
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as MazanApp).container
        val repo = container.repository
        val settings = repo.settingsRepo.current()
        if (!settings.remindersEnabled) return Result.success()
        val ctx = applicationContext
        val today = LocalDate.now(IL_ZONE)

        // Payments due soon (and yesterday's, if still unpaid).
        val due = repo.dueItems(repo.activePayments(), repo.allMarks(), today.minusDays(1), today.plusDays(14), today)
            .filter { !it.paid && !it.payment.isIncome }
            .filter { ChronoUnit.DAYS.between(today, it.date) <= it.payment.reminderDaysBefore }
        if (due.isNotEmpty()) {
            val lines = due.joinToString("\n") {
                val title = if (!it.cheque.isNullOrEmpty()) ctx.getString(R.string.cheque_due_title, it.cheque, it.payment.title) else it.payment.title
                "• $title — ${formatMoney(it.payment.amount)} (${it.date.dayOfMonth}/${it.date.monthValue})"
            }
            val total = due.sumOf { it.payment.amount }
            Notifications.reminder(ctx, 2001, ctx.getString(R.string.notif_due_title, due.size, formatMoney(total)), lines)
        }

        // Cheque series running out (the worker runs once a day).
        repo.activePayments().forEach { p ->
            val left = Cheques.left(p, today) ?: return@forEach
            // Remind a few times before the first payment that has no cheque yet, not every day.
            val target = Cheques.newBatch(p, today).chequeFromEpochDay?.let(LocalDate::ofEpochDay)
                ?.takeIf { !it.isBefore(today) } ?: p.rule().nextOnOrAfter(today)
            val days = target?.let { ChronoUnit.DAYS.between(today, it) }
            if (left <= 2 && days != null && days in setOf(45L, 30L, 14L, 7L, 3L, 1L)) {
                val title = if (left == 0) ctx.getString(R.string.cheques_out, p.title) else if (left == 1) ctx.getString(R.string.cheque_left_one, p.title) else ctx.getString(R.string.cheques_left, left.toString(), p.title)
                Notifications.reminder(ctx, 5000 + p.id.toInt(), title, ctx.getString(R.string.cheques_left_body), route = "payments")
            }
        }

        // Insurance renewals within 30 days.
        val renewals = repo.activePayments().filter { p ->
            p.renewalEpochDay?.let { val d = LocalDate.ofEpochDay(it); !d.isBefore(today) && ChronoUnit.DAYS.between(today, d) <= 30 } == true
        }
        renewals.forEach { p ->
            val d = LocalDate.ofEpochDay(p.renewalEpochDay!!)
            val days = ChronoUnit.DAYS.between(today, d)
            if (days == 30L || days == 14L || days == 7L || days == 1L) {
                Notifications.reminder(ctx, 3000 + p.id.toInt(), ctx.getString(R.string.notif_renewal_title, p.title), ctx.getString(R.string.notif_renewal_text, p.provider, days))
            }
        }

        // Forgot to clock out?
        repo.running().filter { System.currentTimeMillis() - it.startMillis > 14 * 3_600_000L }.forEach {
            Notifications.reminder(ctx, 4000 + it.id.toInt(), ctx.getString(R.string.notif_long_shift_title), ctx.getString(R.string.notif_long_shift_text), route = "home")
        }
        return Result.success()
    }

    companion object {
        fun schedule(context: Context, hour: Int) {
            val now = LocalDateTime.now(IL_ZONE)
            var next = now.toLocalDate().atTime(hour, 0)
            if (!next.isAfter(now)) next = next.plusDays(1)
            val delay = Duration.between(now, next).toMinutes()
            val req = PeriodicWorkRequestBuilder<ReminderWorker>(1, TimeUnit.DAYS)
                .setInitialDelay(delay, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("reminders", ExistingPeriodicWorkPolicy.UPDATE, req)
        }
    }
}

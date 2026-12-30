package com.mazan.app.data

import com.mazan.app.domain.Holiday
import com.mazan.app.domain.IL_ZONE
import com.mazan.app.domain.LawParams
import com.mazan.app.domain.ShiftKind
import com.mazan.app.domain.WorkWeek
import java.time.Instant
import java.time.LocalDate

/** Colour status of a calendar day. Same rules as the web app's workdays.ts. */
enum class DayStatus {
    FULL, SHORT, OVERTIME, REST, // worked
    LEAVE, // vacation, sick, holiday pay, reserve duty
    OFF, // marked "didn't work"
    HOLIDAY, WEEKLY_OFF, // not a workday
    MISSING, // a past workday with nothing recorded
    NONE, // today/future, or before the app was used for the job
}

data class DayInfo(
    val day: LocalDate,
    val status: DayStatus,
    /** Minutes worked (WORK shifts only). */
    val minutes: Int,
    val shifts: List<ShiftEntity>,
    val offs: List<DayOffEntity>,
    val holiday: Holiday?,
)

/** The month as days: what was recorded, which past workdays have nothing (missing), and a colour per day. */
object WorkDays {
    /** A short day is one under 8 hours (or the job's own day, if shorter), with this much slack. */
    const val SHORT_SLACK_MIN = 10

    /** 0 = Sunday … 6 = Saturday. */
    fun weekday(d: LocalDate) = d.dayOfWeek.value % 7

    fun dailyHours(job: JobEntity, law: LawParams): Double =
        job.customDailyHours ?: if (job.workWeek == WorkWeek.SIX) law.dailyHours6Day else law.dailyHours5Day

    /** The first day anything was recorded for each job (earliest shift day or day off). */
    fun firstRecords(firstShiftDays: Map<Long, LocalDate>, dayOffs: List<DayOffEntity>): Map<Long, LocalDate> {
        val out = firstShiftDays.toMutableMap()
        for (o in dayOffs) { val cur = out[o.jobId]; if (cur == null || o.date.isBefore(cur)) out[o.jobId] = o.date }
        return out
    }

    /**
     * Days of [r]'s month for [jobId] (0 = every active job). A day is missing for a job when it is a past workday
     * (not a fixed day off, not a holiday) on or after the job's first record and nothing was recorded for that job.
     */
    fun monthDays(r: MonthReport, dayOffs: List<DayOffEntity>, firstRecord: Map<Long, LocalDate>, jobId: Long, today: LocalDate, now: Long = System.currentTimeMillis()): List<DayInfo> {
        val jobs = r.jobs.filter { if (jobId != 0L) it.id == jobId else !it.archived }
        val ids = jobs.map { it.id }.toSet()
        val holidays = r.holidays.associateBy { it.date }
        val byDay = r.shifts.filter { it.jobId in ids }.groupBy { r.shiftResults[it.id]?.workday ?: it.toInput(now).workday }
        val offs = dayOffs.filter { it.jobId in ids }.groupBy { it.date }
        val out = ArrayList<DayInfo>()
        var day = r.month.atDay(1)
        while (!day.isAfter(r.month.atEndOfMonth())) {
            val shifts = byDay[day].orEmpty()
            val dayOffsHere = offs[day].orEmpty()
            val holiday = holidays[day]
            val work = shifts.filter { it.kind == ShiftKind.WORK }
            val minutes = work.sumOf { r.shiftResults[it.id]?.workedMinutes ?: 0 }
            val wd = weekday(day)
            val status = when {
                work.isNotEmpty() -> {
                    val results = work.mapNotNull { r.shiftResults[it.id] }
                    val job = jobs.first { it.id == work.first().jobId }
                    val full = minOf(8.0, dailyHours(job, r.law)) * 60
                    when {
                        results.any { it.grid.restMinutes > 0 } -> DayStatus.REST
                        results.any { it.grid.overtime > 0 } -> DayStatus.OVERTIME
                        minutes < full - SHORT_SLACK_MIN -> DayStatus.SHORT
                        else -> DayStatus.FULL
                    }
                }
                shifts.isNotEmpty() -> DayStatus.LEAVE
                dayOffsHere.isNotEmpty() -> DayStatus.OFF
                holiday != null -> DayStatus.HOLIDAY
                jobs.isNotEmpty() && jobs.all { wd in it.effectiveDaysOff } -> DayStatus.WEEKLY_OFF
                day.isBefore(today) && jobs.any { j ->
                    val from = firstRecord[j.id]
                    wd !in j.effectiveDaysOff && from != null && !day.isBefore(from) && dayOffsHere.none { it.jobId == j.id }
                } -> DayStatus.MISSING
                else -> DayStatus.NONE
            }
            out += DayInfo(day, status, minutes, shifts, dayOffsHere, holiday)
            day = day.plusDays(1)
        }
        return out
    }

    fun missing(days: List<DayInfo>) = days.filter { it.status == DayStatus.MISSING }.map { it.day }

    /** The most recent finished work shift of [jobId] in [shifts]. */
    fun lastWorkShift(shifts: List<ShiftEntity>, jobId: Long): ShiftEntity? =
        shifts.filter { it.jobId == jobId && it.kind == ShiftKind.WORK && it.endMillis != null }.maxByOrNull { it.startMillis }

    /** A copy of [s]'s hours (start, end, break) on [day]; an end at or before the start is on the next day. */
    fun repeatOn(s: ShiftEntity, day: LocalDate): ShiftEntity {
        val st = Instant.ofEpochMilli(s.startMillis).atZone(IL_ZONE).toLocalTime().withSecond(0).withNano(0)
        val startMillis = day.atTime(st).atZone(IL_ZONE).toInstant().toEpochMilli()
        val endMillis = s.endMillis?.let {
            val en = Instant.ofEpochMilli(it).atZone(IL_ZONE).toLocalTime().withSecond(0).withNano(0)
            (if (!en.isAfter(st)) day.plusDays(1) else day).atTime(en).atZone(IL_ZONE).toInstant().toEpochMilli()
        }
        return s.copy(id = 0, startMillis = startMillis, endMillis = endMillis, bonus = 0.0, tips = 0.0, note = "")
    }
}

package com.mazan.app.domain

import java.time.LocalDate
import java.time.ZoneId

val IL_ZONE: ZoneId = ZoneId.of("Asia/Jerusalem")

enum class PayType { HOURLY, MONTHLY, GLOBAL }
enum class WorkWeek { FIVE, SIX }
enum class TaxMode { PRIMARY, SECONDARY }
enum class ShiftKind { WORK, SICK, VACATION, HOLIDAY, RESERVE }

/** The subset of a job's settings the engine needs. */
data class JobRules(
    val id: Long,
    val payType: PayType,
    val hourlyRate: Double,
    val monthlySalary: Double,
    val globalOvertimeHours: Double,
    val globalOvertimePay: Double,
    val workWeek: WorkWeek,
    val customDailyHours: Double?,
    val weeklyOvertime: Boolean,
    val restDayPay: Boolean,
    val nightBonusPct: Double,
    val travelPerDay: Double,
    val travelMonthlyCap: Double,
    val pensionEnabled: Boolean,
    val pensionEmployeePct: Double,
    val studyFundEnabled: Boolean,
    val studyFundEmployeePct: Double,
    val taxMode: TaxMode,
    val secondaryTaxRate: Double,
    /** Job scope (היקף משרה) in percent; part-time monthly salaries have a proportionally higher hourly value. */
    val jobScopePct: Double = 100.0,
    /** Fixed monthly travel; replaces travel per day when > 0. */
    val travelMonthly: Double = 0.0,
    val monthlyBonus: Double = 0.0,
    val mealPerShift: Double = 0.0,
    val mealMonthly: Double = 0.0,
)

data class ShiftInput(
    val id: Long,
    val startMillis: Long,
    /** null = still running; caller substitutes "now". */
    val endMillis: Long,
    val breakMinutes: Int,
    val kind: ShiftKind,
    val bonus: Double,
    val tips: Double,
    val travel: Boolean,
) {
    val workday: LocalDate
        get() = java.time.Instant.ofEpochMilli(startMillis).atZone(IL_ZONE).toLocalDate()
}

/** A time window [start, end) in which rest-day (Shabbat/holiday) rates apply. */
data class RestWindow(val startMillis: Long, val endMillis: Long, val label: String = "")

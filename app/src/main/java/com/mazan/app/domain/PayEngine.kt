package com.mazan.app.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.min

/**
 * Minutes split by [rest][tier].
 * rest: 0 = regular time, 1 = Shabbat/holiday window.
 * tier: 0 = within the daily standard, 1 = first 2 overtime hours, 2 = beyond that.
 * Multipliers (Hours of Work and Rest Law):
 *   regular: 100% / 125% / 150%    rest day: 150% / 175% / 200%
 */
class MinuteGrid(val m: Array<IntArray> = Array(2) { IntArray(3) }) {
    operator fun get(rest: Int, tier: Int) = m[rest][tier]
    fun add(rest: Int, tier: Int, minutes: Int) { m[rest][tier] += minutes }
    val total: Int get() = m.sumOf { it.sum() }
    val tier0: Int get() = m[0][0] + m[1][0]
    val overtime: Int get() = m[0][1] + m[0][2] + m[1][1] + m[1][2]
    val restMinutes: Int get() = m[1].sum()
    operator fun plusAssign(o: MinuteGrid) { for (r in 0..1) for (t in 0..2) m[r][t] += o.m[r][t] }
    fun copy() = MinuteGrid(Array(2) { m[it].copyOf() })

    /** Minutes keyed by pay percentage (100, 125, 150, 175, 200), as payslips show them. */
    fun byPercent(): Map<Int, Int> {
        val out = sortedMapOf(100 to 0, 125 to 0, 150 to 0, 175 to 0, 200 to 0)
        for (r in 0..1) for (t in 0..2) {
            val pct = PayEngine.PERCENT[r][t]
            out[pct] = out.getValue(pct) + m[r][t]
        }
        return out
    }
}

data class ShiftResult(
    val shiftId: Long,
    val workday: LocalDate,
    val kind: ShiftKind,
    val workedMinutes: Int,
    val grid: MinuteGrid,
    val nightMinutes: Int,
    val isNightShift: Boolean,
    /** For leave kinds: fraction of pay (sick: 0 / 0.5 / 1.0). */
    val leaveFraction: Double,
    /** Money attributed to this shift (hourly: full pay; monthly: extras above salary, negative for unpaid sick). */
    val pay: Double,
)

data class JobMonthResult(
    val jobId: Long,
    val shifts: List<ShiftResult>,
    val workDays: Int,
    val workedMinutes: Int,
    val grid: MinuteGrid,
    val regularPay: Double,
    val restPremium: Double,
    val overtimePay: Double,
    val nightPay: Double,
    val leavePay: Double,
    val sickDeduction: Double,
    val bonuses: Double,
    val tips: Double,
    val travel: Double,
    val gross: Double,
    val pensionable: Double,
    val pensionEmployee: Double,
    val studyFundEmployee: Double,
    val incomeTax: Double,
    val nationalInsurance: Double,
    val healthTax: Double,
    val net: Double,
    val employerPension: Double,
    val employerSeverance: Double,
    val hourlyValue: Double,
    /** GLOBAL pay type: actual overtime hours worked and what they'd be worth if paid. */
    val actualOvertimeHours: Double,
    val actualOvertimeValue: Double,
    val belowMinimumWage: Boolean,
    /** Estimated meal deduction (from the job settings). Not taken off [net]: net is שכר נטו. */
    val meals: Double = 0.0,
) {
    val deductions get() = pensionEmployee + studyFundEmployee + incomeTax + nationalInsurance + healthTax
}

object PayEngine {
    val MULT = arrayOf(doubleArrayOf(1.0, 1.25, 1.5), doubleArrayOf(1.5, 1.75, 2.0))
    val PERCENT = arrayOf(intArrayOf(100, 125, 150), intArrayOf(150, 175, 200))
    private const val MIN_MS = 60_000L
    private const val NIGHT_THRESHOLD_MIN = 120

    fun dailyStandardMinutes(job: JobRules, law: LawParams, night: Boolean): Int {
        val base = job.customDailyHours ?: when (job.workWeek) {
            WorkWeek.FIVE -> law.dailyHours5Day
            WorkWeek.SIX -> law.dailyHours6Day
        }
        val hours = if (night) min(base, law.nightShiftHours) else base
        return Math.round(hours * 60).toInt()
    }

    private fun isNightMinute(minuteOfDay: Int) = minuteOfDay >= 22 * 60 || minuteOfDay < 6 * 60

    private fun breakRange(span: Int, breakMinutes: Int): IntRange {
        val b = breakMinutes.coerceIn(0, span)
        val start = (span - b) / 2
        return start until start + b
    }

    private fun spanMinutes(s: ShiftInput) = max(0L, (s.endMillis - s.startMillis) / MIN_MS).toInt()

    fun workedMinutes(s: ShiftInput): Int = max(0, spanMinutes(s) - s.breakMinutes.coerceAtLeast(0))

    /** Worked minutes falling in 22:00–06:00 (break taken from the middle of the shift). */
    fun nightMinutes(s: ShiftInput): Int {
        val span = spanMinutes(s)
        val brk = breakRange(span, s.breakMinutes)
        val startLocal = Instant.ofEpochMilli(s.startMillis).atZone(IL_ZONE)
        val startMod = startLocal.hour * 60 + startLocal.minute
        var n = 0
        for (i in 0 until span) {
            if (i in brk) continue
            if (isNightMinute((startMod + i) % 1440)) n++
        }
        return n
    }

    /** Splits every shift into rate tiers. [rest] windows must cover the shifts' time range. */
    fun computeShifts(
        job: JobRules,
        shifts: List<ShiftInput>,
        rest: List<RestWindow>,
        law: LawParams,
    ): List<ShiftResult> {
        val restWindows = if (job.restDayPay) rest.sortedBy { it.startMillis } else emptyList()
        val grids = HashMap<Long, MinuteGrid>()
        val nights = HashMap<Long, Int>()
        val nightFlags = HashMap<Long, Boolean>()

        val work = shifts.filter { it.kind == ShiftKind.WORK }.sortedBy { it.startMillis }
        // Overtime is counted per workday (the day the shift started), across all that day's shifts.
        for ((_, dayShifts) in work.groupBy { it.workday }) {
            dayShifts.forEach {
                val n = nightMinutes(it)
                nights[it.id] = n
                nightFlags[it.id] = n >= NIGHT_THRESHOLD_MIN
            }
            val std = dailyStandardMinutes(job, law, dayShifts.any { nightFlags.getValue(it.id) })
            var counter = 0
            for (s in dayShifts) {
                val grid = MinuteGrid()
                val span = spanMinutes(s)
                val brk = breakRange(span, s.breakMinutes)
                val relevant = restWindows.filter { it.endMillis > s.startMillis && it.startMillis < s.endMillis }
                for (i in 0 until span) {
                    if (i in brk) continue
                    val t = s.startMillis + i * MIN_MS
                    val r = if (relevant.any { t >= it.startMillis && t < it.endMillis }) 1 else 0
                    val tier = when {
                        counter < std -> 0
                        counter < std + 120 -> 1
                        else -> 2
                    }
                    grid.add(r, tier, 1)
                    counter++
                }
                grids[s.id] = grid
            }
        }

        if (job.weeklyOvertime) applyWeeklyOvertime(work, grids, law)

        // Sick-day numbering: consecutive calendar days form one sickness period.
        val sickFraction = HashMap<Long, Double>()
        var prevDay: LocalDate? = null
        var dayIndex = 0
        for (s in shifts.filter { it.kind == ShiftKind.SICK }.sortedBy { it.startMillis }) {
            val d = s.workday
            dayIndex = when {
                prevDay == null -> 1
                d == prevDay -> dayIndex
                d == prevDay.plusDays(1) -> dayIndex + 1
                else -> 1
            }
            prevDay = d
            sickFraction[s.id] = when (dayIndex) {
                1 -> 0.0
                2, 3 -> 0.5
                else -> 1.0
            }
        }

        val hv = hourlyValue(job, law)
        return shifts.sortedBy { it.startMillis }.map { s ->
            val worked = workedMinutes(s)
            if (s.kind == ShiftKind.WORK) {
                val g = grids[s.id] ?: MinuteGrid()
                val night = nights[s.id] ?: 0
                ShiftResult(
                    shiftId = s.id, workday = s.workday, kind = s.kind, workedMinutes = g.total,
                    grid = g, nightMinutes = night, isNightShift = nightFlags[s.id] ?: false,
                    leaveFraction = 1.0,
                    pay = workPay(job, g, night, hv) + s.bonus,
                )
            } else {
                val fraction = if (s.kind == ShiftKind.SICK) sickFraction[s.id] ?: 1.0 else 1.0
                val hours = worked / 60.0
                val pay = when (job.payType) {
                    PayType.HOURLY -> hours * job.hourlyRate * fraction
                    else -> if (s.kind == ShiftKind.SICK) -hours * hv * (1 - fraction) else 0.0
                }
                ShiftResult(
                    shiftId = s.id, workday = s.workday, kind = s.kind, workedMinutes = worked,
                    grid = MinuteGrid(), nightMinutes = 0, isNightShift = false,
                    leaveFraction = fraction, pay = pay + s.bonus,
                )
            }
        }
    }

    /** Regular-tier minutes beyond the weekly limit (Sun–Sat) become 125% overtime. */
    private fun applyWeeklyOvertime(work: List<ShiftInput>, grids: Map<Long, MinuteGrid>, law: LawParams) {
        val limit = Math.round(law.weeklyHours * 60).toInt()
        for ((_, weekShifts) in work.groupBy { weekStart(it.workday) }) {
            var cum = 0
            for (s in weekShifts.sortedBy { it.startMillis }) {
                val g = grids[s.id] ?: continue
                val before = cum
                cum += g.tier0
                var overflow = max(0, cum - max(limit, before))
                // Move from regular time first, then from rest-day time.
                for (r in 0..1) {
                    val mv = min(overflow, g[r, 0])
                    g.m[r][0] -= mv
                    g.m[r][1] += mv
                    overflow -= mv
                }
            }
        }
    }

    fun weekStart(d: LocalDate): LocalDate = d.minusDays((d.dayOfWeek.value % 7).toLong()) // Sunday

    fun hourlyValue(job: JobRules, law: LawParams): Double = when (job.payType) {
        PayType.HOURLY -> job.hourlyRate
        PayType.MONTHLY, PayType.GLOBAL -> {
            val scope = job.jobScopePct.coerceIn(1.0, 100.0) / 100.0
            if (law.monthlyHoursDivisor > 0) job.monthlySalary / (law.monthlyHoursDivisor * scope) else 0.0
        }
    }

    private fun nightBonus(job: JobRules, nightMinutes: Int, hv: Double) =
        nightMinutes / 60.0 * hv * job.nightBonusPct / 100.0

    private fun workPay(job: JobRules, g: MinuteGrid, nightMinutes: Int, hv: Double): Double {
        var sum = 0.0
        for (r in 0..1) for (t in 0..2) {
            val h = g[r, t] / 60.0
            sum += when (job.payType) {
                PayType.HOURLY -> h * hv * MULT[r][t]
                PayType.MONTHLY -> h * hv * (MULT[r][t] - if (t == 0) 1.0 else 0.0)
                PayType.GLOBAL -> if (t == 0) h * hv * (MULT[r][t] - 1.0) else 0.0
            }
        }
        return sum + nightBonus(job, nightMinutes, hv)
    }

    /**
     * Full month for one job. [shiftResults] should come from [computeShifts] over a range
     * padded by a week on each side (for weekly overtime); only shifts whose workday is in
     * [month] are counted here.
     */
    fun month(
        job: JobRules,
        inputs: List<ShiftInput>,
        shiftResults: List<ShiftResult>,
        month: java.time.YearMonth,
        law: LawParams,
        creditPoints: Double,
    ): JobMonthResult {
        val inMonth = shiftResults.filter { java.time.YearMonth.from(it.workday) == month }
        val inputById = inputs.associateBy { it.id }
        val hv = hourlyValue(job, law)

        val grid = MinuteGrid()
        var night = 0
        inMonth.filter { it.kind == ShiftKind.WORK }.forEach { grid += it.grid; night += it.nightMinutes }

        fun h(r: Int, t: Int) = grid[r, t] / 60.0
        val restPremium = h(1, 0) * hv * 0.5
        val otValue = (h(0, 1) * 1.25 + h(0, 2) * 1.5 + h(1, 1) * 1.75 + h(1, 2) * 2.0) * hv
        val nightPay = nightBonus(job, night, hv)

        val leave = inMonth.filter { it.kind != ShiftKind.WORK }
        val leavePay = if (job.payType == PayType.HOURLY) leave.sumOf { it.pay - (inputById[it.shiftId]?.bonus ?: 0.0) } else 0.0
        val sickDeduction = if (job.payType != PayType.HOURLY)
            -leave.filter { it.kind == ShiftKind.SICK }.sumOf { it.pay - (inputById[it.shiftId]?.bonus ?: 0.0) } else 0.0

        val regularPay: Double
        val overtimePay: Double
        when (job.payType) {
            PayType.HOURLY -> { regularPay = (h(0, 0) + h(1, 0)) * hv; overtimePay = otValue }
            PayType.MONTHLY -> { regularPay = job.monthlySalary; overtimePay = otValue }
            PayType.GLOBAL -> { regularPay = job.monthlySalary; overtimePay = job.globalOvertimePay }
        }

        val workDays = inMonth.filter { it.kind == ShiftKind.WORK }.map { it.workday }.distinct().size
        // Monthly amounts apply when there was work this month (salaried jobs: always).
        val active = workDays > 0 || job.payType != PayType.HOURLY
        val bonuses = inMonth.sumOf { inputById[it.shiftId]?.bonus ?: 0.0 } + if (active) job.monthlyBonus else 0.0
        val tips = inMonth.sumOf { inputById[it.shiftId]?.tips ?: 0.0 }
        val travelDays = inMonth.filter { it.kind == ShiftKind.WORK && inputById[it.shiftId]?.travel != false }
            .map { it.workday }.distinct().size
        val travelPerDay = job.travelPerDay
        var travel = travelDays * travelPerDay
        if (job.travelMonthlyCap > 0) travel = min(travel, job.travelMonthlyCap)
        if (job.travelMonthly > 0 && active) travel = job.travelMonthly
        val meals = if (active) job.mealMonthly + job.mealPerShift * workDays else 0.0

        val gross = regularPay + restPremium + overtimePay + nightPay + leavePay - sickDeduction + bonuses + travel

        // Pension is calculated on regular wages (not overtime/travel), per standard practice.
        val pensionable = max(0.0, regularPay + leavePay - sickDeduction)
        val pensionEmployee = if (job.pensionEnabled) pensionable * job.pensionEmployeePct / 100 else 0.0
        val studyFund = if (job.studyFundEnabled) pensionable * job.studyFundEmployeePct / 100 else 0.0

        val incomeTax = when (job.taxMode) {
            TaxMode.PRIMARY -> Tax.incomeTax(gross, creditPoints, pensionEmployee, pensionable, law)
            TaxMode.SECONDARY -> gross * job.secondaryTaxRate
        }
        val (bl, health) = Tax.nationalInsurance(gross, law)
        val net = gross - incomeTax - bl - health - pensionEmployee - studyFund

        val actualOtHours = grid.overtime / 60.0
        val belowMin = when (job.payType) {
            PayType.HOURLY -> job.hourlyRate > 0 && job.hourlyRate < law.minimumWageHourly - 0.005
            else -> job.monthlySalary > 0 && hv < law.minimumWageHourly - 0.005
        }

        return JobMonthResult(
            jobId = job.id, shifts = inMonth, workDays = workDays,
            workedMinutes = inMonth.filter { it.kind == ShiftKind.WORK }.sumOf { it.workedMinutes },
            grid = grid, regularPay = regularPay, restPremium = restPremium, overtimePay = overtimePay,
            nightPay = nightPay, leavePay = leavePay, sickDeduction = sickDeduction, bonuses = bonuses,
            tips = tips, travel = travel, gross = gross, pensionable = pensionable,
            pensionEmployee = pensionEmployee, studyFundEmployee = studyFund, incomeTax = incomeTax,
            nationalInsurance = bl, healthTax = health, net = net,
            employerPension = if (job.pensionEnabled) pensionable * law.employerPensionPct / 100 else 0.0,
            employerSeverance = if (job.pensionEnabled) pensionable * law.employerSeverancePct / 100 else 0.0,
            hourlyValue = hv, actualOvertimeHours = actualOtHours, actualOvertimeValue = otValue,
            belowMinimumWage = belowMin, meals = meals,
        )
    }

    fun isFriday(d: LocalDate) = d.dayOfWeek == DayOfWeek.FRIDAY
}

/** All jobs together, and what the tax *should* be on the combined income. */
data class CombinedMonth(
    val jobs: List<JobMonthResult>,
    val gross: Double,
    val net: Double,
    val withheldTax: Double,
    val liabilityTax: Double,
    val tips: Double,
) {
    /** Positive = you're likely overpaying tax (refund at year end / ask for tax coordination). */
    val taxOverpaid: Double get() = withheldTax - liabilityTax

    companion object {
        fun of(results: List<JobMonthResult>, law: LawParams, creditPoints: Double): CombinedMonth {
            val gross = results.sumOf { it.gross }
            val pension = results.sumOf { it.pensionEmployee }
            val pensionable = results.sumOf { it.pensionable }
            return CombinedMonth(
                jobs = results,
                gross = gross,
                net = results.sumOf { it.net },
                withheldTax = results.sumOf { it.incomeTax },
                liabilityTax = if (gross > 0) Tax.incomeTax(gross, creditPoints, pension, pensionable, law) else 0.0,
                tips = results.sumOf { it.tips },
            )
        }
    }
}

package com.mazan.app.ai

import com.mazan.app.R
import com.mazan.app.data.AppSettings
import com.mazan.app.data.JobEntity
import com.mazan.app.domain.PayType
import com.mazan.app.domain.TaxMode
import com.mazan.app.ui.formatDate
import com.mazan.app.ui.formatMoney
import com.mazan.app.ui.formatNumber
import java.math.BigInteger
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.round

/** One settings update suggested by a payslip. [apply] returns the updated job and settings. */
class SettingChange(
    val key: String,
    val label: Int,
    val from: String,
    val to: String,
    val apply: (JobEntity, AppSettings) -> Pair<JobEntity, AppSettings>,
    /** String resources to show instead of [from]/[to] (e.g. tax mode names). */
    val fromRes: Int? = null,
    val toRes: Int? = null,
)

/** The month's previous payslip of the same job, if any (stored or in the same import). */
data class PrevSlip(val advances: Double?, val bonus: Double? = null)

object ImportLogic {
    fun norm(s: String?): String? = s?.trim()?.lowercase()?.replace(Regex("\\s+"), " ")?.takeIf { it.isNotEmpty() }

    // ---------- Merging several files ----------

    fun merge(results: List<ImportResult>): ImportResult {
        if (results.size == 1) {
            val r = results[0]
            return r.copy(payslip = null, payslips = mergePayslips(r.allPayslips), payments = mergeCheques(dedupePayments(r.payments)))
        }
        return ImportResult(
            documentType = results.firstOrNull()?.documentType ?: "other",
            summary = results.map { it.summary.trim() }.filter { it.isNotEmpty() }.joinToString(" · "),
            payslips = mergePayslips(results.flatMap { it.allPayslips }),
            shifts = results.flatMap { it.shifts }.distinctBy { Triple(it.date, it.start, it.end) },
            payments = mergeCheques(dedupePayments(results.flatMap { it.payments })),
        )
    }

    fun dedupePayments(list: List<ParsedPayment>) = list.distinctBy { listOf(norm(it.title), it.amount, it.dueDate, it.chequeNumber) }

    /** Same pay month + same employer (a missing employer matches any) → one payslip, first non-null value wins. */
    fun mergePayslips(list: List<ParsedPayslip>): List<ParsedPayslip> {
        val out = mutableListOf<ParsedPayslip>()
        for (p in list) {
            val i = out.indexOfFirst { o ->
                o.year == p.year && o.month == p.month &&
                    (norm(o.employer) == null || norm(p.employer) == null || norm(o.employer) == norm(p.employer))
            }
            if (i >= 0) out[i] = out[i].fill(p) else out += p
        }
        return out
    }

    private fun isCheque(p: ParsedPayment) = p.method.equals("cheque", true) || p.method.equals("check", true)

    /** Several cheques to the same payee for the same amount → one monthly cheque series. */
    fun mergeCheques(list: List<ParsedPayment>): List<ParsedPayment> {
        val out = mutableListOf<ParsedPayment>()
        val groups = mutableListOf<MutableList<ParsedPayment>>()
        for (p in list) {
            if (!isCheque(p)) { out += p; continue }
            val g = groups.firstOrNull { g ->
                val f = g.first()
                abs(f.amount - p.amount) < 0.01 &&
                    (norm(f.title) == norm(p.title) || (norm(f.provider) != null && norm(f.provider) == norm(p.provider)))
            }
            if (g != null) g += p else groups += mutableListOf(p)
        }
        for (g in groups) {
            if (g.size == 1) { out += g[0]; continue }
            val numbers = g.mapNotNull { it.chequeNumber?.trim()?.takeIf { n -> n.isNotEmpty() } }
            val lowest = numbers.filter { n -> n.all { it.isDigit() } }.minByOrNull { BigInteger(it) } ?: numbers.firstOrNull()
            out += g.first().copy(
                dueDate = g.mapNotNull { it.dueDate }.minOrNull(),
                chequeCount = g.sumOf { it.chequeCount ?: 1 },
                chequeNumber = lowest,
                recurrence = "monthly",
                provider = g.firstNotNullOfOrNull { it.provider },
            )
        }
        return out
    }

    // ---------- Jobs ----------

    fun ym(p: ParsedPayslip): YearMonth? =
        if (p.year != null && p.month != null && p.month in 1..12) YearMonth.of(p.year, p.month) else null

    /** The job a payslip belongs to: id, or -1 for "new job from this payslip". */
    fun defaultJobId(p: ParsedPayslip, jobs: List<JobEntity>, primaryJobId: Long): Long {
        val active = jobs.filter { !it.archived }
        val emp = norm(p.employer)
        if (emp != null) {
            active.firstOrNull { j ->
                listOfNotNull(norm(j.employer), norm(j.name)).any { emp.contains(it) || it.contains(emp) }
            }?.let { return it.id }
        }
        if (active.isEmpty()) return -1
        if (emp != null && active.all { it.employer.isNotBlank() }) return -1
        return (active.firstOrNull { it.id == primaryJobId } ?: active.first()).id
    }

    fun newJobFrom(p: ParsedPayslip, fallbackName: String, colorIndex: Int): JobEntity = JobEntity(
        name = p.employer?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackName,
        employer = p.employer?.trim().orEmpty(),
        colorIndex = colorIndex,
        payType = when {
            p.hourlyRate != null -> PayType.HOURLY
            p.monthlySalary != null -> PayType.MONTHLY
            else -> PayType.HOURLY
        },
        pensionEnabled = false,
    )

    // ---------- Settings from a payslip ----------

    private fun snap(v: Double, options: List<Double>): Double? =
        options.minByOrNull { abs(it - v) }?.takeIf { abs(it - v) <= 0.2 }

    private fun pct(v: Double) = formatNumber(v) + "%"
    private fun money(v: Double) = formatMoney(v, true)

    /**
     * Settings the payslip says are different. Settings change only from the newest payslip of the job (an older one
     * never overwrites newer info); credit points, one value for all jobs, only from the newest payslip of any job.
     */
    fun payslipChanges(
        job: JobEntity, settings: AppSettings, p: ParsedPayslip, newest: Boolean, prev: PrevSlip?, newestOverall: Boolean = newest,
    ): List<SettingChange> {
        val out = mutableListOf<SettingChange>()
        fun add(key: String, label: Int, from: String, to: String, apply: (JobEntity, AppSettings) -> Pair<JobEntity, AppSettings>) {
            out += SettingChange(key, label, from, to, apply)
        }
        if (!newest) return out

        p.employer?.trim()?.takeIf { it.isNotEmpty() && job.employer.isBlank() }?.let { e ->
            add("employer", R.string.employer, "—", e) { j, s -> j.copy(employer = e) to s }
        }
        p.startDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }?.takeIf { it.toEpochDay() != job.startEpochDay }?.let { d ->
            add("start", R.string.start_date, formatDate(job.startDate), formatDate(d)) { j, s -> j.copy(startEpochDay = d.toEpochDay()) to s }
        }

        if (job.payType == PayType.HOURLY) {
            p.hourlyRate?.takeIf { it > 0 && abs(it - job.hourlyRate) > 0.01 }?.let { v ->
                add("rate", R.string.hourly_rate, money(job.hourlyRate), money(v)) { j, s -> j.copy(hourlyRate = v) to s }
            }
        } else {
            p.monthlySalary?.takeIf { it > 0 && abs(it - job.monthlySalary) > 1 }?.let { v ->
                add("salary", if (job.payType == PayType.GLOBAL) R.string.base_salary else R.string.monthly_salary_gross, money(job.monthlySalary), money(v)) { j, s -> j.copy(monthlySalary = v) to s }
            }
        }

        if (p.travelIsMonthly == true) {
            p.travel?.takeIf { it > 0 && abs(it - job.travelMonthly) > 0.01 }?.let { v ->
                add("travelMonthly", R.string.travel_monthly, if (job.travelMonthly > 0) money(job.travelMonthly) else "—", money(v)) { j, s ->
                    j.copy(travelMonthly = v, travelPerDay = 0.0) to s
                }
            }
        } else {
            val perDay = p.travelPerDay ?: run {
                val t = p.travel; val d = p.workDays
                if (t != null && d != null && t > 0 && d > 0) round(t / d * 100) / 100 else null
            }
            perDay?.takeIf { it > 0 && abs(it - job.travelPerDay) > 0.01 }?.let { v ->
                add("travel", R.string.travel_per_day, money(job.travelPerDay), money(v)) { j, s -> j.copy(travelPerDay = v, travelMonthly = 0.0) to s }
            }
        }

        // Meals: an average per shift when the work days are known (the amount varies month to month), else monthly.
        p.meals?.takeIf { it > 0 }?.let { meals ->
            val days = p.workDays?.takeIf { it > 0 }
            if (days != null) {
                val v = round(meals / days * 100) / 100
                if (abs(v - job.mealPerShift) > 0.01) {
                    add("mealPerShift", R.string.meal_per_shift, if (job.mealPerShift > 0) money(job.mealPerShift) else "—", money(v)) { j, s ->
                        j.copy(mealPerShift = v, mealMonthly = 0.0) to s
                    }
                }
            } else if (abs(meals - job.mealMonthly) > 1) {
                add("mealMonthly", R.string.meal_monthly, if (job.mealMonthly > 0) money(job.mealMonthly) else "—", money(meals)) { j, s ->
                    j.copy(mealMonthly = meals, mealPerShift = 0.0) to s
                }
            }
        }

        val pensionable = p.pensionableSalary?.takeIf { it > 0 } ?: ((p.gross ?: 0.0) - (p.travel ?: 0.0) - (p.bonus ?: 0.0))
        p.pensionEmployee?.takeIf { it > 0 }?.let { amount ->
            val v = p.pensionEmployeePct ?: if (pensionable > 0) snap(amount / pensionable * 100, listOf(5.0, 5.5, 6.0, 6.5, 7.0)) else null
            if (v != null && (!job.pensionEnabled || abs(v - job.pensionEmployeePct) > 0.01)) {
                add("pension", R.string.chg_pension_pct, if (job.pensionEnabled) pct(job.pensionEmployeePct) else "—", pct(v)) { j, s ->
                    j.copy(pensionEnabled = true, pensionEmployeePct = v) to s
                }
            }
        }
        p.pensionProvider?.trim()?.takeIf { it.isNotEmpty() && norm(it) != norm(job.pensionProvider) }?.let { v ->
            add("pensionProvider", R.string.chg_pension_provider, job.pensionProvider.ifBlank { "—" }, v) { j, s -> j.copy(pensionProvider = v) to s }
        }
        p.studyFundEmployee?.takeIf { it > 0 }?.let { amount ->
            val v = p.studyFundEmployeePct ?: if (pensionable > 0) snap(amount / pensionable * 100, listOf(2.5)) else null
            if (v != null && (!job.studyFundEnabled || abs(v - job.studyFundEmployeePct) > 0.01)) {
                add("study", R.string.chg_study_pct, if (job.studyFundEnabled) pct(job.studyFundEmployeePct) else "—", pct(v)) { j, s ->
                    j.copy(studyFundEnabled = true, studyFundEmployeePct = v) to s
                }
            }
        }
        p.studyFundProvider?.trim()?.takeIf { it.isNotEmpty() && norm(it) != norm(job.studyFundProvider) }?.let { v ->
            add("studyProvider", R.string.chg_study_provider, job.studyFundProvider.ifBlank { "—" }, v) { j, s -> j.copy(studyFundProvider = v, studyFundEnabled = true) to s }
        }

        p.creditPoints?.takeIf { it > 0 }?.let { cp ->
            if (newestOverall && abs(cp - settings.creditPoints) > 0.01) {
                add("credit", R.string.credit_points, formatNumber(settings.creditPoints), formatNumber(cp)) { j, s -> j to s.copy(creditPoints = cp) }
            }
            if (job.taxMode == TaxMode.SECONDARY && p.fixedTaxRatePct == null) {
                out += SettingChange("taxMain", R.string.chg_tax_main, "", "", { j, s -> j.copy(taxMode = TaxMode.PRIMARY) to s }, R.string.tax_secondary, R.string.tax_primary)
            }
        }
        p.fixedTaxRatePct?.takeIf { it > 0 && it <= 50 }?.let { v ->
            if (job.taxMode != TaxMode.SECONDARY || abs(v - job.secondaryTaxRatePct) > 0.01) {
                add("taxFixed", R.string.chg_tax_fixed, if (job.taxMode == TaxMode.SECONDARY) pct(job.secondaryTaxRatePct) else "—", pct(v)) { j, s ->
                    j.copy(taxMode = TaxMode.SECONDARY, secondaryTaxRatePct = v) to s
                }
            }
        }
        if (job.payType != PayType.HOURLY) {
            p.jobScopePct?.takeIf { it in 1.0..100.0 && abs(it - job.jobScopePct) > 0.01 }?.let { v ->
                add("scope", R.string.job_scope, pct(job.jobScopePct), pct(v)) { j, s -> j.copy(jobScopePct = v) to s }
            }
        }
        if (job.payType == PayType.GLOBAL) {
            p.globalOvertimePay?.takeIf { it > 0 && abs(it - job.globalOvertimePay) > 1 }?.let { v ->
                add("globalOt", R.string.global_ot_pay, money(job.globalOvertimePay), money(v)) { j, s -> j.copy(globalOvertimePay = v) to s }
            }
        }

        // A recurring advance: the same amount on two payslips in a row.
        val adv = p.advances ?: 0.0
        if (adv > 0 && prev?.advances != null && abs(prev.advances - adv) <= 1 && abs(job.fixedAdvance - adv) > 1) {
            add("fixedAdvance", R.string.fixed_advance, if (job.fixedAdvance > 0) money(job.fixedAdvance) else "—", money(adv)) { j, s -> j.copy(fixedAdvance = adv) to s }
        } else if (job.fixedAdvance > 0 && adv == 0.0 && p.net != null && prev != null && (prev.advances ?: 0.0) == 0.0) {
            add("fixedAdvance", R.string.fixed_advance, money(job.fixedAdvance), "—") { j, s -> j.copy(fixedAdvance = 0.0) to s }
        }

        // A recurring bonus: the same amount on two payslips in a row.
        val bonus = p.bonus ?: 0.0
        if (bonus > 0 && prev?.bonus != null && abs(prev.bonus - bonus) <= 1 && abs(job.monthlyBonus - bonus) > 1) {
            add("monthlyBonus", R.string.monthly_bonus, if (job.monthlyBonus > 0) money(job.monthlyBonus) else "—", money(bonus)) { j, s -> j.copy(monthlyBonus = bonus) to s }
        } else if (job.monthlyBonus > 0 && bonus == 0.0 && p.gross != null && prev != null && (prev.bonus ?: 0.0) == 0.0) {
            add("monthlyBonus", R.string.monthly_bonus, money(job.monthlyBonus), "—") { j, s -> j.copy(monthlyBonus = 0.0) to s }
        }
        return out
    }
}

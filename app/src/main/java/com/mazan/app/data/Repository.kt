package com.mazan.app.data

import androidx.room.withTransaction
import com.mazan.app.domain.CheckField
import com.mazan.app.domain.CheckItem
import com.mazan.app.domain.CheckStatus
import com.mazan.app.domain.CombinedMonth
import com.mazan.app.domain.PayType
import com.mazan.app.domain.PayslipCheck
import com.mazan.app.domain.PayslipValues
import com.mazan.app.domain.HebrewHolidays
import com.mazan.app.domain.Holiday
import com.mazan.app.domain.HolidayProvider
import com.mazan.app.domain.IL_ZONE
import com.mazan.app.domain.JobMonthResult
import com.mazan.app.domain.LawParams
import com.mazan.app.domain.PayEngine
import com.mazan.app.domain.RestCalendar
import com.mazan.app.domain.ShiftKind
import com.mazan.app.domain.ShiftResult
import com.mazan.app.domain.TaxMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.YearMonth

data class MonthReport(
    val month: YearMonth,
    val jobs: List<JobEntity>,
    val shifts: List<ShiftEntity>,
    val results: Map<Long, JobMonthResult>,
    val shiftResults: Map<Long, ShiftResult>,
    val combined: CombinedMonth,
    val law: LawParams,
    val holidays: List<Holiday>,
    /** Salary advances recorded in this month. */
    val advances: List<AdvanceEntity> = emptyList(),
    /** Effective advances per job (payslip > recorded > fixed), for jobs with a result this month. */
    val advanceInfo: Map<Long, JobAdvance> = emptyMap(),
    /** Meals and other voluntary deductions per job with a result (payslip figures win over estimates). */
    val voluntary: Map<Long, VoluntaryInfo> = emptyMap(),
    /** Bonus taken from the month's payslip (on top of what the app knew), per job. Already included in [results]. */
    val payslipBonus: Map<Long, Double> = emptyMap(),
    /** This month's payslip per job (the latest saved one). */
    val slips: Map<Long, PayslipEntity> = emptyMap(),
) {
    val jobById = jobs.associateBy { it.id }
    val advancesTotal: Double = advanceInfo.filterKeys { it in results }.values.sumOf { it.amount }
    fun advanceOf(jobId: Long) = advanceInfo[jobId] ?: JobAdvance.NONE
    /** Effective advance taken off this job's net. */
    fun advancesFor(jobId: Long) = advanceOf(jobId).amount
    /** The app's own figure, ignoring the payslip — what the payslip is checked against. */
    fun advancesWithoutPayslip(jobId: Long) = advanceOf(jobId).withoutPayslip
    val voluntaryTotal: Double = voluntary.filterKeys { it in results }.values.sumOf { it.total }
    val mealsTotal: Double get() = voluntary.filterKeys { it in results }.values.sumOf { it.meals }
    val otherDeductionsTotal: Double get() = voluntary.filterKeys { it in results }.values.sumOf { it.other }
    fun voluntaryOf(jobId: Long): VoluntaryInfo? = voluntary[jobId]

    /**
     * The payslip check for [p] against this month's figures. A bonus the app only knows from the payslip is part of the
     * month's pay, but the BONUS line still shows it as something the app didn't have.
     */
    fun checkPayslip(p: PayslipEntity): List<CheckItem> {
        val res = results[p.jobId] ?: return emptyList()
        val job = jobById[p.jobId]
        val rate = job?.hourlyRate?.takeIf { job.payType == PayType.HOURLY }
        val items = PayslipCheck.compare(res, p.values(), rate, advancesWithoutPayslip(p.jobId), res.meals)
        val extra = payslipBonus[p.jobId] ?: 0.0
        if (extra <= 0) return items
        val bonus = PayslipCheck.compare(res.copy(bonuses = res.bonuses - extra), PayslipValues(bonus = p.bonus), rate)
            .firstOrNull { it.field == CheckField.BONUS } ?: return items
        return items.map { if (it.field == CheckField.BONUS) bonus else it }
    }
    /** What actually reaches the bank this month: net minus advances already received, meals and other voluntary deductions. */
    val netToPay get() = combined.net - advancesTotal - voluntaryTotal

    /** One job's net to pay (net − advances − meals and other voluntary deductions). */
    fun netToPayOf(jobId: Long): Double {
        val res = results[jobId] ?: return 0.0
        return res.net - advancesFor(jobId) - (voluntary[jobId]?.total ?: 0.0)
    }

    /** The paycheck for this month: the app's estimate per job, and what the payslip says where there is one. */
    val paycheck: PaycheckInfo by lazy {
        val lines = results.keys.map { jobId ->
            val slip = slips[jobId]
            if (slip == null) PaycheckLine(jobId, netToPayOf(jobId), null, null, 0, results.getValue(jobId).gross)
            else {
                val items = checkPayslip(slip)
                val est = items.firstOrNull { it.field == CheckField.NET }?.expected ?: netToPayOf(jobId)
                PaycheckLine(jobId, est, slip.net, slip.id, items.count { it.status == CheckStatus.AGAINST_YOU }, results.getValue(jobId).gross)
            }
        }
        PaycheckInfo(month, lines)
    }
}

data class PaycheckLine(
    val jobId: Long,
    /** The app's figure for the money that reaches the bank. */
    val estimate: Double,
    /** Net to pay on the payslip, when there is one that has it. */
    val actual: Double?,
    val slipId: Long?,
    /** Payslip lines against the user. */
    val issues: Int,
    val gross: Double,
) {
    val amount get() = actual ?: estimate
    val fromPayslip get() = actual != null
}

data class PaycheckInfo(val month: YearMonth, val lines: List<PaycheckLine>) {
    val estimateTotal = lines.sumOf { it.estimate }
    val actualTotal = lines.sumOf { it.amount }
    /** Every job's payslip is in (with its net to pay). */
    val complete = lines.isNotEmpty() && lines.all { it.slipId != null && it.actual != null }
    val issues = lines.sumOf { it.issues }
    val difference get() = actualTotal - estimateTotal
    fun line(jobId: Long) = lines.firstOrNull { it.jobId == jobId }
}

object Payday {
    /** Paid in the following month when the payday is before the 25th; otherwise at the end of the month itself. */
    fun paidNextMonth(job: JobEntity) = job.paydayOfMonth < 25

    /** The day the paycheck for [month] arrives. */
    fun dateFor(job: JobEntity, month: YearMonth): LocalDate {
        val m = if (paidNextMonth(job)) month.plusMonths(1) else month
        return m.atDay(minOf(job.paydayOfMonth.coerceIn(1, 31), m.lengthOfMonth()))
    }

    /**
     * Salary arriving in [current]: the paycheck of the previous month for jobs paid next month ([prev]), and this
     * month's net to pay for jobs paid at the end of the month ([cur]). Returns (from last month, from this month).
     */
    fun incomeIn(prev: MonthReport?, cur: MonthReport): Pair<Double, Double> {
        val jobs = cur.jobById + (prev?.jobById ?: emptyMap())
        val fromPrev = prev?.paycheck?.lines.orEmpty().filter { jobs[it.jobId]?.let(::paidNextMonth) ?: true }.sumOf { it.amount }
        val fromCur = cur.results.keys.filter { jobs[it]?.let { j -> !paidNextMonth(j) } ?: false }.sumOf { cur.netToPayOf(it) }
        return fromPrev to fromCur
    }
}

data class DueItem(
    val payment: PaymentEntity,
    val date: LocalDate,
    val paid: Boolean,
    val mark: PaymentMarkEntity?,
    /** Cheque number for this occurrence ("" when covered by a cheque of unknown number), null when no cheque. */
    val cheque: String? = null,
    /** Paid by cheques, but no cheque was handed over for this date yet. */
    val needsCheque: Boolean = false,
    /** Counts as paid by itself (standing order / card / cheque, date passed) unless unticked. */
    val auto: Boolean = false,
) {
    val signedAmount get() = if (payment.isIncome) payment.amount else -payment.amount
    val effectiveAmount get() = if (mark != null && !mark.unpaid) mark.amount else payment.amount
}

@Serializable
data class BackupData(
    val version: Int = 1,
    val exportedAt: Long = System.currentTimeMillis(),
    val jobs: List<JobEntity>,
    val shifts: List<ShiftEntity>,
    val payments: List<PaymentEntity>,
    val marks: List<PaymentMarkEntity>,
    val payslips: List<PayslipEntity>,
    val advances: List<AdvanceEntity> = emptyList(),
    val dayOffs: List<DayOffEntity> = emptyList(),
    val settings: AppSettings,
)

fun YearMonth.startMillis(): Long = atDay(1).atStartOfDay(IL_ZONE).toInstant().toEpochMilli()
fun LocalDate.startMillis(): Long = atStartOfDay(IL_ZONE).toInstant().toEpochMilli()

class Repository(
    private val db: AppDatabase,
    val settingsRepo: SettingsRepository,
    private val holidays: HolidayProvider = HebrewHolidays,
) {
    val jobs: Flow<List<JobEntity>> = db.jobs().observeAll()
    val payments: Flow<List<PaymentEntity>> = db.payments().observeAll()
    val marks: Flow<List<PaymentMarkEntity>> = db.payments().observeMarks()
    val payslips: Flow<List<PayslipEntity>> = db.payslips().observeAll()
    val advances: Flow<List<AdvanceEntity>> = db.advances().observeAll()
    val runningShifts: Flow<List<ShiftEntity>> = db.shifts().observeRunning()
    val dayOffs: Flow<List<DayOffEntity>> = db.dayOffs().observeAll()
    /** Each job's earliest shift day (where missing days start being looked for; day offs are added in [WorkDays]). */
    val firstShiftDays: Flow<Map<Long, LocalDate>> = db.shifts().observeFirstStarts().map { list ->
        list.associate { it.jobId to java.time.Instant.ofEpochMilli(it.firstStart).atZone(IL_ZONE).toLocalDate() }
    }
    val settings: Flow<AppSettings> = settingsRepo.settings

    fun shiftsBetween(from: LocalDate, toExclusive: LocalDate): Flow<List<ShiftEntity>> =
        db.shifts().observeRange(from.startMillis(), toExclusive.startMillis())

    // ---------- Pay calculation ----------

    fun monthReport(month: YearMonth, now: Flow<Long>): Flow<MonthReport> {
        val from = month.atDay(1).minusDays(7)
        val to = month.atEndOfMonth().plusDays(8)
        return combine(jobs, shiftsBetween(from, to), settings, now, combine(advances, payslips) { a, p -> a to p }) { j, s, st, n, ap ->
            computeReport(month, j, s, st, n, ap.first, ap.second)
        }
    }

    fun computeReport(month: YearMonth, jobs: List<JobEntity>, shifts: List<ShiftEntity>, settings: AppSettings, now: Long, advances: List<AdvanceEntity> = emptyList(), payslips: List<PayslipEntity> = emptyList()): MonthReport {
        val law = settings.law(month.year)
        val from = month.atDay(1).minusDays(7)
        val to = month.atEndOfMonth().plusDays(7)
        val calendar = RestCalendar(holidays, settings.restConfig())
        val windows = calendar.windows(from, to)

        val creditJobId = jobs.firstOrNull { it.id == settings.primaryJobId && it.taxMode == TaxMode.PRIMARY }?.id
            ?: jobs.firstOrNull { it.taxMode == TaxMode.PRIMARY && !it.archived }?.id

        val results = LinkedHashMap<Long, JobMonthResult>()
        val shiftResults = HashMap<Long, ShiftResult>()
        val payslipBonus = HashMap<Long, Double>()
        fun slipOf(jobId: Long) = payslips.filter { it.jobId == jobId && it.year == month.year && it.month == month.monthValue }
            .maxByOrNull { it.createdAt }
        for (job in jobs) {
            val jobShifts = shifts.filter { it.jobId == job.id }
            val inputs = jobShifts.map { it.toInput(now) }
            val inMonth = inputs.any { YearMonth.from(it.workday) == month }
            if (job.archived && !inMonth) continue
            val rules = job.toRules()
            val res = PayEngine.computeShifts(rules, inputs, windows, law)
            res.forEach { shiftResults[it.shiftId] = it }
            // Monthly salaries are paid even without logged shifts; hourly jobs need shifts.
            if (!inMonth && job.payType == com.mazan.app.domain.PayType.HOURLY) continue
            val credit = if (job.id == creditJobId) settings.creditPoints else 0.0
            var result = PayEngine.month(rules, inputs, res, month, law, creditPoints = credit)
            // A bonus on the payslip that the app doesn't know about counts in this month's pay (and its tax).
            val extra = (slipOf(job.id)?.bonus ?: 0.0) - result.bonuses
            if (extra > 1) {
                result = PayEngine.month(rules.copy(monthlyBonus = rules.monthlyBonus + extra), inputs, res, month, law, creditPoints = credit)
                payslipBonus[job.id] = extra
            }
            results[job.id] = result
        }
        val combined = CombinedMonth.of(results.values.toList(), law, settings.creditPoints)
        val monthAdvances = advances.filter { YearMonth.from(it.date) == month }
        val voluntary = results.mapNotNull { (jobId, res) ->
            val slip = slipOf(jobId)
            VoluntaryInfo.of(slip?.meals, res.meals, slip?.otherDeductions)?.let { jobId to it }
        }.toMap()
        val advanceInfo = results.keys.associateWith { jobId ->
            val slip = slipOf(jobId)
            JobAdvance.of(
                payslipAdvances = slip?.advances,
                recorded = monthAdvances.filter { it.jobId == jobId }.sumOf { it.amount },
                fixed = jobs.firstOrNull { it.id == jobId }?.fixedAdvance ?: 0.0,
                hasResult = true,
            )
        }
        return MonthReport(
            month, jobs, shifts.filter { YearMonth.from(it.toInput(now).workday) == month }, results, shiftResults,
            combined, law, calendar.holidaysBetween(month.atDay(1), month.atEndOfMonth()),
            monthAdvances, advanceInfo, voluntary, payslipBonus,
            results.keys.mapNotNull { id -> slipOf(id)?.let { id to it } }.toMap(),
        )
    }

    // ---------- Jobs & shifts ----------

    suspend fun job(id: Long) = db.jobs().get(id)
    suspend fun saveJob(job: JobEntity): Long = db.jobs().upsert(job).let { if (it == -1L) job.id else it }
    suspend fun deleteJob(job: JobEntity) = db.jobs().delete(job)

    suspend fun shift(id: Long) = db.shifts().get(id)
    suspend fun saveShift(s: ShiftEntity): Long = db.shifts().upsert(s).let { if (it == -1L) s.id else it }
    suspend fun deleteShift(s: ShiftEntity) = db.shifts().delete(s)
    suspend fun addShifts(list: List<ShiftEntity>) = db.shifts().insertAll(list)
    suspend fun lastShiftFor(jobId: Long) = db.shifts().lastForJob(jobId)
    /** The job's most recent finished work shift (to repeat its hours on a missing day). */
    suspend fun lastWorkShiftFor(jobId: Long) = db.shifts().lastWorkForJob(jobId)

    /** Marks (or clears) a day as "didn't work" for a job. */
    suspend fun setDayOff(jobId: Long, day: LocalDate, off: Boolean) {
        db.withTransaction {
            db.dayOffs().remove(jobId, day.toEpochDay())
            if (off) db.dayOffs().insert(DayOffEntity(jobId = jobId, epochDay = day.toEpochDay()))
        }
    }
    suspend fun running() = db.shifts().running()

    suspend fun clockIn(jobId: Long, at: Long = System.currentTimeMillis()): Long {
        val job = db.jobs().get(jobId)
        return db.shifts().upsert(ShiftEntity(jobId = jobId, startMillis = at, breakMinutes = 0, kind = ShiftKind.WORK, travel = (job?.travelPerDay ?: 0.0) > 0))
    }

    suspend fun clockOut(shiftId: Long, at: Long = System.currentTimeMillis()) {
        val s = db.shifts().get(shiftId) ?: return
        val job = db.jobs().get(s.jobId)
        val worked = (at - s.startMillis) / 60_000
        // Apply the job's default break only to shifts long enough to include one (6h+).
        val brk = if (s.breakMinutes == 0 && worked >= 360) job?.defaultBreakMinutes ?: 0 else s.breakMinutes
        db.shifts().upsert(s.copy(endMillis = maxOf(at, s.startMillis + 60_000), breakMinutes = brk))
    }

    // ---------- Payments ----------

    suspend fun payment(id: Long) = db.payments().get(id)
    suspend fun savePayment(p: PaymentEntity): Long = db.payments().upsert(p).let { if (it == -1L) p.id else it }
    suspend fun deletePayment(p: PaymentEntity) = db.payments().delete(p)
    suspend fun addPayments(list: List<PaymentEntity>) = db.payments().insertAll(list)

    /**
     * Ticks or unticks one occurrence. Automatic payments are paid without a mark, so unticking one stores a mark
     * with [PaymentMarkEntity.unpaid]; ticking a normal one stores a paid mark.
     */
    suspend fun markPaid(item: DueItem, paid: Boolean) {
        val due = item.date.toEpochDay()
        db.payments().unmark(item.payment.id, due)
        val today = LocalDate.now(IL_ZONE).toEpochDay()
        when {
            paid && !item.auto -> db.payments().mark(PaymentMarkEntity(paymentId = item.payment.id, dueEpochDay = due, paidEpochDay = today, amount = item.payment.amount))
            !paid && item.auto -> db.payments().mark(PaymentMarkEntity(paymentId = item.payment.id, dueEpochDay = due, paidEpochDay = today, amount = item.payment.amount, unpaid = true))
        }
    }

    fun dueItems(payments: List<PaymentEntity>, marks: List<PaymentMarkEntity>, from: LocalDate, to: LocalDate, today: LocalDate = LocalDate.now(IL_ZONE)): List<DueItem> {
        val markMap = marks.associateBy { it.paymentId to it.dueEpochDay }
        return payments.filter { !it.archived }.flatMap { p ->
            p.rule().occurrences(from, to).map { d ->
                val m = markMap[p.id to d.toEpochDay()]
                val idx = Cheques.index(p, d)
                val covered = idx != null && idx >= 0 && idx < (p.chequeCount ?: 0)
                val auto = (p.autoPay || covered) && !d.isAfter(today)
                DueItem(
                    p, d, paid = if (m != null) !m.unpaid else auto, mark = m, auto = auto,
                    cheque = if (covered) Cheques.number(p, idx!!) ?: "" else null,
                    needsCheque = p.method == PayMethod.CHEQUE && !covered,
                )
            }
        }.sortedWith(compareBy({ it.date }, { it.payment.title }))
    }

    suspend fun activePayments() = db.payments().active()
    suspend fun allMarks() = db.payments().marks()
    suspend fun allPayslips() = db.payslips().all()

    // ---------- Payslips ----------

    suspend fun payslip(id: Long) = db.payslips().get(id)
    suspend fun savePayslip(p: PayslipEntity): Long = db.payslips().upsert(p).let { if (it == -1L) p.id else it }
    /** Deletes the payslip and its stored file. */
    suspend fun deletePayslip(p: PayslipEntity) {
        db.payslips().delete(p)
        p.filePath?.let { runCatching { java.io.File(it).delete() } }
    }

    suspend fun reportFor(month: YearMonth): MonthReport {
        val from = month.atDay(1).minusDays(7)
        val to = month.atEndOfMonth().plusDays(8)
        return computeReport(month, db.jobs().all(), db.shifts().range(from.startMillis(), to.startMillis()), settingsRepo.current(), System.currentTimeMillis(),
            db.advances().range(month.atDay(1).toEpochDay(), month.atEndOfMonth().toEpochDay()),
            db.payslips().all().filter { it.year == month.year && it.month == month.monthValue })
    }

    // ---------- Salary advances ----------

    suspend fun saveAdvance(a: AdvanceEntity): Long = db.advances().upsert(a).let { if (it == -1L) a.id else it }
    suspend fun deleteAdvance(a: AdvanceEntity) = db.advances().delete(a)

    // ---------- Backup ----------

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }

    suspend fun exportJson(includeApiKey: Boolean = false): String {
        val s = settingsRepo.current().let { if (includeApiKey) it else it.copy(geminiKey = "") }
        return json.encodeToString(
            BackupData(
                jobs = db.jobs().all(), shifts = db.shifts().all(), payments = db.payments().all(),
                marks = db.payments().marks(), payslips = db.payslips().all(), advances = db.advances().all(),
                dayOffs = db.dayOffs().all(), settings = s,
            ),
        )
    }

    suspend fun importJson(text: String) {
        val data = json.decodeFromString<BackupData>(text)
        val keepKey = settingsRepo.current().geminiKey
        db.withTransaction {
            db.dayOffs().clear(); db.advances().clear(); db.payslips().clear(); db.shifts().clear(); db.payments().clear(); db.jobs().clear()
            db.jobs().insertAll(data.jobs)
            db.shifts().insertAll(data.shifts)
            db.payments().insertAll(data.payments)
            db.payments().insertMarks(data.marks)
            db.payslips().insertAll(data.payslips)
            db.advances().insertAll(data.advances)
            db.dayOffs().insertAll(data.dayOffs.filter { d -> data.jobs.any { it.id == d.jobId } })
        }
        settingsRepo.update { data.settings.copy(geminiKey = data.settings.geminiKey.ifBlank { keepKey }, onboardingDone = true) }
    }
}

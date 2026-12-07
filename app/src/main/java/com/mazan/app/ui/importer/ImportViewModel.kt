package com.mazan.app.ui.importer

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mazan.app.AppContainer
import com.mazan.app.R
import com.mazan.app.ai.AiException
import com.mazan.app.ai.AiCache
import com.mazan.app.ai.AiPolicy
import com.mazan.app.ai.Attachment
import com.mazan.app.ai.BackupUnknownException
import com.mazan.app.ai.ShiftBackup
import com.mazan.app.ai.GeminiClient
import com.mazan.app.ai.ImportLogic
import com.mazan.app.ai.ParsedPayslip
import com.mazan.app.ai.PrevSlip
import com.mazan.app.ai.SettingChange
import com.mazan.app.data.AppSettings
import com.mazan.app.data.JobEntity
import com.mazan.app.data.PayMethod
import com.mazan.app.ai.ImportContext
import com.mazan.app.ai.ImportResult
import com.mazan.app.ai.ParsedPayment
import com.mazan.app.ai.ParsedShift
import com.mazan.app.data.InsuranceType
import com.mazan.app.data.PaymentCategory
import com.mazan.app.data.PaymentEntity
import com.mazan.app.data.PayslipEntity
import com.mazan.app.data.ShiftEntity
import com.mazan.app.domain.IL_ZONE
import com.mazan.app.domain.Recurrence
import com.mazan.app.domain.ShiftKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

sealed interface ImportUi {
    data object Idle : ImportUi
    /** [fallback]: a backup file the app couldn't read is being sent to Gemini. */
    data class Working(val index: Int, val total: Int, val fallback: Boolean = false) : ImportUi
    data class Error(val error: Throwable) : ImportUi
    /** [failures]: (1-based file number, error) for files that could not be read. */
    data class Review(val result: ImportResult, val failures: List<Pair<Int, Throwable>> = emptyList()) : ImportUi
}

class ImportViewModel(private val c: AppContainer) : ViewModel() {
    val files = MutableStateFlow<List<Uri>>(emptyList())
    val ui = MutableStateFlow<ImportUi>(ImportUi.Idle)
    val settings = c.repository.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val jobs = c.repository.jobs.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val storedPayslips = c.repository.payslips.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    /** Whether the review's shifts / payments were added already (so saving a payslip can leave the review). */
    val shiftsSaved = MutableStateFlow(false)
    val paymentsSaved = MutableStateFlow(false)

    init {
        val pending = c.pendingImports.value
        if (pending.isNotEmpty()) { files.value = pending; c.pendingImports.value = emptyList() }
    }

    /**
     * No network at all: don't send anything, nothing is charged. (Not requiring VALIDATED: some VPNs and networks
     * never report it, and blocking them would stop scanning altogether.)
     */
    private fun isOnline(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun add(uris: List<Uri>) { files.value = (files.value + uris).distinct().take(MAX_FILES); ui.value = ImportUi.Idle }
    fun remove(uri: Uri) { files.value = files.value - uri }
    fun reset() { files.value = emptyList(); ui.value = ImportUi.Idle; shiftsSaved.value = false; paymentsSaved.value = false }

    /**
     * One request per file (sequentially, retrying on the free tier's rate limit), then the results are merged.
     * Files that aren't images or PDFs are read as shift-app backups first; only if that fails do they go to Gemini.
     */
    fun analyze(context: Context) {
        val s = settings.value ?: return
        val list = files.value
        if (list.isEmpty()) return
        ui.value = ImportUi.Working(1, list.size)
        viewModelScope.launch {
            val ctx = ImportContext(LocalDate.now(IL_ZONE), s.displayName, jobs.value.filter { !it.archived }.map { it.name })
            val results = mutableListOf<ImportResult>()
            val failures = mutableListOf<Pair<Int, Throwable>>()
            var mainOutForToday = false
            var stopWith: Throwable? = null
            list.forEachIndexed { i, uri ->
                stopWith?.let { failures += (i + 1) to it; return@forEachIndexed }
                ui.value = ImportUi.Working(i + 1, list.size)
                val raw = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull() } ?: ByteArray(0)
                var backupText: String? = null
                if (!isDocument(context, uri)) {
                    val name = fileName(context, uri)
                    val shifts = withContext(Dispatchers.IO) { runCatching { ShiftBackup.parse(raw, name, context.cacheDir) }.getOrNull() }
                    if (shifts != null) {
                        results += ImportResult("shift_backup", context.getString(R.string.backup_found_shifts, shifts.size.toString()), shifts = shifts)
                        return@forEachIndexed
                    }
                    backupText = ShiftBackup.textOf(raw)?.take(400_000)
                    if (backupText == null || s.geminiKey.isBlank()) { failures += (i + 1) to BackupUnknownException(name); return@forEachIndexed }
                }
                // Same file read before: use that answer, no request.
                val cacheKey = AiCache.key(raw)
                withContext(Dispatchers.IO) { c.aiCache.get(cacheKey) }?.let { results += it; return@forEachIndexed }
                if (backupText != null) ui.value = ImportUi.Working(i + 1, list.size, fallback = true)

                var usingBackup = mainOutForToday && s.geminiModel != AiPolicy.BACKUP_MODEL
                var retries = 0
                var original: AiException? = null
                var att: Attachment? = null
                while (true) {
                    if (!isOnline(context)) { failures += (i + 1) to AiException(AiException.Kind.NETWORK, "offline"); break }
                    val model = if (usingBackup) AiPolicy.BACKUP_MODEL else s.geminiModel
                    val t0 = SystemClock.elapsedRealtime()
                    val res = runCatching {
                        if (backupText != null) c.gemini.analyze(s.geminiKey, model, emptyList(), ctx, backupText)
                        else {
                            val a = att ?: withContext(Dispatchers.IO) { GeminiClient.load(context, uri) }.also { att = it }
                            c.gemini.analyze(s.geminiKey, model, listOf(a), ctx)
                        }
                    }
                    val elapsed = SystemClock.elapsedRealtime() - t0
                    val err = res.exceptionOrNull()
                    if (err == null) {
                        val r = res.getOrThrow()
                        withContext(Dispatchers.IO) { c.aiCache.put(cacheKey, r) }
                        results += if (usingBackup) r.copy(summary = (r.summary + " " + context.getString(R.string.ai_used_backup_model)).trim()) else r
                        break
                    }
                    if (err !is AiException) { failures += (i + 1) to err; break }
                    // The backup model doesn't exist (anymore): report what went wrong with the main one.
                    if (usingBackup && err.code == 404 && original != null) { failures += (i + 1) to original; break }
                    when (val step = AiPolicy.nextStep(err.kind, retries, usingBackup, elapsed, err.retryDelayMs, mainOutForToday, s.geminiModel != AiPolicy.BACKUP_MODEL)) {
                        is AiPolicy.Step.Retry -> { retries++; delay(step.delayMs) }
                        AiPolicy.Step.SwitchToBackup -> {
                            if (err.kind == AiException.Kind.QUOTA_DAY) mainOutForToday = true
                            original = err; usingBackup = true; retries = 0
                        }
                        is AiPolicy.Step.Fail -> {
                            failures += (i + 1) to (if (step.kind == err.kind) err else AiException(step.kind, err.message ?: "", err.code))
                            break
                        }
                    }
                }
                // A bad key, no network, no quota left or a dropped connection will fail the rest the same way: stop.
                val last = failures.lastOrNull()?.takeIf { it.first == i + 1 }?.second as? AiException ?: return@forEachIndexed
                if (last.kind in setOf(AiException.Kind.BAD_KEY, AiException.Kind.NO_KEY, AiException.Kind.NETWORK) && results.isEmpty()) {
                    ui.value = ImportUi.Error(last); return@launch
                }
                if (last.kind in setOf(AiException.Kind.BAD_KEY, AiException.Kind.NO_KEY, AiException.Kind.QUOTA_DAY, AiException.Kind.DROPPED)) stopWith = last
            }
            ui.value = if (results.isEmpty()) ImportUi.Error(failures.firstOrNull()?.second ?: AiException(AiException.Kind.OTHER, "?"))
            else ImportUi.Review(ImportLogic.merge(results), failures)
        }
    }

    // ---------- Payslips: newest-only settings updates ----------


    /** A payslip in the review, with the job it was assigned to (-1 = new job) and its month. */
    data class SlipPlan(val p: ParsedPayslip, val jobId: Long, val ym: YearMonth, val excluded: Set<String> = emptySet())


    /** Settings changes for plan [i], given every plan in the review and the payslips already saved. */
    fun changesFor(i: Int, plans: List<SlipPlan>, jobs: List<JobEntity>, stored: List<PayslipEntity>, settings: AppSettings, jobOverride: JobEntity? = null): List<SettingChange> {
        val plan = plans[i]
        val key = groupKey(plan, i)
        val job = jobOverride ?: jobs.firstOrNull { it.id == plan.jobId } ?: ImportLogic.newJobFrom(plan.p, "", 0)
        val prevMonth = plan.ym.minusMonths(1)
        val prev = plans.withIndex().firstOrNull { (k, o) -> k != i && groupKey(o, k) == key && o.ym == prevMonth }?.value?.let { PrevSlip(it.p.advances, it.p.bonus) }
            ?: stored.firstOrNull { plan.jobId != -1L && it.jobId == plan.jobId && it.year == prevMonth.year && it.month == prevMonth.monthValue }?.let { PrevSlip(it.advances, it.bonus) }
        val newest = isNewest(i, plans, stored)
        val newestOverall = newest && plans.none { it.ym > plan.ym } && stored.none { YearMonth.of(it.year, it.month) > plan.ym }
        return ImportLogic.payslipChanges(job, settings, plan.p, newest = newest, prev = prev, newestOverall = newestOverall)
    }

    fun isNewest(i: Int, plans: List<SlipPlan>, stored: List<PayslipEntity>) = newestIn(i, plans, stored)

    /**
     * Saves every payslip (updating one already saved for the same job and month), creates jobs for "new job"
     * payslips, and applies the checked settings changes. [done] gets the saved ids and how many settings changed.
     */
    fun saveAll(context: Context, plans: List<SlipPlan>, newJobName: String, done: (List<Long>, Int) -> Unit) = viewModelScope.launch {
        val repo = c.repository
        var settingsNow = c.settings.current()
        val stored = repo.allPayslips()
        val jobsNow = repo.jobs.first().associateBy { it.id }.toMutableMap()
        val keyToJob = mutableMapOf<String, Long>()
        var applied = 0

        // New jobs: one per employer, built from that employer's newest payslip with all its changes.
        plans.withIndex().filter { it.value.jobId == -1L }.groupBy { groupKey(it.value, it.index) }.forEach { (key, group) ->
            val newest = group.maxBy { it.value.ym }
            var job = ImportLogic.newJobFrom(newest.value.p, newJobName, jobsNow.size)
            changesFor(newest.index, plans, emptyList(), stored, settingsNow, job).forEach { ch ->
                val (j, st) = ch.apply(job, settingsNow); job = j; settingsNow = st
            }
            val id = repo.saveJob(job)
            jobsNow[id] = job.copy(id = id)
            keyToJob[key] = id
        }

        val ids = mutableListOf<Long>()
        plans.forEachIndexed { i, plan ->
            val jobId = if (plan.jobId == -1L) keyToJob.getValue(groupKey(plan, i)) else plan.jobId
            if (plan.jobId != -1L) {
                var job = jobsNow[jobId] ?: return@forEachIndexed
                val changes = changesFor(i, plans, jobsNow.values.toList(), stored, settingsNow, job).filter { it.key !in plan.excluded }
                changes.forEach { ch -> val (j, st) = ch.apply(job, settingsNow); job = j; settingsNow = st }
                if (changes.isNotEmpty()) { repo.saveJob(job); jobsNow[jobId] = job; applied += changes.size }
            }
            val existing = stored.firstOrNull { it.jobId == jobId && it.year == plan.ym.year && it.month == plan.ym.monthValue }
            val path = if (plans.size == 1 && files.value.size == 1) keepCopy(context) else null
            val p = plan.p
            val entity = (existing ?: PayslipEntity(jobId = jobId, year = plan.ym.year, month = plan.ym.monthValue)).copy(
                jobId = jobId, year = plan.ym.year, month = plan.ym.monthValue, gross = p.gross, net = p.net, incomeTax = p.incomeTax,
                nationalInsurance = p.nationalInsurance, healthTax = p.healthTax, pensionEmployee = p.pensionEmployee,
                studyFund = p.studyFundEmployee, hoursTotal = p.hoursTotal, hours100 = p.hours100, hours125 = p.hours125,
                hours150 = p.hours150, hours175 = p.hours175, hours200 = p.hours200, travel = p.travel, hourlyRate = p.hourlyRate,
                advances = p.advances, netSalary = p.netSalary, meals = p.meals, otherDeductions = p.otherDeductions,
                bonus = p.bonus, employerPension = p.employerPension, severance = p.severance,
                pensionableSalary = p.pensionableSalary, vacationBalance = p.vacationBalance, sickBalance = p.sickBalance,
                filePath = path ?: existing?.filePath,
            )
            ids += repo.savePayslip(entity)
        }
        if (settingsNow != c.settings.current()) c.settings.update { cur -> cur.copy(creditPoints = settingsNow.creditPoints) }
        done(ids, applied)
    }

    /** Copies the first picked file into app storage so the payslip can be viewed later. */
    private suspend fun keepCopy(context: Context): String? = withContext(Dispatchers.IO) {
        val uri = files.value.firstOrNull() ?: return@withContext null
        runCatching {
            val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
            val ext = if (mime == "application/pdf") "pdf" else "jpg"
            val dir = File(context.filesDir, "docs").apply { mkdirs() }
            val f = File(dir, "payslip_${System.currentTimeMillis()}.$ext")
            context.contentResolver.openInputStream(uri)?.use { input -> f.outputStream().use { input.copyTo(it) } }
            f.absolutePath
        }.getOrNull()
    }

    /** Adds the selected shifts, skipping any that already exist (same job and start time). [done] gets (added, skipped). */
    fun saveShifts(jobId: Long, shifts: List<ParsedShift>, done: (Int, Int) -> Unit) = viewModelScope.launch {
        val entities = shifts.mapNotNull { toShift(jobId, it) }.distinctBy { it.startMillis }
        if (entities.isEmpty()) { shiftsSaved.value = true; done(0, 0); return@launch }
        val min = entities.minOf { it.startMillis }
        val max = entities.maxOf { it.startMillis }
        val existing = withContext(Dispatchers.IO) {
            c.db.shifts().range(min, max + 1).filter { it.jobId == jobId }.map { it.startMillis }.toSet()
        }
        val fresh = entities.filter { it.startMillis !in existing }
        c.repository.addShifts(fresh)
        shiftsSaved.value = true
        done(fresh.size, entities.size - fresh.size)
    }

    fun savePayments(list: List<ParsedPayment>, done: (Int) -> Unit) = viewModelScope.launch {
        val entities = list.map(::toPayment)
        c.repository.addPayments(entities)
        paymentsSaved.value = true
        done(entities.size)
    }

    companion object {
        fun toShift(jobId: Long, p: ParsedShift): ShiftEntity? = runCatching {
            val d = LocalDate.parse(p.date)
            val s = LocalTime.parse(p.start.padStart(5, '0'))
            val e = LocalTime.parse(p.end.padStart(5, '0'))
            val endDay = if (!e.isAfter(s)) d.plusDays(1) else d
            ShiftEntity(
                jobId = jobId,
                startMillis = d.atTime(s).atZone(IL_ZONE).toInstant().toEpochMilli(),
                endMillis = endDay.atTime(e).atZone(IL_ZONE).toInstant().toEpochMilli(),
                breakMinutes = p.breakMinutes ?: 0,
                kind = ShiftKind.WORK,
                bonus = p.bonus ?: 0.0,
                tips = p.tips ?: 0.0,
                note = p.note.orEmpty(),
            )
        }.getOrNull()

        fun recurrenceOf(s: String?): Recurrence = when (s?.lowercase()) {
            "once" -> Recurrence.ONCE
            "weekly" -> Recurrence.WEEKLY
            "yearly" -> Recurrence.YEARLY
            "every_n_months" -> Recurrence.EVERY_N_MONTHS
            "installments" -> Recurrence.INSTALLMENTS
            "monthly" -> Recurrence.MONTHLY
            else -> Recurrence.ONCE
        }

        fun categoryOf(s: String?): PaymentCategory =
            PaymentCategory.entries.firstOrNull { it.name.equals(s, ignoreCase = true) } ?: PaymentCategory.OTHER

        fun insuranceOf(s: String?): InsuranceType? =
            s?.let { v -> InsuranceType.entries.firstOrNull { it.name.equals(v, ignoreCase = true) } }

        fun methodOf(s: String?): PayMethod = when (s?.lowercase()?.trim()) {
            "transfer" -> PayMethod.TRANSFER
            "standing_order" -> PayMethod.STANDING_ORDER
            "credit_card" -> PayMethod.CREDIT_CARD
            "cheque", "check" -> PayMethod.CHEQUE
            "cash" -> PayMethod.CASH
            else -> PayMethod.OTHER
        }

        const val MAX_FILES = 20

        /** Images and PDFs go to Gemini; anything else is treated as a backup file. */
        fun isDocumentMime(mime: String?, name: String): Boolean {
            val m = mime?.lowercase().orEmpty()
            if (m.startsWith("image/") || m == "application/pdf") return true
            val ext = name.substringAfterLast('.', "").lowercase()
            return (m.isEmpty() || m == "application/octet-stream") && ext in setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "pdf")
        }

        fun isDocument(context: Context, uri: Uri) = isDocumentMime(context.contentResolver.getType(uri), fileName(context, uri))

        fun fileName(context: Context, uri: Uri): String = runCatching {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"

        /** Payslips of the same existing job, or of the same employer for a new job, belong together. */
        fun groupKey(plan: SlipPlan, i: Int): String =
            if (plan.jobId != -1L) "job${plan.jobId}" else "new:" + (ImportLogic.norm(plan.p.employer) ?: "#$i")

        /** No later payslip for the same job, neither saved nor in this review. */
        fun newestIn(i: Int, plans: List<SlipPlan>, stored: List<PayslipEntity>): Boolean {
            val plan = plans[i]
            val key = groupKey(plan, i)
            val laterInBatch = plans.withIndex().any { (k, o) -> k != i && groupKey(o, k) == key && o.ym > plan.ym }
            val laterStored = plan.jobId != -1L && stored.any { it.jobId == plan.jobId && YearMonth.of(it.year, it.month) > plan.ym }
            return !laterInBatch && !laterStored
        }

        fun dateOf(s: String?): LocalDate? = s?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

        fun toPayment(p: ParsedPayment): PaymentEntity {
            val income = p.isIncome == true || p.category.equals("income", true)
            val cat = if (income) PaymentCategory.INCOME else categoryOf(p.category)
            val method = methodOf(p.method)
            val rec = recurrenceOf(p.recurrence).let {
                if (method == PayMethod.CHEQUE && (p.chequeCount ?: 1) > 1 && it == Recurrence.ONCE) Recurrence.MONTHLY else it
            }
            val start = dateOf(p.dueDate) ?: LocalDate.now(IL_ZONE)
            return PaymentEntity(
                title = p.title.trim().ifBlank { "—" },
                amount = p.amount,
                category = cat,
                isIncome = income,
                recurrence = rec,
                intervalCount = (p.intervalCount ?: 1).coerceAtLeast(1),
                installments = if (rec == Recurrence.INSTALLMENTS) (p.installments ?: 1).coerceAtLeast(1) else null,
                startEpochDay = start.toEpochDay(),
                provider = p.provider.orEmpty(),
                policyNumber = p.policyNumber.orEmpty(),
                insuranceType = if (cat == PaymentCategory.INSURANCE) insuranceOf(p.insuranceType) ?: InsuranceType.OTHER else null,
                renewalEpochDay = dateOf(p.renewalDate)?.toEpochDay(),
                method = method,
                autoPay = method == PayMethod.STANDING_ORDER || method == PayMethod.CREDIT_CARD,
                chequeFirstNumber = if (method == PayMethod.CHEQUE) p.chequeNumber.orEmpty().filter(Char::isDigit) else "",
                chequeCount = if (method == PayMethod.CHEQUE) (p.chequeCount ?: 1).coerceAtLeast(1) else null,
                chequeFromEpochDay = if (method == PayMethod.CHEQUE) start.toEpochDay() else null,
            )
        }
    }
}


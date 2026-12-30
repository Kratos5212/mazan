package com.mazan.app.ui.pay

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.mazan.app.AppContainer
import com.mazan.app.R
import com.mazan.app.data.JobEntity
import com.mazan.app.data.MonthReport
import com.mazan.app.data.PayslipEntity
import com.mazan.app.domain.CheckField
import com.mazan.app.domain.CheckItem
import com.mazan.app.domain.CheckStatus
import com.mazan.app.domain.IL_ZONE
import com.mazan.app.domain.PayType
import com.mazan.app.domain.PayslipCheck
import com.mazan.app.ui.Routes
import com.mazan.app.ui.cleanString
import com.mazan.app.ui.components.BackTopBar
import com.mazan.app.ui.components.Banner
import com.mazan.app.ui.components.BannerKind
import com.mazan.app.ui.components.ConfirmDialog
import com.mazan.app.ui.components.DropdownField
import com.mazan.app.ui.components.MonthSwitcher
import com.mazan.app.ui.components.NumberField
import com.mazan.app.ui.components.SectionCard
import com.mazan.app.ui.components.SectionHeader
import com.mazan.app.ui.components.TextInput
import com.mazan.app.ui.components.appViewModel
import com.mazan.app.ui.formatMoney
import com.mazan.app.ui.formatMonth
import com.mazan.app.ui.formatNumber
import com.mazan.app.ui.label
import com.mazan.app.ui.parseDouble
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalView
import com.mazan.app.ai.AiException
import com.mazan.app.ai.AiRunner
import com.mazan.app.ai.GeminiClient
import com.mazan.app.ai.ImportContext
import com.mazan.app.ai.ImportLogic
import com.mazan.app.ai.PrevSlip
import com.mazan.app.ai.SettingChange
import com.mazan.app.data.PayslipStore
import com.mazan.app.ui.importer.ChangeRow
import com.mazan.app.ui.settings.aiErrorText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.time.YearMonth
import kotlin.math.abs

class PayslipViewModel(private val c: AppContainer) : ViewModel() {
    val jobs = c.repository.jobs.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    /** A rescan is running. */
    val rescanning = MutableStateFlow(false)
    suspend fun load(id: Long) = c.repository.payslip(id)
    suspend fun allPayslips() = c.repository.allPayslips()
    suspend fun report(m: YearMonth) = c.repository.reportFor(m)
    fun save(p: PayslipEntity, done: (Long) -> Unit) = viewModelScope.launch { done(c.repository.savePayslip(p)) }
    fun delete(p: PayslipEntity, done: () -> Unit) = viewModelScope.launch { c.repository.deletePayslip(p); done() }

    /** No later payslip for the same job. */
    fun isNewest(p: PayslipEntity, all: List<PayslipEntity>) =
        all.none { it.id != p.id && it.jobId == p.jobId && YearMonth.of(it.year, it.month) > YearMonth.of(p.year, p.month) }

    /** Settings changes this payslip suggests (only for the job's newest payslip; empty otherwise). */
    suspend fun changesFor(p: PayslipEntity): List<SettingChange> {
        val all = c.repository.allPayslips()
        if (!isNewest(p, all)) return emptyList()
        val job = c.repository.job(p.jobId) ?: return emptyList()
        val ym = YearMonth.of(p.year, p.month)
        val prevYm = ym.minusMonths(1)
        val prev = all.filter { it.jobId == p.jobId && it.year == prevYm.year && it.month == prevYm.monthValue }
            .maxByOrNull { it.createdAt }?.let { PrevSlip(it.advances, it.bonus) }
        val newestOverall = all.none { it.id != p.id && YearMonth.of(it.year, it.month) > ym }
        return ImportLogic.payslipChanges(job, c.settings.current(), PayslipStore.toParsed(p), newest = true, prev = prev, newestOverall = newestOverall)
    }

    /** Applies [changes] to the payslip's job (and the settings). [done] gets how many were applied. */
    fun apply(p: PayslipEntity, changes: List<SettingChange>, done: (Int) -> Unit) = viewModelScope.launch {
        var job = c.repository.job(p.jobId) ?: return@launch
        var st = c.settings.current()
        changes.forEach { ch -> val (j, s2) = ch.apply(job, st); job = j; st = s2 }
        c.repository.saveJob(job)
        if (st.creditPoints != c.settings.current().creditPoints) c.settings.update { it.copy(creditPoints = st.creditPoints) }
        done(changes.size)
    }

    /**
     * Reads the stored file again with Gemini (same quota-safe runner as the importer) and updates this payslip.
     * [done] gets the updated payslip, or the error.
     */
    fun rescan(context: Context, p: PayslipEntity, done: (Result<PayslipEntity>) -> Unit) = viewModelScope.launch {
        val file = PayslipStore.fileOf(p) ?: return@launch
        rescanning.value = true
        val result = runCatching {
            val s = c.settings.current()
            if (s.geminiKey.isBlank()) throw AiException(AiException.Kind.NO_KEY, "no key")
            val raw = withContext(Dispatchers.IO) { file.readBytes() }
            val runner = AiRunner(c.gemini, c.aiCache, s.geminiKey, s.geminiModel, { isOnline(context) }, context.getString(R.string.ai_used_backup_model))
            val ctx = ImportContext(LocalDate.now(IL_ZONE), s.displayName, jobs.value.filter { !it.archived }.map { it.name })
            val r = runner.run(raw, ctx, fresh = true) { GeminiClient.load(context, Uri.fromFile(file)) }.getOrThrow()
            val slips = ImportLogic.mergePayslips(r.allPayslips)
            val parsed = slips.firstOrNull { it.year == p.year && it.month == p.month } ?: slips.firstOrNull()
                ?: throw AiException(AiException.Kind.OTHER, context.getString(R.string.found_nothing))
            val updated = PayslipStore.applyParsed(p, parsed)
            c.repository.savePayslip(updated)
            updated
        }
        rescanning.value = false
        done(result)
    }

    private fun isOnline(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}

/** kind: 0 = money, 1 = hours, 2 = days. */
private enum class PF(val label: Int, val kind: Int) {
    GROSS(R.string.gross, 0), NET_SALARY(R.string.net_salary, 0), NET(R.string.net_to_pay, 0), TAX(R.string.income_tax, 0),
    BL(R.string.national_insurance, 0), HEALTH(R.string.health_tax, 0), PENSION(R.string.pension_employee, 0),
    STUDY(R.string.study_fund_employee, 0), TRAVEL(R.string.travel, 0), RATE(R.string.hourly_rate, 0), BONUS(R.string.bonus, 0),
    ADVANCES(R.string.advances, 0), MEALS(R.string.meals, 0), OTHER(R.string.other_deductions, 0),
    EMP_PENSION(R.string.employer_pension, 0), SEVERANCE(R.string.severance, 0), PENSIONABLE(R.string.pensionable_salary, 0),
    H_TOTAL(R.string.hours_total, 1), H100(R.string.hours_100, 1), H125(R.string.hours_125, 1),
    H150(R.string.hours_150, 1), H175(R.string.hours_175, 1), H200(R.string.hours_200, 1),
    VACATION(R.string.vacation_balance, 2), SICK(R.string.sick_balance, 2),
}

private fun PayslipEntity.get(f: PF): Double? = when (f) {
    PF.GROSS -> gross; PF.NET_SALARY -> netSalary; PF.NET -> net; PF.TAX -> incomeTax; PF.BL -> nationalInsurance; PF.HEALTH -> healthTax
    PF.PENSION -> pensionEmployee; PF.STUDY -> studyFund; PF.TRAVEL -> travel; PF.RATE -> hourlyRate; PF.BONUS -> bonus
    PF.ADVANCES -> advances; PF.MEALS -> meals; PF.OTHER -> otherDeductions; PF.EMP_PENSION -> employerPension
    PF.SEVERANCE -> severance; PF.PENSIONABLE -> pensionableSalary
    PF.H_TOTAL -> hoursTotal; PF.H100 -> hours100; PF.H125 -> hours125; PF.H150 -> hours150; PF.H175 -> hours175; PF.H200 -> hours200
    PF.VACATION -> vacationBalance; PF.SICK -> sickBalance
}

private fun PayslipEntity.with(v: Map<PF, String>): PayslipEntity {
    fun d(f: PF) = v[f]?.let(::parseDouble)
    return copy(
        gross = d(PF.GROSS), netSalary = d(PF.NET_SALARY), net = d(PF.NET), incomeTax = d(PF.TAX), nationalInsurance = d(PF.BL),
        healthTax = d(PF.HEALTH), pensionEmployee = d(PF.PENSION), studyFund = d(PF.STUDY), travel = d(PF.TRAVEL),
        hourlyRate = d(PF.RATE), bonus = d(PF.BONUS), advances = d(PF.ADVANCES), meals = d(PF.MEALS), otherDeductions = d(PF.OTHER),
        employerPension = d(PF.EMP_PENSION), severance = d(PF.SEVERANCE), pensionableSalary = d(PF.PENSIONABLE),
        hoursTotal = d(PF.H_TOTAL), hours100 = d(PF.H100), hours125 = d(PF.H125), hours150 = d(PF.H150), hours175 = d(PF.H175), hours200 = d(PF.H200),
        vacationBalance = d(PF.VACATION), sickBalance = d(PF.SICK),
    )
}

@Composable
fun PayslipEditorScreen(id: Long, jobId: Long, month: String, onDone: (Long) -> Unit) {
    val vm = appViewModel(key = "slip$id") { PayslipViewModel(it) }
    val jobs by vm.jobs.collectAsStateWithLifecycle()
    var base by remember { mutableStateOf<PayslipEntity?>(null) }
    val values = remember { mutableStateMapOf<PF, String>() }
    var ym by remember { mutableStateOf(month.takeIf { it.isNotBlank() }?.let(YearMonth::parse) ?: YearMonth.now(IL_ZONE).minusMonths(1)) }
    var job by remember { mutableStateOf(jobId) }
    var notes by remember { mutableStateOf("") }

    LaunchedEffect(id) {
        val p = if (id != 0L) vm.load(id) else null
        base = p ?: PayslipEntity(jobId = jobId, year = ym.year, month = ym.monthValue)
        p?.let { slip ->
            PF.entries.forEach { f -> slip.get(f)?.let { values[f] = it.cleanString() } }
            ym = YearMonth.of(slip.year, slip.month); job = slip.jobId; notes = slip.notes
        }
    }
    LaunchedEffect(jobs) { if (jobs.isNotEmpty() && jobs.none { it.id == job }) job = jobs.first().id }
    val b = base ?: return
    Scaffold(topBar = { BackTopBar(stringResource(R.string.payslip), { onDone(0) }) }, containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (jobs.size > 1) DropdownField(stringResource(R.string.job), jobs, jobs.firstOrNull { it.id == job } ?: jobs.first(), { job = it.id }, { it.name })
            MonthSwitcher(ym, { ym = it })
            SectionHeader(stringResource(R.string.amounts))
            PF.entries.filter { it.kind == 0 }.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { f -> NumberField(values[f] ?: "", { values[f] = it }, stringResource(f.label), Modifier.weight(1f), prefix = "₪") }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            SectionHeader(stringResource(R.string.hours))
            PF.entries.filter { it.kind != 0 }.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { f -> NumberField(values[f] ?: "", { values[f] = it }, stringResource(f.label), Modifier.weight(1f)) }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            TextInput(notes, { notes = it }, stringResource(R.string.note), singleLine = false)
            Button(
                onClick = { vm.save(b.copy(jobId = job, year = ym.year, month = ym.monthValue, notes = notes).with(values), onDone) },
                modifier = Modifier.fillMaxWidth(), enabled = jobs.isNotEmpty(),
            ) { Text(stringResource(R.string.save_and_check)) }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PayslipCheckScreen(id: Long, nav: NavController) {
    val vm = appViewModel(key = "check$id") { PayslipViewModel(it) }
    val jobs by vm.jobs.collectAsStateWithLifecycle()
    var slip by remember { mutableStateOf<PayslipEntity?>(null) }
    var report by remember { mutableStateOf<MonthReport?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var newest by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf<List<SettingChange>?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var errorText by remember { mutableStateOf<Throwable?>(null) }
    val rescanning by vm.rescanning.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(id, reload) {
        slip = vm.load(id)
        slip?.let {
            report = vm.report(YearMonth.of(it.year, it.month))
            newest = vm.isNewest(it, vm.allPayslips())
        }
    }
    val p = slip ?: return
    val r = report ?: return
    fun toast(msg: String) = android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_LONG).show()
    /** Shows the changes sheet, or says the settings already match. */
    fun offerChanges(p: PayslipEntity, quiet: Boolean) = scope.launch {
        val ch = vm.changesFor(p)
        if (ch.isEmpty()) { if (!quiet) toast(context.getString(R.string.settings_up_to_date)) } else sheet = ch
    }
    sheet?.let { changes ->
        ChangesSheet(changes, onDismiss = { sheet = null }, onApply = { chosen ->
            sheet = null
            vm.apply(p, chosen) { n -> toast(context.getString(R.string.auto_updated, n.toString())); reload++ }
        })
    }
    val job: JobEntity? = jobs.firstOrNull { it.id == p.jobId }
    val res = r.results[p.jobId]
    val items = r.checkPayslip(p)
    val against = items.filter { it.status == CheckStatus.AGAINST_YOU }

    Scaffold(
        topBar = {
            BackTopBar(formatMonth(YearMonth.of(p.year, p.month)), { nav.popBackStack() }) {
                IconButton(onClick = { nav.navigate(Routes.payslip(p.id)) }) { Icon(Icons.Default.Edit, stringResource(R.string.edit)) }
                IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, stringResource(R.string.delete)) }
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.payslip_check) + (job?.name?.let { " · $it" } ?: ""), style = MaterialTheme.typography.titleMedium)
            if (p.raw == null) Banner(stringResource(R.string.old_payslip_banner), BannerKind.INFO)
            when {
                res == null -> Banner(stringResource(R.string.check_no_data), BannerKind.INFO)
                against.isEmpty() -> Banner(stringResource(R.string.check_all_good), BannerKind.SUCCESS, title = stringResource(R.string.check_all_good_title))
                else -> Banner(stringResource(R.string.check_issues_text), BannerKind.WARNING, title = stringResource(R.string.payslip_issues, against.size))
            }
            if (items.isNotEmpty()) SectionCard {
                Row(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                    Text("", Modifier.weight(1.3f))
                    Text(stringResource(R.string.expected), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(stringResource(R.string.on_payslip), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items.forEach { CheckRow(it) }
            }
            if (p.vacationBalance != null || p.sickBalance != null) SectionCard {
                Text(stringResource(R.string.balances_title), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                p.vacationBalance?.let { com.mazan.app.ui.components.StatRow(stringResource(R.string.vacation_balance), stringResource(R.string.days_n, formatNumber(it, 2))) }
                p.sickBalance?.let { com.mazan.app.ui.components.StatRow(stringResource(R.string.sick_balance), stringResource(R.string.days_n, formatNumber(it, 2))) }
            }
            items.filter { it.status == CheckStatus.AGAINST_YOU || (it.status != CheckStatus.OK && (it.field == CheckField.BONUS || it.field == CheckField.MEALS)) }.mapNotNull { item -> hintFor(item.field)?.let { it to item } }
                .distinctBy { it.first }.forEach { (hint, item) ->
                    Banner(stringResource(hint), BannerKind.INFO, title = item.field.label())
                }
            p.filePath?.let { path ->
                OutlinedButton(onClick = { if (!openDocument(context, File(path))) toast(context.getString(R.string.no_app_to_open)) }) { Icon(Icons.Default.Image, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.view_document)) }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (newest) OutlinedButton(onClick = { offerChanges(p, quiet = false) }, enabled = !rescanning) {
                    Icon(Icons.Default.Tune, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.update_settings_from_slip))
                }
                OutlinedButton(
                    enabled = !rescanning,
                    onClick = {
                        if (PayslipStore.fileOf(p) == null) {
                            toast(context.getString(R.string.rescan_upload_again)); nav.navigate("import")
                        } else vm.rescan(context, p) { res ->
                            res.onSuccess { updated ->
                                toast(context.getString(R.string.rescanned)); slip = updated; reload++
                                if (newest) offerChanges(updated, quiet = true)
                            }.onFailure { e -> errorText = e }
                        }
                    },
                ) {
                    if (rescanning) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Default.Refresh, null)
                    Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.rescan))
                }
            }
            if (rescanning) {
                val view = LocalView.current
                DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
                Text(stringResource(R.string.ai_keep_open), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            errorText?.let { Banner(aiErrorText(it), BannerKind.ERROR) }
            Text(stringResource(R.string.check_disclaimer), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (confirmDelete) ConfirmDialog(
        stringResource(R.string.delete_payslip_q), stringResource(R.string.cannot_undo), stringResource(R.string.delete),
        onConfirm = { vm.delete(p) { nav.popBackStack() } }, onDismiss = { confirmDelete = false },
    )
}

/** The settings a payslip suggests, each with a checkbox (all on), and a button to apply the checked ones. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChangesSheet(changes: List<SettingChange>, onDismiss: () -> Unit, onApply: (List<SettingChange>) -> Unit) {
    val off = remember(changes) { mutableStateListOf<String>() }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState())) {
            Text(stringResource(R.string.auto_updates), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 8.dp))
            changes.forEach { ch ->
                val on = ch.key !in off
                ChangeRow(ch, on, enabled = true) { if (on) off += ch.key else off -= ch.key }
            }
            val chosen = changes.filter { it.key !in off }
            Button(onClick = { onApply(chosen) }, enabled = chosen.isNotEmpty(), modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                Text(stringResource(R.string.apply_n, chosen.size.toString()))
            }
        }
    }
}

@Composable
private fun CheckRow(item: CheckItem) {
    val color = when (item.status) {
        CheckStatus.OK -> MaterialTheme.colorScheme.primary
        CheckStatus.AGAINST_YOU -> MaterialTheme.colorScheme.error
        CheckStatus.IN_YOUR_FAVOR -> MaterialTheme.colorScheme.tertiary
    }
    fun fmt(v: Double) = if (item.field.isMoney) formatMoney(v) else formatNumber(v, 2)
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1.3f), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                when (item.status) { CheckStatus.OK -> Icons.Default.CheckCircle; CheckStatus.AGAINST_YOU -> Icons.Default.Error; else -> Icons.Default.Info },
                null, tint = color, modifier = Modifier.padding(end = 6.dp),
            )
            Text(item.field.label(), style = MaterialTheme.typography.bodyMedium)
        }
        Text(fmt(item.expected), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Column(Modifier.weight(1f)) {
            Text(fmt(item.actual), style = MaterialTheme.typography.bodyMedium)
            if (item.status != CheckStatus.OK && abs(item.diff) > 0.001) {
                Text((if (item.diff > 0) "+" else "") + fmt(item.diff), style = MaterialTheme.typography.labelSmall, color = color)
            }
        }
    }
}

private fun hintFor(f: CheckField): Int? = when (f) {
    CheckField.HOURS_125, CheckField.HOURS_150, CheckField.HOURS_175, CheckField.HOURS_200 -> R.string.hint_overtime
    CheckField.HOURS_TOTAL, CheckField.HOURS_100 -> R.string.hint_hours
    CheckField.TRAVEL -> R.string.hint_travel
    CheckField.PENSION -> R.string.hint_pension
    CheckField.INCOME_TAX -> R.string.hint_tax
    CheckField.NATIONAL_INSURANCE, CheckField.HEALTH_TAX -> R.string.hint_bl
    CheckField.HOURLY_RATE -> R.string.hint_rate
    CheckField.GROSS, CheckField.NET, CheckField.NET_SALARY -> R.string.hint_gross
    CheckField.BONUS -> R.string.hint_bonus
    CheckField.MEALS -> R.string.hint_meals
    CheckField.EMPLOYER_PENSION, CheckField.SEVERANCE -> R.string.hint_employer
    else -> null
}

/** Opens a stored payslip file in another app. False when it can't be shown (missing file, no viewer). Never throws. */
fun openDocument(context: Context, f: File): Boolean = try {
    if (!f.exists()) false else {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", f)
        val mime = when (f.extension.lowercase()) {
            "pdf" -> "application/pdf"; "png" -> "image/png"; "webp" -> "image/webp"; "gif" -> "image/gif"; else -> "image/jpeg"
        }
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }
} catch (e: Exception) { false }

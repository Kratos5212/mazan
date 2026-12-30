package com.mazan.app.ui.home

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.mazan.app.AppContainer
import com.mazan.app.R
import com.mazan.app.data.AppSettings
import com.mazan.app.data.DueItem
import com.mazan.app.data.JobEntity
import com.mazan.app.data.MonthReport
import com.mazan.app.data.PaycheckInfo
import com.mazan.app.data.Payday
import com.mazan.app.data.ShiftEntity
import com.mazan.app.domain.IL_ZONE
import com.mazan.app.domain.PayType
import com.mazan.app.ui.Routes
import com.mazan.app.ui.components.Banner
import com.mazan.app.ui.components.BannerKind
import com.mazan.app.ui.components.BigNumber
import com.mazan.app.ui.components.ColorDot
import com.mazan.app.ui.components.MiniStat
import com.mazan.app.ui.components.SectionCard
import com.mazan.app.ui.components.StatRow
import com.mazan.app.ui.components.appViewModel
import com.mazan.app.ui.components.diffColor
import com.mazan.app.ui.components.signedMoney
import com.mazan.app.ui.formatDayShort
import com.mazan.app.ui.formatMonthName
import com.mazan.app.ui.formatHm
import com.mazan.app.ui.formatMoney
import com.mazan.app.ui.label
import com.mazan.app.ui.navigateTab
import com.mazan.app.ui.theme.Money
import com.mazan.app.ui.theme.jobColor
import com.mazan.app.ui.ticker
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

data class HomeState(
    val settings: AppSettings,
    val report: MonthReport,
    val running: List<ShiftEntity>,
    val upcoming: List<DueItem>,
    val monthDues: List<DueItem>,
    val payments: List<com.mazan.app.data.PaymentEntity> = emptyList(),
    /** Last month: its paycheck usually arrives this month. */
    val prev: MonthReport? = null,
    val dayOffs: List<com.mazan.app.data.DayOffEntity> = emptyList(),
    /** Each job's first record (missing days are looked for from there). */
    val firstRecords: Map<Long, LocalDate> = emptyMap(),
)

class HomeViewModel(private val c: AppContainer) : ViewModel() {
    private val repo = c.repository
    private val month = YearMonth.now(IL_ZONE)
    private val today = LocalDate.now(IL_ZONE)

    val state: StateFlow<HomeState?> = combine(
        combine(repo.monthReport(month, ticker(60_000)), repo.monthReport(month.minusMonths(1), ticker(600_000)), repo.dayOffs, repo.firstShiftDays) { a, b, offs, first ->
            Triple(a, b, offs to com.mazan.app.data.WorkDays.firstRecords(first, offs))
        },
        repo.runningShifts,
        repo.payments,
        repo.marks,
        repo.settings,
    ) { (report, prev, days), running, payments, marks, settings ->
        HomeState(
            prev = prev,
            dayOffs = days.first,
            firstRecords = days.second,
            settings = settings,
            report = report,
            running = running,
            upcoming = repo.dueItems(payments, marks, today.minusDays(3), today.plusDays(14), today)
                .filter { !it.paid || !it.date.isBefore(today) },
            monthDues = repo.dueItems(payments, marks, month.atDay(1), month.atEndOfMonth(), today),
            payments = payments,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Opens the Pay tab at [m]. */
    fun showPayMonth(m: YearMonth) { c.payMonth.value = m }

    /** Opens the Shifts tab at [m]. */
    fun showShiftsMonth(m: YearMonth) { c.shiftsMonth.value = m }

    fun clockIn(jobId: Long) = viewModelScope.launch { repo.clockIn(jobId) }
    fun clockOut(id: Long) = viewModelScope.launch { repo.clockOut(id) }
    fun togglePaid(item: DueItem) = viewModelScope.launch { repo.markPaid(item, !item.paid) }
}

@Composable
fun HomeScreen(nav: NavController) {
    val vm = appViewModel { HomeViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val s = state ?: return

    val context = LocalContext.current
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    var askedNotif by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!askedNotif && Build.VERSION.SDK_INT >= 33 && !com.mazan.app.work.Notifications.canPost(context)) {
            askedNotif = true
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (s.settings.displayName.isBlank()) stringResource(R.string.hello) else stringResource(R.string.hello_name, s.settings.displayName),
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(formatDayShort(LocalDate.now(IL_ZONE)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { nav.navigate("import") }) { Icon(Icons.Default.DocumentScanner, stringResource(R.string.smart_import)) }
            IconButton(onClick = { nav.navigate("settings") }) { Icon(Icons.Default.Settings, stringResource(R.string.settings)) }
        }

        ClockCard(s, vm, nav)
        PaycheckCard(
            s,
            onOpen = { pc ->
                val single = pc.lines.singleOrNull()?.slipId
                if (pc.complete && single != null) nav.navigate(Routes.payslipCheck(single))
                else { vm.showPayMonth(pc.month); nav.navigateTab("pay") }
            },
            onScan = { nav.navigate("import") },
        )
        MonthCard(s) { nav.navigateTab("pay") }
        CashflowCard(s)
        UpcomingCard(s, onToggle = vm::togglePaid, onAll = { nav.navigateTab("payments") }, onOpen = { nav.navigate(Routes.payment(it.payment.id)) })
        Insights(s, nav, onFillIn = { m -> vm.showShiftsMonth(m); nav.navigateTab("shifts") })
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun ClockCard(s: HomeState, vm: HomeViewModel, nav: NavController) {
    val jobs = s.report.jobs.filter { !it.archived }
    if (jobs.isEmpty()) {
        SectionCard(title = stringResource(R.string.no_jobs_title)) {
            Text(stringResource(R.string.no_jobs_body), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(12.dp))
            Button(onClick = { nav.navigate(Routes.job()) }) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.add_job)) }
        }
        return
    }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(s.running.isNotEmpty()) {
        while (s.running.isNotEmpty()) { now = System.currentTimeMillis(); delay(1_000) }
    }
    val runningByJob = s.running.associateBy { it.jobId }
    SectionCard(containerColor = if (s.running.isNotEmpty()) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest) {
        s.running.forEach { shift ->
            val job = s.report.jobById[shift.jobId]
            val sec = (now - shift.startMillis) / 1000
            Row(verticalAlignment = Alignment.CenterVertically) {
                ColorDot(jobColor(job?.colorIndex ?: 0))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.on_shift_at, job?.name ?: ""), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                s.report.shiftResults[shift.id]?.let { r ->
                    if (job?.payType == PayType.HOURLY) Text(formatMoney(r.pay), style = MaterialTheme.typography.titleSmall.merge(Money))
                }
            }
            Text(
                "%d:%02d:%02d".format(sec / 3600, (sec % 3600) / 60, sec % 60),
                style = MaterialTheme.typography.displaySmall.merge(Money),
                modifier = Modifier.padding(vertical = 4.dp),
            )
            s.report.shiftResults[shift.id]?.let { r ->
                if (r.grid.overtime > 0) Text(stringResource(R.string.in_overtime), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                if (r.grid.restMinutes > 0) Text(stringResource(R.string.in_rest_rate), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.clockOut(shift.id) }, colors = ButtonDefaults.buttonColors()) {
                    Icon(Icons.Default.Stop, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.end_shift))
                }
                TextButton(onClick = { nav.navigate(Routes.shift(shift.id)) }) { Text(stringResource(R.string.edit)) }
            }
            Spacer(Modifier.height(8.dp))
        }
        val idle = jobs.filter { it.id !in runningByJob }
        if (idle.isNotEmpty()) {
            var selected by rememberSaveable { mutableStateOf(s.settings.primaryJobId.takeIf { id -> idle.any { it.id == id } } ?: idle.first().id) }
            if (idle.none { it.id == selected }) selected = idle.first().id
            if (s.running.isEmpty()) Text(stringResource(R.string.ready_to_work), style = MaterialTheme.typography.titleMedium)
            if (idle.size > 1) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                    idle.forEach { j ->
                        FilterChip(selected = selected == j.id, onClick = { selected = j.id }, label = { Text(j.name) },
                            leadingIcon = { ColorDot(jobColor(j.colorIndex)) })
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                val job = idle.first { it.id == selected }
                FilledTonalButton(onClick = { vm.clockIn(job.id) }) {
                    Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(6.dp))
                    Text(if (idle.size > 1 || s.running.isNotEmpty()) stringResource(R.string.start_shift_at, job.name) else stringResource(R.string.start_shift))
                }
                TextButton(onClick = { nav.navigate(Routes.shift(jobId = job.id)) }) { Text(stringResource(R.string.add_manually)) }
            }
        }
    }
}

/** Last month's paycheck: the app's estimate until the payslip is in, then the payslip's figure and the difference. */
@Composable
private fun PaycheckCard(s: HomeState, onOpen: (PaycheckInfo) -> Unit, onScan: () -> Unit) {
    val prev = s.prev ?: return
    val pc = prev.paycheck
    if (pc.lines.isEmpty()) return
    val today = LocalDate.now(IL_ZONE)
    val main = prev.jobById[s.settings.primaryJobId]?.takeIf { it.id in prev.results }
        ?: prev.results.keys.firstNotNullOfOrNull { prev.jobById[it] }
    SectionCard(title = stringResource(R.string.paycheck_title, formatMonthName(pc.month)), onClick = { onOpen(pc) }) {
        main?.let { job ->
            val date = Payday.dateFor(job, pc.month)
            Text(
                if (date.isAfter(today)) stringResource(R.string.paycheck_on, formatDayShort(date)) else stringResource(R.string.paycheck_was, formatDayShort(date)),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
        }
        if (pc.complete) {
            BigNumber(stringResource(R.string.paycheck_actual), formatMoney(pc.actualTotal))
            Spacer(Modifier.height(8.dp))
            StatRow(stringResource(R.string.app_estimate), formatMoney(pc.estimateTotal))
            StatRow(stringResource(R.string.difference), signedMoney(pc.difference), valueColor = diffColor(pc.difference))
        } else {
            BigNumber(stringResource(R.string.paycheck_estimate), formatMoney(pc.actualTotal))
        }
        if (pc.lines.size > 1) {
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            pc.lines.forEach { line ->
                val job = prev.jobById[line.jobId]
                StatRow(
                    (job?.name ?: "") + " · " + stringResource(if (line.fromPayslip) R.string.from_payslip_short else R.string.estimate_short),
                    formatMoney(line.amount),
                )
            }
        }
        if (pc.complete) {
            Spacer(Modifier.height(6.dp))
            AssistChip(
                onClick = { onOpen(pc) },
                label = { Text(if (pc.issues > 0) stringResource(R.string.payslip_issues, pc.issues) else stringResource(R.string.payslip_ok)) },
                leadingIcon = {
                    Icon(
                        if (pc.issues > 0) Icons.Default.WarningAmber else Icons.Default.CheckCircle, null,
                        tint = if (pc.issues > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    )
                },
            )
        } else {
            Text(
                stringResource(R.string.waiting_payslip), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp),
            )
            FilledTonalButton(onClick = onScan, modifier = Modifier.padding(top = 8.dp)) {
                Icon(Icons.Default.DocumentScanner, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.scan_payslip))
            }
        }
    }
}

@Composable
private fun MonthCard(s: HomeState, onClick: () -> Unit) {
    val c = s.report.combined
    val minutes = s.report.results.values.sumOf { it.workedMinutes }
    val shifts = s.report.results.values.sumOf { r -> r.shifts.count { it.kind == com.mazan.app.domain.ShiftKind.WORK } }
    SectionCard(title = stringResource(R.string.this_month), onClick = onClick) {
        BigNumber(stringResource(R.string.net_estimate), formatMoney(c.net), sub = stringResource(R.string.gross_x, formatMoney(c.gross)))
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MiniStat(stringResource(R.string.hours), formatHm(minutes), Modifier.weight(1f))
            MiniStat(stringResource(R.string.shifts), shifts.toString(), Modifier.weight(1f))
            MiniStat(stringResource(R.string.overtime), formatHm(s.report.results.values.sumOf { it.grid.overtime }), Modifier.weight(1f))
        }
        if (c.tips > 0) StatRow(stringResource(R.string.tips), formatMoney(c.tips))
        if (s.report.advancesTotal + s.report.voluntaryTotal > 0) {
            if (s.report.advancesTotal > 0) StatRow(stringResource(R.string.advances), formatMoney(-(s.report.advancesTotal)))
            if (s.report.mealsTotal > 0) StatRow(stringResource(R.string.meals), formatMoney(-(s.report.mealsTotal)))
            if (s.report.otherDeductionsTotal > 0) StatRow(stringResource(R.string.other_deductions), formatMoney(-(s.report.otherDeductionsTotal)))
            StatRow(stringResource(R.string.net_to_pay), formatMoney(s.report.netToPay), strong = true)
        }
    }
}

@Composable
private fun CashflowCard(s: HomeState) {
    val bills = s.monthDues.filter { !it.payment.isIncome }
    val otherIncome = s.monthDues.filter { it.payment.isIncome }.sumOf { it.effectiveAmount }
    if (bills.isEmpty() && otherIncome == 0.0) return
    val billsTotal = bills.sumOf { it.effectiveAmount }
    val paid = bills.filter { it.paid }.sumOf { it.effectiveAmount }
    // The money that actually arrives this month: last month's paycheck for jobs paid on the following month.
    val (fromPrev, fromCur) = Payday.incomeIn(s.prev, s.report)
    val income = fromPrev + fromCur + otherIncome
    val left = income - billsTotal
    SectionCard(title = stringResource(R.string.cashflow_month)) {
        StatRow(stringResource(R.string.expected_income), formatMoney(income))
        if (fromPrev > 0) StatRow(
            stringResource(R.string.salary_of, formatMonthName(s.report.month.minusMonths(1))), formatMoney(fromPrev),
            modifier = Modifier.padding(start = 12.dp),
        )
        StatRow(stringResource(R.string.bills_and_dues), formatMoney(-(billsTotal)))
        StatRow(
            stringResource(R.string.left_after_bills), formatMoney(left), strong = true,
            valueColor = if (left < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        )
        if (billsTotal > 0) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(progress = { (paid / billsTotal).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            Text(stringResource(R.string.paid_of, formatMoney(paid), formatMoney(billsTotal)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
private fun UpcomingCard(s: HomeState, onToggle: (DueItem) -> Unit, onAll: () -> Unit, onOpen: (DueItem) -> Unit) {
    val items = s.upcoming.filter { !it.payment.isIncome }.take(6)
    SectionCard(title = stringResource(R.string.upcoming_payments), action = { TextButton(onClick = onAll) { Text(stringResource(R.string.see_all)) } }) {
        if (items.isEmpty()) {
            Text(stringResource(R.string.no_upcoming), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val today = LocalDate.now(IL_ZONE)
        items.forEach { item ->
            DueRow(item, today, onToggle, onOpen)
        }
    }
}

@Composable
fun DueRow(item: DueItem, today: LocalDate, onToggle: (DueItem) -> Unit, onOpen: (DueItem) -> Unit) {
    val days = ChronoUnit.DAYS.between(today, item.date)
    val whenText = when {
        days < 0 -> stringResource(R.string.overdue)
        days == 0L -> stringResource(R.string.today)
        days == 1L -> stringResource(R.string.tomorrow)
        else -> formatDayShort(item.date)
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Checkbox(checked = item.paid, onCheckedChange = { onToggle(item) })
        Column(Modifier.weight(1f).padding(vertical = 2.dp)) {
            Text(item.payment.title, style = MaterialTheme.typography.bodyLarge, fontWeight = if (item.paid) FontWeight.Normal else FontWeight.Medium)
            val chequeText = when {
                !item.cheque.isNullOrEmpty() -> " · " + stringResource(R.string.cheque_no, item.cheque)
                item.needsCheque -> " · " + stringResource(R.string.cheque_missing)
                else -> ""
            }
            Text(
                whenText + (if (item.payment.autoPay) " · " + stringResource(R.string.auto_pay_short) else "") + chequeText,
                style = MaterialTheme.typography.bodySmall,
                color = if ((days < 0 && !item.paid) || (item.needsCheque && !item.paid)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = { onOpen(item) }) {
            Text(
                (if (item.payment.isIncome) "+" else "") + formatMoney(item.effectiveAmount),
                style = MaterialTheme.typography.titleSmall.merge(Money),
                color = if (item.paid) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun Insights(s: HomeState, nav: NavController, onFillIn: (YearMonth) -> Unit) {
    val r = s.report
    val today = LocalDate.now(IL_ZONE)
    val items = mutableListOf<@Composable () -> Unit>()

    // Workdays with no hours: this month, and last month early in the month (before its payslip).
    for (m in listOfNotNull(s.prev.takeIf { today.dayOfMonth <= 12 }, r)) {
        val n = com.mazan.app.data.WorkDays.missing(com.mazan.app.data.WorkDays.monthDays(m, s.dayOffs, s.firstRecords, 0L, today)).size
        if (n > 0) items += {
            Banner(
                stringResource(R.string.insight_missing, n.toString(), formatMonthName(m.month)), BannerKind.WARNING,
                action = { TextButton(onClick = { onFillIn(m.month) }) { Text(stringResource(R.string.fill_in)) } },
            )
        }
    }

    r.results.values.filter { it.belowMinimumWage }.forEach { res ->
        val job = r.jobById[res.jobId]
        items += { Banner(stringResource(R.string.insight_min_wage, job?.name ?: "", formatMoney(r.law.minimumWageHourly, true)), BannerKind.WARNING) }
    }
    r.results.values.forEach { res ->
        val job = r.jobById[res.jobId] ?: return@forEach
        if (job.payType == PayType.GLOBAL && res.actualOvertimeHours > job.globalOvertimeHours + 0.01 && job.globalOvertimeHours > 0) {
            items += {
                Banner(
                    stringResource(R.string.insight_global_ot, job.name, com.mazan.app.ui.formatNumber(res.actualOvertimeHours, 1), com.mazan.app.ui.formatNumber(job.globalOvertimeHours, 1), formatMoney(res.actualOvertimeValue), formatMoney(job.globalOvertimePay)),
                    BannerKind.WARNING,
                )
            }
        }
    }
    if (r.combined.jobs.size > 1 && r.combined.taxOverpaid > 50) {
        items += { Banner(stringResource(R.string.insight_tax_overpaid, formatMoney(r.combined.taxOverpaid)), BannerKind.INFO, title = stringResource(R.string.insight_tax_title)) }
    }
    s.payments.filter { !it.archived }.forEach { p ->
        val left = com.mazan.app.data.Cheques.left(p, today) ?: return@forEach
        if (left <= 2) items += {
            Banner(
                stringResource(R.string.cheques_left_body), BannerKind.WARNING,
                title = if (left == 0) stringResource(R.string.cheques_out, p.title) else if (left == 1) stringResource(R.string.cheque_left_one, p.title) else stringResource(R.string.cheques_left, left.toString(), p.title),
                action = { TextButton(onClick = { nav.navigate(Routes.payment(p.id)) }) { Text(stringResource(R.string.new_cheques)) } },
            )
        }
    }
    r.holidays.firstOrNull { !it.date.isBefore(today) }?.let { h ->
        val days = ChronoUnit.DAYS.between(today, h.date)
        items += { Banner(stringResource(R.string.insight_holiday, h.type.label(), days), BannerKind.INFO) }
    }
    // Payday countdown for the main job.
    s.report.jobs.firstOrNull { it.id == s.settings.primaryJobId && !it.archived }?.let { job -> paydayItem(job, today)?.let { items += it } }
        ?: s.report.jobs.firstOrNull { !it.archived }?.let { job -> paydayItem(job, today)?.let { items += it } }

    if (items.isEmpty()) return
    SectionCard(title = stringResource(R.string.insights)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { items.forEach { it() } }
    }
}

private fun paydayItem(job: JobEntity, today: LocalDate): (@Composable () -> Unit)? {
    if (job.paydayOfMonth !in 1..31) return null
    var next = today.withDayOfMonth(minOf(job.paydayOfMonth, today.lengthOfMonth()))
    if (next.isBefore(today)) { val m = today.plusMonths(1); next = m.withDayOfMonth(minOf(job.paydayOfMonth, m.lengthOfMonth())) }
    val days = ChronoUnit.DAYS.between(today, next)
    return { Banner(if (days == 0L) stringResource(R.string.payday_today, job.name) else stringResource(R.string.payday_in, job.name, days), BannerKind.SUCCESS) }
}

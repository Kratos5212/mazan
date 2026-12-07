package com.mazan.app.ui.pay

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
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
import com.mazan.app.domain.CheckStatus
import com.mazan.app.domain.IL_ZONE
import com.mazan.app.domain.JobMonthResult
import com.mazan.app.domain.PayType
import com.mazan.app.domain.PayslipCheck
import com.mazan.app.ui.Routes
import com.mazan.app.ui.components.Banner
import com.mazan.app.ui.components.BannerKind
import com.mazan.app.ui.components.BigNumber
import com.mazan.app.ui.components.ColorDot
import com.mazan.app.ui.components.MonthSwitcher
import com.mazan.app.ui.components.SectionCard
import com.mazan.app.ui.components.StatRow
import com.mazan.app.ui.components.appViewModel
import com.mazan.app.ui.components.signedMoney
import com.mazan.app.ui.formatHm
import com.mazan.app.ui.formatMoney
import com.mazan.app.ui.formatMonth
import com.mazan.app.ui.formatNumber
import com.mazan.app.ui.theme.jobColor
import com.mazan.app.ui.ticker
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import androidx.compose.foundation.clickable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clip
import com.mazan.app.data.AdvanceEntity
import com.mazan.app.data.AdvanceSource
import com.mazan.app.data.MealsSource
import com.mazan.app.ui.components.ConfirmDialog
import com.mazan.app.ui.components.DateField
import com.mazan.app.ui.components.NumberField
import com.mazan.app.ui.components.TextInput
import com.mazan.app.ui.formatDate
import com.mazan.app.ui.parseDouble
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalCoroutinesApi::class)
class PayViewModel(private val c: AppContainer) : ViewModel() {
    val month = MutableStateFlow(YearMonth.now(IL_ZONE))
    val report: StateFlow<MonthReport?> = month.flatMapLatest { c.repository.monthReport(it, ticker(60_000)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val payslips = c.repository.payslips.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Net income for the 6 months ending at the selected month (for the chart). */
    val history: StateFlow<List<Pair<YearMonth, Double>>> = combine(month, c.repository.jobs, c.repository.settings) { m, _, _ -> m }
        .mapLatest { m -> (5 downTo 0).map { m.minusMonths(it.toLong()) }.map { it to c.repository.reportFor(it).combined.net } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        // Opened from Home's paycheck card: show that month.
        viewModelScope.launch { c.payMonth.collect { m -> if (m != null) { month.value = m; c.payMonth.value = null } } }
    }

    fun saveAdvance(a: AdvanceEntity) = viewModelScope.launch { c.repository.saveAdvance(a) }
    fun deleteAdvance(a: AdvanceEntity) = viewModelScope.launch { c.repository.deleteAdvance(a) }
}

@Composable
fun PayScreen(nav: NavController) {
    val vm = appViewModel { PayViewModel(it) }
    val month by vm.month.collectAsStateWithLifecycle()
    val report by vm.report.collectAsStateWithLifecycle()
    val payslips by vm.payslips.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<AdvanceEntity?>(null) }
    editing?.let { a ->
        AdvanceDialog(
            a, onDismiss = { editing = null },
            onSave = { vm.saveAdvance(it); editing = null },
            onDelete = if (a.id != 0L) ({ vm.deleteAdvance(a); editing = null }) else null,
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.tab_pay)) },
                actions = { IconButton(onClick = { nav.navigate("import") }) { Icon(Icons.Default.DocumentScanner, stringResource(R.string.scan_payslip)) } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        val r = report
        LazyColumn(
            Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { MonthSwitcher(month, { vm.month.value = it }) }
            if (r == null) return@LazyColumn
            item { TotalsCard(r) }
            if (history.count { it.second > 0 } >= 2) item { HistoryChart(history, month) }
            if (r.combined.jobs.size > 1 && r.combined.taxOverpaid > 50) item {
                Banner(stringResource(R.string.insight_tax_overpaid, formatMoney(r.combined.taxOverpaid)), BannerKind.INFO, title = stringResource(R.string.insight_tax_title))
            }
            if (r.results.isEmpty()) item {
                Text(stringResource(R.string.no_pay_data), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp))
            }
            r.results.values.forEach { res ->
                val job = r.jobById[res.jobId] ?: return@forEach
                item(key = "job${job.id}") {
                    JobBreakdown(job, res, r, r.results.size == 1, onAdvance = { a ->
                        editing = a ?: AdvanceEntity(jobId = job.id, epochDay = defaultAdvanceDay(month).toEpochDay(), amount = 0.0)
                    })
                }
            }
            val monthSlips = r.slips.values.toList()
            if (monthSlips.isNotEmpty()) item(key = "estVsSlip") {
                EstimateVsPayslipCard(r, monthSlips, onCheck = { nav.navigate(Routes.payslipCheck(it.id)) })
            }
            item {
                PayslipsSection(
                    r, payslips.filter { it.year == month.year && it.month == month.monthValue },
                    onAdd = { nav.navigate(Routes.payslip(jobId = r.results.keys.firstOrNull() ?: 0, month = month.toString())) },
                    onScan = { nav.navigate("import") },
                    onOpen = { nav.navigate(Routes.payslipCheck(it.id)) },
                )
            }
            item {
                Text(stringResource(R.string.disclaimer), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
            }
        }
    }
}

@Composable
private fun TotalsCard(r: MonthReport) {
    val c = r.combined
    val deductions = c.jobs.sumOf { it.deductions }
    SectionCard {
        BigNumber(stringResource(R.string.net_estimate), formatMoney(c.net))
        Spacer(Modifier.height(8.dp))
        StatRow(stringResource(R.string.gross), formatMoney(c.gross))
        StatRow(stringResource(R.string.deductions), formatMoney(-(deductions)))
        if (c.tips > 0) StatRow(stringResource(R.string.tips_cash), formatMoney(c.tips))
        if (r.advancesTotal > 0) StatRow(stringResource(R.string.advances), formatMoney(-(r.advancesTotal)))
        if (r.mealsTotal > 0) StatRow(stringResource(R.string.meals), formatMoney(-(r.mealsTotal)))
        if (r.otherDeductionsTotal > 0) StatRow(stringResource(R.string.other_deductions), formatMoney(-(r.otherDeductionsTotal)))
        if (r.advancesTotal + r.voluntaryTotal > 0) {
            StatRow(stringResource(R.string.net_to_pay), formatMoney(r.netToPay), strong = true, valueColor = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun JobBreakdown(job: JobEntity, res: JobMonthResult, r: MonthReport, startExpanded: Boolean, onAdvance: (AdvanceEntity?) -> Unit) {
    var expanded by rememberSaveable(job.id) { mutableStateOf(startExpanded) }
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ColorDot(jobColor(job.colorIndex), size = 12)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(job.name, style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.days_hours, res.workDays, formatHm(res.workedMinutes)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(formatMoney(res.net), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.net), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { expanded = !expanded }) { Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null) }
        }
        if (!expanded) return@SectionCard
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Text(stringResource(R.string.hours_by_rate), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        res.grid.byPercent().filter { it.value > 0 }.forEach { (pct, min) ->
            val rate = res.hourlyValue * pct / 100
            StatRow("$pct%", formatHm(min), sub = if (job.payType == PayType.HOURLY) formatMoney(rate, true) + " / " + stringResource(R.string.hour) else null)
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Text(stringResource(R.string.earnings), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        StatRow(stringResource(if (job.payType == PayType.HOURLY) R.string.regular_hours_pay else R.string.base_salary), formatMoney(res.regularPay))
        if (res.overtimePay > 0) StatRow(stringResource(if (job.payType == PayType.GLOBAL) R.string.global_ot_pay else R.string.overtime_pay), formatMoney(res.overtimePay))
        if (res.restPremium > 0) StatRow(stringResource(R.string.rest_premium), formatMoney(res.restPremium))
        if (res.nightPay > 0) StatRow(stringResource(R.string.night_bonus), formatMoney(res.nightPay))
        if (res.leavePay > 0) StatRow(stringResource(R.string.paid_leave), formatMoney(res.leavePay))
        if (res.sickDeduction > 0) StatRow(stringResource(R.string.sick_deduction), formatMoney(-(res.sickDeduction)))
        if (res.bonuses > 0) StatRow(
            stringResource(R.string.bonuses) + if (job.id in r.payslipBonus) " · " + stringResource(R.string.adv_from_payslip) else "",
            formatMoney(res.bonuses),
        )
        if (res.travel > 0) StatRow(stringResource(R.string.travel), formatMoney(res.travel))
        StatRow(stringResource(R.string.gross), formatMoney(res.gross), strong = true)
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Text(stringResource(R.string.deductions), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        StatRow(stringResource(R.string.income_tax), formatMoney(-(res.incomeTax)))
        StatRow(stringResource(R.string.national_insurance), formatMoney(-(res.nationalInsurance)))
        StatRow(stringResource(R.string.health_tax), formatMoney(-(res.healthTax)))
        if (res.pensionEmployee > 0) StatRow(stringResource(R.string.pension_employee), formatMoney(-(res.pensionEmployee)))
        if (res.studyFundEmployee > 0) StatRow(stringResource(R.string.study_fund_employee), formatMoney(-(res.studyFundEmployee)))
        StatRow(stringResource(R.string.net_salary), formatMoney(res.net), strong = true, valueColor = MaterialTheme.colorScheme.primary)
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        val info = r.advanceOf(job.id)
        val sourceLabel = when (info.source) {
            AdvanceSource.PAYSLIP -> " · " + stringResource(R.string.adv_from_payslip)
            AdvanceSource.FIXED -> " · " + stringResource(R.string.adv_fixed)
            else -> ""
        }
        Text(stringResource(R.string.advances) + sourceLabel, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        val jobAdvances = r.advances.filter { it.jobId == job.id }
        jobAdvances.forEach { a ->
            StatRow(
                formatDate(a.date), formatMoney(-(a.amount)), sub = a.note.ifBlank { null },
                modifier = Modifier.clip(MaterialTheme.shapes.small).clickable { onAdvance(a) },
            )
        }
        if (info.source == AdvanceSource.PAYSLIP || info.source == AdvanceSource.FIXED) {
            StatRow(stringResource(R.string.advances) + sourceLabel, formatMoney(-(info.amount)))
        }
        if (info.source == AdvanceSource.PAYSLIP && info.recorded > 0 && kotlin.math.abs(info.recorded - info.amount) > 1) {
            Text(
                stringResource(R.string.adv_recorded_differs, formatMoney(info.recorded), formatMoney(info.amount)),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val vol = r.voluntaryOf(job.id)
        if (vol != null && vol.meals > 0) {
            val src = " · " + stringResource(if (vol.mealsSource == MealsSource.PAYSLIP) R.string.adv_from_payslip else R.string.meals_estimate)
            StatRow(stringResource(R.string.meals) + src, formatMoney(-(vol.meals)))
        }
        if (vol != null && vol.other > 0) StatRow(stringResource(R.string.other_deductions), formatMoney(-(vol.other)))
        val voluntary = vol?.total ?: 0.0
        if (info.amount + voluntary > 0) {
            StatRow(stringResource(R.string.net_to_pay), formatMoney(res.net - info.amount - voluntary), strong = true)
        }
        TextButton(onClick = { onAdvance(null) }) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.add_advance)) }
        if (res.employerPension > 0) {
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            StatRow(stringResource(R.string.employer_contrib), formatMoney(res.employerPension + res.employerSeverance),
                sub = stringResource(R.string.employer_contrib_sub, formatNumber(r.law.employerPensionPct), formatNumber(r.law.employerSeverancePct)))
        }
        if (job.payType == PayType.GLOBAL) {
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            StatRow(stringResource(R.string.actual_ot), stringResource(R.string.hours_x, formatNumber(res.actualOvertimeHours, 1)),
                sub = stringResource(R.string.actual_ot_sub, formatMoney(res.actualOvertimeValue), formatNumber(job.globalOvertimeHours, 1)))
        }
    }
}

/** Per payslip: gross, net salary and net to pay, the app's figure next to the payslip's, with the difference. */
@Composable
private fun EstimateVsPayslipCard(r: MonthReport, slips: List<PayslipEntity>, onCheck: (PayslipEntity) -> Unit) {
    SectionCard(title = stringResource(R.string.est_vs_slip)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
            Text("", Modifier.weight(1.2f))
            Text(stringResource(R.string.app_estimate), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.on_payslip), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        slips.forEachIndexed { i, p ->
            if (slips.size > 1) {
                if (i > 0) HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                    ColorDot(jobColor(r.jobById[p.jobId]?.colorIndex ?: 0))
                    Spacer(Modifier.width(8.dp))
                    Text(r.jobById[p.jobId]?.name ?: "", style = MaterialTheme.typography.titleSmall)
                }
            }
            val items = r.checkPayslip(p).associateBy { it.field }
            listOf(CheckField.GROSS to R.string.gross, CheckField.NET_SALARY to R.string.net_salary, CheckField.NET to R.string.net_to_pay)
                .forEach { (field, label) -> items[field]?.let { EstRow(stringResource(label), it) } }
            if (slips.size > 1) TextButton(onClick = { onCheck(p) }) { Text(stringResource(R.string.full_check)) }
        }
        if (slips.size == 1) TextButton(onClick = { onCheck(slips.first()) }, modifier = Modifier.padding(top = 4.dp)) { Text(stringResource(R.string.full_check)) }
    }
}

@Composable
private fun EstRow(label: String, item: com.mazan.app.domain.CheckItem) {
    val app = item.expected
    val slip = item.actual
    val d = item.diff
    // Same colors as the payslip check table.
    val color = when (item.status) {
        CheckStatus.OK -> MaterialTheme.colorScheme.primary
        CheckStatus.AGAINST_YOU -> MaterialTheme.colorScheme.error
        CheckStatus.IN_YOUR_FAVOR -> MaterialTheme.colorScheme.tertiary
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
        Text(label, Modifier.weight(1.2f), style = MaterialTheme.typography.bodyMedium)
        Text(formatMoney(app), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Column(Modifier.weight(1f)) {
            Text(formatMoney(slip), style = MaterialTheme.typography.bodyMedium.merge(com.mazan.app.ui.theme.Money))
            Text(signedMoney(d), style = MaterialTheme.typography.labelSmall, color = color)
        }
    }
}

@Composable
private fun HistoryChart(history: List<Pair<YearMonth, Double>>, selected: YearMonth) {
    val max = (history.maxOfOrNull { it.second } ?: 0.0).coerceAtLeast(1.0)
    val primary = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    SectionCard(title = stringResource(R.string.net_6_months)) {
        Canvas(Modifier.fillMaxWidth().height(110.dp)) {
            val n = history.size
            val slot = size.width / n
            val barW = slot * 0.5f
            history.forEachIndexed { i, (m, v) ->
                val idx = if (rtl) n - 1 - i else i
                val h = (v / max).toFloat() * (size.height - 4f)
                drawRoundRect(
                    color = if (m == selected) primary else muted,
                    topLeft = Offset(idx * slot + (slot - barW) / 2, size.height - h),
                    size = Size(barW, h.coerceAtLeast(2f)),
                    cornerRadius = CornerRadius(8f, 8f),
                )
            }
        }
        Row(Modifier.fillMaxWidth()) {
            history.forEach { (m, v) ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(formatMonth(m).take(3), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(if (v >= 1000) formatNumber(v / 1000, 1) + "K" else formatNumber(v, 0), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun PayslipsSection(r: MonthReport, slips: List<PayslipEntity>, onAdd: () -> Unit, onScan: () -> Unit, onOpen: (PayslipEntity) -> Unit) {
    SectionCard(title = stringResource(R.string.payslips)) {
        if (slips.isEmpty()) Text(stringResource(R.string.payslips_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        slips.forEach { p ->
            val res = r.results[p.jobId]
            val job = r.jobById[p.jobId]
            val issues = r.checkPayslip(p).count { c -> c.status == CheckStatus.AGAINST_YOU }
            SectionCard(onClick = { onOpen(p) }, containerColor = MaterialTheme.colorScheme.surfaceContainer, contentPadding = PaddingValues(12.dp), modifier = Modifier.padding(top = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (issues == 0) Icons.Default.CheckCircle else Icons.Default.WarningAmber, null,
                        tint = if (issues == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(job?.name ?: "", style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (issues == 0) stringResource(R.string.payslip_ok) else stringResource(R.string.payslip_issues, issues),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    p.net?.let { Text(formatMoney(it), style = MaterialTheme.typography.titleSmall) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 12.dp)) {
            OutlinedButton(onClick = onScan) { Icon(Icons.Default.DocumentScanner, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.scan_payslip)) }
            OutlinedButton(onClick = onAdd, enabled = r.jobs.isNotEmpty()) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.enter_manually)) }
        }
    }
}

private fun defaultAdvanceDay(month: YearMonth): LocalDate {
    val today = LocalDate.now(IL_ZONE)
    return if (YearMonth.from(today) == month) today else month.atDay(15)
}

@Composable
private fun AdvanceDialog(a: AdvanceEntity, onDismiss: () -> Unit, onSave: (AdvanceEntity) -> Unit, onDelete: (() -> Unit)?) {
    var amount by remember { mutableStateOf(if (a.amount > 0) formatNumber(a.amount).replace(",", "") else "") }
    var date by remember { mutableStateOf(a.date) }
    var note by remember { mutableStateOf(a.note) }
    var confirm by remember { mutableStateOf(false) }
    val value = parseDouble(amount)
    if (confirm && onDelete != null) {
        ConfirmDialog(stringResource(R.string.delete_advance_q), formatMoney(a.amount), stringResource(R.string.delete), onDelete, { confirm = false })
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (a.id == 0L) R.string.add_advance else R.string.advance)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.advance_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                NumberField(amount, { amount = it }, stringResource(R.string.amount), prefix = "₪")
                DateField(stringResource(R.string.date), date, { date = it })
                TextInput(note, { note = it }, stringResource(R.string.note))
            }
        },
        confirmButton = {
            TextButton(enabled = value != null && value > 0, onClick = { onSave(a.copy(amount = value ?: 0.0, epochDay = date.toEpochDay(), note = note.trim())) }) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = { confirm = true }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}

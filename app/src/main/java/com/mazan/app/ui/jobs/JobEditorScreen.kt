package com.mazan.app.ui.jobs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mazan.app.AppContainer
import com.mazan.app.R
import com.mazan.app.data.JobEntity
import com.mazan.app.domain.LawParams
import com.mazan.app.domain.PayType
import com.mazan.app.domain.TaxMode
import com.mazan.app.domain.WorkWeek
import com.mazan.app.ui.Providers
import com.mazan.app.ui.cleanString
import com.mazan.app.ui.components.BackTopBar
import com.mazan.app.ui.components.Banner
import com.mazan.app.ui.components.BannerKind
import com.mazan.app.ui.components.ConfirmDialog
import com.mazan.app.ui.components.DateField
import com.mazan.app.ui.components.Expandable
import com.mazan.app.ui.components.NumberField
import com.mazan.app.ui.components.SectionHeader
import com.mazan.app.ui.components.Segmented
import com.mazan.app.ui.components.SuggestField
import com.mazan.app.ui.components.SwitchRow
import com.mazan.app.ui.components.TextInput
import com.mazan.app.ui.components.appViewModel
import com.mazan.app.ui.formatMoney
import com.mazan.app.ui.formatNumber
import com.mazan.app.ui.label
import com.mazan.app.ui.parseDouble
import com.mazan.app.ui.theme.JobColors
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Editable form state for a job, shared by the job editor and onboarding. */
@Stable
class JobFormState(private val base: JobEntity) {
    var name by mutableStateOf(base.name)
    var employer by mutableStateOf(base.employer)
    var color by mutableStateOf(base.colorIndex)
    var payType by mutableStateOf(base.payType)
    var hourlyRate by mutableStateOf(base.hourlyRate.cleanString())
    var salary by mutableStateOf(base.monthlySalary.cleanString())
    var globalHours by mutableStateOf(base.globalOvertimeHours.cleanString())
    var globalPay by mutableStateOf(base.globalOvertimePay.cleanString())
    var jobScope by mutableStateOf(base.jobScopePct.cleanString())
    var fixedAdvance by mutableStateOf(base.fixedAdvance.cleanString())
    var monthlyBonus by mutableStateOf(base.monthlyBonus.cleanString())
    var travelMonthly by mutableStateOf(base.travelMonthly.cleanString())
    var mealPerShift by mutableStateOf(base.mealPerShift.cleanString())
    var mealMonthly by mutableStateOf(base.mealMonthly.cleanString())
    var workWeek by mutableStateOf(base.workWeek)
    /** null = from the work week (see [JobEntity.effectiveDaysOff]). */
    var daysOff by mutableStateOf(base.daysOff)
    val effectiveDaysOff: Set<Int> get() = daysOff?.toSet() ?: base.copy(workWeek = workWeek, daysOff = null).effectiveDaysOff
    var customDaily by mutableStateOf(base.customDailyHours?.cleanString() ?: "")
    var weeklyOt by mutableStateOf(base.weeklyOvertime)
    var restPay by mutableStateOf(base.restDayPay)
    var nightBonus by mutableStateOf(base.nightBonusPct.cleanString())
    var defaultBreak by mutableStateOf(if (base.defaultBreakMinutes > 0) base.defaultBreakMinutes.toString() else "")
    var travelPerDay by mutableStateOf(base.travelPerDay.cleanString())
    var travelCap by mutableStateOf(base.travelMonthlyCap.cleanString())
    var startDate by mutableStateOf(base.startDate)
    var pension by mutableStateOf(base.pensionEnabled)
    var pensionPct by mutableStateOf(base.pensionEmployeePct.cleanString())
    var pensionProvider by mutableStateOf(base.pensionProvider)
    var studyFund by mutableStateOf(base.studyFundEnabled)
    var studyFundPct by mutableStateOf(base.studyFundEmployeePct.cleanString())
    var studyFundProvider by mutableStateOf(base.studyFundProvider)
    var taxMode by mutableStateOf(base.taxMode)
    var secondaryRate by mutableStateOf(base.secondaryTaxRatePct.cleanString())
    var payday by mutableStateOf(base.paydayOfMonth.toString())
    var archived by mutableStateOf(base.archived)

    val isNew get() = base.id == 0L
    val valid get() = name.isNotBlank() && when (payType) {
        PayType.HOURLY -> (parseDouble(hourlyRate) ?: 0.0) > 0
        else -> (parseDouble(salary) ?: 0.0) > 0
    }

    fun toEntity() = base.copy(
        name = name.trim(), employer = employer.trim(), colorIndex = color, payType = payType,
        hourlyRate = parseDouble(hourlyRate) ?: 0.0, monthlySalary = parseDouble(salary) ?: 0.0,
        globalOvertimeHours = parseDouble(globalHours) ?: 0.0, globalOvertimePay = parseDouble(globalPay) ?: 0.0,
        workWeek = workWeek, daysOff = daysOff, customDailyHours = parseDouble(customDaily)?.takeIf { it > 0 },
        weeklyOvertime = weeklyOt, restDayPay = restPay, nightBonusPct = parseDouble(nightBonus) ?: 0.0,
        defaultBreakMinutes = defaultBreak.toIntOrNull() ?: 0,
        fixedAdvance = parseDouble(fixedAdvance)?.coerceAtLeast(0.0) ?: 0.0,
        monthlyBonus = parseDouble(monthlyBonus)?.coerceAtLeast(0.0) ?: 0.0,
        travelMonthly = parseDouble(travelMonthly)?.coerceAtLeast(0.0) ?: 0.0,
        mealPerShift = parseDouble(mealPerShift)?.coerceAtLeast(0.0) ?: 0.0,
        mealMonthly = parseDouble(mealMonthly)?.coerceAtLeast(0.0) ?: 0.0,
        jobScopePct = parseDouble(jobScope)?.takeIf { it > 0 }?.coerceAtMost(100.0) ?: 100.0,
        travelPerDay = parseDouble(travelPerDay) ?: 0.0, travelMonthlyCap = parseDouble(travelCap) ?: 0.0,
        startEpochDay = startDate.toEpochDay(), pensionEnabled = pension,
        pensionEmployeePct = parseDouble(pensionPct) ?: 6.0, pensionProvider = pensionProvider.trim(),
        studyFundEnabled = studyFund, studyFundEmployeePct = parseDouble(studyFundPct) ?: 2.5,
        studyFundProvider = studyFundProvider.trim(), taxMode = taxMode,
        secondaryTaxRatePct = parseDouble(secondaryRate) ?: 47.0,
        paydayOfMonth = payday.toIntOrNull()?.coerceIn(1, 31) ?: 9, archived = archived,
    )
}

@Composable
fun JobForm(f: JobFormState, law: LawParams, compact: Boolean = false) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TextInput(f.name, { f.name = it }, stringResource(R.string.job_name), supporting = stringResource(R.string.job_name_hint))
        if (!compact) TextInput(f.employer, { f.employer = it }, stringResource(R.string.employer))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 4.dp)) {
            JobColors.forEachIndexed { i, c ->
                Box(
                    Modifier.size(30.dp).clip(CircleShape).background(c).clickable { f.color = i }
                        .then(if (f.color == i) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier),
                )
            }
        }

        SectionHeader(stringResource(R.string.how_paid))
        Segmented(PayType.entries.map { it to it.label() }, f.payType, { f.payType = it })
        when (f.payType) {
            PayType.HOURLY -> {
                val rate = parseDouble(f.hourlyRate)
                NumberField(f.hourlyRate, { f.hourlyRate = it }, stringResource(R.string.hourly_rate), prefix = "₪",
                    supporting = stringResource(R.string.min_wage_hint, formatMoney(law.minimumWageHourly, true)))
                if (rate != null && rate > 0 && rate < law.minimumWageHourly) Banner(stringResource(R.string.below_min_wage), BannerKind.WARNING)
            }
            PayType.MONTHLY -> {
                NumberField(f.salary, { f.salary = it }, stringResource(R.string.monthly_salary_gross), prefix = "₪",
                    supporting = stringResource(R.string.monthly_hint))
                JobScopeField(f, law)
            }
            PayType.GLOBAL -> {
                NumberField(f.salary, { f.salary = it }, stringResource(R.string.base_salary), prefix = "₪")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NumberField(f.globalHours, { f.globalHours = it }, stringResource(R.string.global_ot_hours), Modifier.weight(1f))
                    NumberField(f.globalPay, { f.globalPay = it }, stringResource(R.string.global_ot_pay), Modifier.weight(1f), prefix = "₪")
                }
                JobScopeField(f, law)
                Text(stringResource(R.string.global_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        if (!compact) NumberField(f.fixedAdvance, { f.fixedAdvance = it }, stringResource(R.string.fixed_advance), prefix = "₪",
            supporting = stringResource(R.string.fixed_advance_hint))
        if (!compact) NumberField(f.monthlyBonus, { f.monthlyBonus = it }, stringResource(R.string.monthly_bonus), prefix = "₪",
            supporting = stringResource(R.string.monthly_bonus_hint))

        SectionHeader(stringResource(R.string.hours_and_overtime))
        Segmented(WorkWeek.entries.map { it to it.label() }, f.workWeek, { f.workWeek = it })
        DaysOffPicker(f)
        val lawDaily = if (f.workWeek == WorkWeek.FIVE) law.dailyHours5Day else law.dailyHours6Day
        NumberField(f.customDaily, { f.customDaily = it }, stringResource(R.string.daily_hours_custom),
            supporting = stringResource(R.string.daily_hours_hint, formatNumber(lawDaily), formatNumber(law.nightShiftHours)))
        SwitchRow(stringResource(R.string.weekly_ot), f.weeklyOt, { f.weeklyOt = it }, subtitle = stringResource(R.string.weekly_ot_hint, formatNumber(law.weeklyHours)))
        SwitchRow(stringResource(R.string.rest_day_pay), f.restPay, { f.restPay = it }, subtitle = stringResource(R.string.rest_day_pay_hint))
        if (!compact) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NumberField(f.nightBonus, { f.nightBonus = it }, stringResource(R.string.night_bonus), Modifier.weight(1f), suffix = "%")
                NumberField(f.defaultBreak, { f.defaultBreak = it }, stringResource(R.string.default_break), Modifier.weight(1f), suffix = stringResource(R.string.min_suffix), integer = true)
            }
        }

        SectionHeader(stringResource(R.string.travel))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NumberField(f.travelPerDay, { f.travelPerDay = it }, stringResource(R.string.travel_per_day), Modifier.weight(1f), prefix = "₪")
            NumberField(f.travelCap, { f.travelCap = it }, stringResource(R.string.travel_cap), Modifier.weight(1f), prefix = "₪")
        }
        Text(stringResource(R.string.travel_hint, formatMoney(law.travelDailyMax, true)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!compact) NumberField(f.travelMonthly, { f.travelMonthly = it }, stringResource(R.string.travel_monthly), prefix = "₪",
            supporting = stringResource(R.string.travel_monthly_hint))

        if (!compact) {
            SectionHeader(stringResource(R.string.meals_title))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NumberField(f.mealPerShift, { f.mealPerShift = it }, stringResource(R.string.meal_per_shift), Modifier.weight(1f), prefix = "₪")
                NumberField(f.mealMonthly, { f.mealMonthly = it }, stringResource(R.string.meal_monthly), Modifier.weight(1f), prefix = "₪")
            }
            Text(stringResource(R.string.meals_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        SectionHeader(stringResource(R.string.pension_and_funds))
        SwitchRow(stringResource(R.string.pension), f.pension, { f.pension = it }, subtitle = stringResource(R.string.pension_hint))
        Expandable(f.pension) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NumberField(f.pensionPct, { f.pensionPct = it }, stringResource(R.string.employee_pct), Modifier.weight(0.6f), suffix = "%")
                SuggestField(stringResource(R.string.fund_provider), f.pensionProvider, { f.pensionProvider = it }, Providers.funds, Modifier.weight(1f))
            }
        }
        SwitchRow(stringResource(R.string.study_fund), f.studyFund, { f.studyFund = it })
        Expandable(f.studyFund) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NumberField(f.studyFundPct, { f.studyFundPct = it }, stringResource(R.string.employee_pct), Modifier.weight(0.6f), suffix = "%")
                SuggestField(stringResource(R.string.fund_provider), f.studyFundProvider, { f.studyFundProvider = it }, Providers.funds, Modifier.weight(1f))
            }
        }

        SectionHeader(stringResource(R.string.income_tax))
        Segmented(TaxMode.entries.map { it to it.label() }, f.taxMode, { f.taxMode = it })
        if (f.taxMode == TaxMode.SECONDARY) {
            NumberField(f.secondaryRate, { f.secondaryRate = it }, stringResource(R.string.secondary_rate), suffix = "%", supporting = stringResource(R.string.secondary_hint))
        } else {
            Text(stringResource(R.string.primary_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        SectionHeader(stringResource(R.string.more))
        DateField(stringResource(R.string.start_date), f.startDate, { f.startDate = it })
        NumberField(f.payday, { f.payday = it }, stringResource(R.string.payday), integer = true, supporting = stringResource(R.string.payday_hint))
    }
}

class JobEditorViewModel(private val c: AppContainer) : ViewModel() {
    suspend fun load(id: Long) = c.repository.job(id)
    suspend fun settings() = c.settings.current()
    fun save(j: JobEntity, done: () -> Unit) = viewModelScope.launch {
        val id = c.repository.saveJob(j)
        val s = c.settings.current()
        if (s.primaryJobId == 0L) c.settings.update { it.copy(primaryJobId = id) }
        done()
    }
    fun delete(j: JobEntity, done: () -> Unit) = viewModelScope.launch { c.repository.deleteJob(j); done() }
}

@Composable
fun JobEditorScreen(id: Long, onDone: () -> Unit) {
    val vm = appViewModel(key = "job$id") { JobEditorViewModel(it) }
    var form by remember { mutableStateOf<JobFormState?>(null) }
    var law by remember { mutableStateOf(LawParams.forYear(LocalDate.now().year)) }
    var original by remember { mutableStateOf<JobEntity?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(id) {
        law = vm.settings().law(LocalDate.now().year)
        val j = if (id != 0L) vm.load(id) else null
        original = j
        form = JobFormState(j ?: JobEntity(name = "", colorIndex = (0..7).random()))
    }
    val f = form ?: return
    Scaffold(
        topBar = {
            BackTopBar(stringResource(if (f.isNew) R.string.new_job else R.string.edit_job), onDone) {
                if (original != null) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, stringResource(R.string.delete)) }
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
            JobForm(f, law)
            if (!f.isNew) SwitchRow(stringResource(R.string.archive_job), f.archived, { f.archived = it }, subtitle = stringResource(R.string.archive_hint))
            Spacer(Modifier.height(16.dp))
            Button(onClick = { vm.save(f.toEntity(), onDone) }, enabled = f.valid, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.save)) }
            Spacer(Modifier.height(24.dp))
        }
    }
    if (confirmDelete) ConfirmDialog(
        stringResource(R.string.delete_job_q), stringResource(R.string.delete_job_text), stringResource(R.string.delete),
        onConfirm = { original?.let { vm.delete(it, onDone) } }, onDismiss = { confirmDelete = false },
    )
}

@Composable
private fun JobScopeField(f: JobFormState, law: LawParams) {
    NumberField(f.jobScope, { f.jobScope = it }, stringResource(R.string.job_scope), suffix = "%",
        supporting = stringResource(R.string.job_scope_hint, formatNumber(law.monthlyHoursDivisor)))
    val salary = parseDouble(f.salary) ?: 0.0
    val scope = (parseDouble(f.jobScope)?.takeIf { it > 0 } ?: 100.0).coerceAtMost(100.0) / 100.0
    val hv = if (law.monthlyHoursDivisor > 0) salary / (law.monthlyHoursDivisor * scope) else 0.0
    if (salary > 0 && hv < law.minimumWageHourly - 0.005) Banner(stringResource(R.string.below_min_wage), BannerKind.WARNING)
}

/** "Regular days off": seven round toggles, Sunday first. A tap stores the explicit list. */
@Composable
private fun DaysOffPicker(f: JobFormState) {
    val names = remember { com.mazan.app.ui.shifts.weekdayNames() }
    val off = f.effectiveDaysOff
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.fixed_days_off), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            names.forEachIndexed { i, n ->
                val on = i in off
                Box(
                    Modifier.size(40.dp).clip(CircleShape)
                        .background(if (on) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent)
                        .border(1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape)
                        .clickable { f.daysOff = (if (on) off - i else off + i).sorted() },
                    contentAlignment = androidx.compose.ui.Alignment.Center,
                ) {
                    Text(n, color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleSmall)
                }
            }
        }
        Text(stringResource(R.string.fixed_days_off_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

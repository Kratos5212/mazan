package com.mazan.app.ui.shifts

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Celebration
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.mazan.app.AppContainer
import com.mazan.app.R
import com.mazan.app.data.MonthReport
import com.mazan.app.data.ShiftEntity
import com.mazan.app.domain.IL_ZONE
import com.mazan.app.domain.PayType
import com.mazan.app.domain.ShiftKind
import com.mazan.app.ui.Routes
import com.mazan.app.ui.components.ColorDot
import com.mazan.app.ui.components.EmptyState
import com.mazan.app.ui.components.MiniStat
import com.mazan.app.ui.components.MonthSwitcher
import com.mazan.app.ui.components.Pill
import com.mazan.app.ui.components.SectionCard
import com.mazan.app.ui.components.appViewModel
import com.mazan.app.ui.formatDayShort
import com.mazan.app.ui.formatHm
import com.mazan.app.ui.formatMoney
import com.mazan.app.ui.formatTime
import com.mazan.app.ui.ltr
import com.mazan.app.ui.label
import com.mazan.app.ui.theme.Money
import com.mazan.app.ui.theme.jobColor
import com.mazan.app.ui.ticker
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import java.time.YearMonth

@OptIn(ExperimentalCoroutinesApi::class)
class MonthViewModel(c: AppContainer) : ViewModel() {
    val month = MutableStateFlow(YearMonth.now(IL_ZONE))
    val report: StateFlow<MonthReport?> = month.flatMapLatest { c.repository.monthReport(it, ticker(60_000)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@Composable
fun ShiftsScreen(nav: NavController) {
    val vm = appViewModel { MonthViewModel(it) }
    val month by vm.month.collectAsStateWithLifecycle()
    val report by vm.report.collectAsStateWithLifecycle()
    var jobFilter by rememberSaveable { mutableStateOf(0L) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.tab_shifts)) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { nav.navigate(Routes.shift(jobId = jobFilter)) },
                icon = { Icon(Icons.Default.Add, null) },
                text = { Text(stringResource(R.string.add_shift)) },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        val r = report
        LazyColumn(
            Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { MonthSwitcher(month, { vm.month.value = it }) }
            if (r == null) return@LazyColumn
            val activeJobs = r.jobs.filter { !it.archived || r.shifts.any { s -> s.jobId == it.id } }
            if (activeJobs.size > 1) item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { FilterChip(selected = jobFilter == 0L, onClick = { jobFilter = 0 }, label = { Text(stringResource(R.string.all_jobs)) }) }
                    items(activeJobs) { j ->
                        FilterChip(selected = jobFilter == j.id, onClick = { jobFilter = j.id }, label = { Text(j.name) }, leadingIcon = { ColorDot(jobColor(j.colorIndex)) })
                    }
                }
            }
            val shifts = r.shifts.filter { jobFilter == 0L || it.jobId == jobFilter }
            val results = r.results.values.filter { jobFilter == 0L || it.jobId == jobFilter }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MiniStat(stringResource(R.string.hours), formatHm(results.sumOf { it.workedMinutes }), Modifier.weight(1f))
                    MiniStat(stringResource(R.string.work_days), results.sumOf { it.workDays }.toString(), Modifier.weight(1f))
                    MiniStat(stringResource(R.string.gross), formatMoney(results.sumOf { it.gross }), Modifier.weight(1.3f))
                }
            }
            if (shifts.isEmpty()) item {
                EmptyState(Icons.Default.AccessTime, stringResource(R.string.no_shifts_title), stringResource(R.string.no_shifts_body))
            }
            val byDay = shifts.groupBy { it.toInput(System.currentTimeMillis()).workday }.toSortedMap(compareByDescending { it })
            val holidays = r.holidays.associateBy { it.date }
            byDay.forEach { (day, list) ->
                item(key = "d$day") {
                    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(formatDayShort(day), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        holidays[day]?.let { h ->
                            Spacer(Modifier.width(8.dp))
                            Icon(Icons.Default.Celebration, null, Modifier.padding(end = 4.dp), tint = MaterialTheme.colorScheme.tertiary)
                            Text(h.type.label(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
                        }
                    }
                }
                items(list, key = { it.id }) { s -> ShiftItem(s, r) { nav.navigate(Routes.shift(s.id)) } }
            }
        }
    }
}

@Composable
private fun ShiftItem(s: ShiftEntity, r: MonthReport, onClick: () -> Unit) {
    val job = r.jobById[s.jobId]
    val res = r.shiftResults[s.id]
    SectionCard(onClick = onClick, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ColorDot(jobColor(job?.colorIndex ?: 0), size = 12)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                val times = s.endMillis?.let { ltr(formatTime(s.startMillis) + " – " + formatTime(it)) }
                    ?: stringResource(R.string.since_time, ltr(formatTime(s.startMillis)))
                Text(if (s.kind == ShiftKind.WORK) times else s.kind.label() + " · " + times, style = MaterialTheme.typography.bodyLarge.merge(Money))
                val sub = buildList {
                    if (r.jobs.count { !it.archived } > 1) add(job?.name.orEmpty())
                    res?.let { add(stringResource(R.string.hours_x, formatHm(it.workedMinutes))) }
                    if (s.breakMinutes > 0) add(stringResource(R.string.break_x, s.breakMinutes))
                }.joinToString(" · ")
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                    if (s.isRunning) Pill(stringResource(R.string.running), container = MaterialTheme.colorScheme.primary, content = MaterialTheme.colorScheme.onPrimary)
                    if (res?.isNightShift == true) Pill(stringResource(R.string.night))
                    if ((res?.grid?.restMinutes ?: 0) > 0) Pill(stringResource(R.string.rest_day_pill), container = MaterialTheme.colorScheme.tertiaryContainer, content = MaterialTheme.colorScheme.onTertiaryContainer)
                    if ((res?.grid?.overtime ?: 0) > 0) Pill(stringResource(R.string.overtime_x, formatHm(res!!.grid.overtime)))
                    if (s.kind == ShiftKind.SICK && res != null) Pill("${(res.leaveFraction * 100).toInt()}%")
                }
            }
            if (res != null && (job?.payType == PayType.HOURLY || res.pay != 0.0)) {
                Text(
                    (if (job?.payType != PayType.HOURLY && res.pay > 0) "+" else "") + formatMoney(res.pay),
                    style = MaterialTheme.typography.titleMedium.merge(Money),
                )
            }
        }
    }
    Spacer(Modifier.height(0.dp))
}

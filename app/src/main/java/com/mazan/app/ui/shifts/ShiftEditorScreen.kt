package com.mazan.app.ui.shifts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.mazan.app.AppContainer
import com.mazan.app.R
import com.mazan.app.data.AppSettings
import com.mazan.app.data.JobEntity
import com.mazan.app.data.ShiftEntity
import com.mazan.app.domain.HebrewHolidays
import com.mazan.app.domain.IL_ZONE
import com.mazan.app.domain.PayEngine
import com.mazan.app.domain.PayType
import com.mazan.app.domain.RestCalendar
import com.mazan.app.domain.ShiftKind
import com.mazan.app.ui.components.BackTopBar
import com.mazan.app.ui.components.ConfirmDialog
import com.mazan.app.ui.components.DateField
import com.mazan.app.ui.components.DropdownField
import com.mazan.app.ui.components.NumberField
import com.mazan.app.ui.components.SectionCard
import com.mazan.app.ui.components.StatRow
import com.mazan.app.ui.components.SwitchRow
import com.mazan.app.ui.components.TextInput
import com.mazan.app.ui.components.TimeField
import com.mazan.app.ui.components.appViewModel
import com.mazan.app.ui.formatHm
import com.mazan.app.ui.formatMoney
import com.mazan.app.ui.label
import com.mazan.app.ui.parseDouble
import com.mazan.app.ui.cleanString
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

class ShiftEditorViewModel(private val c: AppContainer) : ViewModel() {
    val jobs = c.repository.jobs.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val settings = c.repository.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    suspend fun load(id: Long) = c.repository.shift(id)
    suspend fun lastFor(jobId: Long) = c.repository.lastShiftFor(jobId)
    fun save(s: ShiftEntity, done: () -> Unit) = viewModelScope.launch { c.repository.saveShift(s); done() }
    fun delete(s: ShiftEntity, done: () -> Unit) = viewModelScope.launch { c.repository.deleteShift(s); done() }
}

@Composable
fun ShiftEditorScreen(id: Long, date: String, jobId: Long, onDone: () -> Unit, presetKind: String = "") {
    val vm = appViewModel(key = "shift$id") { ShiftEditorViewModel(it) }
    val jobs by vm.jobs.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()

    var loaded by remember { mutableStateOf(id == 0L) }
    var original by remember { mutableStateOf<ShiftEntity?>(null) }
    var job by remember { mutableStateOf(jobId) }
    val preset = ShiftKind.entries.firstOrNull { it.name == presetKind }
    var kind by remember { mutableStateOf(preset ?: ShiftKind.WORK) }
    var day by remember { mutableStateOf(date.takeIf { it.isNotBlank() }?.let(LocalDate::parse) ?: LocalDate.now(IL_ZONE)) }
    var start by remember { mutableStateOf(LocalTime.of(8, 0)) }
    var end by remember { mutableStateOf(LocalTime.of(16, 0)) }
    var running by remember { mutableStateOf(false) }
    var breakMin by remember { mutableStateOf("") }
    var bonus by remember { mutableStateOf("") }
    var tips by remember { mutableStateOf("") }
    var travel by remember { mutableStateOf(true) }
    var note by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(id) {
        if (id != 0L) {
            vm.load(id)?.let { s ->
                original = s
                job = s.jobId; kind = s.kind
                val st = Instant.ofEpochMilli(s.startMillis).atZone(IL_ZONE)
                day = st.toLocalDate(); start = st.toLocalTime().withSecond(0).withNano(0)
                running = s.endMillis == null
                end = s.endMillis?.let { Instant.ofEpochMilli(it).atZone(IL_ZONE).toLocalTime().withSecond(0).withNano(0) } ?: LocalTime.now(IL_ZONE).withSecond(0).withNano(0)
                breakMin = if (s.breakMinutes > 0) s.breakMinutes.toString() else ""
                bonus = s.bonus.cleanString(); tips = s.tips.cleanString(); travel = s.travel; note = s.note
            }
            loaded = true
        }
    }
    // New shift: pick a job and reuse that job's last shift times ("smart template").
    var templated by remember { mutableStateOf(false) }
    LaunchedEffect(jobs, id, settings) {
        if (id == 0L && !templated && jobs.isNotEmpty() && (preset == null || settings != null)) {
            templated = true
            val active = jobs.filter { !it.archived }
            if (active.none { it.id == job }) job = (active.firstOrNull { it.id == settings?.primaryJobId } ?: active.firstOrNull() ?: jobs.first()).id
            val j = jobs.firstOrNull { it.id == job }
            val s = settings
            if (preset != null && preset != ShiftKind.WORK && j != null && s != null) {
                // A vacation/sick day is recorded as a standard workday: 08:00 + the job's daily hours.
                val hours = com.mazan.app.data.WorkDays.dailyHours(j, s.law(day.year))
                start = LocalTime.of(8, 0); end = start.plusMinutes(Math.round(hours * 60)); breakMin = ""
                travel = false
                return@LaunchedEffect
            }
            vm.lastFor(job)?.let { last ->
                if (last.endMillis != null) {
                    start = Instant.ofEpochMilli(last.startMillis).atZone(IL_ZONE).toLocalTime().withSecond(0).withNano(0)
                    end = Instant.ofEpochMilli(last.endMillis).atZone(IL_ZONE).toLocalTime().withSecond(0).withNano(0)
                    breakMin = if (last.breakMinutes > 0) last.breakMinutes.toString() else ""
                }
            } ?: jobs.firstOrNull { it.id == job }?.let { if (it.defaultBreakMinutes > 0) breakMin = it.defaultBreakMinutes.toString() }
            travel = (jobs.firstOrNull { it.id == job }?.travelPerDay ?: 0.0) > 0
        }
    }
    if (!loaded) return
    val currentJob = jobs.firstOrNull { it.id == job }

    fun build(): ShiftEntity? {
        val j = currentJob ?: return null
        val startMs = day.atTime(start).atZone(IL_ZONE).toInstant().toEpochMilli()
        val endDay = if (!end.isAfter(start)) day.plusDays(1) else day
        val endMs = if (running) null else endDay.atTime(end).atZone(IL_ZONE).toInstant().toEpochMilli()
        return ShiftEntity(
            id = original?.id ?: 0, jobId = j.id, startMillis = startMs, endMillis = endMs,
            breakMinutes = breakMin.toIntOrNull() ?: 0, kind = kind, bonus = parseDouble(bonus) ?: 0.0,
            tips = parseDouble(tips) ?: 0.0, travel = travel, note = note.trim(),
        )
    }

    Scaffold(
        topBar = {
            BackTopBar(stringResource(if (id == 0L) R.string.new_shift else R.string.edit_shift), onDone) {
                if (original != null) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, stringResource(R.string.delete)) }
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (jobs.size > 1) {
                DropdownField(stringResource(R.string.job), jobs.filter { !it.archived || it.id == job }, currentJob ?: jobs.first(), { job = it.id }, { it.name })
            }
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                ShiftKind.entries.forEach { k ->
                    FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(k.label(), maxLines = 1) })
                }
            }
            DateField(stringResource(R.string.date), day, { day = it })
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TimeField(stringResource(R.string.start), start, { start = it }, Modifier.weight(1f))
                if (!running) TimeField(
                    stringResource(R.string.end) + if (!end.isAfter(start)) " (+1)" else "", end, { end = it }, Modifier.weight(1f),
                )
            }
            if (original?.endMillis == null && original != null || running) {
                SwitchRow(stringResource(R.string.shift_running), running, { running = it })
            }
            NumberField(breakMin, { breakMin = it }, stringResource(R.string.break_minutes), suffix = stringResource(R.string.min_suffix), integer = true,
                supporting = stringResource(R.string.break_hint))
            if (kind == ShiftKind.WORK) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    NumberField(bonus, { bonus = it }, stringResource(R.string.bonus), Modifier.weight(1f), prefix = "₪")
                    NumberField(tips, { tips = it }, stringResource(R.string.tips), Modifier.weight(1f), prefix = "₪")
                }
                if ((currentJob?.travelPerDay ?: 0.0) > 0) SwitchRow(stringResource(R.string.travel_today), travel, { travel = it })
            }
            TextInput(note, { note = it }, stringResource(R.string.note), singleLine = false)

            val s = settings
            val preview = build()
            if (s != null && preview != null && currentJob != null) Preview(preview, currentJob, s)

            Button(onClick = { build()?.let { vm.save(it, onDone) } }, modifier = Modifier.fillMaxWidth(), enabled = currentJob != null) {
                Text(stringResource(R.string.save))
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    if (confirmDelete) ConfirmDialog(
        stringResource(R.string.delete_shift_q), stringResource(R.string.cannot_undo), stringResource(R.string.delete),
        onConfirm = { original?.let { vm.delete(it, onDone) } }, onDismiss = { confirmDelete = false },
    )
}

@Composable
private fun Preview(shift: ShiftEntity, job: JobEntity, settings: AppSettings) {
    val now = System.currentTimeMillis()
    val input = shift.toInput(now).copy(id = -1)
    val law = settings.law(input.workday.year)
    val windows = remember(input.workday, settings) {
        RestCalendar(HebrewHolidays, settings.restConfig()).windows(input.workday.minusDays(1), input.workday.plusDays(1))
    }
    val res = PayEngine.computeShifts(job.toRules(), listOf(input), windows, law).firstOrNull() ?: return
    SectionCard(title = stringResource(R.string.preview), containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        StatRow(stringResource(R.string.worked), formatHm(res.workedMinutes))
        if (shift.kind == ShiftKind.WORK) {
            res.grid.byPercent().filter { it.value > 0 }.forEach { (pct, min) -> StatRow("$pct%", formatHm(min)) }
            if (res.isNightShift) Text(stringResource(R.string.night_shift_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else if (shift.kind == ShiftKind.SICK) {
            Text(stringResource(R.string.sick_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val label = if (job.payType == PayType.HOURLY) R.string.estimated_pay else R.string.extra_over_salary
        StatRow(stringResource(label), formatMoney(res.pay), strong = true)
        Text(stringResource(R.string.preview_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

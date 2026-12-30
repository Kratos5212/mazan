package com.mazan.app.ui.shifts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BeachAccess
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.EventBusy
import androidx.compose.material.icons.filled.MedicalServices
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mazan.app.R
import com.mazan.app.data.DayInfo
import com.mazan.app.data.DayStatus
import com.mazan.app.data.JobEntity
import com.mazan.app.data.ShiftEntity
import com.mazan.app.data.WorkDays
import com.mazan.app.domain.ShiftKind
import com.mazan.app.ui.components.Banner
import com.mazan.app.ui.components.BannerKind
import com.mazan.app.ui.components.ColorDot
import com.mazan.app.ui.components.DropdownField
import com.mazan.app.ui.components.SectionCard
import com.mazan.app.ui.formatDayShort
import com.mazan.app.ui.formatHm
import com.mazan.app.ui.formatTime
import com.mazan.app.ui.label
import com.mazan.app.ui.ltr
import com.mazan.app.ui.theme.jobColor
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** Weekday names, Sunday first. */
fun weekdayNames(style: TextStyle = TextStyle.NARROW): List<String> =
    (0..6).map { i -> DayOfWeek.SUNDAY.plus(i.toLong()).getDisplayName(style, Locale.getDefault()).replace("׳", "") }

@Composable
fun statusColor(s: DayStatus): Color = when (s) {
    DayStatus.FULL -> Color(0xFF15803D)
    DayStatus.SHORT -> Color(0xFFE0A100)
    DayStatus.OVERTIME -> Color(0xFF3B6FE0)
    DayStatus.REST -> Color(0xFF9B51E0)
    DayStatus.LEAVE -> Color(0xFF0EA5B7)
    DayStatus.OFF, DayStatus.HOLIDAY, DayStatus.WEEKLY_OFF -> MaterialTheme.colorScheme.outline
    DayStatus.MISSING -> MaterialTheme.colorScheme.error
    DayStatus.NONE -> Color.Transparent
}

private val LEGEND = listOf(
    DayStatus.FULL to R.string.cal_full, DayStatus.SHORT to R.string.cal_short, DayStatus.OVERTIME to R.string.cal_overtime,
    DayStatus.REST to R.string.cal_rest, DayStatus.LEAVE to R.string.cal_leave, DayStatus.OFF to R.string.cal_off,
    DayStatus.MISSING to R.string.cal_missing,
)

/** Actions the day sheet can take (wired to the repository by the screen). */
class DayActions(
    val lastWork: suspend (jobId: Long) -> ShiftEntity?,
    val repeat: (ShiftEntity, LocalDate, jobId: Long) -> Unit,
    val setOff: (jobId: Long, LocalDate, Boolean) -> Unit,
    val newShift: (jobId: Long, LocalDate, ShiftKind?) -> Unit,
    val openShift: (Long) -> Unit,
    val scan: () -> Unit,
)

/** Missing-days banner and the month grid; a tap on a day opens what can be done with it. */
@Composable
fun WorkCalendar(days: List<DayInfo>, today: LocalDate, jobs: List<JobEntity>, jobFilter: Long, primaryJobId: Long, actions: DayActions) {
    if (days.isEmpty()) return
    var open by remember { mutableStateOf<LocalDate?>(null) }
    val missing = WorkDays.missing(days)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (missing.isNotEmpty()) {
            Banner(
                stringResource(R.string.missing_days_body) + "\n" + missing.joinToString(" · ") { formatDayShort(it) },
                BannerKind.WARNING,
                title = if (missing.size == 1) stringResource(R.string.missing_day_one) else stringResource(R.string.missing_days_title, missing.size.toString()),
            )
        }
        SectionCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp)) {
            CalendarGrid(days, today, open) { open = it }
            Spacer(Modifier.height(10.dp))
            Legend()
        }
    }
    val info = open?.let { d -> days.firstOrNull { it.day == d } }
    if (info != null) DaySheet(info, jobs, jobFilter, primaryJobId, actions) { open = null }
}

@Composable
private fun CalendarGrid(days: List<DayInfo>, today: LocalDate, selected: LocalDate?, onTap: (LocalDate) -> Unit) {
    val names = remember { weekdayNames() }
    val lead = WorkDays.weekday(days.first().day)
    val cells: List<DayInfo?> = List(lead) { null } + days
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            names.forEach { Text(it, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        cells.chunked(7).forEach { week ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (i in 0 until 7) {
                    val x = week.getOrNull(i)
                    if (x == null) Spacer(Modifier.weight(1f).height(54.dp))
                    else DayCell(x, today, x.day == selected, Modifier.weight(1f)) { onTap(x.day) }
                }
            }
        }
    }
}

@Composable
private fun DayCell(x: DayInfo, today: LocalDate, isSelected: Boolean, modifier: Modifier, onTap: () -> Unit) {
    val isToday = x.day == today
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    val dim = x.status == DayStatus.WEEKLY_OFF || x.status == DayStatus.HOLIDAY || (x.status == DayStatus.NONE && x.day.isAfter(today))
    val bg = when {
        x.status == DayStatus.MISSING -> cs.errorContainer
        dim -> Color.Transparent
        else -> cs.surfaceContainerHigh
    }
    val border = when {
        isSelected -> Modifier.border(2.dp, cs.onSurface, shape)
        isToday -> Modifier.border(2.dp, cs.primary, shape)
        x.status == DayStatus.MISSING -> Modifier.border(1.5.dp, cs.error, shape)
        else -> Modifier
    }
    Box(modifier.height(54.dp).clip(shape).background(bg).then(border).clickable(onClick = onTap)) {
        Column(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(x.day.dayOfMonth.toString(), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
                color = if (dim) cs.onSurfaceVariant else cs.onSurface)
            if (x.minutes > 0) Text(ltr(formatHm(x.minutes)), fontSize = 11.sp, color = cs.onSurfaceVariant)
        }
        if (x.status != DayStatus.NONE && x.status != DayStatus.WEEKLY_OFF) {
            Box(Modifier.align(Alignment.BottomCenter).padding(horizontal = 7.dp, vertical = 5.dp).fillMaxWidth().height(4.dp)
                .clip(RoundedCornerShape(4.dp)).background(statusColor(x.status)))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Legend() {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LEGEND.forEach { (s, label) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(14.dp).height(4.dp).clip(RoundedCornerShape(4.dp)).background(statusColor(s)))
                Spacer(Modifier.width(5.dp))
                Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun statusText(x: DayInfo): String = when (x.status) {
    DayStatus.MISSING -> stringResource(R.string.cal_missing)
    DayStatus.OFF -> stringResource(R.string.marked_off)
    DayStatus.WEEKLY_OFF -> stringResource(R.string.weekly_off)
    DayStatus.HOLIDAY -> x.holiday?.type?.label().orEmpty()
    DayStatus.FULL -> stringResource(R.string.cal_full)
    DayStatus.SHORT -> stringResource(R.string.cal_short)
    DayStatus.OVERTIME -> stringResource(R.string.cal_overtime)
    DayStatus.REST -> stringResource(R.string.cal_rest)
    DayStatus.LEAVE -> x.shifts.map { it.kind.label() }.joinToString(" · ")
    DayStatus.NONE -> ""
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DaySheet(info: DayInfo, allJobs: List<JobEntity>, jobFilter: Long, primaryJobId: Long, actions: DayActions, onClose: () -> Unit) {
    val jobs = allJobs.filter { !it.archived }
    var jid by remember { mutableStateOf(if (jobFilter != 0L) jobFilter else (jobs.firstOrNull { it.id == primaryJobId } ?: jobs.firstOrNull())?.id ?: 0L) }
    val last by produceState<ShiftEntity?>(null, jid) { value = if (jid != 0L) actions.lastWork(jid) else null }
    val day = info.day
    val isOff = info.offs.any { it.jobId == jid }
    val hasWork = info.shifts.any { it.kind == ShiftKind.WORK }
    ModalBottomSheet(onDismissRequest = onClose) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(formatDayShort(day), style = MaterialTheme.typography.titleLarge)
            val sub = statusText(info)
            if (sub.isNotEmpty() || info.minutes > 0) {
                Text(
                    listOf(sub, if (info.minutes > 0) stringResource(R.string.hours_x, formatHm(info.minutes)) else "").filter { it.isNotEmpty() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (jobs.size > 1 && jobFilter == 0L) {
                Spacer(Modifier.height(4.dp))
                DropdownField(stringResource(R.string.job), jobs, jobs.firstOrNull { it.id == jid } ?: jobs.first(), { jid = it.id }, { it.name })
            }
            info.shifts.forEach { s ->
                val job = allJobs.firstOrNull { it.id == s.jobId }
                val times = s.endMillis?.let { ltr(formatTime(s.startMillis) + " – " + formatTime(it)) }
                    ?: stringResource(R.string.since_time, ltr(formatTime(s.startMillis)))
                Row(Modifier.fillMaxWidth().clickable { onClose(); actions.openShift(s.id) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    ColorDot(jobColor(job?.colorIndex ?: 0), size = 12)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(if (s.kind == ShiftKind.WORK) times else s.kind.label(), style = MaterialTheme.typography.bodyLarge)
                        Text(listOfNotNull(job?.name, if (s.kind != ShiftKind.WORK) times else null).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (info.shifts.isEmpty() && info.offs.isEmpty()) {
                Text(stringResource(R.string.day_nothing), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            val l = last
            if (l != null && l.endMillis != null && !hasWork) {
                ActionRow(Icons.Default.ContentCopy, stringResource(R.string.day_same_as_last, ltr(formatTime(l.startMillis) + " – " + formatTime(l.endMillis)))) {
                    actions.repeat(l, day, jid); onClose()
                }
            }
            ActionRow(Icons.Default.Add, stringResource(R.string.day_add_hours)) { onClose(); actions.newShift(jid, day, null) }
            if (isOff) ActionRow(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.day_unmark_off)) { actions.setOff(jid, day, false); onClose() }
            else if (info.shifts.isEmpty()) ActionRow(Icons.Default.EventBusy, stringResource(R.string.day_mark_off)) { actions.setOff(jid, day, true); onClose() }
            if (info.shifts.isEmpty()) {
                ActionRow(Icons.Default.BeachAccess, stringResource(R.string.day_vacation)) { onClose(); actions.newShift(jid, day, ShiftKind.VACATION) }
                ActionRow(Icons.Default.MedicalServices, stringResource(R.string.day_sick)) { onClose(); actions.newShift(jid, day, ShiftKind.SICK) }
            }
            ActionRow(Icons.Default.DocumentScanner, stringResource(R.string.day_scan)) { onClose(); actions.scan() }
        }
    }
}

@Composable
private fun ActionRow(icon: ImageVector, text: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 14.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

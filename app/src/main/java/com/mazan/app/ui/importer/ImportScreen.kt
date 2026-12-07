package com.mazan.app.ui.importer

import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.mazan.app.R
import com.mazan.app.ai.ImportResult
import com.mazan.app.ai.ParsedPayslip
import com.mazan.app.ai.SettingChange
import com.mazan.app.data.AdvanceEntity
import com.mazan.app.data.JobEntity
import com.mazan.app.data.PayslipEntity
import com.mazan.app.domain.IL_ZONE
import com.mazan.app.domain.PayType
import com.mazan.app.ui.Routes
import com.mazan.app.ui.components.BackTopBar
import com.mazan.app.ui.components.Banner
import com.mazan.app.ui.components.BannerKind
import com.mazan.app.ui.components.DropdownField
import com.mazan.app.ui.components.EmptyState
import com.mazan.app.ui.components.MonthSwitcher
import com.mazan.app.ui.components.SectionCard
import com.mazan.app.ui.components.StatRow
import com.mazan.app.ui.components.appViewModel
import com.mazan.app.ui.formatDayShort
import com.mazan.app.ui.formatMoney
import com.mazan.app.ui.formatNumber
import com.mazan.app.ui.label
import com.mazan.app.ui.settings.aiErrorText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.clickable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.mutableStateListOf
import com.mazan.app.ai.ImportLogic
import com.mazan.app.ui.components.DropdownField
import com.mazan.app.ui.ltr
import com.mazan.app.ui.navigateTab
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun ImportScreen(nav: NavController) {
    val vm = appViewModel { ImportViewModel(it) }
    val files by vm.files.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val jobs by vm.jobs.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snack = remember { SnackbarHostState() }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(ImportViewModel.MAX_FILES)) { vm.add(it) }
    val docs = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.add(it) }
    var cameraUri by remember { mutableStateOf<Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) cameraUri?.let { vm.add(listOf(it)) } }

    Scaffold(
        topBar = { BackTopBar(stringResource(R.string.smart_import), { nav.popBackStack() }) },
        snackbarHost = { SnackbarHost(snack) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val st = settings ?: return@Column
            if (st.geminiKey.isBlank()) {
                Banner(stringResource(R.string.import_need_key), BannerKind.WARNING, title = stringResource(R.string.import_need_key_title)) {
                    TextButton(onClick = { nav.navigate("settings") }) { Text(stringResource(R.string.open_settings)) }
                }
            }
            when (val u = ui) {
                is ImportUi.Review -> ReviewContent(u, jobs, vm, nav, snack)
                else -> {
                    if (files.isEmpty()) {
                        EmptyState(Icons.Default.Description, stringResource(R.string.import_title), stringResource(R.string.import_files_hint))
                    } else {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            files.forEach { Thumb(it) { vm.remove(it) } }
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                            Icon(Icons.Default.PhotoLibrary, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.gallery))
                        }
                        OutlinedButton(onClick = {
                            val f = File(context.cacheDir, "camera_${System.currentTimeMillis()}.jpg")
                            val uri = FileProvider.getUriForFile(context, context.packageName + ".files", f)
                            cameraUri = uri
                            camera.launch(uri)
                        }) { Icon(Icons.Default.CameraAlt, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.camera)) }
                        OutlinedButton(onClick = { docs.launch(arrayOf("*/*")) }) {
                            Icon(Icons.Default.FolderOpen, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.files))
                        }
                    }
                    if (u is ImportUi.Error) Banner(aiErrorText(u.error), BannerKind.ERROR)
                    if (u is ImportUi.Working) {
                        // A locked screen can cut the connection mid-request (and Google may still charge it).
                        val view = LocalView.current
                        DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(12.dp))
                            Text(
                                if (u.fallback) stringResource(R.string.backup_ai_fallback)
                                else if (u.total > 1) stringResource(R.string.analyzing_n, u.index.toString(), u.total.toString()) else stringResource(R.string.analyzing),
                            )
                        }
                        Text(stringResource(R.string.ai_keep_open), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        // Backups are read on the phone: no key needed when no file is an image or PDF.
                        val needsKey = remember(files) { files.any { ImportViewModel.isDocument(context, it) } }
                        Button(
                            onClick = { vm.analyze(context) },
                            enabled = files.isNotEmpty() && (st.geminiKey.isNotBlank() || !needsKey),
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.analyze)) }
                    }
                    Text(stringResource(R.string.import_tips), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun Thumb(uri: Uri, onRemove: () -> Unit) {
    val context = LocalContext.current
    val bmp by produceState<android.graphics.Bitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 8 }) }
            }.getOrNull()
        }
    }
    Box(Modifier.size(96.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        bmp?.let { Image(it.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            ?: Icon(Icons.Default.Description, null, Modifier.align(Alignment.Center))
        IconButton(onClick = onRemove, modifier = Modifier.align(Alignment.TopEnd).size(32.dp)) {
            Icon(Icons.Default.Close, stringResource(R.string.remove), tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.8f)))
        }
    }
}

@Composable
private fun ReviewContent(u: ImportUi.Review, jobs: List<JobEntity>, vm: ImportViewModel, nav: NavController, snack: SnackbarHostState) {
    val r = u.result
    if (r.summary.isNotBlank()) Banner(r.summary, BannerKind.SUCCESS, title = stringResource(R.string.found))
    u.failures.forEach { (i, e) -> Banner(stringResource(R.string.file_failed, i.toString(), aiErrorText(e)), BannerKind.WARNING) }
    val slips = r.allPayslips
    val nothing = slips.isEmpty() && r.shifts.isEmpty() && r.payments.isEmpty()
    if (nothing) Banner(stringResource(R.string.found_nothing), BannerKind.INFO)
    if (slips.isNotEmpty()) PayslipsReview(slips, r, jobs, vm, nav)
    if (r.shifts.isNotEmpty()) ShiftsReview(r, jobs, vm, snack)
    if (r.payments.isNotEmpty()) PaymentsReview(r, vm, snack)
    TextButton(onClick = { vm.reset() }) { Text(stringResource(R.string.import_another)) }
}

@Composable
private fun JobPicker(jobs: List<JobEntity>, selected: Long, onSelect: (Long) -> Unit) {
    if (jobs.size > 1) DropdownField(stringResource(R.string.job), jobs, jobs.firstOrNull { it.id == selected } ?: jobs.first(), { onSelect(it.id) }, { it.name })
}

@Composable
private fun PayslipsReview(slips: List<ParsedPayslip>, r: ImportResult, jobs: List<JobEntity>, vm: ImportViewModel, nav: NavController) {
    val context = LocalContext.current
    val settings = vm.settings.collectAsStateWithLifecycle().value ?: return
    val stored by vm.storedPayslips.collectAsStateWithLifecycle()
    val active = jobs.filter { !it.archived }
    val fallbackYm = remember { YearMonth.now(IL_ZONE).minusMonths(1) }
    val plans = remember(slips) {
        mutableStateListOf(*slips.map { p ->
            ImportViewModel.SlipPlan(p, ImportLogic.defaultJobId(p, jobs, settings.primaryJobId), ImportLogic.ym(p) ?: fallbackYm)
        }.toTypedArray())
    }
    var saving by remember { mutableStateOf(false) }
    var slipsSaved by remember { mutableStateOf(false) }
    val newJobLabel = stringResource(R.string.new_job_from_payslip)
    val defaultName = stringResource(R.string.job)
    val savedMsg = stringResource(R.string.payslips_saved, plans.size.toString())

    plans.forEachIndexed { i, plan ->
        val p = plan.p
        val changes = vm.changesFor(i, plans, jobs, stored, settings)
        val isNew = plan.jobId == -1L
        SectionCard(title = stringResource(R.string.payslip) + (p.employer?.let { " · $it" } ?: "")) {
            val options = active.map { it.id } + (-1L)
            DropdownField(stringResource(R.string.job), options, plan.jobId, { plans[i] = plan.copy(jobId = it, excluded = emptySet()) }, { id ->
                if (id == -1L) newJobLabel else active.firstOrNull { it.id == id }?.name ?: ""
            })
            MonthSwitcher(plan.ym, { plans[i] = plan.copy(ym = it) })
            p.gross?.let { StatRow(stringResource(R.string.gross), formatMoney(it, true)) }
            p.net?.let { StatRow(stringResource(R.string.net_to_pay), formatMoney(it, true), strong = true) }
            p.advances?.takeIf { it > 0 }?.let { StatRow(stringResource(R.string.advances), formatMoney(it, true)) }
            p.meals?.takeIf { it > 0 }?.let { StatRow(stringResource(R.string.meals), formatMoney(it, true)) }
            p.incomeTax?.let { StatRow(stringResource(R.string.income_tax), formatMoney(it, true)) }
            p.nationalInsurance?.let { StatRow(stringResource(R.string.national_insurance), formatMoney(it, true)) }
            p.pensionEmployee?.let { StatRow(stringResource(R.string.pension_employee), formatMoney(it, true)) }
            p.hoursTotal?.let { StatRow(stringResource(R.string.hours_total), formatNumber(it)) }
            if (changes.isNotEmpty()) {
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Text(stringResource(R.string.auto_updates), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                changes.forEach { ch ->
                    val on = isNew || ch.key !in plan.excluded
                    ChangeRow(ch, on, enabled = !isNew) {
                        plans[i] = plan.copy(excluded = if (on) plan.excluded + ch.key else plan.excluded - ch.key)
                    }
                }
            }
            if (!isNew && !vm.isNewest(i, plans, stored)) {
                Text(stringResource(R.string.old_payslip_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
    Button(
        onClick = {
            saving = true
            vm.saveAll(context, plans.toList(), defaultName) { ids, applied ->
                // Shifts or payments from the same files still waiting in the review: stay here.
                val pending = (r.shifts.isNotEmpty() && !vm.shiftsSaved.value) || (r.payments.isNotEmpty() && !vm.paymentsSaved.value)
                if (pending) {
                    slipsSaved = true
                    val msg = savedMsg + if (applied > 0) " · " + context.getString(R.string.auto_updated, applied.toString()) else ""
                    android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_LONG).show()
                } else if (ids.size == 1) {
                    nav.popBackStack(); nav.navigate(Routes.payslipCheck(ids.first()))
                } else {
                    val msg = savedMsg + if (applied > 0) " · " + context.getString(R.string.auto_updated, applied.toString()) else ""
                    android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_LONG).show()
                    nav.popBackStack(); nav.navigateTab("pay")
                }
            }
        },
        enabled = !saving, modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            if (slipsSaved) stringResource(R.string.saved)
            else if (plans.size == 1) stringResource(R.string.save_and_check) else stringResource(R.string.save_all_payslips, plans.size.toString()),
        )
    }
}

/** One suggested settings change with its checkbox (the importer review and the payslip check's sheet). */
@Composable
fun ChangeRow(ch: SettingChange, on: Boolean, enabled: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(enabled = enabled, onClick = onToggle),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = on, onCheckedChange = null, enabled = enabled, modifier = Modifier.padding(8.dp))
        val from = ch.fromRes?.let { stringResource(it) } ?: ch.from
        val to = ch.toRes?.let { stringResource(it) } ?: ch.to
        Column(Modifier.weight(1f)) {
            Text(stringResource(ch.label), style = MaterialTheme.typography.bodyMedium)
            Text(ltr("$from → $to"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ShiftsReview(r: ImportResult, jobs: List<JobEntity>, vm: ImportViewModel, snack: SnackbarHostState) {
    val scope = rememberCoroutineScope()
    val active = jobs.filter { !it.archived }
    var jobId by remember { mutableStateOf(active.firstOrNull()?.id ?: 0L) }
    val checked = remember { mutableStateListOf(*Array(r.shifts.size) { true }) }
    var saved by remember { mutableStateOf(false) }
    val context = LocalContext.current
    SectionCard(title = stringResource(R.string.shifts_found, r.shifts.size)) {
        if (jobs.isEmpty()) { Banner(stringResource(R.string.need_job_first), BannerKind.WARNING); return@SectionCard }
        JobPicker(active, jobId) { jobId = it }
        // Big backups can hold hundreds of shifts: list the first ones; the rest are added too while checked.
        r.shifts.take(SHIFTS_SHOWN).forEachIndexed { i, s ->
            val d = runCatching { LocalDate.parse(s.date) }.getOrNull()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = checked[i], onCheckedChange = { checked[i] = it }, enabled = !saved)
                Column(Modifier.weight(1f)) {
                    Text((d?.let(::formatDayShort) ?: s.date) + "  ·  " + com.mazan.app.ui.ltr(s.start + "–" + s.end), style = MaterialTheme.typography.bodyLarge)
                    val extra = listOfNotNull(s.breakMinutes?.takeIf { it > 0 }?.let { stringResource(R.string.break_x, it) }, s.note?.takeIf { it.isNotBlank() })
                    if (extra.isNotEmpty()) Text(extra.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (r.shifts.size > SHIFTS_SHOWN) Text("+${r.shifts.size - SHIFTS_SHOWN}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp))
        FilledTonalButton(
            onClick = {
                vm.saveShifts(jobId, r.shifts.filterIndexed { i, _ -> checked[i] }) { n, skipped ->
                    saved = true
                    val msg = context.getString(R.string.shifts_added, n) +
                        if (skipped > 0) " · " + context.getString(R.string.shifts_overlap_skipped, skipped.toString()) else ""
                    scope.launch { snack.showSnackbar(msg) }
                }
            },
            enabled = !saved && checked.any { it }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        ) { Text(if (saved) stringResource(R.string.saved) else stringResource(R.string.add_selected_shifts, checked.count { it })) }
    }
}

private const val SHIFTS_SHOWN = 150

@Composable
private fun PaymentsReview(r: ImportResult, vm: ImportViewModel, snack: SnackbarHostState) {
    val scope = rememberCoroutineScope()
    val checked = remember { mutableStateListOf(*Array(r.payments.size) { true }) }
    var saved by remember { mutableStateOf(false) }
    val addedMsg = stringResource(R.string.payments_added)
    SectionCard(title = stringResource(R.string.payments_found, r.payments.size)) {
        r.payments.forEachIndexed { i, p ->
            val e = ImportViewModel.toPayment(p)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = checked[i], onCheckedChange = { checked[i] = it }, enabled = !saved)
                Column(Modifier.weight(1f)) {
                    Text(e.title, style = MaterialTheme.typography.bodyLarge)
                    val parts = listOfNotNull(
                        e.category.label(), e.recurrence.label(), e.provider.takeIf { it.isNotBlank() },
                        formatDayShort(LocalDate.ofEpochDay(e.startEpochDay)),
                    )
                    Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text((if (e.isIncome) "+" else "") + formatMoney(e.amount, e.amount % 1 != 0.0), style = MaterialTheme.typography.titleSmall)
            }
        }
        FilledTonalButton(
            onClick = {
                vm.savePayments(r.payments.filterIndexed { i, _ -> checked[i] }) { n ->
                    saved = true
                    scope.launch { snack.showSnackbar(addedMsg.format(n)) }
                }
            },
            enabled = !saved && checked.any { it }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        ) { Text(if (saved) stringResource(R.string.saved) else stringResource(R.string.add_selected_payments, checked.count { it })) }
        Text(stringResource(R.string.payments_review_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

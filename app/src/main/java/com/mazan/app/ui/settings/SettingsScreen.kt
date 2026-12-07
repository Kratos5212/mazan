package com.mazan.app.ui.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.mazan.app.AppContainer
import com.mazan.app.R
import com.mazan.app.ai.AiException
import com.mazan.app.data.AppSettings
import com.mazan.app.data.ThemeMode
import com.mazan.app.domain.City
import com.mazan.app.domain.HebrewHolidays
import com.mazan.app.domain.IL_ZONE
import com.mazan.app.domain.RestMode
import com.mazan.app.ui.Routes
import com.mazan.app.ui.cleanString
import com.mazan.app.ui.components.BackTopBar
import com.mazan.app.ui.components.DropdownField
import com.mazan.app.ui.components.NumberField
import com.mazan.app.ui.components.SectionCard
import com.mazan.app.ui.components.Segmented
import com.mazan.app.ui.components.SwitchRow
import com.mazan.app.ui.components.TextInput
import com.mazan.app.ui.components.TimeField
import com.mazan.app.ui.components.appViewModel
import com.mazan.app.ui.formatDayShort
import com.mazan.app.ui.label
import com.mazan.app.ui.parseDouble
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime

class SettingsViewModel(val c: AppContainer) : ViewModel() {
    val settings = c.repository.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    fun update(t: (AppSettings) -> AppSettings) = viewModelScope.launch { c.settings.update(t) }
}

@Composable
fun aiErrorText(e: Throwable): String = if (e is com.mazan.app.ai.BackupUnknownException) stringResource(R.string.backup_unknown, e.fileName) else when ((e as? AiException)?.kind) {
    AiException.Kind.NO_KEY -> stringResource(R.string.ai_err_no_key)
    AiException.Kind.BAD_KEY -> stringResource(R.string.ai_err_bad_key)
    AiException.Kind.QUOTA -> stringResource(R.string.ai_err_quota)
    AiException.Kind.QUOTA_DAY -> stringResource(R.string.ai_err_quota_day)
    AiException.Kind.BUSY -> stringResource(R.string.ai_err_busy)
    AiException.Kind.DROPPED -> stringResource(R.string.ai_err_dropped)
    AiException.Kind.NETWORK -> stringResource(R.string.ai_err_network)
    AiException.Kind.PARSE -> stringResource(R.string.ai_err_parse)
    AiException.Kind.TOO_LARGE -> stringResource(R.string.ai_err_too_large)
    else -> stringResource(R.string.ai_err_other, e.message ?: "")
}

@Composable
fun SettingsScreen(nav: NavController) {
    val vm = appViewModel { SettingsViewModel(it) }
    val s by vm.settings.collectAsStateWithLifecycle()
    val st = s ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    val msgExported = stringResource(R.string.backup_exported)
    val msgImported = stringResource(R.string.backup_imported)
    val msgFailed = stringResource(R.string.backup_failed)

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val text = vm.c.repository.exportJson()
                context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
            }.onSuccess { snack.showSnackbar(msgExported) }.onFailure { snack.showSnackbar(msgFailed) }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val text = context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } ?: error("empty")
                vm.c.repository.importJson(text)
            }.onSuccess { snack.showSnackbar(msgImported) }.onFailure { snack.showSnackbar(msgFailed) }
        }
    }

    Scaffold(
        topBar = { BackTopBar(stringResource(R.string.settings), { nav.popBackStack() }) },
        snackbarHost = { SnackbarHost(snack) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                NavRow(stringResource(R.string.my_jobs), stringResource(R.string.my_jobs_sub)) { nav.navigate("jobs") }
            }

            ProfileCard(st, vm)
            AiCard(st, vm)
            RestCard(st, vm)

            SectionCard(title = stringResource(R.string.reminders)) {
                SwitchRow(stringResource(R.string.reminders_enabled), st.remindersEnabled, { v -> vm.update { it.copy(remindersEnabled = v) } })
                DropdownField(stringResource(R.string.reminder_time), (6..22).toList(), st.reminderHour, { h -> vm.update { it.copy(reminderHour = h) } }, { "%02d:00".format(it) })
            }

            SectionCard(title = stringResource(R.string.appearance)) {
                Segmented(ThemeMode.entries.map { it to it.label() }, st.themeMode, { m -> vm.update { it.copy(themeMode = m) } })
                Spacer(Modifier.height(10.dp))
                Text(stringResource(R.string.language), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(onClick = { AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags("iw")) }, label = { Text("עברית") })
                    AssistChip(onClick = { AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags("en")) }, label = { Text("English") })
                    AssistChip(onClick = { AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList()) }, label = { Text(stringResource(R.string.system_language)) })
                }
            }

            SectionCard(title = stringResource(R.string.law_params), contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 16.dp, bottom = 4.dp)) {
                Text(stringResource(R.string.law_params_sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
                val y = LocalDate.now(IL_ZONE).year
                listOf(y + 1, y, y - 1).forEach { year ->
                    NavRow(stringResource(R.string.tax_year_x, year), if (st.lawOverrides.containsKey(year)) stringResource(R.string.customized) else stringResource(R.string.built_in)) { nav.navigate(Routes.law(year)) }
                }
            }

            SectionCard(title = stringResource(R.string.backup)) {
                Text(stringResource(R.string.backup_sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    OutlinedButton(onClick = { exportLauncher.launch("mazan-backup-${LocalDate.now()}.json") }) { Text(stringResource(R.string.export)) }
                    OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }) { Text(stringResource(R.string.import_backup)) }
                }
            }

            SectionCard(title = stringResource(R.string.about)) {
                Text(stringResource(R.string.about_text), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.disclaimer), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("v" + com.mazan.app.BuildConfig.VERSION_NAME, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun NavRow(title: String, sub: String?, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = sub?.let { { Text(it) } },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null) },
        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    )
}

@Composable
private fun ProfileCard(st: AppSettings, vm: SettingsViewModel) {
    var name by remember(st.displayName) { mutableStateOf(st.displayName) }
    var points by remember(st.creditPoints) { mutableStateOf(st.creditPoints.cleanString()) }
    SectionCard(title = stringResource(R.string.profile_tax)) {
        TextInput(name, { name = it; vm.update { s -> s.copy(displayName = it.trim()) } }, stringResource(R.string.your_name), supporting = stringResource(R.string.your_name_hint))
        NumberField(points, { v -> points = v; parseDouble(v)?.let { p -> vm.update { it.copy(creditPoints = p) } } }, stringResource(R.string.credit_points),
            supporting = stringResource(R.string.credit_points_hint))
        CreditPointChips { p -> points = p.cleanString(); vm.update { it.copy(creditPoints = p) } }
    }
}

@Composable
fun CreditPointChips(onPick: (Double) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AssistChip(onClick = { onPick(2.25) }, label = { Text(stringResource(R.string.cp_man)) })
        AssistChip(onClick = { onPick(2.75) }, label = { Text(stringResource(R.string.cp_woman)) })
    }
    Text(stringResource(R.string.cp_more), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun AiCard(st: AppSettings, vm: SettingsViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var key by remember(st.geminiKey) { mutableStateOf(st.geminiKey) }
    var show by remember { mutableStateOf(false) }
    var models by remember { mutableStateOf<List<String>>(emptyList()) }
    var testing by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<Throwable?>(null) }
    val okText = stringResource(R.string.ai_key_ok)

    SectionCard(title = stringResource(R.string.ai_import)) {
        Text(stringResource(R.string.ai_intro), style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey"))) }) {
            Text(stringResource(R.string.ai_get_key))
        }
        OutlinedTextField(
            value = key,
            onValueChange = { key = it.trim(); vm.update { s -> s.copy(geminiKey = key) } },
            label = { Text(stringResource(R.string.ai_key)) },
            singleLine = true,
            visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = { IconButton(onClick = { show = !show }) { Icon(if (show) Icons.Default.VisibilityOff else Icons.Default.Visibility, null) } },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        if (models.isNotEmpty()) {
            DropdownField(stringResource(R.string.ai_model), models, st.geminiModel.takeIf { it in models } ?: models.first(), { m -> vm.update { it.copy(geminiModel = m) } }, { it })
        } else {
            TextInput(st.geminiModel, { m -> vm.update { it.copy(geminiModel = m.trim()) } }, stringResource(R.string.ai_model))
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            OutlinedButton(onClick = {
                testing = true; status = null; error = null
                scope.launch {
                    runCatching { vm.c.gemini.listModels(key) }
                        .onSuccess { list ->
                            models = (listOf(AppSettings.DEFAULT_MODEL) + list).distinct()
                            status = okText
                        }
                        .onFailure { error = it }
                    testing = false
                }
            }, enabled = key.isNotBlank() && !testing) { Text(stringResource(R.string.ai_test)) }
            Spacer(Modifier.width(12.dp))
            if (testing) CircularProgressIndicator(Modifier.height(20.dp).width(20.dp), strokeWidth = 2.dp)
            status?.let { Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }
        }
        error?.let { Text(aiErrorText(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Text(stringResource(R.string.ai_privacy), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun RestCard(st: AppSettings, vm: SettingsViewModel) {
    SectionCard(title = stringResource(R.string.shabbat_holidays)) {
        Text(stringResource(R.string.shabbat_intro), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        Segmented(listOf(RestMode.SUNSET to stringResource(R.string.by_sunset), RestMode.FIXED to stringResource(R.string.fixed_hours)), st.restMode, { m -> vm.update { it.copy(restMode = m) } })
        Spacer(Modifier.height(8.dp))
        if (st.restMode == RestMode.SUNSET) {
            DropdownField(stringResource(R.string.city), City.entries, st.city, { c -> vm.update { it.copy(city = c) } }, { it.label() })
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
                var before by remember(st.minutesBeforeSunset) { mutableStateOf(st.minutesBeforeSunset.toString()) }
                var after by remember(st.minutesAfterSunset) { mutableStateOf(st.minutesAfterSunset.toString()) }
                NumberField(before, { v -> before = v; v.toIntOrNull()?.let { n -> vm.update { it.copy(minutesBeforeSunset = n) } } }, stringResource(R.string.min_before_sunset), Modifier.weight(1f), integer = true)
                NumberField(after, { v -> after = v; v.toIntOrNull()?.let { n -> vm.update { it.copy(minutesAfterSunset = n) } } }, stringResource(R.string.min_after_sunset), Modifier.weight(1f), integer = true)
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TimeField(stringResource(R.string.friday_from), LocalTime.of(st.fixedStartMinute / 60, st.fixedStartMinute % 60), { t -> vm.update { it.copy(fixedStartMinute = t.hour * 60 + t.minute) } }, Modifier.weight(1f))
                TimeField(stringResource(R.string.saturday_until), LocalTime.of(st.fixedEndMinute / 60, st.fixedEndMinute % 60), { t -> vm.update { it.copy(fixedEndMinute = t.hour * 60 + t.minute) } }, Modifier.weight(1f))
            }
        }
        SwitchRow(stringResource(R.string.include_holidays), st.includeHolidays, { v -> vm.update { it.copy(includeHolidays = v) } })
        if (st.includeHolidays) {
            val today = LocalDate.now(IL_ZONE)
            val upcoming = (HebrewHolidays.holidays(today.year) + HebrewHolidays.holidays(today.year + 1)).filter { !it.date.isBefore(today) }.take(5)
            Text(stringResource(R.string.upcoming_holidays), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
            upcoming.forEach { h -> Text("• " + h.type.label() + " — " + formatDayShort(h.date), style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Suppress("unused")
private fun openAppLanguageSettings(context: android.content.Context) {
    if (Build.VERSION.SDK_INT >= 33) context.startActivity(Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.parse("package:" + context.packageName)))
}

package com.mazan.app.ui.onboarding

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mazan.app.AppContainer
import com.mazan.app.R
import com.mazan.app.data.JobEntity
import com.mazan.app.domain.LawParams
import com.mazan.app.ui.cleanString
import com.mazan.app.ui.components.NumberField
import com.mazan.app.ui.components.Segmented
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.mazan.app.ui.components.TextInput
import com.mazan.app.ui.components.appViewModel
import com.mazan.app.ui.jobs.JobForm
import com.mazan.app.ui.jobs.JobFormState
import com.mazan.app.ui.parseDouble
import com.mazan.app.ui.settings.CreditPointChips
import kotlinx.coroutines.launch
import java.time.LocalDate

class OnboardingViewModel(val c: AppContainer) : ViewModel() {
    fun finish(name: String, points: Double, key: String, job: JobEntity?, done: () -> Unit) = viewModelScope.launch {
        val jobId = job?.let { c.repository.saveJob(it) } ?: 0L
        c.settings.update { it.copy(displayName = name.trim(), creditPoints = points, geminiKey = key.trim(), primaryJobId = jobId, onboardingDone = true) }
        done()
    }
}

@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val vm = appViewModel { OnboardingViewModel(it) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by rememberSaveable { mutableIntStateOf(0) }
    var name by rememberSaveable { mutableStateOf("") }
    var points by rememberSaveable { mutableStateOf("2.25") }
    var key by rememberSaveable { mutableStateOf("") }
    val form = remember { JobFormState(JobEntity(name = "", colorIndex = 0)) }
    val law = remember { LawParams.forYear(LocalDate.now().year) }
    var restoreError by remember { mutableStateOf(false) }

    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val text = context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } ?: error("empty")
                vm.c.repository.importJson(text)
            }.onSuccess { onDone() }.onFailure { restoreError = true }
        }
    }

    BackHandler(step > 0) { step-- }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        if (step > 0) LinearProgressIndicator(progress = { step / 3f }, modifier = Modifier.fillMaxWidth().padding(16.dp))
        AnimatedContent(targetState = step, modifier = Modifier.weight(1f), label = "step") { s ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
                when (s) {
                    0 -> Welcome()
                    1 -> {
                        StepTitle(stringResource(R.string.ob_about_title), stringResource(R.string.ob_about_body))
                        TextInput(name, { name = it }, stringResource(R.string.your_name), supporting = stringResource(R.string.your_name_hint))
                        Spacer(Modifier.height(8.dp))
                        NumberField(points, { points = it }, stringResource(R.string.credit_points), supporting = stringResource(R.string.credit_points_hint))
                        CreditPointChips { points = it.cleanString() }
                    }
                    2 -> {
                        StepTitle(stringResource(R.string.ob_job_title), stringResource(R.string.ob_job_body))
                        JobForm(form, law, compact = true)
                        Spacer(Modifier.height(16.dp))
                    }
                    else -> {
                        StepTitle(stringResource(R.string.ob_ai_title), stringResource(R.string.ai_intro))
                        TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey"))) }) {
                            Text(stringResource(R.string.ai_get_key))
                        }
                        OutlinedTextField(
                            value = key, onValueChange = { key = it.trim() }, label = { Text(stringResource(R.string.ai_key)) },
                            singleLine = true, visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(stringResource(R.string.ai_privacy), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            when (step) {
                0 -> {
                    TextButton(onClick = { restore.launch(arrayOf("application/json", "*/*")) }) { Text(stringResource(R.string.restore_backup)) }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = { step = 1 }) { Text(stringResource(R.string.ob_start)) }
                }
                2 -> {
                    TextButton(onClick = { step = 3 }) { Text(stringResource(R.string.skip)) }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = { step = 3 }, enabled = form.valid) { Text(stringResource(R.string.next)) }
                }
                3 -> {
                    TextButton(onClick = { key = ""; finish(vm, name, points, "", form, onDone) }) { Text(stringResource(R.string.skip)) }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = { finish(vm, name, points, key, form, onDone) }) { Text(stringResource(R.string.ob_finish)) }
                }
                else -> {
                    Spacer(Modifier.weight(1f))
                    Button(onClick = { step++ }) { Text(stringResource(R.string.next)) }
                }
            }
        }
        if (restoreError) Text(stringResource(R.string.backup_failed), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
    }
}

private fun finish(vm: OnboardingViewModel, name: String, points: String, key: String, form: JobFormState, onDone: () -> Unit) {
    vm.finish(name, parseDouble(points) ?: 2.25, key, if (form.valid) form.toEntity() else null, onDone)
}

@Composable
private fun StepTitle(title: String, body: String) {
    Spacer(Modifier.height(8.dp))
    Text(title, style = MaterialTheme.typography.headlineMedium)
    Spacer(Modifier.height(6.dp))
    Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(20.dp))
}

@Composable
private fun Welcome() {
    Column(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        // Language first: the rest of onboarding follows it.
        val lang = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language
        val hebrew = lang == "iw" || lang == "he"
        Segmented(
            listOf(true to "עברית", false to "English"), hebrew,
            { he -> AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(if (he) "iw" else "en")) },
            Modifier.width(240.dp),
        )
        Spacer(Modifier.height(24.dp))
        Box(Modifier.size(88.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.AccountBalanceWallet, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(44.dp))
        }
        Spacer(Modifier.height(20.dp))
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.displaySmall)
        Text(stringResource(R.string.ob_tagline), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Spacer(Modifier.height(36.dp))
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Feature(Icons.Default.AccessTime, stringResource(R.string.ob_f1_title), stringResource(R.string.ob_f1_body))
            Feature(Icons.Default.AccountBalanceWallet, stringResource(R.string.ob_f2_title), stringResource(R.string.ob_f2_body))
            Feature(Icons.Default.ReceiptLong, stringResource(R.string.ob_f3_title), stringResource(R.string.ob_f3_body))
            Feature(Icons.Default.AutoAwesome, stringResource(R.string.ob_f4_title), stringResource(R.string.ob_f4_body))
        }
    }
}

@Composable
private fun Feature(icon: ImageVector, title: String, body: String) {
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}


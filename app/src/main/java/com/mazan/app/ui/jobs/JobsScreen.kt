package com.mazan.app.ui.jobs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.mazan.app.data.JobEntity
import com.mazan.app.domain.PayType
import com.mazan.app.ui.Routes
import com.mazan.app.ui.components.BackTopBar
import com.mazan.app.ui.components.ColorDot
import com.mazan.app.ui.components.EmptyState
import com.mazan.app.ui.components.Pill
import com.mazan.app.ui.components.SectionCard
import com.mazan.app.ui.components.appViewModel
import com.mazan.app.ui.formatMoney
import com.mazan.app.ui.label
import com.mazan.app.ui.theme.jobColor
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class JobsViewModel(private val c: AppContainer) : ViewModel() {
    val jobs = c.repository.jobs.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val settings = c.repository.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    fun setPrimary(id: Long) = viewModelScope.launch { c.settings.update { it.copy(primaryJobId = id) } }
}

@Composable
fun JobsScreen(nav: NavController) {
    val vm = appViewModel { JobsViewModel(it) }
    val jobs by vm.jobs.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val primary = settings?.primaryJobId?.takeIf { id -> jobs.any { it.id == id } } ?: jobs.firstOrNull { !it.archived }?.id
    Scaffold(
        topBar = { BackTopBar(stringResource(R.string.my_jobs), { nav.popBackStack() }) },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { nav.navigate(Routes.job()) }, icon = { Icon(Icons.Default.Add, null) }, text = { Text(stringResource(R.string.add_job)) })
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (jobs.isEmpty()) item { EmptyState(Icons.Default.Work, stringResource(R.string.no_jobs_title), stringResource(R.string.no_jobs_body)) }
            items(jobs, key = { it.id }) { j -> JobCard(j, j.id == primary, onPrimary = { vm.setPrimary(j.id) }) { nav.navigate(Routes.job(j.id)) } }
            if (jobs.size > 1) item {
                Text(stringResource(R.string.primary_job_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp))
            }
        }
    }
}

@Composable
private fun JobCard(j: JobEntity, primary: Boolean, onPrimary: () -> Unit, onClick: () -> Unit) {
    SectionCard(onClick = onClick, contentPadding = PaddingValues(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ColorDot(jobColor(j.colorIndex), size = 14)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(j.name, style = MaterialTheme.typography.titleMedium)
                val rate = when (j.payType) {
                    PayType.HOURLY -> stringResource(R.string.per_hour_x, formatMoney(j.hourlyRate, true))
                    else -> stringResource(R.string.per_month_x, formatMoney(j.monthlySalary))
                }
                Text(j.payType.label() + " · " + rate, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (j.archived) Pill(stringResource(R.string.archived), Modifier.padding(top = 4.dp))
            }
            IconButton(onClick = onPrimary) {
                Icon(if (primary) Icons.Default.Star else Icons.Default.StarBorder, stringResource(R.string.primary_job), tint = if (primary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

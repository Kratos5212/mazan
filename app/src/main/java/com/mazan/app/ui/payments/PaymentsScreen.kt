package com.mazan.app.ui.payments

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.ExtendedFloatingActionButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.mazan.app.AppContainer
import com.mazan.app.R
import com.mazan.app.data.DueItem
import com.mazan.app.data.PaymentCategory
import com.mazan.app.data.PaymentEntity
import com.mazan.app.data.Repository
import com.mazan.app.domain.IL_ZONE
import com.mazan.app.domain.Recurrence
import com.mazan.app.ui.Routes
import com.mazan.app.ui.components.EmptyState
import com.mazan.app.ui.components.MiniStat
import com.mazan.app.ui.components.MonthSwitcher
import com.mazan.app.ui.components.Pill
import com.mazan.app.ui.components.SectionCard
import com.mazan.app.ui.components.Segmented
import com.mazan.app.ui.components.appViewModel
import com.mazan.app.ui.formatDate
import com.mazan.app.ui.formatMoney
import com.mazan.app.ui.home.DueRow
import com.mazan.app.ui.icon
import com.mazan.app.ui.label
import com.mazan.app.ui.theme.Money
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

data class PaymentsState(val month: YearMonth, val payments: List<PaymentEntity>, val due: List<DueItem>)

class PaymentsViewModel(private val c: AppContainer) : ViewModel() {
    private val repo: Repository = c.repository
    val month = MutableStateFlow(YearMonth.now(IL_ZONE))
    val state: StateFlow<PaymentsState?> = combine(month, repo.payments, repo.marks) { m, p, marks ->
        PaymentsState(m, p, repo.dueItems(p, marks, m.atDay(1), m.atEndOfMonth()))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun toggle(item: DueItem) = viewModelScope.launch { repo.markPaid(item, !item.paid) }
}

private enum class PTab { MONTH, ALL, INSURANCE }

@Composable
fun PaymentsScreen(nav: NavController) {
    val vm = appViewModel { PaymentsViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(PTab.MONTH) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.tab_payments)) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { nav.navigate(Routes.payment(insurance = tab == PTab.INSURANCE)) },
                icon = { Icon(Icons.Default.Add, null) },
                text = { Text(stringResource(if (tab == PTab.INSURANCE) R.string.add_policy else R.string.add_payment)) },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        val s = state ?: return@Scaffold
        val active = s.payments.filter { !it.archived }
        LazyColumn(
            Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Segmented(
                    listOf(PTab.MONTH to stringResource(R.string.by_month), PTab.ALL to stringResource(R.string.all_payments), PTab.INSURANCE to stringResource(R.string.insurance)),
                    tab, { tab = it },
                )
            }
            when (tab) {
                PTab.MONTH -> {
                    item { MonthSwitcher(s.month, { vm.month.value = it }) }
                    val bills = s.due.filter { !it.payment.isIncome }
                    val total = bills.sumOf { it.effectiveAmount }
                    val paid = bills.filter { it.paid }.sumOf { it.effectiveAmount }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MiniStat(stringResource(R.string.total_due), formatMoney(total), Modifier.weight(1f))
                            MiniStat(stringResource(R.string.paid), formatMoney(paid), Modifier.weight(1f))
                            MiniStat(stringResource(R.string.remaining), formatMoney(total - paid), Modifier.weight(1f))
                        }
                    }
                    if (s.due.isEmpty()) item { EmptyState(Icons.Default.ReceiptLong, stringResource(R.string.no_payments_title), stringResource(R.string.no_payments_body)) }
                    else item {
                        SectionCard(contentPadding = PaddingValues(vertical = 8.dp, horizontal = 4.dp)) {
                            val today = LocalDate.now(IL_ZONE)
                            s.due.forEach { DueRow(it, today, vm::toggle) { d -> nav.navigate(Routes.payment(d.payment.id)) } }
                        }
                    }
                }
                PTab.ALL -> {
                    val expenses = active.filter { !it.isIncome }
                    val monthly = expenses.sumOf { it.amount * it.rule().monthlyFactor() }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MiniStat(stringResource(R.string.fixed_monthly), formatMoney(monthly), Modifier.weight(1f))
                            MiniStat(stringResource(R.string.per_year), formatMoney(monthly * 12), Modifier.weight(1f))
                        }
                    }
                    if (s.payments.isEmpty()) item { EmptyState(Icons.Default.ReceiptLong, stringResource(R.string.no_payments_title), stringResource(R.string.no_payments_body)) }
                    val groups = s.payments.sortedBy { it.archived }.groupBy { if (it.archived) null else it.category }
                    groups.forEach { (cat, list) ->
                        item(key = "h${cat?.name}") {
                            Text(cat?.label() ?: stringResource(R.string.archived), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                        }
                        items(list, key = { it.id }) { p -> PaymentCard(p) { nav.navigate(Routes.payment(p.id)) } }
                    }
                }
                PTab.INSURANCE -> {
                    val policies = active.filter { it.category == PaymentCategory.INSURANCE }
                    val monthly = policies.sumOf { it.amount * it.rule().monthlyFactor() }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MiniStat(stringResource(R.string.policies), policies.size.toString(), Modifier.weight(0.7f))
                            MiniStat(stringResource(R.string.per_month), formatMoney(monthly), Modifier.weight(1f))
                            MiniStat(stringResource(R.string.per_year), formatMoney(monthly * 12), Modifier.weight(1f))
                        }
                    }
                    if (policies.isEmpty()) item { EmptyState(Icons.Default.Shield, stringResource(R.string.no_policies_title), stringResource(R.string.no_policies_body)) }
                    policies.groupBy { it.provider.ifBlank { "—" } }.toSortedMap().forEach { (provider, list) ->
                        item(key = "p$provider") {
                            Text(provider, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                        }
                        items(list, key = { "i" + it.id }) { p -> PolicyCard(p) { nav.navigate(Routes.payment(p.id)) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryIcon(cat: PaymentCategory, income: Boolean) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(if (income) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) { Icon(cat.icon, null, tint = if (income) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(20.dp)) }
}

@Composable
fun recurrenceText(p: PaymentEntity): String = when (p.recurrence) {
    Recurrence.WEEKLY -> if (p.intervalCount > 1) stringResource(R.string.every_n_weeks, p.intervalCount) else p.recurrence.label()
    Recurrence.EVERY_N_MONTHS -> stringResource(R.string.every_n_months, p.intervalCount)
    Recurrence.YEARLY -> if (p.intervalCount > 1) stringResource(R.string.every_n_years, p.intervalCount) else p.recurrence.label()
    Recurrence.INSTALLMENTS -> stringResource(R.string.installments_x, p.installments ?: 1)
    else -> p.recurrence.label()
}

@Composable
private fun PaymentCard(p: PaymentEntity, onClick: () -> Unit) {
    val next = p.rule().nextOnOrAfter(LocalDate.now(IL_ZONE))
    SectionCard(onClick = onClick, contentPadding = PaddingValues(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CategoryIcon(p.category, p.isIncome)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(p.title, style = MaterialTheme.typography.bodyLarge)
                val today = LocalDate.now(IL_ZONE)
                val chequeText = if (p.method == com.mazan.app.data.PayMethod.CHEQUE && next != null) {
                    if (com.mazan.app.data.Cheques.covered(p, next)) {
                        com.mazan.app.data.Cheques.index(p, next)?.let { com.mazan.app.data.Cheques.number(p, it) }?.let { " · " + stringResource(R.string.cheque_no, it) } ?: ""
                    } else " · " + stringResource(R.string.cheque_missing)
                } else ""
                val left = com.mazan.app.data.Cheques.left(p, today)
                Text(
                    recurrenceText(p) + (next?.let { " · " + stringResource(R.string.next_x, formatDate(it)) } ?: " · " + stringResource(R.string.ended)) + chequeText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (left != null && left <= 2) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text((if (p.isIncome) "+" else "") + formatMoney(p.amount, decimals = p.amount % 1 != 0.0), style = MaterialTheme.typography.titleMedium.merge(Money),
                color = if (p.isIncome) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun PolicyCard(p: PaymentEntity, onClick: () -> Unit) {
    val today = LocalDate.now(IL_ZONE)
    SectionCard(onClick = onClick, contentPadding = PaddingValues(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CategoryIcon(PaymentCategory.INSURANCE, false)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(p.title, style = MaterialTheme.typography.bodyLarge)
                val parts = listOfNotNull(
                    p.insuranceType?.label(),
                    p.policyNumber.takeIf { it.isNotBlank() }?.let { stringResource(R.string.policy_no_x, it) },
                )
                if (parts.isNotEmpty()) Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                p.renewalEpochDay?.let { LocalDate.ofEpochDay(it) }?.let { d ->
                    val days = ChronoUnit.DAYS.between(today, d)
                    Pill(
                        if (days < 0) stringResource(R.string.expired) else stringResource(R.string.renews_in, days),
                        Modifier.padding(top = 4.dp),
                        container = if (days in 0..30 || days < 0) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                        content = if (days in 0..30 || days < 0) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(formatMoney(p.amount, decimals = p.amount % 1 != 0.0), style = MaterialTheme.typography.titleMedium.merge(Money))
                Text(recurrenceText(p), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

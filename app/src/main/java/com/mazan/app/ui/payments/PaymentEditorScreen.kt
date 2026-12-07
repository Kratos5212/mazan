package com.mazan.app.ui.payments

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mazan.app.AppContainer
import com.mazan.app.R
import com.mazan.app.data.Cheques
import com.mazan.app.data.InsuranceType
import com.mazan.app.data.PayMethod
import com.mazan.app.data.PaymentCategory
import com.mazan.app.data.PaymentEntity
import com.mazan.app.domain.IL_ZONE
import com.mazan.app.domain.Recurrence
import com.mazan.app.ui.Providers
import com.mazan.app.ui.cleanString
import com.mazan.app.ui.components.BackTopBar
import com.mazan.app.ui.components.ConfirmDialog
import com.mazan.app.ui.components.DateField
import com.mazan.app.ui.components.DropdownField
import com.mazan.app.ui.components.NumberField
import com.mazan.app.ui.components.SectionHeader
import com.mazan.app.ui.components.Segmented
import com.mazan.app.ui.components.SuggestField
import com.mazan.app.ui.components.SwitchRow
import com.mazan.app.ui.components.TextInput
import com.mazan.app.ui.components.appViewModel
import com.mazan.app.ui.formatMoney
import com.mazan.app.ui.label
import com.mazan.app.ui.parseDouble
import kotlinx.coroutines.launch
import java.time.LocalDate

class PaymentEditorViewModel(private val c: AppContainer) : ViewModel() {
    suspend fun load(id: Long) = c.repository.payment(id)
    fun save(p: PaymentEntity, done: () -> Unit) = viewModelScope.launch { c.repository.savePayment(p); done() }
    fun delete(p: PaymentEntity, done: () -> Unit) = viewModelScope.launch { c.repository.deletePayment(p); done() }
}

@Composable
fun PaymentEditorScreen(id: Long, insurance: Boolean, onDone: () -> Unit) {
    val vm = appViewModel(key = "pay$id") { PaymentEditorViewModel(it) }
    var original by remember { mutableStateOf<PaymentEntity?>(null) }
    var loaded by remember { mutableStateOf(id == 0L) }
    var isIncome by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(if (insurance) PaymentCategory.INSURANCE else PaymentCategory.OTHER) }
    var recurrence by remember { mutableStateOf(Recurrence.MONTHLY) }
    var interval by remember { mutableStateOf("1") }
    var installments by remember { mutableStateOf("3") }
    var start by remember { mutableStateOf(LocalDate.now(IL_ZONE)) }
    var end by remember { mutableStateOf<LocalDate?>(null) }
    var autoPay by remember { mutableStateOf(false) }
    var reminder by remember { mutableStateOf(1) }
    var provider by remember { mutableStateOf("") }
    var policy by remember { mutableStateOf("") }
    var insType by remember { mutableStateOf(InsuranceType.HEALTH) }
    var renewal by remember { mutableStateOf<LocalDate?>(null) }
    var note by remember { mutableStateOf("") }
    var method by remember { mutableStateOf(PayMethod.OTHER) }
    var chequeFirst by remember { mutableStateOf("") }
    var chequeCount by remember { mutableStateOf("12") }
    var chequeFrom by remember { mutableStateOf<LocalDate?>(null) }
    var archived by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val context = LocalContext.current

    LaunchedEffect(id) {
        if (id != 0L) vm.load(id)?.let { p ->
            original = p; isIncome = p.isIncome; title = p.title; amount = p.amount.cleanString(); category = p.category
            recurrence = p.recurrence; interval = p.intervalCount.toString(); installments = (p.installments ?: 3).toString()
            start = LocalDate.ofEpochDay(p.startEpochDay); end = p.endEpochDay?.let(LocalDate::ofEpochDay)
            autoPay = p.autoPay; reminder = p.reminderDaysBefore; provider = p.provider; policy = p.policyNumber
            insType = p.insuranceType ?: InsuranceType.OTHER; renewal = p.renewalEpochDay?.let(LocalDate::ofEpochDay)
            note = p.note; archived = p.archived
            method = p.method; chequeFirst = p.chequeFirstNumber; chequeCount = p.chequeCount?.toString() ?: "12"
            chequeFrom = p.chequeFromEpochDay?.let(LocalDate::ofEpochDay)
        }
        loaded = true
    }
    if (!loaded) return
    val isInsurance = category == PaymentCategory.INSURANCE
    val valid = title.isNotBlank() && (parseDouble(amount) ?: 0.0) > 0

    fun build() = (original ?: PaymentEntity(title = "", amount = 0.0, startEpochDay = start.toEpochDay())).copy(
        title = title.trim(), amount = parseDouble(amount) ?: 0.0, category = if (isIncome) PaymentCategory.INCOME else category,
        isIncome = isIncome, recurrence = recurrence, intervalCount = interval.toIntOrNull()?.coerceAtLeast(1) ?: 1,
        installments = if (recurrence == Recurrence.INSTALLMENTS) installments.toIntOrNull()?.coerceAtLeast(1) ?: 1 else null,
        startEpochDay = start.toEpochDay(), endEpochDay = end?.toEpochDay(), autoPay = autoPay, reminderDaysBefore = reminder,
        provider = if (isInsurance) provider.trim() else provider.trim(), policyNumber = if (isInsurance) policy.trim() else "",
        insuranceType = if (isInsurance) insType else null, renewalEpochDay = if (isInsurance) renewal?.toEpochDay() else null,
        note = note.trim(), archived = archived,
        method = if (isIncome) PayMethod.OTHER else method,
        chequeFirstNumber = if (method == PayMethod.CHEQUE) chequeFirst.trim() else "",
        chequeCount = if (method == PayMethod.CHEQUE) chequeCount.toIntOrNull()?.coerceAtLeast(1) else null,
        chequeFromEpochDay = if (method == PayMethod.CHEQUE) (chequeFrom ?: start).toEpochDay() else null,
    )

    Scaffold(
        topBar = {
            BackTopBar(
                stringResource(when { original != null -> R.string.edit_payment; isInsurance -> R.string.add_policy; else -> R.string.add_payment }),
                onDone,
            ) { if (original != null) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, stringResource(R.string.delete)) } }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!insurance || original != null) Segmented(listOf(false to stringResource(R.string.expense), true to stringResource(R.string.income)), isIncome, { isIncome = it })
            TextInput(title, { title = it }, stringResource(R.string.title), supporting = if (isInsurance) stringResource(R.string.policy_title_hint) else null)
            NumberField(amount, { amount = it }, stringResource(R.string.amount), prefix = "₪")
            if (!isIncome) DropdownField(stringResource(R.string.category), PaymentCategory.entries.filter { it != PaymentCategory.INCOME }, category, { category = it }, { it.label() })

            if (isInsurance && !isIncome) {
                SectionHeader(stringResource(R.string.policy_details))
                SuggestField(stringResource(R.string.insurance_company), provider, { provider = it }, Providers.insurers)
                DropdownField(stringResource(R.string.insurance_type), InsuranceType.entries, insType, { insType = it }, { it.label() })
                TextInput(policy, { policy = it }, stringResource(R.string.policy_number))
                DateField(stringResource(R.string.renewal_date), renewal, { renewal = it })
            }

            SectionHeader(stringResource(R.string.schedule))
            DropdownField(stringResource(R.string.repeats), Recurrence.entries, recurrence, { recurrence = it }, { it.label() })
            when (recurrence) {
                Recurrence.WEEKLY -> NumberField(interval, { interval = it }, stringResource(R.string.every_how_many_weeks), integer = true)
                Recurrence.EVERY_N_MONTHS -> NumberField(interval, { interval = it }, stringResource(R.string.every_how_many_months), integer = true)
                Recurrence.YEARLY -> NumberField(interval, { interval = it }, stringResource(R.string.every_how_many_years), integer = true)
                Recurrence.INSTALLMENTS -> {
                    NumberField(installments, { installments = it }, stringResource(R.string.number_of_installments), integer = true)
                    val n = installments.toIntOrNull() ?: 0
                    val a = parseDouble(amount) ?: 0.0
                    if (n > 0 && a > 0) Text(stringResource(R.string.installments_total, formatMoney(a * n)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else -> {}
            }
            DateField(stringResource(if (recurrence == Recurrence.ONCE) R.string.due_date else R.string.first_due_date), start, { start = it })
            if (recurrence != Recurrence.ONCE && recurrence != Recurrence.INSTALLMENTS) {
                Row {
                    DateField(stringResource(R.string.end_date_optional), end, { end = it }, Modifier.weight(1f), placeholder = stringResource(R.string.no_end))
                    if (end != null) TextButton(onClick = { end = null }) { Text(stringResource(R.string.clear)) }
                }
            }
            if (!isIncome) {
                DropdownField(stringResource(R.string.pay_method), PayMethod.entries, method, {
                    method = it
                    if (it == PayMethod.STANDING_ORDER || it == PayMethod.CREDIT_CARD) autoPay = true
                }, { it.label() })
                if (method == PayMethod.CHEQUE) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        NumberField(chequeFirst, { chequeFirst = it.filter(Char::isDigit) }, stringResource(R.string.cheque_first_number), Modifier.weight(1f), integer = true)
                        NumberField(chequeCount, { chequeCount = it }, stringResource(R.string.cheque_count), Modifier.weight(0.7f), integer = true)
                    }
                    DateField(stringResource(R.string.cheque_from), chequeFrom ?: start, { chequeFrom = it })
                    Text(stringResource(R.string.cheque_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (original != null) OutlinedButton(onClick = {
                        val next = Cheques.newBatch(build(), LocalDate.now(IL_ZONE))
                        chequeFirst = next.chequeFirstNumber; chequeCount = next.chequeCount?.toString() ?: chequeCount
                        chequeFrom = next.chequeFromEpochDay?.let(LocalDate::ofEpochDay)
                    }) { Text(stringResource(R.string.new_cheques)) }
                }
                SwitchRow(stringResource(R.string.auto_pay), autoPay, { autoPay = it }, subtitle = stringResource(R.string.auto_pay_hint))
                DropdownField(stringResource(R.string.remind_me), listOf(0, 1, 2, 3, 5, 7), reminder, { reminder = it }, {
                    if (it == 0) stringResource(R.string.on_due_day) else stringResource(R.string.days_before, it)
                })
            }
            TextInput(note, { note = it }, stringResource(R.string.note), singleLine = false)
            if (original != null) SwitchRow(stringResource(R.string.archive), archived, { archived = it }, subtitle = stringResource(R.string.archive_payment_hint))
            Button(onClick = { vm.save(build(), onDone) }, enabled = valid, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.save)) }
            if (original != null) OutlinedButton(
                onClick = { confirmDelete = true },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
            ) {
                Icon(Icons.Default.Delete, null); Spacer(Modifier.width(6.dp))
                Text(stringResource(if (original?.category == PaymentCategory.INSURANCE) R.string.delete_policy else R.string.delete_payment))
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    if (confirmDelete) ConfirmDialog(
        stringResource(R.string.delete_payment_q), stringResource(R.string.delete_payment_text), stringResource(R.string.delete),
        onConfirm = {
            original?.let {
                vm.delete(it) {
                    android.widget.Toast.makeText(context, context.getString(R.string.deleted), android.widget.Toast.LENGTH_SHORT).show()
                    onDone()
                }
            }
        },
        onDismiss = { confirmDelete = false },
    )
}

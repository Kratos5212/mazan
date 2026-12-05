package com.mazan.app.ui.settings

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
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mazan.app.R
import com.mazan.app.domain.LawParams
import com.mazan.app.domain.TaxBracket
import com.mazan.app.ui.cleanString
import com.mazan.app.ui.components.BackTopBar
import com.mazan.app.ui.components.Banner
import com.mazan.app.ui.components.BannerKind
import com.mazan.app.ui.components.NumberField
import com.mazan.app.ui.components.SectionHeader
import com.mazan.app.ui.components.appViewModel
import com.mazan.app.ui.parseDouble

/** Field id -> (label, getter, setter). Percent fields are shown as % but stored as fractions. */
private class LawField(val label: Int, val get: (LawParams) -> Double, val set: (LawParams, Double) -> LawParams, val percent: Boolean = false)

private val fields = listOf(
    LawField(R.string.lp_credit_point, { it.creditPointValue }, { p, v -> p.copy(creditPointValue = v) }),
    LawField(R.string.lp_surtax_threshold, { it.surtaxMonthlyThreshold }, { p, v -> p.copy(surtaxMonthlyThreshold = v) }),
    LawField(R.string.lp_bl_reduced_threshold, { it.blReducedThreshold }, { p, v -> p.copy(blReducedThreshold = v) }),
    LawField(R.string.lp_bl_max, { it.blMaxIncome }, { p, v -> p.copy(blMaxIncome = v) }),
    LawField(R.string.lp_bl_reduced_rate, { it.blReducedRate }, { p, v -> p.copy(blReducedRate = v) }, true),
    LawField(R.string.lp_bl_full_rate, { it.blFullRate }, { p, v -> p.copy(blFullRate = v) }, true),
    LawField(R.string.lp_health_reduced_rate, { it.healthReducedRate }, { p, v -> p.copy(healthReducedRate = v) }, true),
    LawField(R.string.lp_health_full_rate, { it.healthFullRate }, { p, v -> p.copy(healthFullRate = v) }, true),
    LawField(R.string.lp_min_wage_hourly, { it.minimumWageHourly }, { p, v -> p.copy(minimumWageHourly = v) }),
    LawField(R.string.lp_min_wage_monthly, { it.minimumWageMonthly }, { p, v -> p.copy(minimumWageMonthly = v) }),
    LawField(R.string.lp_travel_max, { it.travelDailyMax }, { p, v -> p.copy(travelDailyMax = v) }),
    LawField(R.string.lp_recuperation, { it.recuperationDayValue }, { p, v -> p.copy(recuperationDayValue = v) }),
    LawField(R.string.lp_divisor, { it.monthlyHoursDivisor }, { p, v -> p.copy(monthlyHoursDivisor = v) }),
    LawField(R.string.lp_weekly_hours, { it.weeklyHours }, { p, v -> p.copy(weeklyHours = v) }),
    LawField(R.string.lp_daily_5, { it.dailyHours5Day }, { p, v -> p.copy(dailyHours5Day = v) }),
    LawField(R.string.lp_daily_6, { it.dailyHours6Day }, { p, v -> p.copy(dailyHours6Day = v) }),
    LawField(R.string.lp_night_hours, { it.nightShiftHours }, { p, v -> p.copy(nightShiftHours = v) }),
    LawField(R.string.lp_pension_cap, { it.pensionCreditSalaryCap }, { p, v -> p.copy(pensionCreditSalaryCap = v) }),
    LawField(R.string.lp_employer_pension, { it.employerPensionPct }, { p, v -> p.copy(employerPensionPct = v) }),
    LawField(R.string.lp_employer_severance, { it.employerSeverancePct }, { p, v -> p.copy(employerSeverancePct = v) }),
)

private fun pct(v: Double) = (Math.round(v * 100_000.0) / 1000.0).cleanString()

@Composable
fun LawParamsScreen(year: Int, onDone: () -> Unit) {
    val vm = appViewModel { SettingsViewModel(it) }
    var base by remember { mutableStateOf<LawParams?>(null) }
    var customized by remember { mutableStateOf(false) }
    val values = remember { mutableStateMapOf<Int, String>() }
    val brackets = remember { mutableStateListOf<Pair<String, String>>() }

    fun fill(p: LawParams) {
        fields.forEachIndexed { i, f -> values[i] = if (f.percent) pct(f.get(p)) else f.get(p).cleanString() }
        brackets.clear()
        p.taxBrackets.forEach { b -> brackets += (if (b.upTo >= Double.MAX_VALUE / 2) "" else b.upTo.cleanString()) to pct(b.rate) }
    }

    LaunchedEffect(year) {
        val s = vm.c.settings.current()
        customized = s.lawOverrides.containsKey(year)
        val p = s.law(year)
        base = p
        fill(p)
    }
    val b = base ?: return

    fun build(): LawParams {
        var p = b.copy(year = year)
        fields.forEachIndexed { i, f ->
            val v = parseDouble(values[i] ?: "") ?: return@forEachIndexed
            p = f.set(p, if (f.percent) v / 100.0 else v)
        }
        val br = brackets.mapNotNull { (upTo, rate) ->
            val r = parseDouble(rate) ?: return@mapNotNull null
            TaxBracket(parseDouble(upTo) ?: Double.MAX_VALUE, r / 100.0)
        }.sortedBy { it.upTo }
        return if (br.isNotEmpty()) p.copy(taxBrackets = br) else p
    }

    Scaffold(topBar = { BackTopBar(stringResource(R.string.tax_year_x, year), onDone) }, containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Banner(
                stringResource(if (LawParams.BUILT_IN.containsKey(year) || customized) R.string.lp_intro else R.string.lp_intro_copied),
                if (LawParams.BUILT_IN.containsKey(year) || customized) BannerKind.INFO else BannerKind.WARNING,
            )
            SectionHeader(stringResource(R.string.lp_brackets))
            brackets.forEachIndexed { i, (upTo, rate) ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NumberField(upTo, { brackets[i] = it to rate }, stringResource(R.string.lp_up_to), Modifier.weight(1.4f), prefix = "₪",
                        supporting = if (i == brackets.lastIndex) stringResource(R.string.lp_top_bracket) else null)
                    NumberField(rate, { brackets[i] = upTo to it }, stringResource(R.string.lp_rate), Modifier.weight(1f), suffix = "%")
                }
            }
            SectionHeader(stringResource(R.string.lp_other))
            fields.forEachIndexed { i, f ->
                NumberField(values[i] ?: "", { values[i] = it }, stringResource(f.label), suffix = if (f.percent) "%" else null)
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = {
                val p = build()
                vm.update { it.copy(lawOverrides = it.lawOverrides + (year to p)) }
                onDone()
            }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.save)) }
            if (customized) OutlinedButton(onClick = {
                vm.update { it.copy(lawOverrides = it.lawOverrides - year) }
                onDone()
            }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.lp_reset)) }
            Spacer(Modifier.height(24.dp))
        }
    }
}

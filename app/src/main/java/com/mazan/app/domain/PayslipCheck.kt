package com.mazan.app.domain

import kotlin.math.abs
import kotlin.math.max

/** Values read from a real payslip. Any field may be missing. */
data class PayslipValues(
    val gross: Double? = null,
    val net: Double? = null,
    val incomeTax: Double? = null,
    val nationalInsurance: Double? = null,
    val healthTax: Double? = null,
    val pensionEmployee: Double? = null,
    val studyFund: Double? = null,
    val hoursTotal: Double? = null,
    val hours100: Double? = null,
    val hours125: Double? = null,
    val hours150: Double? = null,
    val hours175: Double? = null,
    val hours200: Double? = null,
    val travel: Double? = null,
    val hourlyRate: Double? = null,
    /** Salary advances deducted on the payslip (מפרעות). */
    val advances: Double? = null,
)

enum class CheckField(val isMoney: Boolean, val higherIsBetterForYou: Boolean) {
    GROSS(true, true), NET(true, true), INCOME_TAX(true, false), NATIONAL_INSURANCE(true, false),
    HEALTH_TAX(true, false), PENSION(true, true), STUDY_FUND(true, true), TRAVEL(true, true),
    HOURLY_RATE(true, true), HOURS_TOTAL(false, true), HOURS_100(false, true), HOURS_125(false, true),
    HOURS_150(false, true), HOURS_175(false, true), HOURS_200(false, true),
}

enum class CheckStatus { OK, AGAINST_YOU, IN_YOUR_FAVOR }

data class CheckItem(val field: CheckField, val expected: Double, val actual: Double, val status: CheckStatus) {
    val diff get() = actual - expected
}

object PayslipCheck {
    /** [advances]: advances recorded in the app; the payslip's own figure wins. Payslip "net" is net-to-pay, after advances. */
    fun compare(r: JobMonthResult, p: PayslipValues, rate: Double?, advances: Double = 0.0): List<CheckItem> {
        val adv = p.advances ?: advances
        val pct = r.grid.byPercent().mapValues { it.value / 60.0 }
        val pairs = listOf(
            CheckField.GROSS to (r.gross to p.gross),
            CheckField.NET to (r.net - adv to p.net),
            CheckField.INCOME_TAX to (r.incomeTax to p.incomeTax),
            CheckField.NATIONAL_INSURANCE to (r.nationalInsurance to p.nationalInsurance),
            CheckField.HEALTH_TAX to (r.healthTax to p.healthTax),
            CheckField.PENSION to (r.pensionEmployee to p.pensionEmployee),
            CheckField.STUDY_FUND to (r.studyFundEmployee to p.studyFund),
            CheckField.TRAVEL to (r.travel to p.travel),
            CheckField.HOURLY_RATE to ((rate ?: 0.0) to p.hourlyRate),
            CheckField.HOURS_TOTAL to (r.workedMinutes / 60.0 to p.hoursTotal),
            CheckField.HOURS_100 to (pct.getValue(100) to p.hours100),
            CheckField.HOURS_125 to (pct.getValue(125) to p.hours125),
            CheckField.HOURS_150 to (pct.getValue(150) to p.hours150),
            CheckField.HOURS_175 to (pct.getValue(175) to p.hours175),
            CheckField.HOURS_200 to (pct.getValue(200) to p.hours200),
        )
        return pairs.mapNotNull { (field, v) ->
            val (expected, actual) = v
            if (actual == null) return@mapNotNull null
            if (field == CheckField.HOURLY_RATE && (rate == null || rate == 0.0)) return@mapNotNull null
            val tol = if (field.isMoney) max(10.0, abs(expected) * 0.02) else 0.5
            val d = actual - expected
            val status = when {
                abs(d) <= tol -> CheckStatus.OK
                (d > 0) == field.higherIsBetterForYou -> CheckStatus.IN_YOUR_FAVOR
                else -> CheckStatus.AGAINST_YOU
            }
            CheckItem(field, expected, actual, status)
        }
    }
}

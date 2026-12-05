package com.mazan.app.domain

import kotlinx.serialization.Serializable

/** One income-tax bracket: income up to [upTo] (monthly, NIS) is taxed at [rate]. */
@Serializable
data class TaxBracket(val upTo: Double, val rate: Double)

/**
 * All the numbers Israeli law/regulations change from year to year.
 * Every value is editable from Settings → Law parameters, so a new tax year
 * is a data change, not a code change.
 */
@Serializable
data class LawParams(
    val year: Int,
    /** Monthly brackets, ascending. The last bracket should have upTo = Double.MAX_VALUE. */
    val taxBrackets: List<TaxBracket>,
    val surtaxMonthlyThreshold: Double,
    val surtaxRate: Double = 0.03,
    val creditPointValue: Double,
    /** Bituach Leumi + health tax (employee share). */
    val blReducedThreshold: Double,
    val blMaxIncome: Double,
    val blReducedRate: Double = 0.0104,
    val blFullRate: Double = 0.07,
    val healthReducedRate: Double = 0.0323,
    val healthFullRate: Double = 0.0517,
    val minimumWageHourly: Double,
    val minimumWageMonthly: Double,
    val travelDailyMax: Double,
    val recuperationDayValue: Double,
    /** Divisor for a monthly salary's hourly value (182 since the 42-hour week). */
    val monthlyHoursDivisor: Double = 182.0,
    val weeklyHours: Double = 42.0,
    val dailyHours5Day: Double = 8.6,
    val dailyHours6Day: Double = 8.0,
    val nightShiftHours: Double = 7.0,
    /** Pension tax credit: 35% of employee deposits up to 7% of salary, salary capped at this. */
    val pensionCreditRate: Double = 0.35,
    val pensionCreditSalaryPct: Double = 0.07,
    val pensionCreditSalaryCap: Double = 9_700.0,
    val employerPensionPct: Double = 6.5,
    val employerSeverancePct: Double = 6.0,
) {
    companion object {
        private const val TOP = Double.MAX_VALUE

        val Y2025 = LawParams(
            year = 2025,
            taxBrackets = listOf(
                TaxBracket(7_010.0, 0.10),
                TaxBracket(10_060.0, 0.14),
                TaxBracket(16_150.0, 0.20),
                TaxBracket(22_440.0, 0.31),
                TaxBracket(46_690.0, 0.35),
                TaxBracket(TOP, 0.47),
            ),
            surtaxMonthlyThreshold = 60_130.0,
            creditPointValue = 242.0,
            blReducedThreshold = 7_522.0,
            blMaxIncome = 50_695.0,
            minimumWageHourly = 34.32,
            minimumWageMonthly = 6_247.67,
            travelDailyMax = 22.60,
            recuperationDayValue = 418.0,
        )

        /**
         * 2026: the 20% bracket was widened to 19,000 and the 31% bracket to 25,100
         * (retroactive to 1.1.2026). Credit point value frozen at 242.
         * Minimum wage from 1.4.2026: 35.40/h, 6,443.85/month.
         */
        val Y2026 = LawParams(
            year = 2026,
            taxBrackets = listOf(
                TaxBracket(7_010.0, 0.10),
                TaxBracket(10_060.0, 0.14),
                TaxBracket(19_000.0, 0.20),
                TaxBracket(25_100.0, 0.31),
                TaxBracket(46_690.0, 0.35),
                TaxBracket(TOP, 0.47),
            ),
            surtaxMonthlyThreshold = 60_130.0,
            creditPointValue = 242.0,
            blReducedThreshold = 7_703.0,
            blMaxIncome = 51_910.0,
            minimumWageHourly = 35.40,
            minimumWageMonthly = 6_443.85,
            travelDailyMax = 22.60,
            recuperationDayValue = 418.0,
        )

        val BUILT_IN: Map<Int, LawParams> = listOf(Y2025, Y2026).associateBy { it.year }

        /** Params for [year]: user override, else built-in, else the closest earlier built-in year. */
        fun forYear(year: Int, overrides: Map<Int, LawParams> = emptyMap()): LawParams =
            overrides[year] ?: BUILT_IN[year]
            ?: (overrides + BUILT_IN).filterKeys { it <= year }.maxByOrNull { it.key }?.value?.copy(year = year)
            ?: BUILT_IN.values.minBy { it.year }.copy(year = year)
    }
}

package com.mazan.app.data

enum class AdvanceSource { NONE, PAYSLIP, MANUAL, FIXED }

/**
 * A job's salary advances for one month. Sources are never added together:
 * payslip figure > advances recorded in the app > the job's fixed monthly advance.
 */
data class JobAdvance(
    val amount: Double,
    val source: AdvanceSource,
    /** Sum of advances recorded in the app for the month. */
    val recorded: Double,
    /** What the app would use without the payslip (for checking the payslip against it). */
    val withoutPayslip: Double,
) {
    companion object {
        val NONE = JobAdvance(0.0, AdvanceSource.NONE, 0.0, 0.0)

        fun of(payslipAdvances: Double?, recorded: Double, fixed: Double, hasResult: Boolean): JobAdvance {
            val (base, baseSource) = when {
                recorded > 0 -> recorded to AdvanceSource.MANUAL
                fixed > 0 && hasResult -> fixed to AdvanceSource.FIXED
                else -> 0.0 to AdvanceSource.NONE
            }
            return if (payslipAdvances != null) JobAdvance(payslipAdvances, AdvanceSource.PAYSLIP, recorded, base)
            else JobAdvance(base, baseSource, recorded, base)
        }
    }
}

enum class MealsSource { PAYSLIP, ESTIMATE }

/** Voluntary deductions besides advances (ניכויי רשות): meals and anything else on the payslip. */
data class VoluntaryInfo(val meals: Double, val mealsSource: MealsSource, val other: Double) {
    val total get() = meals + other

    companion object {
        /** Payslip meals win over the estimate from the job settings; null when there's nothing to deduct. */
        fun of(payslipMeals: Double?, estimate: Double, payslipOther: Double?): VoluntaryInfo? {
            val meals = payslipMeals ?: estimate
            val other = payslipOther ?: 0.0
            if (meals <= 0 && other <= 0) return null
            return VoluntaryInfo(meals, if (payslipMeals != null) MealsSource.PAYSLIP else MealsSource.ESTIMATE, other)
        }
    }
}

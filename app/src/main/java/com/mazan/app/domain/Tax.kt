package com.mazan.app.domain

import kotlin.math.max
import kotlin.math.min

object Tax {
    /** Progressive tax on monthly income, before credits. */
    fun bracketTax(income: Double, law: LawParams): Double {
        var tax = 0.0
        var lower = 0.0
        for (b in law.taxBrackets) {
            if (income <= lower) break
            val top = min(income, b.upTo)
            tax += (top - lower) * b.rate
            lower = b.upTo
        }
        if (income > law.surtaxMonthlyThreshold) tax += (income - law.surtaxMonthlyThreshold) * law.surtaxRate
        return tax
    }

    fun pensionCredit(employeeDeposit: Double, salary: Double, law: LawParams): Double {
        val eligibleSalary = min(salary, law.pensionCreditSalaryCap)
        return law.pensionCreditRate * min(employeeDeposit, eligibleSalary * law.pensionCreditSalaryPct)
    }

    fun incomeTax(taxable: Double, creditPoints: Double, pensionEmployee: Double, pensionable: Double, law: LawParams): Double {
        val gross = bracketTax(taxable, law)
        val credits = creditPoints * law.creditPointValue + pensionCredit(pensionEmployee, pensionable, law)
        return max(0.0, gross - credits)
    }

    /** Employee share: (Bituach Leumi, health tax). */
    fun nationalInsurance(gross: Double, law: LawParams): Pair<Double, Double> {
        val income = min(max(gross, 0.0), law.blMaxIncome)
        val reduced = min(income, law.blReducedThreshold)
        val full = max(0.0, income - law.blReducedThreshold)
        return Pair(
            reduced * law.blReducedRate + full * law.blFullRate,
            reduced * law.healthReducedRate + full * law.healthFullRate,
        )
    }
}

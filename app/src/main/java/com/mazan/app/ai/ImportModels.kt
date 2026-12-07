package com.mazan.app.ai

import kotlinx.serialization.Serializable

@Serializable
data class ImportResult(
    val documentType: String = "other",
    val summary: String = "",
    /** Legacy single payslip; [allPayslips] merges it with [payslips]. */
    val payslip: ParsedPayslip? = null,
    val payslips: List<ParsedPayslip> = emptyList(),
    val shifts: List<ParsedShift> = emptyList(),
    val payments: List<ParsedPayment> = emptyList(),
) {
    val allPayslips: List<ParsedPayslip> get() = (payslips + listOfNotNull(payslip)).filter { it.hasData }
}

@Serializable
data class ParsedPayslip(
    val employer: String? = null,
    val year: Int? = null,
    val month: Int? = null,
    val gross: Double? = null,
    val net: Double? = null,
    val incomeTax: Double? = null,
    val nationalInsurance: Double? = null,
    val healthTax: Double? = null,
    val pensionEmployee: Double? = null,
    val studyFundEmployee: Double? = null,
    val hoursTotal: Double? = null,
    val hours100: Double? = null,
    val hours125: Double? = null,
    val hours150: Double? = null,
    val hours175: Double? = null,
    val hours200: Double? = null,
    val hourlyRate: Double? = null,
    val monthlySalary: Double? = null,
    val travel: Double? = null,
    val creditPoints: Double? = null,
    val advances: Double? = null,
    val travelPerDay: Double? = null,
    val workDays: Double? = null,
    val pensionEmployeePct: Double? = null,
    val studyFundEmployeePct: Double? = null,
    val jobScopePct: Double? = null,
    val startDate: String? = null,
    val fixedTaxRatePct: Double? = null,
    val globalOvertimePay: Double? = null,
    val pensionProvider: String? = null,
    val studyFundProvider: String? = null,
    val netSalary: Double? = null,
    val meals: Double? = null,
    val otherDeductions: Double? = null,
    val bonus: Double? = null,
    val employerPension: Double? = null,
    val severance: Double? = null,
    val pensionableSalary: Double? = null,
    val vacationBalance: Double? = null,
    val sickBalance: Double? = null,
    /** The travel line is a fixed monthly sum (quantity 1), not per day. */
    val travelIsMonthly: Boolean? = null,
    /** Which picked file this payslip came from (set by the app, not by Gemini; kept by [fill]). */
    val sourceIndex: Int? = null,
) {
    val hasData: Boolean get() = listOf(gross, net, incomeTax, nationalInsurance, healthTax, pensionEmployee, studyFundEmployee, hoursTotal, hourlyRate, monthlySalary, travel).any { it != null }

    /** Fills every missing field from [o]. */
    fun fill(o: ParsedPayslip) = ParsedPayslip(
        employer ?: o.employer, year ?: o.year, month ?: o.month, gross ?: o.gross, net ?: o.net, incomeTax ?: o.incomeTax,
        nationalInsurance ?: o.nationalInsurance, healthTax ?: o.healthTax, pensionEmployee ?: o.pensionEmployee,
        studyFundEmployee ?: o.studyFundEmployee, hoursTotal ?: o.hoursTotal, hours100 ?: o.hours100, hours125 ?: o.hours125,
        hours150 ?: o.hours150, hours175 ?: o.hours175, hours200 ?: o.hours200, hourlyRate ?: o.hourlyRate,
        monthlySalary ?: o.monthlySalary, travel ?: o.travel, creditPoints ?: o.creditPoints, advances ?: o.advances,
        travelPerDay ?: o.travelPerDay, workDays ?: o.workDays, pensionEmployeePct ?: o.pensionEmployeePct,
        studyFundEmployeePct ?: o.studyFundEmployeePct, jobScopePct ?: o.jobScopePct, startDate ?: o.startDate,
        fixedTaxRatePct ?: o.fixedTaxRatePct, globalOvertimePay ?: o.globalOvertimePay,
        pensionProvider ?: o.pensionProvider, studyFundProvider ?: o.studyFundProvider,
        netSalary = netSalary ?: o.netSalary, meals = meals ?: o.meals, otherDeductions = otherDeductions ?: o.otherDeductions,
        bonus = bonus ?: o.bonus, employerPension = employerPension ?: o.employerPension, severance = severance ?: o.severance,
        pensionableSalary = pensionableSalary ?: o.pensionableSalary, vacationBalance = vacationBalance ?: o.vacationBalance,
        sickBalance = sickBalance ?: o.sickBalance, travelIsMonthly = travelIsMonthly ?: o.travelIsMonthly,
        sourceIndex = sourceIndex ?: o.sourceIndex,
    )
}

/** Marks every payslip of a file's result with the file's index, so the saved payslip can keep that file. */
fun ImportResult.taggedWith(index: Int) = copy(
    payslip = payslip?.copy(sourceIndex = index),
    payslips = payslips.map { it.copy(sourceIndex = index) },
)

@Serializable
data class ParsedShift(
    val date: String,
    val start: String,
    val end: String,
    val breakMinutes: Int? = null,
    val note: String? = null,
    val tips: Double? = null,
    val bonus: Double? = null,
)

@Serializable
data class ParsedPayment(
    val title: String,
    val amount: Double,
    val dueDate: String? = null,
    val recurrence: String? = null,
    val intervalCount: Int? = null,
    val installments: Int? = null,
    val category: String? = null,
    val isIncome: Boolean? = null,
    val provider: String? = null,
    val policyNumber: String? = null,
    val insuranceType: String? = null,
    val renewalDate: String? = null,
    val method: String? = null,
    val chequeNumber: String? = null,
    val chequeCount: Int? = null,
)

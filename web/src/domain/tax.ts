import type { LawParams } from './law'

export function bracketTax(income: number, law: LawParams): number {
  let tax = 0, lower = 0
  for (const b of law.taxBrackets) {
    if (income <= lower) break
    tax += (Math.min(income, b.upTo) - lower) * b.rate
    lower = b.upTo
  }
  if (income > law.surtaxMonthlyThreshold) tax += (income - law.surtaxMonthlyThreshold) * law.surtaxRate
  return tax
}

export function pensionCredit(employeeDeposit: number, salary: number, law: LawParams): number {
  const eligible = Math.min(salary, law.pensionCreditSalaryCap)
  return law.pensionCreditRate * Math.min(employeeDeposit, eligible * law.pensionCreditSalaryPct)
}

export function incomeTax(taxable: number, creditPoints: number, pensionEmployee: number, pensionable: number, law: LawParams): number {
  const credits = creditPoints * law.creditPointValue + pensionCredit(pensionEmployee, pensionable, law)
  return Math.max(0, bracketTax(taxable, law) - credits)
}

/** Employee share: [Bituach Leumi, health tax]. */
export function nationalInsurance(gross: number, law: LawParams): [number, number] {
  const income = Math.min(Math.max(gross, 0), law.blMaxIncome)
  const reduced = Math.min(income, law.blReducedThreshold)
  const full = Math.max(0, income - law.blReducedThreshold)
  return [reduced * law.blReducedRate + full * law.blFullRate, reduced * law.healthReducedRate + full * law.healthFullRate]
}

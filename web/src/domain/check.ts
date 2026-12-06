import { byPercent, type JobMonthResult } from './engine'

export interface PayslipValues {
  gross?: number | null; net?: number | null; incomeTax?: number | null; nationalInsurance?: number | null
  healthTax?: number | null; pensionEmployee?: number | null; studyFund?: number | null; hoursTotal?: number | null
  hours100?: number | null; hours125?: number | null; hours150?: number | null; hours175?: number | null
  hours200?: number | null; travel?: number | null; hourlyRate?: number | null
  /** Salary advances deducted on the payslip (מפרעות). */
  advances?: number | null
  /** שכר נטו: after mandatory deductions, before voluntary ones (advances, meals, …). */
  netSalary?: number | null
  meals?: number | null
  /** Voluntary deductions other than advances and meals. */
  otherDeductions?: number | null
  bonus?: number | null
  employerPension?: number | null
  severance?: number | null
  pensionableSalary?: number | null
  vacationBalance?: number | null
  sickBalance?: number | null
}

export type CheckField =
  | 'GROSS' | 'NET_SALARY' | 'NET' | 'EMPLOYER_PENSION' | 'SEVERANCE' | 'BONUS' | 'MEALS' | 'INCOME_TAX' | 'NATIONAL_INSURANCE' | 'HEALTH_TAX' | 'PENSION' | 'STUDY_FUND' | 'TRAVEL'
  | 'HOURLY_RATE' | 'HOURS_TOTAL' | 'HOURS_100' | 'HOURS_125' | 'HOURS_150' | 'HOURS_175' | 'HOURS_200'

/** [isMoney, higherIsBetterForYou] */
export const FIELD_INFO: Record<CheckField, [boolean, boolean]> = {
  GROSS: [true, true], NET_SALARY: [true, true], NET: [true, true], EMPLOYER_PENSION: [true, true], SEVERANCE: [true, true],
  BONUS: [true, true], MEALS: [true, false], INCOME_TAX: [true, false], NATIONAL_INSURANCE: [true, false],
  HEALTH_TAX: [true, false], PENSION: [true, true], STUDY_FUND: [true, true], TRAVEL: [true, true],
  HOURLY_RATE: [true, true], HOURS_TOTAL: [false, true], HOURS_100: [false, true], HOURS_125: [false, true],
  HOURS_150: [false, true], HOURS_175: [false, true], HOURS_200: [false, true],
}

export type CheckStatus = 'OK' | 'AGAINST_YOU' | 'IN_YOUR_FAVOR'
export interface CheckItem { field: CheckField; expected: number; actual: number; status: CheckStatus }

/**
 * [advances]: advances recorded in the app; [meals]: the meals estimate. The payslip's own figures win.
 * Payslip "net" is net-to-pay, after advances, meals and other voluntary deductions.
 */
export function compare(r: JobMonthResult, p: PayslipValues, rate: number | null, advances = 0, meals = r.meals): CheckItem[] {
  const adv = p.advances ?? advances
  const pct = byPercent(r.grid)
  const funds = r.employerPension > 0
  const pairs: [CheckField, number, number | null | undefined][] = [
    ['GROSS', r.gross, p.gross], ['NET_SALARY', r.net, p.netSalary],
    ['NET', r.net - adv - (p.meals ?? meals) - (p.otherDeductions ?? 0), p.net], ['INCOME_TAX', r.incomeTax, p.incomeTax],
    ['NATIONAL_INSURANCE', r.nationalInsurance, p.nationalInsurance], ['HEALTH_TAX', r.healthTax, p.healthTax],
    ['PENSION', r.pensionEmployee, p.pensionEmployee], ['STUDY_FUND', r.studyFundEmployee, p.studyFund],
    ['EMPLOYER_PENSION', r.employerPension, funds ? p.employerPension : null], ['SEVERANCE', r.employerSeverance, funds ? p.severance : null],
    ['TRAVEL', r.travel, p.travel], ['BONUS', r.bonuses, p.bonus], ['MEALS', meals, meals > 0 ? p.meals : null],
    ['HOURLY_RATE', rate ?? 0, p.hourlyRate],
    ['HOURS_TOTAL', r.workedMinutes / 60, p.hoursTotal],
    ['HOURS_100', pct[100] / 60, p.hours100], ['HOURS_125', pct[125] / 60, p.hours125],
    ['HOURS_150', pct[150] / 60, p.hours150], ['HOURS_175', pct[175] / 60, p.hours175],
    ['HOURS_200', pct[200] / 60, p.hours200],
  ]
  const out: CheckItem[] = []
  for (const [field, expected, actual] of pairs) {
    if (actual == null) continue
    if (field === 'HOURLY_RATE' && !rate) continue
    const [isMoney, higherBetter] = FIELD_INFO[field]
    const tol = isMoney ? Math.max(10, Math.abs(expected) * 0.02) : 0.5
    const d = actual - expected
    const status: CheckStatus = Math.abs(d) <= tol ? 'OK' : (d > 0) === higherBetter ? 'IN_YOUR_FAVOR' : 'AGAINST_YOU'
    out.push({ field, expected, actual, status })
  }
  return out
}

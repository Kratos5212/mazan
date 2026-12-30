/** Data shapes — same field names as the Android app's Room entities, so backups move between phones. */
import type { City, RestConfig, RestMode } from './domain/calendar'
import type { JobRules, PayType, ShiftInput, ShiftKind, TaxMode, WorkWeek } from './domain/engine'
import type { LawParams } from './domain/law'
import type { Recurrence, RecurrenceRule } from './domain/recurrence'
import type { PayslipValues } from './domain/check'
import { today } from './domain/time'

export interface Job {
  id: number
  name: string
  employer: string
  colorIndex: number
  payType: PayType
  hourlyRate: number
  monthlySalary: number
  globalOvertimeHours: number
  globalOvertimePay: number
  workWeek: WorkWeek
  customDailyHours: number | null
  weeklyOvertime: boolean
  restDayPay: boolean
  nightBonusPct: number
  travelPerDay: number
  travelMonthlyCap: number
  startEpochDay: number
  pensionEnabled: boolean
  pensionEmployeePct: number
  pensionProvider: string
  studyFundEnabled: boolean
  studyFundEmployeePct: number
  studyFundProvider: string
  taxMode: TaxMode
  secondaryTaxRatePct: number
  /** היקף משרה (%), for monthly/global salaries */
  jobScopePct: number
  /** Same advance every month (0 = none). Used only when a month has no recorded advance and no payslip. */
  fixedAdvance: number
  /** Travel as a fixed monthly sum (0 = per day). */
  travelMonthly: number
  /** Same bonus every month (not pensionable). */
  monthlyBonus: number
  /** Meal deductions estimate (ניכוי ארוחות); a payslip's own figure wins. */
  mealPerShift: number
  mealMonthly: number
  paydayOfMonth: number
  defaultBreakMinutes: number
  /** Weekdays never worked (0 = Sunday … 6 = Saturday); null = from the work week (5 days: Fri+Sat, 6 days: Sat). */
  daysOff: number[] | null
  archived: boolean
  createdAt: number
}

export const newJob = (o: Partial<Job> = {}): Job => ({
  id: 0, name: '', employer: '', colorIndex: 0, payType: 'HOURLY', hourlyRate: 0, monthlySalary: 0,
  globalOvertimeHours: 0, globalOvertimePay: 0, workWeek: 'FIVE', customDailyHours: null, weeklyOvertime: true,
  restDayPay: true, nightBonusPct: 0, travelPerDay: 0, travelMonthlyCap: 0, startEpochDay: today(),
  pensionEnabled: true, pensionEmployeePct: 6, pensionProvider: '', studyFundEnabled: false, studyFundEmployeePct: 2.5,
  studyFundProvider: '', taxMode: 'PRIMARY', secondaryTaxRatePct: 47, jobScopePct: 100, fixedAdvance: 0, travelMonthly: 0, monthlyBonus: 0, mealPerShift: 0, mealMonthly: 0, paydayOfMonth: 9, defaultBreakMinutes: 0, daysOff: null,
  archived: false, createdAt: Date.now(), ...o,
})

export const jobRules = (j: Job): JobRules => ({
  id: j.id, payType: j.payType, hourlyRate: j.hourlyRate, monthlySalary: j.monthlySalary,
  globalOvertimeHours: j.globalOvertimeHours, globalOvertimePay: j.globalOvertimePay, workWeek: j.workWeek,
  customDailyHours: j.customDailyHours, weeklyOvertime: j.weeklyOvertime, restDayPay: j.restDayPay,
  nightBonusPct: j.nightBonusPct, travelPerDay: j.travelPerDay, travelMonthlyCap: j.travelMonthlyCap,
  pensionEnabled: j.pensionEnabled, pensionEmployeePct: j.pensionEmployeePct, studyFundEnabled: j.studyFundEnabled,
  studyFundEmployeePct: j.studyFundEmployeePct, taxMode: j.taxMode, secondaryTaxRate: j.secondaryTaxRatePct / 100, jobScopePct: j.jobScopePct,
  travelMonthly: j.travelMonthly ?? 0, monthlyBonus: j.monthlyBonus ?? 0, mealPerShift: j.mealPerShift ?? 0, mealMonthly: j.mealMonthly ?? 0,
})

export interface Shift {
  id: number
  jobId: number
  startMillis: number
  /** null while clocked in */
  endMillis: number | null
  breakMinutes: number
  kind: ShiftKind
  bonus: number
  tips: number
  travel: boolean
  note: string
}

export const shiftInput = (s: Shift, now: number): ShiftInput => ({
  id: s.id, startMillis: s.startMillis, endMillis: s.endMillis ?? Math.max(now, s.startMillis),
  breakMinutes: s.breakMinutes, kind: s.kind, bonus: s.bonus, tips: s.tips, travel: s.travel,
})

export type PaymentCategory =
  | 'HOUSING' | 'ARNONA' | 'UTILITIES' | 'PHONE_INTERNET' | 'INSURANCE' | 'CAR' | 'TRANSPORT' | 'LOAN' | 'CREDIT_CARD'
  | 'SUBSCRIPTIONS' | 'EDUCATION' | 'KIDS' | 'HEALTH' | 'GROCERIES' | 'SAVINGS' | 'DONATIONS' | 'TAXES' | 'INCOME' | 'OTHER'
export const CATEGORIES: PaymentCategory[] = ['HOUSING', 'ARNONA', 'UTILITIES', 'PHONE_INTERNET', 'INSURANCE', 'CAR', 'TRANSPORT', 'LOAN', 'CREDIT_CARD', 'SUBSCRIPTIONS', 'EDUCATION', 'KIDS', 'HEALTH', 'GROCERIES', 'SAVINGS', 'DONATIONS', 'TAXES', 'INCOME', 'OTHER']

export type InsuranceType =
  | 'HEALTH' | 'LIFE' | 'CAR_MANDATORY' | 'CAR_COMPREHENSIVE' | 'CAR_THIRD_PARTY' | 'HOME_STRUCTURE' | 'HOME_CONTENTS'
  | 'MORTGAGE_LIFE' | 'DISABILITY' | 'CRITICAL_ILLNESS' | 'NURSING' | 'TRAVEL' | 'DENTAL' | 'PET' | 'OTHER'
export const INSURANCE_TYPES: InsuranceType[] = ['HEALTH', 'LIFE', 'CAR_MANDATORY', 'CAR_COMPREHENSIVE', 'CAR_THIRD_PARTY', 'HOME_STRUCTURE', 'HOME_CONTENTS', 'MORTGAGE_LIFE', 'DISABILITY', 'CRITICAL_ILLNESS', 'NURSING', 'TRAVEL', 'DENTAL', 'PET', 'OTHER']

export interface Payment {
  id: number
  title: string
  amount: number
  category: PaymentCategory
  isIncome: boolean
  recurrence: Recurrence
  intervalCount: number
  startEpochDay: number
  endEpochDay: number | null
  installments: number | null
  reminderDaysBefore: number
  autoPay: boolean
  note: string
  provider: string
  policyNumber: string
  insuranceType: InsuranceType | null
  renewalEpochDay: number | null
  method: PayMethod
  /** Cheques: number of the first cheque in the current batch (digits; may have leading zeros). */
  chequeFirstNumber: string
  chequeCount: number | null
  chequeFromEpochDay: number | null
  archived: boolean
  createdAt: number
}

export type PayMethod = 'TRANSFER' | 'STANDING_ORDER' | 'CREDIT_CARD' | 'CHEQUE' | 'CASH' | 'OTHER'
export const PAY_METHODS: PayMethod[] = ['TRANSFER', 'STANDING_ORDER', 'CREDIT_CARD', 'CHEQUE', 'CASH', 'OTHER']

export const newPayment = (o: Partial<Payment> = {}): Payment => ({
  id: 0, title: '', amount: 0, category: 'OTHER', isIncome: false, recurrence: 'MONTHLY', intervalCount: 1,
  startEpochDay: today(), endEpochDay: null, installments: null, reminderDaysBefore: 1, autoPay: false, note: '',
  provider: '', policyNumber: '', insuranceType: null, renewalEpochDay: null, method: 'OTHER', chequeFirstNumber: '', chequeCount: null, chequeFromEpochDay: null,
  archived: false, createdAt: Date.now(), ...o,
})

export const paymentRule = (p: Payment): RecurrenceRule => ({
  recurrence: p.recurrence, interval: p.intervalCount, start: p.startEpochDay, end: p.endEpochDay, installments: p.installments,
})

/** A payment marked by hand: paid, or (unpaid = true) NOT paid although it would count as paid automatically. */
export interface PaymentMark { id: number; paymentId: number; dueEpochDay: number; paidEpochDay: number; amount: number; unpaid?: boolean }

export interface Payslip extends PayslipValues {
  id: number
  jobId: number
  year: number
  month: number
  filePath: string | null
  notes: string
  createdAt: number
  /** Everything Gemini read from the payslip (ParsedPayslip JSON), so settings can be updated later for free. */
  raw?: string | null
}

export const PAYSLIP_FIELDS = ['gross', 'net', 'advances', 'incomeTax', 'nationalInsurance', 'healthTax', 'pensionEmployee', 'studyFund', 'hoursTotal', 'hours100', 'hours125', 'hours150', 'hours175', 'hours200', 'travel', 'hourlyRate', 'netSalary', 'bonus', 'meals', 'otherDeductions', 'employerPension', 'severance', 'pensionableSalary', 'vacationBalance', 'sickBalance'] as const

/** Salary advance (מפרעה / מקדמה על חשבון שכר): paid during the month, taken off that month's net. */
export interface Advance { id: number; jobId: number; epochDay: number; amount: number; note: string }

export type ThemeMode = 'SYSTEM' | 'LIGHT' | 'DARK'

export interface Settings {
  onboardingDone: boolean
  creditPoints: number
  displayName: string
  geminiKey: string
  geminiModel: string
  restMode: RestMode
  city: City
  minutesBeforeSunset: number
  minutesAfterSunset: number
  fixedStartMinute: number
  fixedEndMinute: number
  includeHolidays: boolean
  remindersEnabled: boolean
  reminderHour: number
  themeMode: ThemeMode
  lawOverrides: Record<string, LawParams>
  primaryJobId: number
  /** web only: '' = device language */
  language?: string
}

export const DEFAULT_MODEL = 'gemini-flash-latest'

export const defaultSettings = (): Settings => ({
  onboardingDone: false, creditPoints: 2.25, displayName: '', geminiKey: '', geminiModel: DEFAULT_MODEL,
  restMode: 'SUNSET', city: 'TEL_AVIV', minutesBeforeSunset: 20, minutesAfterSunset: 40, fixedStartMinute: 16 * 60,
  fixedEndMinute: 20 * 60, includeHolidays: true, remindersEnabled: true, reminderHour: 9, themeMode: 'SYSTEM',
  lawOverrides: {}, primaryJobId: 0, language: '',
})

export const restConfig = (s: Settings): RestConfig => ({
  mode: s.restMode, city: s.city, minutesBeforeSunset: s.minutesBeforeSunset, minutesAfterSunset: s.minutesAfterSunset,
  fixedStartMinute: s.fixedStartMinute, fixedEndMinute: s.fixedEndMinute, includeHolidays: s.includeHolidays,
})

export interface Data {
  jobs: Job[]
  shifts: Shift[]
  payments: Payment[]
  marks: PaymentMark[]
  payslips: Payslip[]
  advances: Advance[]
  /** Days marked "didn't work" (not paid, not missing). */
  dayOffs: DayOff[]
  settings: Settings
}

export interface DayOff { id: number; jobId: number; epochDay: number; note: string }

export const jobDaysOff = (j: Job): number[] => j.daysOff ?? (j.workWeek === 'SIX' ? [6] : [5, 6])

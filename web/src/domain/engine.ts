/**
 * Israeli pay engine — a line-by-line port of the Android PayEngine.kt.
 * Grid: [rest][tier] minutes. rest 0 = regular, 1 = Shabbat/holiday. tier 0 = within the
 * daily standard, 1 = first 2 overtime hours, 2 = beyond. Multipliers 100/125/150 and 150/175/200.
 */
import type { LawParams } from './law'
import { incomeTax, nationalInsurance } from './tax'
import { MIN_MS, type Day, type YM, dow, ilDay, ilParts, ymOfDay } from './time'

export type PayType = 'HOURLY' | 'MONTHLY' | 'GLOBAL'
export type WorkWeek = 'FIVE' | 'SIX'
export type TaxMode = 'PRIMARY' | 'SECONDARY'
export type ShiftKind = 'WORK' | 'SICK' | 'VACATION' | 'HOLIDAY' | 'RESERVE'

export interface JobRules {
  id: number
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
  pensionEnabled: boolean
  pensionEmployeePct: number
  studyFundEnabled: boolean
  studyFundEmployeePct: number
  taxMode: TaxMode
  /** 0..1 */
  secondaryTaxRate: number
  /** היקף משרה for monthly/global salaries, 1–100 (%). */
  jobScopePct?: number
  /** Fixed monthly travel; replaces per-day travel when > 0. */
  travelMonthly?: number
  monthlyBonus?: number
  mealPerShift?: number
  mealMonthly?: number
}

export interface ShiftInput {
  id: number
  startMillis: number
  endMillis: number
  breakMinutes: number
  kind: ShiftKind
  bonus: number
  tips: number
  travel: boolean
}

export interface RestWindow { startMillis: number; endMillis: number; label: string }

export type Grid = number[][]
export const newGrid = (): Grid => [[0, 0, 0], [0, 0, 0]]
export const gridTotal = (g: Grid) => g[0][0] + g[0][1] + g[0][2] + g[1][0] + g[1][1] + g[1][2]
export const gridTier0 = (g: Grid) => g[0][0] + g[1][0]
export const gridOvertime = (g: Grid) => g[0][1] + g[0][2] + g[1][1] + g[1][2]
export const gridRest = (g: Grid) => g[1][0] + g[1][1] + g[1][2]
export function gridAdd(a: Grid, b: Grid) { for (let r = 0; r < 2; r++) for (let t = 0; t < 3; t++) a[r][t] += b[r][t] }

export const MULT = [[1, 1.25, 1.5], [1.5, 1.75, 2]]
export const PERCENT = [[100, 125, 150], [150, 175, 200]]

/** Minutes keyed by pay percentage, as payslips show them. */
export function byPercent(g: Grid): Record<number, number> {
  const out: Record<number, number> = { 100: 0, 125: 0, 150: 0, 175: 0, 200: 0 }
  for (let r = 0; r < 2; r++) for (let t = 0; t < 3; t++) out[PERCENT[r][t]] += g[r][t]
  return out
}

export interface ShiftResult {
  shiftId: number
  workday: Day
  kind: ShiftKind
  workedMinutes: number
  grid: Grid
  nightMinutes: number
  isNightShift: boolean
  leaveFraction: number
  pay: number
}

export interface JobMonthResult {
  jobId: number
  shifts: ShiftResult[]
  workDays: number
  workedMinutes: number
  grid: Grid
  regularPay: number
  restPremium: number
  overtimePay: number
  nightPay: number
  leavePay: number
  sickDeduction: number
  bonuses: number
  tips: number
  travel: number
  gross: number
  /** Meal deductions estimate (taken off after net, like advances). */
  meals: number
  pensionable: number
  pensionEmployee: number
  studyFundEmployee: number
  incomeTax: number
  nationalInsurance: number
  healthTax: number
  net: number
  employerPension: number
  employerSeverance: number
  hourlyValue: number
  actualOvertimeHours: number
  actualOvertimeValue: number
  belowMinimumWage: boolean
}

export const deductionsOf = (r: JobMonthResult) =>
  r.pensionEmployee + r.studyFundEmployee + r.incomeTax + r.nationalInsurance + r.healthTax

const NIGHT_THRESHOLD_MIN = 120

export function dailyStandardMinutes(job: JobRules, law: LawParams, night: boolean): number {
  const base = job.customDailyHours ?? (job.workWeek === 'FIVE' ? law.dailyHours5Day : law.dailyHours6Day)
  return Math.round((night ? Math.min(base, law.nightShiftHours) : base) * 60)
}

const isNightMinute = (m: number) => m >= 22 * 60 || m < 6 * 60
const spanMinutes = (s: ShiftInput) => Math.max(0, Math.floor((s.endMillis - s.startMillis) / MIN_MS))
function breakRange(span: number, breakMinutes: number): [number, number] {
  const b = Math.min(Math.max(breakMinutes, 0), span)
  const start = Math.floor((span - b) / 2)
  return [start, start + b]
}
export const workedMinutes = (s: ShiftInput) => Math.max(0, spanMinutes(s) - Math.max(0, s.breakMinutes))
export const workdayOf = (s: { startMillis: number }) => ilDay(s.startMillis)

export function nightMinutes(s: ShiftInput): number {
  const span = spanMinutes(s)
  const [b0, b1] = breakRange(span, s.breakMinutes)
  const p = ilParts(s.startMillis)
  const startMod = p.h * 60 + p.mi
  let n = 0
  for (let i = 0; i < span; i++) {
    if (i >= b0 && i < b1) continue
    if (isNightMinute((startMod + i) % 1440)) n++
  }
  return n
}

export function hourlyValue(job: JobRules, law: LawParams): number {
  if (job.payType === 'HOURLY') return job.hourlyRate
  const scope = Math.min(100, Math.max(1, job.jobScopePct ?? 100)) / 100
  return law.monthlyHoursDivisor > 0 ? job.monthlySalary / (law.monthlyHoursDivisor * scope) : 0
}

const nightBonus = (job: JobRules, nightMin: number, hv: number) => nightMin / 60 * hv * job.nightBonusPct / 100

function workPay(job: JobRules, g: Grid, nightMin: number, hv: number): number {
  let sum = 0
  for (let r = 0; r < 2; r++) for (let t = 0; t < 3; t++) {
    const h = g[r][t] / 60
    if (job.payType === 'HOURLY') sum += h * hv * MULT[r][t]
    else if (job.payType === 'MONTHLY') sum += h * hv * (MULT[r][t] - (t === 0 ? 1 : 0))
    else if (t === 0) sum += h * hv * (MULT[r][t] - 1)
  }
  return sum + nightBonus(job, nightMin, hv)
}

export const weekStart = (d: Day) => d - dow(d)

function groupBy<T, K>(list: T[], key: (t: T) => K): Map<K, T[]> {
  const m = new Map<K, T[]>()
  for (const x of list) { const k = key(x); const a = m.get(k); if (a) a.push(x); else m.set(k, [x]) }
  return m
}

function applyWeeklyOvertime(work: ShiftInput[], grids: Map<number, Grid>, law: LawParams) {
  const limit = Math.round(law.weeklyHours * 60)
  for (const weekShifts of groupBy(work, (s) => weekStart(workdayOf(s))).values()) {
    let cum = 0
    for (const s of [...weekShifts].sort((a, b) => a.startMillis - b.startMillis)) {
      const g = grids.get(s.id)
      if (!g) continue
      const before = cum
      cum += gridTier0(g)
      let overflow = Math.max(0, cum - Math.max(limit, before))
      for (let r = 0; r < 2; r++) {
        const mv = Math.min(overflow, g[r][0])
        g[r][0] -= mv; g[r][1] += mv; overflow -= mv
      }
    }
  }
}

/** Splits every shift into rate tiers. [rest] windows must cover the shifts' time range. */
export function computeShifts(job: JobRules, shifts: ShiftInput[], rest: RestWindow[], law: LawParams): ShiftResult[] {
  const restWindows = job.restDayPay ? [...rest].sort((a, b) => a.startMillis - b.startMillis) : []
  const grids = new Map<number, Grid>()
  const nights = new Map<number, number>()
  const nightFlags = new Map<number, boolean>()

  const work = shifts.filter((s) => s.kind === 'WORK').sort((a, b) => a.startMillis - b.startMillis)
  for (const dayShifts of groupBy(work, workdayOf).values()) {
    for (const s of dayShifts) { const n = nightMinutes(s); nights.set(s.id, n); nightFlags.set(s.id, n >= NIGHT_THRESHOLD_MIN) }
    const std = dailyStandardMinutes(job, law, dayShifts.some((s) => nightFlags.get(s.id)))
    let counter = 0
    for (const s of dayShifts) {
      const grid = newGrid()
      const span = spanMinutes(s)
      const [b0, b1] = breakRange(span, s.breakMinutes)
      const relevant = restWindows.filter((w) => w.endMillis > s.startMillis && w.startMillis < s.endMillis)
      for (let i = 0; i < span; i++) {
        if (i >= b0 && i < b1) continue
        const t = s.startMillis + i * MIN_MS
        const r = relevant.some((w) => t >= w.startMillis && t < w.endMillis) ? 1 : 0
        const tier = counter < std ? 0 : counter < std + 120 ? 1 : 2
        grid[r][tier]++
        counter++
      }
      grids.set(s.id, grid)
    }
  }

  if (job.weeklyOvertime) applyWeeklyOvertime(work, grids, law)

  // Sick-day numbering: consecutive calendar days form one sickness period.
  const sickFraction = new Map<number, number>()
  let prevDay: Day | null = null
  let dayIndex = 0
  for (const s of shifts.filter((x) => x.kind === 'SICK').sort((a, b) => a.startMillis - b.startMillis)) {
    const d = workdayOf(s)
    dayIndex = prevDay === null ? 1 : d === prevDay ? dayIndex : d === prevDay + 1 ? dayIndex + 1 : 1
    prevDay = d
    sickFraction.set(s.id, dayIndex === 1 ? 0 : dayIndex <= 3 ? 0.5 : 1)
  }

  const hv = hourlyValue(job, law)
  return [...shifts].sort((a, b) => a.startMillis - b.startMillis).map((s): ShiftResult => {
    const worked = workedMinutes(s)
    const workday = workdayOf(s)
    if (s.kind === 'WORK') {
      const g = grids.get(s.id) ?? newGrid()
      const night = nights.get(s.id) ?? 0
      return {
        shiftId: s.id, workday, kind: s.kind, workedMinutes: gridTotal(g), grid: g, nightMinutes: night,
        isNightShift: nightFlags.get(s.id) ?? false, leaveFraction: 1, pay: workPay(job, g, night, hv) + s.bonus,
      }
    }
    const fraction = s.kind === 'SICK' ? sickFraction.get(s.id) ?? 1 : 1
    const hours = worked / 60
    const pay = job.payType === 'HOURLY' ? hours * job.hourlyRate * fraction
      : s.kind === 'SICK' ? -hours * hv * (1 - fraction) : 0
    return {
      shiftId: s.id, workday, kind: s.kind, workedMinutes: worked, grid: newGrid(), nightMinutes: 0,
      isNightShift: false, leaveFraction: fraction, pay: pay + s.bonus,
    }
  })
}

const sum = <T>(list: T[], f: (t: T) => number) => list.reduce((a, x) => a + f(x), 0)

/** Full month for one job. Results should come from computeShifts over the month padded by a week each side. */
export function monthResult(
  job: JobRules, inputs: ShiftInput[], shiftResults: ShiftResult[], month: YM, law: LawParams, creditPoints: number,
): JobMonthResult {
  const inMonth = shiftResults.filter((r) => ymOfDay(r.workday) === month)
  const byId = new Map(inputs.map((i) => [i.id, i]))
  const hv = hourlyValue(job, law)
  const workRes = inMonth.filter((r) => r.kind === 'WORK')

  const grid = newGrid()
  let night = 0
  for (const r of workRes) { gridAdd(grid, r.grid); night += r.nightMinutes }
  const h = (r: number, t: number) => grid[r][t] / 60
  const restPremium = h(1, 0) * hv * 0.5
  const otValue = (h(0, 1) * 1.25 + h(0, 2) * 1.5 + h(1, 1) * 1.75 + h(1, 2) * 2) * hv
  const nightPay = nightBonus(job, night, hv)

  const leave = inMonth.filter((r) => r.kind !== 'WORK')
  const bonusOf = (r: ShiftResult) => byId.get(r.shiftId)?.bonus ?? 0
  const leavePay = job.payType === 'HOURLY' ? sum(leave, (r) => r.pay - bonusOf(r)) : 0
  const sickDeduction = job.payType !== 'HOURLY' ? -sum(leave.filter((r) => r.kind === 'SICK'), (r) => r.pay - bonusOf(r)) : 0

  let regularPay: number, overtimePay: number
  if (job.payType === 'HOURLY') { regularPay = (h(0, 0) + h(1, 0)) * hv; overtimePay = otValue }
  else if (job.payType === 'MONTHLY') { regularPay = job.monthlySalary; overtimePay = otValue }
  else { regularPay = job.monthlySalary; overtimePay = job.globalOvertimePay }

  const workDays = new Set(workRes.map((r) => r.workday)).size
  const active = workDays > 0 || job.payType !== 'HOURLY'
  const bonuses = sum(inMonth, bonusOf) + (active ? job.monthlyBonus ?? 0 : 0)
  const tips = sum(inMonth, (r) => byId.get(r.shiftId)?.tips ?? 0)
  const travelDays = new Set(workRes.filter((r) => byId.get(r.shiftId)?.travel !== false).map((r) => r.workday)).size
  let travel = travelDays * job.travelPerDay
  if (job.travelMonthlyCap > 0) travel = Math.min(travel, job.travelMonthlyCap)
  if ((job.travelMonthly ?? 0) > 0 && active) travel = job.travelMonthly!
  const meals = active ? (job.mealMonthly ?? 0) + (job.mealPerShift ?? 0) * workDays : 0
  const gross = regularPay + restPremium + overtimePay + nightPay + leavePay - sickDeduction + bonuses + travel

  const pensionable = Math.max(0, regularPay + leavePay - sickDeduction)
  const pensionEmployee = job.pensionEnabled ? pensionable * job.pensionEmployeePct / 100 : 0
  const studyFund = job.studyFundEnabled ? pensionable * job.studyFundEmployeePct / 100 : 0
  const tax = job.taxMode === 'PRIMARY' ? incomeTax(gross, creditPoints, pensionEmployee, pensionable, law) : gross * job.secondaryTaxRate
  const [bl, health] = nationalInsurance(gross, law)
  const net = gross - tax - bl - health - pensionEmployee - studyFund

  const belowMin = job.payType === 'HOURLY'
    ? job.hourlyRate > 0 && job.hourlyRate < law.minimumWageHourly - 0.005
    : job.monthlySalary > 0 && hv < law.minimumWageHourly - 0.005

  return {
    jobId: job.id, shifts: inMonth, workDays, workedMinutes: sum(workRes, (r) => r.workedMinutes), grid,
    regularPay, restPremium, overtimePay, nightPay, leavePay, sickDeduction, bonuses, tips, travel, gross, meals,
    pensionable, pensionEmployee, studyFundEmployee: studyFund, incomeTax: tax, nationalInsurance: bl, healthTax: health, net,
    employerPension: job.pensionEnabled ? pensionable * law.employerPensionPct / 100 : 0,
    employerSeverance: job.pensionEnabled ? pensionable * law.employerSeverancePct / 100 : 0,
    hourlyValue: hv, actualOvertimeHours: gridOvertime(grid) / 60, actualOvertimeValue: otValue, belowMinimumWage: belowMin,
  }
}

export interface CombinedMonth { gross: number; net: number; withheldTax: number; liabilityTax: number; tips: number; taxOverpaid: number }

export function combine(results: JobMonthResult[], law: LawParams, creditPoints: number): CombinedMonth {
  const gross = sum(results, (r) => r.gross)
  const withheld = sum(results, (r) => r.incomeTax)
  const liability = gross > 0 ? incomeTax(gross, creditPoints, sum(results, (r) => r.pensionEmployee), sum(results, (r) => r.pensionable), law) : 0
  return { gross, net: sum(results, (r) => r.net), withheldTax: withheld, liabilityTax: liability, tips: sum(results, (r) => r.tips), taxOverpaid: withheld - liability }
}

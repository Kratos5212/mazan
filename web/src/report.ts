/** Month report & due items — port of Repository.computeReport / dueItems. */
import { holidaysBetween, restWindows, type Holiday } from './domain/calendar'
import { combine, computeShifts, monthResult, type CombinedMonth, type JobMonthResult, type ShiftResult } from './domain/engine'
import { lawForYear, type LawParams } from './domain/law'
import { occurrences } from './domain/recurrence'
import { type Day, type YM, dayStartMillis, today as todayFn, ymFirstDay, ymLastDay, ymOf, ymOfDay, ymYear, ilDay, dayOf, daysInMonth } from './domain/time'
import { compare, type CheckItem } from './domain/check'
import { type Data, type Job, type Payment, type PaymentMark, type Payslip, type Shift, jobRules, paymentRule, restConfig, shiftInput } from './model'

export interface MonthReport {
  month: YM
  jobs: Job[]
  shifts: Shift[]
  results: Map<number, JobMonthResult>
  shiftResults: Map<number, ShiftResult>
  combined: CombinedMonth
  law: LawParams
  holidays: Holiday[]
  /** Effective salary advance per job in this month (payslip > recorded > fixed; never summed across sources). */
  advances: Map<number, AdvanceInfo>
  advancesTotal: number
  /** Meals and other voluntary deductions per job (payslip figure, else the job's meals estimate). */
  voluntary: Map<number, VoluntaryInfo>
  voluntaryTotal: number
  /** Bonus taken from this month's payslip on top of what the app knew, per job. */
  payslipBonus: Map<number, number>
}

export interface VoluntaryInfo { meals: number; mealsSource: 'PAYSLIP' | 'ESTIMATE'; other: number }

export type AdvanceSource = 'PAYSLIP' | 'MANUAL' | 'FIXED'
export interface AdvanceInfo {
  amount: number
  source: AdvanceSource
  /** Sum of advances recorded in the app for this job and month. */
  recorded: number
  /** The amount to compare a payslip against: recorded, else the fixed advance (ignores the payslip itself). */
  expected: number
}

/** Advance priority, shared with the Android app: payslip figure, else what was recorded, else the job's fixed advance. */
export function advanceInfo(job: Job, recorded: number, payslipAdvances: number | null | undefined, hasResult: boolean): AdvanceInfo | null {
  const fixed = hasResult && job.fixedAdvance > 0 ? job.fixedAdvance : 0
  const expected = recorded > 0 ? recorded : fixed
  if (payslipAdvances != null) return { amount: payslipAdvances, source: 'PAYSLIP', recorded, expected }
  if (recorded > 0) return { amount: recorded, source: 'MANUAL', recorded, expected }
  if (fixed > 0) return { amount: fixed, source: 'FIXED', recorded, expected }
  return null
}

const cache = new WeakMap<Data, Map<string, MonthReport>>()

export function monthReport(d: Data, month: YM, now: number): MonthReport {
  // Cache per data snapshot; running shifts make the result depend on the minute too.
  const running = d.shifts.some((s) => s.endMillis === null)
  const key = `${month}:${running ? Math.floor(now / 30_000) : 0}`
  let m = cache.get(d)
  if (!m) { m = new Map(); cache.set(d, m) }
  const hit = m.get(key)
  if (hit) return hit
  const r = computeReport(d, month, now)
  m.set(key, r)
  return r
}

export function computeReport(d: Data, month: YM, now: number): MonthReport {
  const st = d.settings
  const law = lawForYear(ymYear(month), st.lawOverrides)
  const first = ymFirstDay(month), last = ymLastDay(month)
  const from = first - 7, to = last + 7
  const fromMs = dayStartMillis(from), toMs = dayStartMillis(to + 1)
  const windows = restWindows(restConfig(st), from, to)
  const shifts = d.shifts.filter((s) => s.startMillis >= fromMs && s.startMillis < toMs)

  const creditJobId = d.jobs.find((j) => j.id === st.primaryJobId && j.taxMode === 'PRIMARY')?.id
    ?? d.jobs.find((j) => j.taxMode === 'PRIMARY' && !j.archived)?.id

  const results = new Map<number, JobMonthResult>()
  const payslipBonus = new Map<number, number>()
  const shiftResults = new Map<number, ShiftResult>()
  for (const job of d.jobs) {
    const inputs = shifts.filter((s) => s.jobId === job.id).map((s) => shiftInput(s, now))
    const inMonth = inputs.some((i) => ymOfDay(ilDay(i.startMillis)) === month)
    if (job.archived && !inMonth) continue
    const rules = jobRules(job)
    const res = computeShifts(rules, inputs, windows, law)
    res.forEach((r) => shiftResults.set(r.shiftId, r))
    if (!inMonth && job.payType === 'HOURLY') continue
    const cp = job.id === creditJobId ? st.creditPoints : 0
    let result = monthResult(rules, inputs, res, month, law, cp)
    // A bonus on this month's payslip that the app doesn't know about counts (gross, tax, net), like its advances.
    const slip = d.payslips.find((p) => p.jobId === job.id && p.year === ymYear(month) && p.month === (month % 12) + 1 && p.bonus != null)
    const extra = (slip?.bonus ?? 0) - result.bonuses
    if (extra > 1) {
      result = monthResult({ ...rules, monthlyBonus: (rules.monthlyBonus ?? 0) + extra }, inputs, res, month, law, cp)
      payslipBonus.set(job.id, extra)
    }
    results.set(job.id, result)
  }
  const recorded = new Map<number, number>()
  for (const a of d.advances) if (ymOfDay(a.epochDay) === month) recorded.set(a.jobId, (recorded.get(a.jobId) ?? 0) + a.amount)
  const y = ymYear(month), mo = (month % 12) + 1
  const advances = new Map<number, AdvanceInfo>()
  let advancesTotal = 0
  for (const job of d.jobs) {
    const slip = d.payslips.find((p) => p.jobId === job.id && p.year === y && p.month === mo && p.advances != null)
    const info = advanceInfo(job, recorded.get(job.id) ?? 0, slip?.advances, results.has(job.id))
    if (!info) continue
    advances.set(job.id, info)
    if (results.has(job.id)) advancesTotal += info.amount
  }
  const voluntary = new Map<number, VoluntaryInfo>()
  let voluntaryTotal = 0
  for (const [jobId, res] of results) {
    const slip = d.payslips.find((p) => p.jobId === jobId && p.year === y && p.month === mo)
    const meals = slip?.meals ?? res.meals
    const other = slip?.otherDeductions ?? 0
    if (meals <= 0 && other <= 0) continue
    voluntary.set(jobId, { meals, mealsSource: slip?.meals != null ? 'PAYSLIP' : 'ESTIMATE', other })
    voluntaryTotal += meals + other
  }
  return {
    advances, advancesTotal, voluntary, voluntaryTotal, payslipBonus,
    month, jobs: d.jobs,
    shifts: shifts.filter((s) => ymOfDay(ilDay(s.startMillis)) === month),
    results, shiftResults, combined: combine([...results.values()], law, st.creditPoints), law,
    holidays: holidaysBetween(first, last),
  }
}

export interface DueItem {
  payment: Payment; date: Day; paid: boolean; mark: PaymentMark | null; amount: number
  /** Counts as paid by itself (standing order, credit card or a cheque, once the date has passed). */
  auto: boolean
  /** Cheque number for this occurrence ('' = covered by a cheque whose number isn't known), null = not a cheque. */
  cheque: string | null
  /** Paid by cheques, but no cheque was handed over for this date yet. */
  needsCheque: boolean
}

/** Index of occurrence [date] within the current cheque batch (0-based), or -1 when before the batch. */
export function chequeIndex(p: Payment, date: Day): number {
  if (p.method !== 'CHEQUE' || p.chequeFromEpochDay == null || date < p.chequeFromEpochDay) return -1
  return occurrences(paymentRule(p), p.chequeFromEpochDay, date).length - 1
}

export function chequeCovered(p: Payment, date: Day): boolean {
  const i = chequeIndex(p, date)
  return i >= 0 && p.chequeCount != null && i < p.chequeCount
}

/** first + i, keeping leading zeros; null when the first number isn't all digits. */
export function chequeNumber(first: string, i: number): string | null {
  const f = first.trim()
  if (!/^\d+$/.test(f) || i < 0) return null
  return String(BigInt(f) + BigInt(i)).padStart(f.length, '0')
}

/** Cheques still to be cashed after [today]; null when the payment isn't tracked by cheques. */
export function chequesLeft(p: Payment, today: Day = todayFn()): number | null {
  if (p.method !== 'CHEQUE' || p.chequeCount == null || p.chequeFromEpochDay == null || p.archived) return null
  const all = occurrences(paymentRule(p), p.chequeFromEpochDay, p.chequeFromEpochDay + 400 * Math.max(1, p.chequeCount))
  return all.slice(0, p.chequeCount).filter((d) => d > today).length
}

/** For "new cheques": the first occurrence after the current batch (or the next one from today), and the next number. */
export function nextChequeBatch(p: Payment, today: Day = todayFn()): { from: Day | null; firstNumber: string } {
  let from: Day | null = null
  let firstNumber = p.chequeFirstNumber
  if (p.chequeFromEpochDay != null && p.chequeCount != null) {
    const all = occurrences(paymentRule(p), p.chequeFromEpochDay, p.chequeFromEpochDay + 400 * (p.chequeCount + 1))
    from = all[p.chequeCount] ?? null
    firstNumber = chequeNumber(p.chequeFirstNumber, p.chequeCount) ?? p.chequeFirstNumber
  }
  if (from == null || from < today) from = occurrences(paymentRule(p), today, today + 400)[0] ?? null
  return { from, firstNumber }
}

export function dueItems(d: Data, from: Day, to: Day, today: Day = todayFn()): DueItem[] {
  const marks = new Map(d.marks.map((m) => [`${m.paymentId}:${m.dueEpochDay}`, m]))
  const out: DueItem[] = []
  for (const p of d.payments) {
    if (p.archived) continue
    for (const date of occurrences(paymentRule(p), from, to)) {
      const mark = marks.get(`${p.id}:${date}`) ?? null
      const isCheque = p.method === 'CHEQUE'
      const covered = isCheque && chequeCovered(p, date)
      const auto = (p.autoPay || covered) && date <= today
      out.push({
        payment: p, date, mark, amount: mark && !mark.unpaid ? mark.amount : p.amount, auto,
        paid: mark ? !mark.unpaid : auto,
        cheque: covered ? chequeNumber(p.chequeFirstNumber, chequeIndex(p, date)) ?? '' : null,
        needsCheque: isCheque && !covered,
      })
    }
  }
  return out.sort((a, b) => a.date - b.date || a.payment.title.localeCompare(b.payment.title))
}

/** Payslip check items (the report already counts a payslip bonus the app didn't know about). */
export function payslipCheck(d: Data, p: Payslip, now: number): CheckItem[] {
  const report = monthReport(d, ymOf(p.year, p.month), now)
  const res = report.results.get(p.jobId)
  const job = d.jobs.find((j) => j.id === p.jobId)
  if (!res || !job) return []
  const items = compare(res, p, job.payType === 'HOURLY' ? job.hourlyRate : null, report.advances.get(p.jobId)?.expected ?? 0)
  const extra = report.payslipBonus.get(p.jobId) ?? 0
  if (!extra) return items
  // The bonus itself is still shown as something the app didn't have.
  const known = compare({ ...res, bonuses: res.bonuses - extra }, { bonus: p.bonus }, null)[0]
  return items.map((i) => (i.field === 'BONUS' ? known : i))
}

// ---------- Paycheck: the salary for a month, estimate until the payslip arrives ----------

export interface PaycheckLine { jobId: number; estimate: number; actual: number | null; slipId: number | null; issues: number; gross: number }
export interface PaycheckInfo { month: YM; lines: PaycheckLine[]; estimateTotal: number; actualTotal: number; complete: boolean; issues: number }

/** Net to pay as the app estimates it: net salary minus advances, meals and other voluntary deductions. */
export const estimatedNetToPay = (r: MonthReport, jobId: number) =>
  (r.results.get(jobId)?.net ?? 0) - (r.advances.get(jobId)?.amount ?? 0) - (r.voluntary.get(jobId)?.meals ?? 0) - (r.voluntary.get(jobId)?.other ?? 0)

export function paycheck(d: Data, month: YM, now: number): PaycheckInfo {
  const r = monthReport(d, month, now)
  const y = ymYear(month), mo = (month % 12) + 1
  const lines: PaycheckLine[] = []
  for (const [jobId, res] of r.results) {
    const slip = d.payslips.find((p) => p.jobId === jobId && p.year === y && p.month === mo)
    let estimate = estimatedNetToPay(r, jobId), issues = 0
    if (slip) {
      const items = payslipCheck(d, slip, now)
      estimate = items.find((i) => i.field === 'NET')?.expected ?? estimate
      issues = items.filter((i) => i.status === 'AGAINST_YOU').length
    }
    lines.push({ jobId, estimate, actual: slip?.net ?? null, slipId: slip?.id ?? null, issues, gross: res.gross })
  }
  return {
    month, lines,
    estimateTotal: lines.reduce((a, l) => a + l.estimate, 0),
    actualTotal: lines.reduce((a, l) => a + (l.actual ?? l.estimate), 0),
    complete: lines.length > 0 && lines.every((l) => l.actual !== null),
    issues: lines.reduce((a, l) => a + l.issues, 0),
  }
}

/** Paid the month after (payday 1–24) or at the end of the same month (25–31). */
export const paidNextMonth = (job: Job) => !(job.paydayOfMonth >= 25)

/** The day the salary for [month] arrives. */
export function paydayFor(job: Job, month: YM): Day {
  const m = paidNextMonth(job) ? month + 1 : month
  const y = ymYear(m), mm = (m % 12) + 1
  return dayOf(y, mm, Math.min(Math.max(1, job.paydayOfMonth || 9), daysInMonth(y, mm)))
}

/** Salary money that arrives in [month]: last month's paycheck for jobs paid next month, this month's for the rest. */
export function salaryArriving(d: Data, month: YM, now: number): { fromLastMonth: number; fromThisMonth: number } {
  const last = paycheck(d, month - 1, now)
  const cur = monthReport(d, month, now)
  let fromLastMonth = 0, fromThisMonth = 0
  for (const l of last.lines) {
    const job = d.jobs.find((j) => j.id === l.jobId)
    if (job && paidNextMonth(job)) fromLastMonth += l.actual ?? l.estimate
  }
  for (const jobId of cur.results.keys()) {
    const job = d.jobs.find((j) => j.id === jobId)
    if (job && !paidNextMonth(job)) fromThisMonth += estimatedNetToPay(cur, jobId)
  }
  return { fromLastMonth, fromThisMonth }
}

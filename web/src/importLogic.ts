/** Pure import logic: merging per-file AI results and working out which settings a payslip should update. */
import type { ImportResult, ParsedPayment, ParsedPayslip, ParsedShift } from './ai'
import type { Recurrence } from './domain/recurrence'
import { parseIsoDay, today } from './domain/time'
import { CATEGORIES, INSURANCE_TYPES, PAYSLIP_FIELDS, newPayment, type Data, type Job, type PayMethod, type Payment, type Payslip, type Settings } from './model'

// ---------- Merging ----------

const norm = (s: string | null | undefined) => (s ?? '').trim().toLowerCase().replace(/\s+/g, ' ')

const sameEmployer = (a: string | null | undefined, b: string | null | undefined) => !norm(a) || !norm(b) || norm(a) === norm(b)

/** Fields of b fill the gaps in a. */
function fill<T extends object>(a: T, b: T): T {
  const out: any = { ...a }
  for (const [k, v] of Object.entries(b)) if (out[k] == null && v != null) out[k] = v
  return out
}

export function mergePayslips(list: ParsedPayslip[]): ParsedPayslip[] {
  const out: ParsedPayslip[] = []
  for (const p of list) {
    const hit = out.find((q) => q.year === p.year && q.month === p.month && sameEmployer(q.employer, p.employer))
    if (hit) Object.assign(hit, fill(hit, p))
    else out.push({ ...p })
  }
  return out
}

export function mergeShifts(list: ParsedShift[]): ParsedShift[] {
  const seen = new Set<string>()
  return list.filter((s) => {
    const k = `${s.date}|${s.start}|${s.end}`
    if (seen.has(k)) return false
    seen.add(k)
    return true
  })
}

const isCheque = (p: ParsedPayment) => (p.method ?? '').toLowerCase() === 'cheque'

export function mergePayments(list: ParsedPayment[]): ParsedPayment[] {
  const seen = new Set<string>()
  const exact = list.filter((p) => {
    const k = `${norm(p.title)}|${p.amount}|${p.dueDate ?? ''}|${p.chequeNumber ?? ''}`
    if (seen.has(k)) return false
    seen.add(k)
    return true
  })
  // Several cheques to the same payee for the same amount = one monthly series.
  const out: ParsedPayment[] = []
  for (const p of exact) {
    const hit = isCheque(p) && out.find((q) => isCheque(q) && Math.abs(q.amount - p.amount) < 0.01
      && ((norm(q.title) && norm(q.title) === norm(p.title)) || (norm(q.provider) && norm(q.provider) === norm(p.provider))))
    if (!hit) { out.push({ ...p }); continue }
    const nums = [hit.chequeNumber, p.chequeNumber].filter((n): n is string => !!n && /^\d+$/.test(n.trim())).map((n) => n.trim())
    nums.sort((a, b) => (BigInt(a) < BigInt(b) ? -1 : 1))
    const dates = [hit.dueDate, p.dueDate].filter((d): d is string => !!d).sort()
    Object.assign(hit, fill(hit, p), {
      recurrence: 'monthly', method: 'cheque',
      chequeCount: (hit.chequeCount ?? 1) + (p.chequeCount ?? 1),
      chequeNumber: nums[0] ?? hit.chequeNumber ?? p.chequeNumber ?? null,
      dueDate: dates[0] ?? null,
    })
  }
  return out
}

export function mergeResults(results: ImportResult[]): ImportResult {
  return {
    documentType: results[0]?.documentType ?? 'other',
    summary: results.map((r) => r.summary.trim()).filter(Boolean).join(' · '),
    payslips: mergePayslips(results.flatMap((r) => r.payslips)),
    shifts: mergeShifts(results.flatMap((r) => r.shifts)),
    payments: mergePayments(results.flatMap((r) => r.payments)),
  }
}

// ---------- Payments ----------

const recOf = (s?: string | null): Recurrence => ({ once: 'ONCE', weekly: 'WEEKLY', yearly: 'YEARLY', every_n_months: 'EVERY_N_MONTHS', installments: 'INSTALLMENTS', monthly: 'MONTHLY' } as Record<string, Recurrence>)[(s ?? '').toLowerCase()] ?? 'ONCE'
const methodOf = (s?: string | null): PayMethod => ({ transfer: 'TRANSFER', standing_order: 'STANDING_ORDER', credit_card: 'CREDIT_CARD', cheque: 'CHEQUE', cash: 'CASH' } as Record<string, PayMethod>)[(s ?? '').toLowerCase()] ?? 'OTHER'

export function toPayment(p: ParsedPayment): Payment {
  const income = p.isIncome === true || (p.category ?? '').toLowerCase() === 'income'
  const cat = income ? 'INCOME' : CATEGORIES.find((c) => c.toLowerCase() === (p.category ?? '').toLowerCase()) ?? 'OTHER'
  const method = methodOf(p.method)
  const rec = method === 'CHEQUE' && (p.chequeCount ?? 1) > 1 && recOf(p.recurrence) === 'ONCE' ? 'MONTHLY' : recOf(p.recurrence)
  const start = parseIsoDay(p.dueDate) ?? today()
  return newPayment({
    title: p.title.trim() || '—', amount: p.amount, category: cat, isIncome: income, recurrence: rec,
    intervalCount: Math.max(1, p.intervalCount ?? 1), installments: rec === 'INSTALLMENTS' ? Math.max(1, p.installments ?? 1) : null,
    startEpochDay: start, provider: p.provider ?? '', policyNumber: p.policyNumber ?? '',
    insuranceType: cat === 'INSURANCE' ? INSURANCE_TYPES.find((i) => i.toLowerCase() === (p.insuranceType ?? '').toLowerCase()) ?? 'OTHER' : null,
    renewalEpochDay: parseIsoDay(p.renewalDate),
    method, autoPay: method === 'STANDING_ORDER' || method === 'CREDIT_CARD',
    chequeFirstNumber: method === 'CHEQUE' ? (p.chequeNumber ?? '').replace(/\D/g, '') : '',
    chequeCount: method === 'CHEQUE' ? Math.max(1, p.chequeCount ?? 1) : null,
    chequeFromEpochDay: method === 'CHEQUE' ? start : null,
  })
}

// ---------- Settings a payslip implies ----------

export type ChangeKey =
  | 'hourlyRate' | 'monthlySalary' | 'travelPerDay' | 'pensionPct' | 'pensionProvider' | 'studyPct' | 'studyProvider'
  | 'creditPoints' | 'taxMain' | 'taxFixed' | 'jobScope' | 'startDate' | 'employer' | 'globalOtPay' | 'fixedAdvance'
  | 'travelMonthly' | 'mealPerShift' | 'mealMonthly' | 'monthlyBonus'

export type ChangeValue = { kind: 'money'; v: number } | { kind: 'num'; v: number } | { kind: 'pct'; v: number } | { kind: 'text'; v: string } | { kind: 'day'; v: number } | { kind: 'none' }

export interface Change {
  key: ChangeKey
  from: ChangeValue
  to: ChangeValue
  apply: (j: Job, s: Settings) => [Job, Settings]
}

/** Nearest allowed value within ±0.2, else null (percentages computed from amounts are noisy). */
export function snap(v: number, allowed: number[]): number | null {
  const best = allowed.reduce((a, b) => (Math.abs(b - v) < Math.abs(a - v) ? b : a))
  return Math.abs(best - v) <= 0.2 ? best : null
}

const pos = (v: number | null | undefined): v is number => v != null && Number.isFinite(v) && v > 0
const money = (v: number): ChangeValue => ({ kind: 'money', v })
const pct = (v: number): ChangeValue => ({ kind: 'pct', v })
const none: ChangeValue = { kind: 'none' }

export interface ChangeContext {
  /** No later payslip exists for this job (stored or in this batch). Settings change only from the newest. */
  newest: boolean
  /** No later payslip for any job: credit points (one value for all jobs) change only from the newest of all. */
  newestOverall?: boolean
  /** Advances on the previous month's payslip for this job: undefined = no such payslip. */
  prevAdvances?: number | null
  /** Bonus on the previous month's payslip for this job: undefined = no such payslip. */
  prevBonus?: number | null
}

export function payslipChanges(job: Job, settings: Settings, p: ParsedPayslip, ctx: ChangeContext): Change[] {
  const out: Change[] = []
  const add = (key: ChangeKey, from: ChangeValue, to: ChangeValue, apply: Change['apply']) => out.push({ key, from, to, apply })

  // Settings change only from the newest payslip: an older one never overwrites newer info.
  if (!ctx.newest) return out
  if (p.employer?.trim() && !job.employer.trim())
    add('employer', none, { kind: 'text', v: p.employer.trim() }, (j, s) => [{ ...j, employer: p.employer!.trim() }, s])
  const start = parseIsoDay(p.startDate)
  if (start !== null && start !== job.startEpochDay)
    add('startDate', { kind: 'day', v: job.startEpochDay }, { kind: 'day', v: start }, (j, s) => [{ ...j, startEpochDay: start }, s])

  if (job.payType === 'HOURLY' && pos(p.hourlyRate) && Math.abs(p.hourlyRate - job.hourlyRate) > 0.01)
    add('hourlyRate', money(job.hourlyRate), money(p.hourlyRate), (j, s) => [{ ...j, hourlyRate: p.hourlyRate! }, s])
  if (job.payType !== 'HOURLY' && pos(p.monthlySalary) && Math.abs(p.monthlySalary - job.monthlySalary) > 1)
    add('monthlySalary', money(job.monthlySalary), money(p.monthlySalary), (j, s) => [{ ...j, monthlySalary: p.monthlySalary! }, s])

  if (p.travelIsMonthly === true) {
    if (pos(p.travel) && Math.abs(p.travel - job.travelMonthly) > 0.01)
      add('travelMonthly', job.travelMonthly > 0 ? money(job.travelMonthly) : none, money(p.travel), (j, s) => [{ ...j, travelMonthly: p.travel!, travelPerDay: 0 }, s])
  } else {
    const tpd = pos(p.travelPerDay) ? p.travelPerDay : pos(p.travel) && pos(p.workDays) ? Math.round((p.travel / p.workDays) * 100) / 100 : null
    if (tpd !== null && (Math.abs(tpd - job.travelPerDay) > 0.01 || job.travelMonthly > 0))
      add('travelPerDay', money(job.travelPerDay), money(tpd), (j, s) => [{ ...j, travelPerDay: tpd, travelMonthly: 0 }, s])
  }

  if (pos(p.meals)) {
    if (pos(p.workDays)) {
      const v = Math.round((p.meals / p.workDays) * 100) / 100
      if (Math.abs(v - job.mealPerShift) > 0.01 || job.mealMonthly > 0)
        add('mealPerShift', job.mealPerShift > 0 ? money(job.mealPerShift) : none, money(v), (j, s) => [{ ...j, mealPerShift: v, mealMonthly: 0 }, s])
    } else if (Math.abs(p.meals - job.mealMonthly) > 1 || job.mealPerShift > 0)
      add('mealMonthly', job.mealMonthly > 0 ? money(job.mealMonthly) : none, money(p.meals), (j, s) => [{ ...j, mealMonthly: p.meals!, mealPerShift: 0 }, s])
  }

  const base = pos(p.pensionableSalary) ? p.pensionableSalary : pos(p.gross) ? p.gross - (p.travel ?? 0) - (p.bonus ?? 0) : 0
  if (pos(p.pensionEmployee)) {
    const v = pos(p.pensionEmployeePct) ? p.pensionEmployeePct : base > 0 ? snap((p.pensionEmployee / base) * 100, [5, 5.5, 6, 6.5, 7]) : null
    if (v !== null && (!job.pensionEnabled || Math.abs(v - job.pensionEmployeePct) > 0.01))
      add('pensionPct', job.pensionEnabled ? pct(job.pensionEmployeePct) : none, pct(v), (j, s) => [{ ...j, pensionEnabled: true, pensionEmployeePct: v }, s])
  }
  if (p.pensionProvider?.trim() && norm(p.pensionProvider) !== norm(job.pensionProvider))
    add('pensionProvider', job.pensionProvider ? { kind: 'text', v: job.pensionProvider } : none, { kind: 'text', v: p.pensionProvider.trim() },
      (j, s) => [{ ...j, pensionProvider: p.pensionProvider!.trim() }, s])
  if (pos(p.studyFundEmployee)) {
    const v = pos(p.studyFundEmployeePct) ? p.studyFundEmployeePct : base > 0 ? snap((p.studyFundEmployee / base) * 100, [2.5]) : null
    if (v !== null && (!job.studyFundEnabled || Math.abs(v - job.studyFundEmployeePct) > 0.01))
      add('studyPct', job.studyFundEnabled ? pct(job.studyFundEmployeePct) : none, pct(v), (j, s) => [{ ...j, studyFundEnabled: true, studyFundEmployeePct: v }, s])
  }
  if (p.studyFundProvider?.trim() && norm(p.studyFundProvider) !== norm(job.studyFundProvider))
    add('studyProvider', job.studyFundProvider ? { kind: 'text', v: job.studyFundProvider } : none, { kind: 'text', v: p.studyFundProvider.trim() },
      (j, s) => [{ ...j, studyFundProvider: p.studyFundProvider!.trim(), studyFundEnabled: true }, s])

  if (pos(p.creditPoints)) {
    if ((ctx.newestOverall ?? true) && Math.abs(p.creditPoints - settings.creditPoints) > 0.01)
      add('creditPoints', { kind: 'num', v: settings.creditPoints }, { kind: 'num', v: p.creditPoints }, (j, s) => [j, { ...s, creditPoints: p.creditPoints! }])
    if (job.taxMode === 'SECONDARY' && !pos(p.fixedTaxRatePct))
      add('taxMain', { kind: 'text', v: 'SECONDARY' }, { kind: 'text', v: 'PRIMARY' }, (j, s) => [{ ...j, taxMode: 'PRIMARY' }, s])
  }
  if (pos(p.fixedTaxRatePct) && p.fixedTaxRatePct <= 50 && (job.taxMode !== 'SECONDARY' || Math.abs(p.fixedTaxRatePct - job.secondaryTaxRatePct) > 0.01))
    add('taxFixed', job.taxMode === 'SECONDARY' ? pct(job.secondaryTaxRatePct) : none, pct(p.fixedTaxRatePct),
      (j, s) => [{ ...j, taxMode: 'SECONDARY', secondaryTaxRatePct: p.fixedTaxRatePct! }, s])

  if (job.payType !== 'HOURLY' && pos(p.jobScopePct) && p.jobScopePct <= 100 && Math.abs(p.jobScopePct - job.jobScopePct) > 0.01)
    add('jobScope', pct(job.jobScopePct), pct(p.jobScopePct), (j, s) => [{ ...j, jobScopePct: p.jobScopePct! }, s])
  if (job.payType === 'GLOBAL' && pos(p.globalOvertimePay) && Math.abs(p.globalOvertimePay - job.globalOvertimePay) > 1)
    add('globalOtPay', money(job.globalOvertimePay), money(p.globalOvertimePay), (j, s) => [{ ...j, globalOvertimePay: p.globalOvertimePay! }, s])

  // Fixed advance: only when the same amount shows up two months running (or stops two months running).
  if (ctx.prevAdvances !== undefined) {
    const prev = ctx.prevAdvances ?? 0
    const cur = p.advances ?? 0
    if (cur > 0 && Math.abs(prev - cur) <= 1 && Math.abs(job.fixedAdvance - cur) > 1)
      add('fixedAdvance', job.fixedAdvance > 0 ? money(job.fixedAdvance) : none, money(cur), (j, s) => [{ ...j, fixedAdvance: cur }, s])
    else if (job.fixedAdvance > 0 && cur === 0 && p.net != null && prev === 0)
      add('fixedAdvance', money(job.fixedAdvance), none, (j, s) => [{ ...j, fixedAdvance: 0 }, s])
  }
  // Monthly bonus: same rule as the fixed advance.
  if (ctx.prevBonus !== undefined) {
    const prev = ctx.prevBonus ?? 0
    const cur = p.bonus ?? 0
    if (cur > 0 && Math.abs(prev - cur) <= 1 && Math.abs(job.monthlyBonus - cur) > 1)
      add('monthlyBonus', job.monthlyBonus > 0 ? money(job.monthlyBonus) : none, money(cur), (j, s) => [{ ...j, monthlyBonus: cur }, s])
    else if (job.monthlyBonus > 0 && cur === 0 && p.gross != null && prev === 0)
      add('monthlyBonus', money(job.monthlyBonus), none, (j, s) => [{ ...j, monthlyBonus: 0 }, s])
  }
  return out
}

/** A job created from a payslip the user has no job for yet. */
export function jobFromPayslip(p: ParsedPayslip, base: Job): Job {
  const payType = p.hourlyRate != null ? 'HOURLY' : p.monthlySalary != null ? 'MONTHLY' : 'HOURLY'
  // Pension starts off: if the payslip shows one, it appears as a change ("— → 6%"), same as on Android.
  return { ...base, name: p.employer?.trim() || base.name, employer: p.employer?.trim() ?? '', payType, pensionEnabled: false }
}

// ---------- Updating from a payslip that's already saved ----------

/**
 * What the app knows about a saved payslip, as if it had just been read: everything Gemini read ([raw]), with the
 * stored values on top (they may have been corrected by hand). Old payslips without [raw] use the stored values only.
 */
export function slipToParsed(p: Payslip): ParsedPayslip {
  let raw: ParsedPayslip = {}
  try { if (p.raw) raw = JSON.parse(p.raw) ?? {} } catch { raw = {} }
  const out: any = { ...raw, year: p.year, month: p.month }
  for (const f of PAYSLIP_FIELDS) {
    const v = p[f]
    if (v == null) continue
    out[f === 'studyFund' ? 'studyFundEmployee' : f] = v
  }
  return out
}

/** The newest-payslip rules for a saved payslip, as the importer would work them out. */
export function slipContext(d: Data, p: Payslip): { newest: boolean; newestOverall: boolean; prevAdvances?: number | null; prevBonus?: number | null } {
  const ym = p.year * 12 + p.month - 1
  const at = (s: Payslip) => s.year * 12 + s.month - 1
  const newest = !d.payslips.some((s) => s.jobId === p.jobId && at(s) > ym)
  const newestOverall = newest && !d.payslips.some((s) => at(s) > ym)
  const prev = d.payslips.find((s) => s.jobId === p.jobId && at(s) === ym - 1)
  return { newest, newestOverall, prevAdvances: prev ? prev.advances ?? null : undefined, prevBonus: prev ? prev.bonus ?? null : undefined }
}

/** Settings changes a saved payslip implies (empty unless it's the newest for its job). */
export function savedSlipChanges(d: Data, p: Payslip): Change[] {
  const job = d.jobs.find((j) => j.id === p.jobId)
  if (!job) return []
  const ctx = slipContext(d, p)
  return ctx.newest ? payslipChanges(job, d.settings, slipToParsed(p), ctx) : []
}

/** Gemini's answer for a rescan: the payslip of the same month, else the first one. */
export function pickRescanned(list: ParsedPayslip[], year: number, month: number): ParsedPayslip | null {
  return list.find((q) => q.year === year && q.month === month) ?? list[0] ?? null
}

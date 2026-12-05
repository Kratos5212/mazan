import { type Day, addMonths, addYears, monthsBetween } from './time'

export type Recurrence = 'ONCE' | 'WEEKLY' | 'MONTHLY' | 'YEARLY' | 'EVERY_N_MONTHS' | 'INSTALLMENTS'

export interface RecurrenceRule {
  recurrence: Recurrence
  interval: number
  start: Day
  end?: Day | null
  installments?: number | null
}

const step = (r: RecurrenceRule) => Math.max(1, r.interval || 1)

function nth(r: RecurrenceRule, k: number): Day {
  switch (r.recurrence) {
    case 'ONCE': return r.start
    case 'WEEKLY': return r.start + 7 * k * step(r)
    case 'INSTALLMENTS': return addMonths(r.start, k)
    case 'MONTHLY': case 'EVERY_N_MONTHS': return addMonths(r.start, k * step(r))
    case 'YEARLY': return addYears(r.start, k * step(r))
  }
}

function maxCount(r: RecurrenceRule): number | null {
  if (r.recurrence === 'ONCE') return 1
  if (r.recurrence === 'INSTALLMENTS') return Math.max(1, r.installments ?? 1)
  return null
}

/** Due dates within [from, to] inclusive. */
export function occurrences(r: RecurrenceRule, from: Day, to: Day): Day[] {
  if (to < from) return []
  const out: Day[] = []
  let k: number
  switch (r.recurrence) {
    case 'WEEKLY': k = Math.trunc(Math.trunc((from - r.start) / 7) / step(r)) - 1; break
    case 'MONTHLY': case 'EVERY_N_MONTHS': k = Math.trunc(monthsBetween(r.start, from) / step(r)) - 1; break
    case 'INSTALLMENTS': k = monthsBetween(r.start, from) - 1; break
    case 'YEARLY': k = Math.trunc(Math.trunc(monthsBetween(r.start, from) / 12) / step(r)) - 1; break
    default: k = 0
  }
  k = Math.max(0, k)
  const max = maxCount(r)
  for (let guard = 0; guard < 10_000; guard++, k++) {
    if (max !== null && k >= max) break
    const d = nth(r, k)
    if (d > to) break
    if (r.end != null && d > r.end) break
    if (d >= from) out.push(d)
  }
  return out
}

export const nextOnOrAfter = (r: RecurrenceRule, d: Day): Day | null => occurrences(r, d, addYears(d, 6))[0] ?? null

export function lastDue(r: RecurrenceRule): Day | null {
  if (r.recurrence === 'ONCE') return r.start
  const m = maxCount(r)
  return m !== null ? nth(r, m - 1) : r.end ?? null
}

/** Average cost per month, for "fixed monthly commitments" totals. */
export function monthlyFactor(r: RecurrenceRule): number {
  switch (r.recurrence) {
    case 'ONCE': return 0
    case 'WEEKLY': return 52 / 12 / step(r)
    case 'INSTALLMENTS': return 1
    case 'MONTHLY': case 'EVERY_N_MONTHS': return 1 / step(r)
    case 'YEARLY': return 1 / 12 / step(r)
  }
}

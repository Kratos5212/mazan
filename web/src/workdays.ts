/**
 * The month as days: what was recorded on each day, which workdays have nothing recorded (missing), and a colour
 * status for the calendar. Pure, so it is tested; the Android app has the same rules (WorkDays.kt).
 */
import type { HolidayType } from './domain/calendar'
import { gridOvertime, gridRest } from './domain/engine'
import { dayTimeMillis, dow, ilDay, ilParts, ymFirstDay, ymLastDay, type Day } from './domain/time'
import { jobDaysOff, type Data, type DayOff, type Job, type Shift } from './model'
import type { MonthReport } from './report'

export type DayStatus =
  | 'FULL' | 'SHORT' | 'OVERTIME' | 'REST' // worked
  | 'LEAVE' // vacation, sick, holiday pay, reserve duty
  | 'OFF' // marked "didn't work"
  | 'HOLIDAY' | 'WEEKLY_OFF' // not a workday
  | 'MISSING' // a past workday with nothing recorded
  | 'NONE' // today/future, or before the app was used for the job

export interface DayInfo {
  day: Day
  status: DayStatus
  /** Minutes worked (WORK shifts only). */
  minutes: number
  shifts: Shift[]
  offs: DayOff[]
  holiday: HolidayType | null
}

/** A short day is one under 8 hours (or the job's own day, if shorter), with 10 minutes of slack. */
export const SHORT_SLACK_MIN = 10

/** Daily hours for a job under the law in force (or the job's own setting). */
export function dailyHours(job: Job, lawDaily5: number, lawDaily6: number): number {
  return job.customDailyHours ?? (job.workWeek === 'SIX' ? lawDaily6 : lawDaily5)
}

/** The first day missing days are looked for: the first day anything was recorded for the job. */
export function trackedFrom(d: Data, jobId: number): Day | null {
  let first: Day | null = null
  for (const s of d.shifts) if (s.jobId === jobId) { const k = ilDay(s.startMillis); if (first === null || k < first) first = k }
  for (const o of d.dayOffs) if (o.jobId === jobId && (first === null || o.epochDay < first)) first = o.epochDay
  return first
}

/**
 * Days of [r.month] for [jobId] (0 = every active job). A day counts as missing for a job when it is a past workday
 * (not a fixed day off, not a holiday) on or after the job's first record and nothing was recorded for that job.
 */
export function monthDays(d: Data, r: MonthReport, jobId: number, today: Day): DayInfo[] {
  const jobs = d.jobs.filter((j) => (jobId ? j.id === jobId : !j.archived))
  const ids = new Set(jobs.map((j) => j.id))
  const from = new Map(jobs.map((j) => [j.id, trackedFrom(d, j.id)]))
  const off = new Map(jobs.map((j) => [j.id, new Set(jobDaysOff(j))]))
  const holidays = new Map(r.holidays.map((h) => [h.date, h.type]))
  const byDay = new Map<Day, Shift[]>()
  for (const s of r.shifts) {
    if (!ids.has(s.jobId)) continue
    const k = r.shiftResults.get(s.id)?.workday ?? ilDay(s.startMillis)
    byDay.set(k, [...(byDay.get(k) ?? []), s])
  }
  const out: DayInfo[] = []
  for (let day = ymFirstDay(r.month); day <= ymLastDay(r.month); day++) {
    const shifts = byDay.get(day) ?? []
    const offs = d.dayOffs.filter((o) => o.epochDay === day && ids.has(o.jobId))
    const holiday = holidays.get(day) ?? null
    const work = shifts.filter((s) => s.kind === 'WORK')
    const minutes = work.reduce((a, s) => a + (r.shiftResults.get(s.id)?.workedMinutes ?? 0), 0)
    let status: DayStatus
    if (work.length) {
      const results = work.map((s) => r.shiftResults.get(s.id)).filter((x) => !!x)
      const job = jobs.find((j) => j.id === work[0].jobId)!
      const full = Math.min(8, dailyHours(job, r.law.dailyHours5Day, r.law.dailyHours6Day)) * 60
      status = results.some((x) => gridRest(x!.grid) > 0) ? 'REST'
        : results.some((x) => gridOvertime(x!.grid) > 0) ? 'OVERTIME'
          : minutes < full - SHORT_SLACK_MIN ? 'SHORT' : 'FULL'
    } else if (shifts.length) status = 'LEAVE'
    else if (offs.length) status = 'OFF'
    else if (holiday) status = 'HOLIDAY'
    else if (jobs.length && jobs.every((j) => off.get(j.id)!.has(dow(day)))) status = 'WEEKLY_OFF'
    else if (day < today && jobs.some((j) => !off.get(j.id)!.has(dow(day)) && from.get(j.id) != null && day >= from.get(j.id)!
      && !d.dayOffs.some((o) => o.jobId === j.id && o.epochDay === day))) status = 'MISSING'
    else status = 'NONE'
    out.push({ day, status, minutes, shifts, offs, holiday })
  }
  return out
}

export const missingDays = (days: DayInfo[]) => days.filter((x) => x.status === 'MISSING').map((x) => x.day)

/** The job's most recent finished work shift, to repeat its hours on a missing day. */
export function lastWorkShift(d: Data, jobId: number): Shift | null {
  let best: Shift | null = null
  for (const s of d.shifts) if (s.jobId === jobId && s.kind === 'WORK' && s.endMillis !== null && (!best || s.startMillis > best.startMillis)) best = s
  return best
}

/** A copy of [s]'s hours (start, end, break) on another day. */
export function repeatOn(s: Shift, day: Day): Shift {
  const p = ilParts(s.startMillis)
  const startMin = p.h * 60 + p.mi
  const startMillis = dayTimeMillis(day, startMin)
  let endMillis: number | null = null
  if (s.endMillis !== null) {
    const q = ilParts(s.endMillis)
    const endMin = q.h * 60 + q.mi
    endMillis = dayTimeMillis(endMin <= startMin ? day + 1 : day, endMin)
  }
  return { ...s, id: 0, startMillis, endMillis, bonus: 0, tips: 0, note: '' }
}

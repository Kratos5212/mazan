import { describe, expect, it } from 'vitest'
import { monthReport } from '../src/report'
import { normalize } from '../src/store'
import { defaultSettings, jobDaysOff, newJob } from '../src/model'
import { dayOf, dow, ilMillis, ilParts, ymOf } from '../src/domain/time'
import type { ShiftKind } from '../src/domain/engine'
import { lastWorkShift, missingDays, monthDays, repeatOn } from '../src/workdays'

const NOW = ilMillis(2026, 11, 20, 12, 0)
const TODAY = dayOf(2026, 11, 20)
const shift = (id: number, d: number, h0: number, mins: number, kind: ShiftKind = 'WORK') => {
  const s = ilMillis(2026, 11, d, h0, 0)
  return { id, jobId: 1, startMillis: s, endMillis: s + mins * 60_000, breakMinutes: 0, kind, bonus: 0, tips: 0, travel: true, note: '' }
}

// November 2026: the 1st is a Sunday.
function data(extra: any = {}) {
  return normalize({
    jobs: [newJob({ id: 1, name: 'A', hourlyRate: 50, workWeek: 'FIVE', ...extra.job })],
    shifts: [shift(1, 1, 9, 8 * 60), shift(2, 2, 9, 6 * 60), shift(3, 3, 8, 10 * 60), shift(4, 4, 9, 8 * 60, 'VACATION'), shift(5, 7, 10, 5 * 60)],
    dayOffs: [{ id: 1, jobId: 1, epochDay: dayOf(2026, 11, 5) }],
    settings: { ...defaultSettings(), primaryJobId: 1 },
  })
}

describe('work-days calendar', () => {
  it('colours each day and finds the missing workdays', () => {
    const d = data()
    const days = monthDays(d, monthReport(d, ymOf(2026, 11), NOW), 0, TODAY)
    const at = (n: number) => days[n - 1].status
    expect(dow(dayOf(2026, 11, 1))).toBe(0)
    expect(at(1)).toBe('FULL')
    expect(at(2)).toBe('SHORT')
    expect(at(3)).toBe('OVERTIME')
    expect(at(4)).toBe('LEAVE')
    expect(at(5)).toBe('OFF')
    expect(at(6)).toBe('WEEKLY_OFF') // Friday, 5-day week
    expect(at(7)).toBe('REST') // Saturday work
    expect(at(8)).toBe('MISSING')
    expect(at(20)).toBe('WEEKLY_OFF') // today is a Friday
    expect(at(23)).toBe('NONE') // future Monday
    expect(at(25)).toBe('NONE')
    // Sun–Thu from the 8th to the 19th, nothing recorded: 8,9,10,11,12,15,16,17,18,19
    expect(missingDays(days).map((x) => x - dayOf(2026, 11, 0))).toEqual([8, 9, 10, 11, 12, 15, 16, 17, 18, 19])
  })
  it('fixed days off are never missing, and nothing is missing before the first record', () => {
    const d = data({ job: { daysOff: [0, 1, 2, 3, 4, 5, 6].filter((x) => x !== 1) } }) // works Mondays only
    const days = monthDays(d, monthReport(d, ymOf(2026, 11), NOW), 0, TODAY)
    expect(missingDays(days).map((x) => x - dayOf(2026, 11, 0))).toEqual([9, 16])
    const oct = monthDays(d, monthReport(d, ymOf(2026, 10), NOW), 0, TODAY)
    expect(missingDays(oct)).toEqual([])
  })
  it('default days off follow the work week', () => {
    expect(jobDaysOff(newJob({ workWeek: 'FIVE' }))).toEqual([5, 6])
    expect(jobDaysOff(newJob({ workWeek: 'SIX' }))).toEqual([6])
    expect(normalize({ jobs: [{ id: 1, daysOff: '6,5,x' }] }).jobs[0].daysOff).toEqual([5, 6])
  })
  it('a day can repeat the last shift\'s hours, including overnight', () => {
    const d = data()
    const last = lastWorkShift(d, 1)!
    expect(last.id).toBe(5)
    const night = { ...shift(9, 3, 22, 8 * 60) }
    const r = repeatOn(night, dayOf(2026, 11, 10))
    expect(ilParts(r.startMillis)).toMatchObject({ d: 10, h: 22, mi: 0 })
    expect(ilParts(r.endMillis!)).toMatchObject({ d: 11, h: 6, mi: 0 })
    expect(r.id).toBe(0)
  })
})

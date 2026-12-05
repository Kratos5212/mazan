import { describe, expect, it } from 'vitest'
import { Y2026 } from '../src/domain/law'
import { bracketTax, incomeTax, nationalInsurance } from '../src/domain/tax'
import { computeShifts, gridOvertime, gridTier0, monthResult, type JobRules, type ShiftKind, type ShiftInput } from '../src/domain/engine'
import { CITIES, holidays, restWindows, sunset } from '../src/domain/calendar'
import { lastDue, nextOnOrAfter, occurrences } from '../src/domain/recurrence'
import { compare } from '../src/domain/check'
import { dayOf, ilMillis, ilParts, isoDay, ymOf } from '../src/domain/time'

const law = Y2026
const job = (o: Partial<JobRules> = {}): JobRules => ({
  id: 1, payType: 'HOURLY', hourlyRate: 50, monthlySalary: 0, globalOvertimeHours: 0, globalOvertimePay: 0,
  workWeek: 'FIVE', customDailyHours: null, weeklyOvertime: true, restDayPay: true, nightBonusPct: 0,
  travelPerDay: 0, travelMonthlyCap: 0, pensionEnabled: false, pensionEmployeePct: 6, studyFundEnabled: false,
  studyFundEmployeePct: 2.5, taxMode: 'PRIMARY', secondaryTaxRate: 0.47, ...o,
})
let nextId = 1
const ms = (s: string) => { const [d, t] = s.split('T'); const [y, m, dd] = d.split('-').map(Number); const [h, mi] = t.split(':').map(Number); return ilMillis(y, m, dd, h, mi) }
const shift = (start: string, end: string, brk = 0, kind: ShiftKind = 'WORK'): ShiftInput =>
  ({ id: nextId++, startMillis: ms(start), endMillis: ms(end), breakMinutes: brk, kind, bonus: 0, tips: 0, travel: true })
const one = (j: JobRules, s: ShiftInput[], rest: any[] = []) => computeShifts(j, s, rest, law)[0]

describe('pay engine (parity with Android PayEngineTest)', () => {
  it('regular day with overtime', () => {
    const r = one(job(), [shift('2026-12-07T08:00', '2026-12-07T18:00')])
    expect(r.grid[0]).toEqual([516, 84, 0])
    expect(r.pay).toBeCloseTo(8.6 * 50 + 1.4 * 62.5, 2)
  })
  it('long day hits 150%', () => {
    expect(one(job(), [shift('2026-12-07T06:00', '2026-12-07T18:00')]).grid[0]).toEqual([516, 120, 84])
  })
  it('break is not paid', () => {
    const r = one(job(), [shift('2026-12-07T08:00', '2026-12-07T17:00', 30)])
    expect(r.workedMinutes).toBe(510); expect(gridOvertime(r.grid)).toBe(0)
  })
  it('night shift standard is 7 hours', () => {
    const r = one(job(), [shift('2026-12-07T22:00', '2026-12-08T07:00')])
    expect(r.isNightShift).toBe(true); expect(r.grid[0][0]).toBe(420); expect(r.grid[0][1]).toBe(120)
  })
  it('short evening is not night', () => {
    const r = one(job(), [shift('2026-12-07T14:00', '2026-12-07T23:00')])
    expect(r.isNightShift).toBe(false); expect(r.grid[0][0]).toBe(516)
  })
  it('shabbat rates', () => {
    const rest = [{ startMillis: ms('2026-12-11T16:00'), endMillis: ms('2026-12-12T17:30'), label: '' }]
    const r = one(job(), [shift('2026-12-12T08:00', '2026-12-12T18:00')], rest)
    expect(r.grid[1][0]).toBe(516); expect(r.grid[1][1]).toBe(54); expect(r.grid[0][1]).toBe(30)
    expect(r.pay).toBeCloseTo(8.6 * 75 + 0.9 * 87.5 + 0.5 * 62.5, 2)
  })
  it('weekly overtime beyond 42h', () => {
    const shifts = ['2026-12-06', '2026-12-07', '2026-12-08', '2026-12-09', '2026-12-10'].map((d) => shift(`${d}T08:00`, `${d}T16:36`))
    const res = computeShifts(job(), shifts, [], law)
    expect(res.reduce((a, r) => a + gridTier0(r.grid), 0)).toBe(42 * 60)
    expect(res[4].grid[0][1]).toBe(60)
    const no = computeShifts(job({ weeklyOvertime: false }), shifts, [], law)
    expect(no.reduce((a, r) => a + gridTier0(r.grid), 0)).toBe(43 * 60)
  })
  it('sick days sequence', () => {
    const shifts = [7, 8, 9, 10, 11].map((d) => shift(`2026-12-${String(d).padStart(2, '0')}T08:00`, `2026-12-${String(d).padStart(2, '0')}T16:00`, 0, 'SICK'))
    const res = computeShifts(job(), shifts, [], law)
    expect(res.map((r) => r.leaveFraction)).toEqual([0, 0.5, 0.5, 1, 1])
    expect(res[0].pay).toBeCloseTo(0); expect(res[1].pay).toBeCloseTo(200)
  })
  it('monthly salary shabbat premium', () => {
    const j = job({ payType: 'MONTHLY', hourlyRate: 0, monthlySalary: 9_100 })
    const rest = [{ startMillis: ms('2026-12-11T16:00'), endMillis: ms('2026-12-12T17:30'), label: '' }]
    const shifts = [shift('2026-12-12T08:00', '2026-12-12T16:00')]
    const res = computeShifts(j, shifts, rest, law)
    expect(res[0].pay).toBeCloseTo(200, 2)
    expect(monthResult(j, shifts, res, ymOf(2026, 12), law, 2.25).gross).toBeCloseTo(9_300, 2)
  })
  it('income tax and national insurance 2026', () => {
    expect(incomeTax(10_000, 2.25, 0, 0, law)).toBeCloseTo(575.1, 2)
    const [bl, health] = nationalInsurance(10_000, law)
    expect(bl).toBeCloseTo(240.90, 2); expect(health).toBeCloseTo(367.56, 2)
    expect(bracketTax(19_000, law)).toBeCloseTo(701 + 427 + (19_000 - 10_060) * 0.2, 2)
  })
  it('month totals with travel cap and pension', () => {
    const j = job({ travelPerDay: 22.6, travelMonthlyCap: 50, pensionEnabled: true })
    const shifts = ['07', '08', '09'].map((d) => shift(`2026-12-${d}T08:00`, `2026-12-${d}T16:00`))
    const m = monthResult(j, shifts, computeShifts(j, shifts, [], law), ymOf(2026, 12), law, 2.25)
    expect(m.workDays).toBe(3); expect(m.travel).toBeCloseTo(50); expect(m.gross).toBeCloseTo(1250)
    expect(m.pensionEmployee).toBeCloseTo(72); expect(m.incomeTax).toBeCloseTo(0)
  })
  it('recurrence', () => {
    const d = dayOf
    expect(occurrences({ recurrence: 'MONTHLY', interval: 1, start: d(2026, 1, 31) }, d(2026, 2, 1), d(2026, 3, 31))).toEqual([d(2026, 2, 28), d(2026, 3, 31)])
    const inst = { recurrence: 'INSTALLMENTS' as const, interval: 1, start: d(2026, 1, 10), installments: 3 }
    expect(occurrences(inst, d(2025, 1, 1), d(2027, 1, 1)).length).toBe(3)
    expect(lastDue(inst)).toBe(d(2026, 3, 10))
    expect(nextOnOrAfter({ recurrence: 'WEEKLY', interval: 2, start: d(2026, 1, 1) }, d(2026, 1, 20))).toBe(d(2026, 1, 29))
    expect(occurrences({ recurrence: 'YEARLY', interval: 1, start: d(2024, 3, 1) }, d(2026, 1, 1), d(2026, 12, 31))).toEqual([d(2026, 3, 1)])
  })
  it('sunset in Tel Aviv', () => {
    const [lat, lon] = CITIES.TEL_AVIV
    const s = ilParts(sunset(dayOf(2026, 6, 21), lat, lon)!), w = ilParts(sunset(dayOf(2026, 12, 5), lat, lon)!)
    expect(s.h * 60 + s.mi).toBeGreaterThanOrEqual(19 * 60 + 45); expect(s.h * 60 + s.mi).toBeLessThanOrEqual(19 * 60 + 53)
    expect(w.h * 60 + w.mi).toBeGreaterThanOrEqual(16 * 60 + 33); expect(w.h * 60 + w.mi).toBeLessThanOrEqual(16 * 60 + 41)
  })
  it('rest calendar merges shabbat and holiday', () => {
    const provider = (y: number) => y === 2026 ? [{ date: dayOf(2026, 9, 12), type: 'ROSH_HASHANA_1' as const }, { date: dayOf(2026, 9, 13), type: 'ROSH_HASHANA_2' as const }] : []
    const cfg = { mode: 'FIXED' as const, city: 'TEL_AVIV' as const, minutesBeforeSunset: 20, minutesAfterSunset: 40, fixedStartMinute: 960, fixedEndMinute: 1200, includeHolidays: true }
    const w = restWindows(cfg, dayOf(2026, 9, 10), dayOf(2026, 9, 14), provider)
    expect(w.find((x) => x.startMillis === ms('2026-09-11T16:00'))!.endMillis).toBe(ms('2026-09-13T20:00'))
  })
  it('payslip check flags missing overtime', () => {
    const j = job()
    const shifts = [shift('2026-12-07T08:00', '2026-12-07T18:00')]
    const m = monthResult(j, shifts, computeShifts(j, shifts, [], law), ymOf(2026, 12), law, 2.25)
    const items = compare(m, { gross: 500, hours125: 0, hours100: 10 }, 50)
    expect(items.find((i) => i.field === 'HOURS_125')!.status).toBe('AGAINST_YOU')
    expect(items.find((i) => i.field === 'GROSS')!.status).toBe('AGAINST_YOU')
  })
})

describe('web-only', () => {
  it('Hebrew calendar holidays 2026 (Intl)', () => {
    const h = Object.fromEntries(holidays(2026).map((x) => [x.type, isoDay(x.date)]))
    expect(h.ROSH_HASHANA_1).toBe('2026-09-12')
    expect(h.YOM_KIPPUR).toBe('2026-09-21')
    expect(h.PESACH_1).toBe('2026-04-02')
    expect(h.SHAVUOT).toBe('2026-05-22')
    expect(h.INDEPENDENCE_DAY).toBe('2026-04-22')
    expect(holidays(2026).length).toBe(9)
  })
  it('Israel time conversion across DST', () => {
    expect(new Date(ilMillis(2026, 7, 1, 12, 0)).toISOString()).toBe('2026-07-01T09:00:00.000Z')
    expect(new Date(ilMillis(2026, 12, 1, 12, 0)).toISOString()).toBe('2026-12-01T10:00:00.000Z')
  })
})

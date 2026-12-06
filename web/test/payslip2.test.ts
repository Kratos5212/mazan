import { describe, expect, it } from 'vitest'
import { Y2026 } from '../src/domain/law'
import { computeShifts, monthResult, type JobRules, type ShiftInput } from '../src/domain/engine'
import { compare } from '../src/domain/check'
import { dayOf, dow, ilMillis, ymOf } from '../src/domain/time'
import { payslipChanges } from '../src/importLogic'
import { defaultSettings, newJob } from '../src/model'
import { parseShiftBackup, parseStamp, rowToShift, unzip } from '../src/backup'
import type { ParsedPayslip } from '../src/ai'

// A typical Israeli payslip layout (sample numbers): hourly pay, fixed monthly travel, a bonus, employee pension 6%,
// an advance and meals in the voluntary deductions.
const REF: ParsedPayslip = {
  employer: 'מסעדה לדוגמה בע"מ', year: 2026, month: 10, gross: 9389, net: 6508, netSalary: 8019, incomeTax: 304,
  nationalInsurance: 198, healthTax: 336, pensionEmployee: 532, pensionProvider: 'כלל', advances: 1106, meals: 405,
  otherDeductions: null, bonus: 356, travel: 169, travelIsMonthly: true, hourlyRate: 51, hoursTotal: 173.8, hours100: 173.8,
  workDays: 25, creditPoints: 2.25, startDate: '2025-01-01', pensionableSalary: 8864, employerPension: 576, severance: 532,
  vacationBalance: 7.87, sickBalance: 14.8,
}

const rules = (o: Partial<JobRules> = {}): JobRules => ({
  id: 1, payType: 'HOURLY', hourlyRate: 51, monthlySalary: 0, globalOvertimeHours: 0, globalOvertimePay: 0,
  workWeek: 'FIVE', customDailyHours: null, weeklyOvertime: true, restDayPay: true, nightBonusPct: 0,
  travelPerDay: 0, travelMonthlyCap: 0, pensionEnabled: true, pensionEmployeePct: 6, studyFundEnabled: false,
  studyFundEmployeePct: 2.5, taxMode: 'PRIMARY', secondaryTaxRate: 0.47,
  travelMonthly: 169, monthlyBonus: 356, mealPerShift: 16.2, mealMonthly: 0, ...o,
})

/** 25 shifts in Oct 2026 adding up to 173.8 hours with no overtime: 24 × 7 h + 5 h 48 m (no Saturdays, no 30th). */
function octoberShifts(): ShiftInput[] {
  const out: ShiftInput[] = []
  let id = 1
  for (let d = 1; d <= 31; d++) {
    const day = dayOf(2026, 10, d)
    if (dow(day) === 6 || d === 30) continue
    const mins = out.length === 24 ? 348 : 420
    const start = ilMillis(2026, 10, d, 9, 0)
    out.push({ id: id++, startMillis: start, endMillis: start + mins * 60_000, breakMinutes: 0, kind: 'WORK', bonus: 0, tips: 0, travel: true })
  }
  return out
}

describe('reference payslip', () => {
  const inputs = octoberShifts()
  const job = rules()
  const res = monthResult(job, inputs, computeShifts(job, inputs, [], Y2026), ymOf(2026, 10), Y2026, 2.25)

  it('matches every line of the payslip', () => {
    expect(inputs.length).toBe(25)
    expect(res.workedMinutes / 60).toBeCloseTo(173.8, 5)
    expect(res.gross).toBeCloseTo(9388.8, 1)
    expect(Math.abs(res.incomeTax - 304)).toBeLessThan(2)
    expect(Math.abs(res.nationalInsurance - 198)).toBeLessThan(2)
    expect(Math.abs(res.healthTax - 336)).toBeLessThan(2)
    expect(Math.abs(res.pensionEmployee - 532)).toBeLessThan(1)
    expect(Math.abs(res.net - 8019)).toBeLessThan(2)
    expect(res.meals).toBeCloseTo(405, 1)
    expect(Math.abs(res.employerPension - 576)).toBeLessThan(1)
    expect(Math.abs(res.employerSeverance - 532)).toBeLessThan(1)
  })

  it('payslip check finds nothing against the user', () => {
    const items = compare(res, { ...REF, studyFund: null }, 51)
    expect(items.filter((i) => i.status !== 'OK')).toEqual([])
    expect(items.map((i) => i.field)).toEqual(expect.arrayContaining(['NET_SALARY', 'NET', 'BONUS', 'MEALS', 'EMPLOYER_PENSION', 'SEVERANCE']))
  })

  it('net to pay uses the payslip meals and advances', () => {
    const net = compare(res, { net: 6508, advances: 1106, meals: 500 }, null).find((i) => i.field === 'NET')!
    expect(net.expected).toBeCloseTo(res.net - 1106 - 500, 5)
  })

  it('without the monthly settings the gaps show up', () => {
    const bare = rules({ travelMonthly: 0, monthlyBonus: 0, mealPerShift: 0 })
    const r2 = monthResult(bare, inputs, computeShifts(bare, inputs, [], Y2026), ymOf(2026, 10), Y2026, 2.25)
    const items = compare(r2, REF, 51)
    expect(items.find((i) => i.field === 'BONUS')?.status).toBe('IN_YOUR_FAVOR')
    expect(items.find((i) => i.field === 'MEALS')).toBeUndefined()
  })
})

describe('settings from the reference payslip', () => {
  const s = { ...defaultSettings(), creditPoints: 2 }
  const job = newJob({ id: 1, hourlyRate: 0, pensionEnabled: false })
  const ch = payslipChanges(job, s, REF, { newest: true })
  const get = (k: string) => ch.find((c) => c.key === k)
  it('finds rate, monthly travel, pension, meals, credit points, start date', () => {
    expect(get('hourlyRate')?.to).toEqual({ kind: 'money', v: 51 })
    expect(get('travelMonthly')?.to).toEqual({ kind: 'money', v: 169 })
    expect(get('travelPerDay')).toBeUndefined()
    expect(get('pensionPct')?.to).toEqual({ kind: 'pct', v: 6 })
    expect(get('pensionProvider')?.to).toEqual({ kind: 'text', v: 'כלל' })
    expect(get('mealPerShift')?.to).toEqual({ kind: 'money', v: 16.2 })
    expect(get('creditPoints')?.to).toEqual({ kind: 'num', v: 2.25 })
    expect(get('startDate')).toBeDefined()
    let [j] = [job]
    for (const c of ch) [j] = c.apply(j, s)
    expect(j.travelMonthly).toBe(169); expect(j.travelPerDay).toBe(0); expect(j.mealPerShift).toBe(16.2); expect(j.pensionEnabled).toBe(true)
  })
  it('monthly bonus only when it repeats', () => {
    expect(payslipChanges(job, s, REF, { newest: true, prevBonus: 356 }).find((c) => c.key === 'monthlyBonus')?.to).toEqual({ kind: 'money', v: 356 })
    expect(payslipChanges(job, s, REF, { newest: true, prevBonus: 0 }).find((c) => c.key === 'monthlyBonus')).toBeUndefined()
    expect(payslipChanges(job, s, REF, { newest: true }).find((c) => c.key === 'monthlyBonus')).toBeUndefined()
  })
})

const enc = (s: string) => new TextEncoder().encode(s)

/** Minimal ZIP writer (stored entries) for the tests. */
function zip(files: Record<string, string>): Uint8Array {
  const parts: number[] = [], central: number[] = []
  const u16 = (a: number[], v: number) => a.push(v & 255, (v >> 8) & 255)
  const u32 = (a: number[], v: number) => a.push(v & 255, (v >> 8) & 255, (v >> 16) & 255, (v >>> 24) & 255)
  let n = 0
  for (const [name, text] of Object.entries(files)) {
    const nb = [...enc(name)], data = [...enc(text)], off = parts.length
    u32(parts, 0x04034b50); u16(parts, 20); u16(parts, 0); u16(parts, 0); u32(parts, 0); u32(parts, 0)
    u32(parts, data.length); u32(parts, data.length); u16(parts, nb.length); u16(parts, 0); parts.push(...nb, ...data)
    u32(central, 0x02014b50); u16(central, 20); u16(central, 20); u16(central, 0); u16(central, 0); u32(central, 0); u32(central, 0)
    u32(central, data.length); u32(central, data.length); u16(central, nb.length); u16(central, 0); u16(central, 0); u16(central, 0)
    u16(central, 0); u32(central, 0); u32(central, off); central.push(...nb)
    n++
  }
  const cdOff = parts.length
  const end: number[] = []
  u32(end, 0x06054b50); u16(end, 0); u16(end, 0); u16(end, n); u16(end, n); u32(end, central.length); u32(end, cdOff); u16(end, 0)
  return new Uint8Array([...parts, ...central, ...end])
}

describe('shift app backups', () => {
  it('JSON with epoch milliseconds', async () => {
    const a = ilMillis(2026, 11, 3, 8, 0), b = ilMillis(2026, 11, 3, 16, 30)
    const r = await parseShiftBackup(enc(JSON.stringify({ version: 3, shifts: [{ id: 1, startTime: a, endTime: b, breakMinutes: 30, tips: 40, note: 'ערב' }] })))
    expect(r).toEqual([{ date: '2026-11-03', start: '08:00', end: '16:30', breakMinutes: 30, note: 'ערב', tips: 40, bonus: null }])
  })
  it('JSON with a date and separate times, overnight', async () => {
    const r = await parseShiftBackup(enc(JSON.stringify([{ date: '2026-11-03', start: '20:00', end: '02:15', break: 0.5 }])))
    expect(r).toEqual([{ date: '2026-11-03', start: '20:00', end: '02:15', breakMinutes: 30, note: null, tips: null, bonus: null }])
  })
  it('CSV with Hebrew headers and day-first dates', async () => {
    const r = await parseShiftBackup(enc('תאריך,כניסה,יציאה,הפסקה,הערה\n03/11/2026,08:00,16:00,30,\n04/11/2026,09:15,17:45,0,חג\n'))
    expect(r?.map((s) => [s.date, s.start, s.end, s.breakMinutes, s.note])).toEqual([['2026-11-03', '08:00', '16:00', 30, null], ['2026-11-04', '09:15', '17:45', 0, 'חג']])
  })
  it('XML attributes and ISO with offsets', async () => {
    const r = await parseShiftBackup(enc('<?xml version="1.0"?><shifts><shift from="2026-11-05T06:00:00Z" to="2026-11-05T14:00:00Z"/></shifts>'))
    expect(r?.[0]).toMatchObject({ date: '2026-11-05', start: '08:00', end: '16:00' })
  })
  it('a ZIP holding a JSON file, and gzip', async () => {
    const z = zip({ 'data/': '', 'data/shifts.json': JSON.stringify([{ date: '2026-11-03', start: '08:00', end: '12:00' }]) })
    expect((await unzip(z)).length).toBe(1)
    expect((await parseShiftBackup(z))?.length).toBe(1)
    const gz = new Uint8Array(await new Response(new Blob([enc(JSON.stringify([{ date: '2026-11-03', start: '08:00', end: '12:00' }]))]).stream().pipeThrough(new CompressionStream('gzip'))).arrayBuffer())
    expect((await parseShiftBackup(gz))?.length).toBe(1)
  })
  it('garbage and non-shift data → null', async () => {
    expect(await parseShiftBackup(new Uint8Array([0, 1, 2, 3, 250, 251, 252]))).toBeNull()
    expect(await parseShiftBackup(enc('{"settings":{"theme":"dark","createdAt":1730000000000}}'))).toBeNull()
  })
  it('stamps', () => {
    expect(parseStamp('2026-11-03 08:05')).toEqual({ day: dayOf(2026, 11, 3), min: 485 })
    expect(parseStamp('3.11.26 8:05')).toEqual({ day: dayOf(2026, 11, 3), min: 485 })
    expect(parseStamp('8:05 pm')).toEqual({ day: null, min: 20 * 60 + 5 })
    expect(rowToShift({ date: '2026-11-03', start: '08:00', hours: 7.5 })).toMatchObject({ end: '15:30' })
  })
})

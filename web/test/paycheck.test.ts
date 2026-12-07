import { describe, expect, it } from 'vitest'
import { monthReport, paycheck, paydayFor, salaryArriving, estimatedNetToPay, payslipCheck } from '../src/report'
import { normalize } from '../src/store'
import { defaultSettings, newJob, type Data, type Payslip } from '../src/model'
import { dayOf, ilMillis, ymOf } from '../src/domain/time'
import { pickRescanned, savedSlipChanges, slipContext, slipToParsed } from '../src/importLogic'

const OCT = ymOf(2026, 10), NOV = ymOf(2026, 11)
const NOW = ilMillis(2026, 11, 5, 12, 0)

function shifts(jobId: number, idStart: number, days: number[]) {
  return days.map((d, i) => {
    const start = ilMillis(2026, 10, d, 9, 0)
    return { id: idStart + i, jobId, startMillis: start, endMillis: start + 8 * 3600_000, breakMinutes: 0, kind: 'WORK', bonus: 0, tips: 0, travel: true, note: '' }
  })
}

const slip = (o: Partial<Payslip>): Payslip => ({
  id: 1, jobId: 1, year: 2026, month: 10, filePath: null, notes: '', createdAt: 0, raw: null,
  gross: null, net: null, advances: null, incomeTax: null, nationalInsurance: null, healthTax: null, pensionEmployee: null, studyFund: null,
  hoursTotal: null, hours100: null, hours125: null, hours150: null, hours175: null, hours200: null, travel: null, hourlyRate: null,
  netSalary: null, bonus: null, meals: null, otherDeductions: null, employerPension: null, severance: null, pensionableSalary: null,
  vacationBalance: null, sickBalance: null, ...o,
} as Payslip)

function data(): Data {
  return normalize({
    jobs: [newJob({ id: 1, name: 'A', hourlyRate: 50, paydayOfMonth: 9 }), newJob({ id: 2, name: 'B', hourlyRate: 40, paydayOfMonth: 28 })],
    shifts: [...shifts(1, 1, [4, 5, 6, 7, 8]), ...shifts(2, 100, [11, 12])],
    advances: [{ id: 1, jobId: 2, epochDay: dayOf(2026, 10, 15), amount: 100, note: '' }],
    settings: { ...defaultSettings(), creditPoints: 2.25, primaryJobId: 1 },
  })
}

describe('last month paycheck', () => {
  it('estimates every job until a payslip arrives', () => {
    const d = data()
    const r = monthReport(d, OCT, NOW)
    const pc = paycheck(d, OCT, NOW)
    expect(pc.complete).toBe(false)
    expect(pc.lines.map((l) => l.actual)).toEqual([null, null])
    const b = pc.lines.find((l) => l.jobId === 2)!
    expect(b.estimate).toBeCloseTo(r.results.get(2)!.net - 100, 5)
    expect(pc.estimateTotal).toBeCloseTo(estimatedNetToPay(r, 1) + estimatedNetToPay(r, 2), 5)
    expect(pc.actualTotal).toBeCloseTo(pc.estimateTotal, 5)
  })
  it('uses the payslip once it is in', () => {
    const d = data()
    d.payslips = [slip({ jobId: 1, net: 1500, gross: 2000 }), slip({ id: 2, jobId: 2, net: 500 })]
    const pc = paycheck(d, OCT, NOW)
    expect(pc.complete).toBe(true)
    expect(pc.actualTotal).toBe(2000)
    const a = pc.lines.find((l) => l.jobId === 1)!
    const expected = payslipCheck(d, d.payslips[0], NOW).find((i) => i.field === 'NET')!.expected
    expect(a.estimate).toBeCloseTo(expected, 5)
    expect(a.slipId).toBe(1)
  })
})

describe('payday', () => {
  it('day 9 → next month, day 28 → same month, capped to the month length', () => {
    expect(paydayFor(newJob({ paydayOfMonth: 9 }), OCT)).toBe(dayOf(2026, 11, 9))
    expect(paydayFor(newJob({ paydayOfMonth: 28 }), OCT)).toBe(dayOf(2026, 10, 28))
    expect(paydayFor(newJob({ paydayOfMonth: 31 }), ymOf(2026, 11))).toBe(dayOf(2026, 11, 30))
  })
  it('cash flow: next-month job brings last month, same-month job brings this month', () => {
    const d = data()
    const s = salaryArriving(d, NOV, NOW)
    const pc = paycheck(d, OCT, NOW)
    expect(s.fromLastMonth).toBeCloseTo(pc.lines.find((l) => l.jobId === 1)!.estimate, 5)
    expect(s.fromThisMonth).toBe(0) // job B has no November shifts
  })
})

describe('saved payslips', () => {
  it('raw survives a save/load round trip', () => {
    const raw = JSON.stringify({ pensionProvider: 'כלל', creditPoints: 2.25 })
    const d = normalize(JSON.parse(JSON.stringify({ payslips: [slip({ raw })] })))
    expect(d.payslips[0].raw).toBe(raw)
    expect(normalize({ payslips: [slip({ raw: undefined })] }).payslips[0].raw).toBeNull()
  })
  it('stored values win over what was read; raw fills the rest', () => {
    const p = slipToParsed(slip({ hourlyRate: 52, studyFund: 80, raw: JSON.stringify({ hourlyRate: 51, pensionProvider: 'כלל', studyFundEmployee: 70 }) }))
    expect(p).toMatchObject({ hourlyRate: 52, pensionProvider: 'כלל', studyFundEmployee: 80, year: 2026, month: 10 })
  })
  it('only the newest payslip updates settings', () => {
    const d = data()
    d.payslips = [slip({ id: 1, month: 9, hourlyRate: 55, bonus: 300 }), slip({ id: 2, month: 10, hourlyRate: 60, bonus: 300 })]
    expect(savedSlipChanges(d, d.payslips[0])).toEqual([])
    expect(slipContext(d, d.payslips[1])).toMatchObject({ newest: true, newestOverall: true, prevBonus: 300 })
    const ch = savedSlipChanges(d, d.payslips[1])
    expect(ch.find((c) => c.key === 'hourlyRate')?.to).toEqual({ kind: 'money', v: 60 })
    expect(ch.find((c) => c.key === 'monthlyBonus')?.to).toEqual({ kind: 'money', v: 300 })
  })
  it('rescan keeps the same month', () => {
    expect(pickRescanned([{ year: 2026, month: 9 }, { year: 2026, month: 10, net: 1 }], 2026, 10)?.net).toBe(1)
    expect(pickRescanned([{ year: 2025, month: 1, net: 2 }], 2026, 10)?.net).toBe(2)
    expect(pickRescanned([], 2026, 10)).toBeNull()
  })
})

describe('paid marks', () => {
  it('a standing order can be unticked and ticked again', async () => {
    const { dueItems } = await import('../src/report')
    const { newPayment } = await import('../src/model')
    const pay = newPayment({ id: 1, title: 'x', amount: 100, autoPay: true, method: 'STANDING_ORDER', startEpochDay: dayOf(2026, 10, 1) })
    const d = normalize({ payments: [pay] })
    const at = (marks: any[]) => dueItems({ ...d, marks }, dayOf(2026, 10, 1), dayOf(2026, 10, 31), dayOf(2026, 11, 5))[0]
    expect(at([]).paid).toBe(true); expect(at([]).auto).toBe(true)
    expect(at([{ id: 1, paymentId: 1, dueEpochDay: dayOf(2026, 10, 1), paidEpochDay: 0, amount: 100, unpaid: true }]).paid).toBe(false)
  })
})

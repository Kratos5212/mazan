import { describe, expect, it } from 'vitest'
import { mergePayments, mergePayslips, payslipChanges, snap, toPayment } from '../src/importLogic'
import { advanceInfo, chequeCovered, chequeIndex, chequeNumber, chequesLeft, nextChequeBatch } from '../src/report'
import { defaultSettings, newJob, newPayment } from '../src/model'
import { dayOf } from '../src/domain/time'

const settings = { ...defaultSettings(), creditPoints: 2.25 }

describe('advances are counted once', () => {
  const job = newJob({ id: 1, fixedAdvance: 1000 })
  it('payslip wins over recorded and fixed', () => {
    expect(advanceInfo(job, 500, 700, true)).toEqual({ amount: 700, source: 'PAYSLIP', recorded: 500, expected: 500 })
  })
  it('recorded wins over fixed (not summed)', () => {
    expect(advanceInfo(job, 500, null, true)?.amount).toBe(500)
    expect(advanceInfo(job, 500, null, true)?.source).toBe('MANUAL')
  })
  it('fixed only when nothing else and the job has pay that month', () => {
    expect(advanceInfo(job, 0, undefined, true)).toEqual({ amount: 1000, source: 'FIXED', recorded: 0, expected: 1000 })
    expect(advanceInfo(job, 0, undefined, false)).toBeNull()
  })
  it('payslip with 0 advances overrides a fixed advance', () => {
    expect(advanceInfo(job, 0, 0, true)?.amount).toBe(0)
  })
})

describe('cheques', () => {
  const start = dayOf(2026, 3, 10)
  const rent = newPayment({ recurrence: 'MONTHLY', startEpochDay: start, method: 'CHEQUE', chequeFirstNumber: '000231', chequeCount: 12, chequeFromEpochDay: start })
  it('numbers keep leading zeros', () => {
    expect(chequeNumber('000231', 0)).toBe('000231')
    expect(chequeNumber('000231', 11)).toBe('000242')
    expect(chequeNumber('A12', 1)).toBeNull()
  })
  it('index and coverage', () => {
    expect(chequeIndex(rent, start)).toBe(0)
    expect(chequeIndex(rent, dayOf(2026, 5, 10))).toBe(2)
    expect(chequeCovered(rent, dayOf(2027, 2, 10))).toBe(true) // 12th
    expect(chequeCovered(rent, dayOf(2027, 3, 10))).toBe(false) // 13th
    expect(chequeCovered(rent, dayOf(2026, 2, 10))).toBe(false)
  })
  it('cheques left and the next batch', () => {
    expect(chequesLeft(rent, dayOf(2027, 1, 1))).toBe(2)
    expect(chequesLeft(rent, dayOf(2027, 3, 1))).toBe(0)
    expect(nextChequeBatch(rent, dayOf(2027, 1, 1))).toEqual({ from: dayOf(2027, 3, 10), firstNumber: '000243' })
  })
  it('several scanned cheques become one monthly series', () => {
    const merged = mergePayments([
      { title: 'שכר דירה', amount: 4200, dueDate: '2026-02-10', method: 'cheque', chequeNumber: '1002' },
      { title: 'שכר דירה', amount: 4200, dueDate: '2026-01-10', method: 'cheque', chequeNumber: '1001' },
      { title: 'שכר דירה', amount: 4200, dueDate: '2026-03-10', method: 'cheque', chequeNumber: '1003' },
      { title: 'חשמל', amount: 380, dueDate: '2026-01-20' },
    ])
    expect(merged).toHaveLength(2)
    expect(merged[0]).toMatchObject({ chequeCount: 3, chequeNumber: '1001', dueDate: '2026-01-10', recurrence: 'monthly' })
    const p = toPayment(merged[0])
    expect(p).toMatchObject({ method: 'CHEQUE', recurrence: 'MONTHLY', chequeCount: 3, chequeFirstNumber: '1001', autoPay: false })
  })
})

describe('payslip merge', () => {
  it('two photos of the same payslip merge; different months stay apart', () => {
    const out = mergePayslips([
      { employer: 'לנדוור', year: 2026, month: 10, gross: 8000 },
      { employer: ' לנדוור ', year: 2026, month: 10, net: 6500 },
      { employer: 'לנדוור', year: 2026, month: 11, gross: 8100 },
    ])
    expect(out).toHaveLength(2)
    expect(out[0]).toMatchObject({ gross: 8000, net: 6500 })
  })
})

describe('settings from a payslip', () => {
  const job = newJob({ id: 1, payType: 'HOURLY', hourlyRate: 40, pensionEnabled: false, travelPerDay: 0 })
  it('derives rate, travel per day and snapped pension %', () => {
    const ch = payslipChanges(job, settings, { hourlyRate: 42, travel: 452, workDays: 20, gross: 7452, pensionEmployee: 420, creditPoints: 2.75 }, { newest: true })
    const keys = Object.fromEntries(ch.map((c) => [c.key, c.to]))
    expect(keys.hourlyRate).toEqual({ kind: 'money', v: 42 })
    expect(keys.travelPerDay).toEqual({ kind: 'money', v: 22.6 })
    expect(keys.pensionPct).toEqual({ kind: 'pct', v: 6 })
    expect(keys.creditPoints).toEqual({ kind: 'num', v: 2.75 })
    let j = job, s = settings
    for (const c of ch) [j, s] = c.apply(j, s)
    expect(j).toMatchObject({ hourlyRate: 42, travelPerDay: 22.6, pensionEnabled: true, pensionEmployeePct: 6 })
    expect(s.creditPoints).toBe(2.75)
  })
  it('an odd pension ratio is not guessed', () => {
    expect(snap(4.3, [5, 5.5, 6])).toBeNull()
    const ch = payslipChanges(job, settings, { gross: 7000, pensionEmployee: 301 }, { newest: true })
    expect(ch.find((c) => c.key === 'pensionPct')).toBeUndefined()
  })
  it('an older payslip changes nothing', () => {
    expect(payslipChanges(job, settings, { hourlyRate: 35, employer: 'קפה', startDate: '2024-05-01', creditPoints: 3 }, { newest: false })).toEqual([])
  })
  it('credit points only from the newest payslip of all jobs', () => {
    const p = { creditPoints: 3 }
    expect(payslipChanges(job, settings, p, { newest: true, newestOverall: false }).find((c) => c.key === 'creditPoints')).toBeUndefined()
    expect(payslipChanges(job, settings, p, { newest: true, newestOverall: true }).find((c) => c.key === 'creditPoints')).toBeDefined()
  })
  it('fixed advance only when it repeats', () => {
    expect(payslipChanges(job, settings, { advances: 1000 }, { newest: true, prevAdvances: 1000 }).find((c) => c.key === 'fixedAdvance')?.to).toEqual({ kind: 'money', v: 1000 })
    expect(payslipChanges(job, settings, { advances: 1000 }, { newest: true, prevAdvances: null }).find((c) => c.key === 'fixedAdvance')).toBeUndefined()
    expect(payslipChanges(job, settings, { advances: 1000 }, { newest: true }).find((c) => c.key === 'fixedAdvance')).toBeUndefined()
    const fixed = { ...job, fixedAdvance: 1000 }
    expect(payslipChanges(fixed, settings, { net: 5000 }, { newest: true, prevAdvances: null }).find((c) => c.key === 'fixedAdvance')?.to).toEqual({ kind: 'none' })
  })
  it('fixed tax rate marks the job secondary', () => {
    const ch = payslipChanges(job, settings, { fixedTaxRatePct: 10 }, { newest: true })
    let j = job, s = settings
    for (const c of ch) [j, s] = c.apply(j, s)
    expect(j).toMatchObject({ taxMode: 'SECONDARY', secondaryTaxRatePct: 10 })
  })
})

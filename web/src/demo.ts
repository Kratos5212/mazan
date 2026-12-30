/** Sample data so someone can look around before entering their own. */
import { type Data, defaultSettings, newJob, newPayment, type Shift } from './model'
import { addMonths, dayTimeMillis, dow, today, ymFirstDay, ymOfDay } from './domain/time'

export function demoData(): Data {
  const t0 = today()
  const jobs = [
    newJob({ id: 1, name: 'קפה לנדוור', employer: 'לנדוור', colorIndex: 0, payType: 'HOURLY', hourlyRate: 42, travelPerDay: 22.6, pensionEnabled: true, paydayOfMonth: 9, defaultBreakMinutes: 30 }),
    newJob({ id: 2, name: 'משרד', employer: 'אופיס בע"מ', colorIndex: 1, payType: 'MONTHLY', monthlySalary: 4500, jobScopePct: 50, taxMode: 'SECONDARY', secondaryTaxRatePct: 10, pensionEnabled: false }),
  ]
  const shifts: Shift[] = []
  let id = 1
  const first = ymFirstDay(ymOfDay(t0))
  for (let d = first; d < t0; d++) {
    const w = dow(d)
    if (w === 0 || w === 2 || w === 4) shifts.push({ id: id++, jobId: 1, startMillis: dayTimeMillis(d, 8 * 60), endMillis: dayTimeMillis(d, 17 * 60 + 30), breakMinutes: 30, kind: 'WORK', bonus: 0, tips: w === 4 ? 60 : 0, travel: true, note: '' })
    if (w === 3) shifts.push({ id: id++, jobId: 1, startMillis: dayTimeMillis(d, 17 * 60), endMillis: dayTimeMillis(d + 1, 2 * 60), breakMinutes: 30, kind: 'WORK', bonus: 0, tips: 0, travel: true, note: '' })
    if (w === 5) shifts.push({ id: id++, jobId: 1, startMillis: dayTimeMillis(d, 9 * 60), endMillis: dayTimeMillis(d, 18 * 60), breakMinutes: 30, kind: 'WORK', bonus: 0, tips: 40, travel: true, note: '' })
  }
  const m = (n: number) => addMonths(first, n)
  const payments = [
    newPayment({ id: 1, title: 'שכר דירה', amount: 2900, category: 'HOUSING', startEpochDay: m(-10) + 9, method: 'CHEQUE', chequeFirstNumber: '000231', chequeCount: 12, chequeFromEpochDay: m(-10) + 9 }),
    newPayment({ id: 2, title: 'ארנונה', amount: 450, category: 'ARNONA', recurrence: 'EVERY_N_MONTHS', intervalCount: 2, startEpochDay: m(0) + 10 }),
    newPayment({ id: 3, title: 'חשמל', amount: 380, category: 'UTILITIES', recurrence: 'EVERY_N_MONTHS', intervalCount: 2, startEpochDay: m(0) + 7 }),
    newPayment({ id: 4, title: 'סלולר', amount: 40, category: 'PHONE_INTERNET', startEpochDay: t0 + 1 }),
    newPayment({ id: 5, title: 'Netflix', amount: 55, category: 'SUBSCRIPTIONS', startEpochDay: m(0) + 1, autoPay: true }),
    newPayment({ id: 6, title: 'ביטוח בריאות', amount: 189, category: 'INSURANCE', insuranceType: 'HEALTH', provider: 'הראל', policyNumber: '84412093', startEpochDay: m(0) + 1, autoPay: true, renewalEpochDay: addMonths(t0, 4) }),
    newPayment({ id: 7, title: 'ביטוח רכב מקיף', amount: 3100, category: 'INSURANCE', insuranceType: 'CAR_COMPREHENSIVE', provider: 'כלל', policyNumber: '2026-55120', recurrence: 'YEARLY', startEpochDay: m(1) + 24, renewalEpochDay: m(1) + 24 }),
    newPayment({ id: 8, title: 'ביטוח דירה', amount: 74, category: 'INSURANCE', insuranceType: 'HOME_CONTENTS', provider: 'מגדל', startEpochDay: t0, autoPay: true }),
    newPayment({ id: 9, title: 'מקרר חדש', amount: 350, category: 'OTHER', recurrence: 'INSTALLMENTS', installments: 10, startEpochDay: m(-2) + 14 }),
    newPayment({ id: 10, title: 'מקדמות מס הכנסה', amount: 600, category: 'TAXES', recurrence: 'EVERY_N_MONTHS', intervalCount: 2, startEpochDay: m(0) + 14 }),
  ]
  return {
    jobs, shifts, payments, marks: [], payslips: [], dayOffs: [], advances: [{ id: 1, jobId: 1, epochDay: first + 14 > t0 ? first : first + 14, amount: 500, note: '' }],
    settings: { ...defaultSettings(), onboardingDone: true, displayName: 'דנה', primaryJobId: 1 },
  }
}

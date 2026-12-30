/** App state: kept in memory, saved to the device (localStorage). Nothing leaves the phone. */
import { useEffect, useState } from 'preact/hooks'
import { type Advance, type Data, type Job, type Payment, type PaymentMark, type Payslip, type Settings, type Shift, defaultSettings, newJob, newPayment } from './model'
import { type Day, today } from './domain/time'
import { deletePayslipFile } from './files'

const KEY = 'mazan.v1'

function emptyData(): Data { return { jobs: [], shifts: [], payments: [], marks: [], payslips: [], advances: [], dayOffs: [], settings: defaultSettings() } }

let storageOk = true
function load(): Data {
  try {
    const raw = localStorage.getItem(KEY)
    if (!raw) return emptyData()
    return normalize(JSON.parse(raw))
  } catch {
    storageOk = false
    return emptyData()
  }
}

/** Fixed days off as stored: an array of weekdays (null = from the work week). */
const daysOffOf = (v: any): number[] | null => {
  const list = Array.isArray(v) ? v : typeof v === 'string' && v.trim() ? v.split(',') : null
  if (!list) return null
  return [...new Set(list.map(Number).filter((n: number) => Number.isInteger(n) && n >= 0 && n <= 6))].sort()
}

/** Fills defaults for anything missing (older backups, Android backups). */
export function normalize(d: any): Data {
  const s = { ...defaultSettings(), ...(d?.settings ?? {}) }
  return {
    jobs: (d?.jobs ?? []).map((j: any) => newJob({ ...j, daysOff: daysOffOf(j?.daysOff) })),
    shifts: (d?.shifts ?? []).map((x: any) => ({ breakMinutes: 0, kind: 'WORK', bonus: 0, tips: 0, travel: true, note: '', endMillis: null, ...x })),
    payments: (d?.payments ?? []).map((p: any) => newPayment(p)),
    marks: d?.marks ?? [],
    payslips: (d?.payslips ?? []).map((p: any) => ({ filePath: null, notes: '', createdAt: Date.now(), ...p, raw: typeof p?.raw === 'string' ? p.raw : null })),
    advances: (d?.advances ?? []).map((a: any) => ({ note: '', ...a })),
    dayOffs: (d?.dayOffs ?? []).map((x: any) => ({ note: '', ...x })),
    settings: s,
  }
}

let data: Data = load()
const listeners = new Set<() => void>()
let saveTimer: number | undefined

function persist() {
  clearTimeout(saveTimer)
  saveTimer = setTimeout(() => {
    try { localStorage.setItem(KEY, JSON.stringify(data)); storageOk = true } catch { storageOk = false }
  }, 150) as unknown as number
}

export const getData = () => data
export const isStorageOk = () => storageOk

export function update(fn: (d: Data) => Data) {
  data = fn(data)
  persist()
  listeners.forEach((l) => l())
}

export function useData(): Data {
  const [, force] = useState(0)
  useEffect(() => {
    const l = () => force((n) => n + 1)
    listeners.add(l)
    return () => { listeners.delete(l) }
  }, [])
  return data
}

/** Re-render every [ms] (live clocks). */
export function useTicker(ms: number, enabled = true): number {
  const [now, setNow] = useState(Date.now())
  useEffect(() => {
    if (!enabled) return
    const id = setInterval(() => setNow(Date.now()), ms)
    return () => clearInterval(id)
  }, [ms, enabled])
  return now
}

const nextId = (list: { id: number }[]) => list.reduce((m, x) => Math.max(m, x.id), 0) + 1

function upsert<T extends { id: number }>(list: T[], item: T): [T[], number] {
  if (item.id && list.some((x) => x.id === item.id)) return [list.map((x) => (x.id === item.id ? item : x)), item.id]
  const id = item.id || nextId(list)
  return [[...list, { ...item, id }], id]
}

// ---------- settings ----------
export const setSettings = (fn: (s: Settings) => Settings) => update((d) => ({ ...d, settings: fn(d.settings) }))

// ---------- jobs ----------
export function saveJob(j: Job): number {
  let id = 0
  update((d) => {
    const [jobs, newId] = upsert(d.jobs, j); id = newId
    const settings = d.settings.primaryJobId ? d.settings : { ...d.settings, primaryJobId: newId }
    return { ...d, jobs, settings }
  })
  return id
}
export const deleteJob = (id: number) => { data.payslips.filter((p) => p.jobId === id).forEach((p) => void deletePayslipFile(p.id)); update((d) => ({
  ...d, jobs: d.jobs.filter((j) => j.id !== id), advances: d.advances.filter((a) => a.jobId !== id), shifts: d.shifts.filter((s) => s.jobId !== id), payslips: d.payslips.filter((p) => p.jobId !== id), dayOffs: d.dayOffs.filter((x) => x.jobId !== id),
  settings: d.settings.primaryJobId === id ? { ...d.settings, primaryJobId: d.jobs.find((j) => j.id !== id)?.id ?? 0 } : d.settings,
})) }

// ---------- shifts ----------
export function saveShift(s: Shift): number {
  let id = 0
  update((d) => { const [shifts, newId] = upsert(d.shifts, s); id = newId; return { ...d, shifts } })
  return id
}
export const deleteShift = (id: number) => update((d) => ({ ...d, shifts: d.shifts.filter((s) => s.id !== id) }))
/** Marks (or clears) a day as "didn't work" for a job. */
export function setDayOff(jobId: number, day: Day, off: boolean) {
  update((d) => {
    const dayOffs = d.dayOffs.filter((x) => !(x.jobId === jobId && x.epochDay === day))
    if (off) dayOffs.push({ id: nextId(d.dayOffs), jobId, epochDay: day, note: '' })
    return { ...d, dayOffs }
  })
}
export function addShifts(list: Shift[]) {
  update((d) => {
    let id = nextId(d.shifts)
    return { ...d, shifts: [...d.shifts, ...list.map((s) => ({ ...s, id: id++ }))] }
  })
}

export function clockIn(jobId: number, at = Date.now()) {
  const job = data.jobs.find((j) => j.id === jobId)
  saveShift({ id: 0, jobId, startMillis: at, endMillis: null, breakMinutes: 0, kind: 'WORK', bonus: 0, tips: 0, travel: (job?.travelPerDay ?? 0) > 0, note: '' })
}

export function clockOut(shiftId: number, at = Date.now()) {
  const s = data.shifts.find((x) => x.id === shiftId)
  if (!s) return
  const job = data.jobs.find((j) => j.id === s.jobId)
  const worked = (at - s.startMillis) / 60_000
  // Default break only for shifts long enough to include one (6h+).
  const brk = s.breakMinutes === 0 && worked >= 360 ? job?.defaultBreakMinutes ?? 0 : s.breakMinutes
  saveShift({ ...s, endMillis: Math.max(at, s.startMillis + 60_000), breakMinutes: brk })
}

// ---------- payments ----------
export function savePayment(p: Payment): number {
  let id = 0
  update((d) => { const [payments, newId] = upsert(d.payments, p); id = newId; return { ...d, payments } })
  return id
}
export const deletePayment = (id: number) => update((d) => ({ ...d, payments: d.payments.filter((p) => p.id !== id), marks: d.marks.filter((m) => m.paymentId !== id) }))
export function addPayments(list: Payment[]) {
  update((d) => {
    let id = nextId(d.payments)
    return { ...d, payments: [...d.payments, ...list.map((p) => ({ ...p, id: id++ }))] }
  })
}
/** [auto]: the occurrence counts as paid by itself; unticking it then stores an "not paid" mark. */
export function setPaid(payment: Payment, due: Day, paid: boolean, auto = false) {
  update((d) => {
    const marks = d.marks.filter((m) => !(m.paymentId === payment.id && m.dueEpochDay === due))
    if (paid && !auto) marks.push({ id: nextId(d.marks), paymentId: payment.id, dueEpochDay: due, paidEpochDay: today(), amount: payment.amount } as PaymentMark)
    if (!paid && auto) marks.push({ id: nextId(d.marks), paymentId: payment.id, dueEpochDay: due, paidEpochDay: today(), amount: payment.amount, unpaid: true } as PaymentMark)
    return { ...d, marks }
  })
}

// ---------- payslips ----------
export function savePayslip(p: Payslip): number {
  let id = 0
  update((d) => { const [payslips, newId] = upsert(d.payslips, p); id = newId; return { ...d, payslips } })
  return id
}
export const deletePayslip = (id: number) => { void deletePayslipFile(id); update((d) => ({ ...d, payslips: d.payslips.filter((p) => p.id !== id) })) }

// ---------- salary advances ----------
export function saveAdvance(a: Advance): number {
  let id = 0
  update((d) => { const [advances, newId] = upsert(d.advances, a); id = newId; return { ...d, advances } })
  return id
}
export const deleteAdvance = (id: number) => update((d) => ({ ...d, advances: d.advances.filter((a) => a.id !== id) }))

// ---------- backup (same format as the Android app) ----------
export function exportJson(includeKey = false): string {
  const settings = includeKey ? data.settings : { ...data.settings, geminiKey: '' }
  return JSON.stringify({ version: 1, exportedAt: Date.now(), jobs: data.jobs, shifts: data.shifts, payments: data.payments, marks: data.marks, payslips: data.payslips, advances: data.advances, dayOffs: data.dayOffs, settings }, null, 2)
}

export function importJson(text: string) {
  const parsed = normalize(JSON.parse(text))
  if (!Array.isArray(JSON.parse(text).jobs)) throw new Error('not a backup')
  const keepKey = data.settings.geminiKey
  const keepLang = data.settings.language
  update(() => ({ ...parsed, settings: { ...parsed.settings, geminiKey: parsed.settings.geminiKey || keepKey, language: parsed.settings.language ?? keepLang, onboardingDone: true } }))
}

export function resetAll(next?: Data) { update(() => next ?? emptyData()) }

/** Ask the browser not to evict our data (iOS honors this for home-screen apps). */
export function requestPersistence() {
  try { (navigator.storage as any)?.persist?.() } catch { /* ignore */ }
}

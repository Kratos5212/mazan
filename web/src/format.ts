import { locale } from './i18n'
import { type Day, type YM, DAY_MS, IL_TZ, dow, ymMonth, ymYear, ymd } from './domain/time'

/** Left-to-right isolate, so signs and ranges keep their order inside Hebrew text. */
export const ltr = (s: string) => '⁦' + s + '⁩'

const nfCache = new Map<string, Intl.NumberFormat>()
function nf(min: number, max: number) {
  const k = `${locale()}:${min}:${max}`
  let f = nfCache.get(k)
  if (!f) { f = new Intl.NumberFormat(locale(), { minimumFractionDigits: min, maximumFractionDigits: max }); nfCache.set(k, f) }
  return f
}

export function money(v: number, decimals = false): string {
  const s = nf(decimals ? 2 : 0, decimals ? 2 : 0).format(Math.abs(v))
  return ltr((v < -0.005 ? '-' : '') + '₪' + s)
}
export const num = (v: number, maxDecimals = 2) => nf(0, maxDecimals).format(v)

/** 516 → "8:36" */
export function hm(minutes: number): string {
  const m = Math.abs(Math.round(minutes))
  return ltr((minutes < 0 ? '-' : '') + `${Math.floor(m / 60)}:${String(m % 60).padStart(2, '0')}`)
}

const timeFmt = new Intl.DateTimeFormat('en-GB', { timeZone: IL_TZ, hour: '2-digit', minute: '2-digit', hourCycle: 'h23' })
export const time = (ms: number) => timeFmt.format(ms)

export function monthName(ym: YM): string {
  return new Intl.DateTimeFormat(locale(), { month: 'long', timeZone: 'UTC' }).format(Date.UTC(ymYear(ym), ymMonth(ym) - 1, 1)) + ' ' + ymYear(ym)
}

export function dayShort(d: Day): string {
  const wd = new Intl.DateTimeFormat(locale(), { weekday: 'short', timeZone: 'UTC' }).format(d * DAY_MS)
  const p = ymd(d)
  return `${wd} ${p.d}/${p.m}`
}

export const dateMedium = (d: Day) => new Intl.DateTimeFormat(locale(), { day: 'numeric', month: 'short', year: 'numeric', timeZone: 'UTC' }).format(d * DAY_MS)
export const weekdayIndex = dow

export function parseNum(s: string): number | null {
  const v = parseFloat(s.replace(/[⁦⁩₪,\s]/g, ''))
  return Number.isFinite(v) ? v : null
}

/** Number → input text: 0 → "", 42.5 → "42.5" */
export const numText = (v: number | null | undefined) => (v == null || v === 0 ? '' : String(+v.toFixed(4)))

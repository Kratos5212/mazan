/** Time helpers. All wall-clock math is done in Israel time, whatever the device's zone. */
export const IL_TZ = 'Asia/Jerusalem'
export const MIN_MS = 60_000
export const DAY_MS = 86_400_000

const fmt = new Intl.DateTimeFormat('en-US', {
  timeZone: IL_TZ, hourCycle: 'h23', year: 'numeric', month: 'numeric', day: 'numeric',
  hour: 'numeric', minute: 'numeric', second: 'numeric',
})

export interface Parts { y: number; m: number; d: number; h: number; mi: number; s: number }

const cache = new Map<number, Parts>()

export function ilParts(ms: number): Parts {
  const hit = cache.get(ms)
  if (hit) return hit
  if (cache.size > 20_000) cache.clear()
  const r = computeParts(ms)
  cache.set(ms, r)
  return r
}

function computeParts(ms: number): Parts {
  const p: Record<string, number> = {}
  for (const x of fmt.formatToParts(new Date(ms))) if (x.type !== 'literal') p[x.type] = +x.value
  return { y: p.year, m: p.month, d: p.day, h: p.hour % 24, mi: p.minute, s: p.second }
}

function offset(ms: number): number {
  const t = Math.floor(ms / 1000) * 1000
  const p = ilParts(t)
  return Date.UTC(p.y, p.m - 1, p.d, p.h, p.mi, p.s) - t
}

/** Israel wall-clock time → epoch millis. */
export function ilMillis(y: number, m: number, d: number, h = 0, mi = 0): number {
  const utc = Date.UTC(y, m - 1, d, h, mi)
  let t = utc - offset(utc)
  const o2 = offset(t)
  if (utc - o2 !== t) t = utc - o2
  return t
}

// ---- Dates as epoch days (days since 1970-01-01), same as Android's toEpochDay() ----
export type Day = number

export const dayOf = (y: number, m: number, d: number): Day => Math.round(Date.UTC(y, m - 1, d) / DAY_MS)
export function ymd(day: Day) {
  const dt = new Date(day * DAY_MS)
  return { y: dt.getUTCFullYear(), m: dt.getUTCMonth() + 1, d: dt.getUTCDate() }
}
/** 0 = Sunday … 6 = Saturday */
export const dow = (day: Day) => (((day + 4) % 7) + 7) % 7
export const daysInMonth = (y: number, m: number) => new Date(Date.UTC(y, m, 0)).getUTCDate()

export function ilDay(ms: number): Day { const p = ilParts(ms); return dayOf(p.y, p.m, p.d) }
export const today = (): Day => ilDay(Date.now())
export const dayStartMillis = (day: Day) => { const p = ymd(day); return ilMillis(p.y, p.m, p.d) }
export const dayTimeMillis = (day: Day, minuteOfDay: number) => {
  const p = ymd(day); return ilMillis(p.y, p.m, p.d, Math.floor(minuteOfDay / 60), minuteOfDay % 60)
}

/** Java plusMonths: clamps to the month's last day. */
export function addMonths(day: Day, n: number): Day {
  const p = ymd(day)
  const idx = p.y * 12 + (p.m - 1) + n
  const y = Math.floor(idx / 12), m = (idx % 12 + 12) % 12 + 1
  return dayOf(y, m, Math.min(p.d, daysInMonth(y, m)))
}
export const addYears = (day: Day, n: number) => addMonths(day, n * 12)

/** Java ChronoUnit.MONTHS.between (whole months, truncated toward zero). */
export function monthsBetween(a: Day, b: Day): number {
  const pa = ymd(a), pb = ymd(b)
  let n = (pb.y - pa.y) * 12 + (pb.m - pa.m)
  if (n > 0 && pb.d < pa.d) n--
  else if (n < 0 && pb.d > pa.d) n++
  return n
}

export const isoDay = (day: Day) => { const p = ymd(day); return `${p.y}-${String(p.m).padStart(2, '0')}-${String(p.d).padStart(2, '0')}` }
export function parseIsoDay(s: string | null | undefined): Day | null {
  const m = /^(\d{4})-(\d{1,2})-(\d{1,2})$/.exec((s ?? '').trim())
  return m ? dayOf(+m[1], +m[2], +m[3]) : null
}
export function parseHm(s: string | null | undefined): number | null {
  const m = /^(\d{1,2}):(\d{2})/.exec((s ?? '').trim())
  if (!m) return null
  const h = +m[1], mi = +m[2]
  return h < 24 && mi < 60 ? h * 60 + mi : h === 24 && mi === 0 ? 1440 : null
}

// ---- Year-month as a single number: y*12 + (m-1) ----
export type YM = number
export const ymOf = (y: number, m: number): YM => y * 12 + (m - 1)
export const ymYear = (ym: YM) => Math.floor(ym / 12)
export const ymMonth = (ym: YM) => (ym % 12) + 1
export const ymOfDay = (day: Day): YM => { const p = ymd(day); return ymOf(p.y, p.m) }
export const ymFirstDay = (ym: YM): Day => dayOf(ymYear(ym), ymMonth(ym), 1)
export const ymLastDay = (ym: YM): Day => dayOf(ymYear(ym), ymMonth(ym), daysInMonth(ymYear(ym), ymMonth(ym)))

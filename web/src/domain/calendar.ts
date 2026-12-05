/** Shabbat & holiday windows: NOAA sunset per city, holidays from the Hebrew calendar (Intl, works offline). */
import type { RestWindow } from './engine'
import { type Day, DAY_MS, dayOf, dayTimeMillis, dow, ymd } from './time'

export const CITIES = {
  JERUSALEM: [31.778, 35.235],
  TEL_AVIV: [32.085, 34.781],
  HAIFA: [32.794, 34.990],
  BEER_SHEVA: [31.252, 34.791],
  EILAT: [29.557, 34.952],
} as const
export type City = keyof typeof CITIES

export type HolidayType =
  | 'ROSH_HASHANA_1' | 'ROSH_HASHANA_2' | 'YOM_KIPPUR' | 'SUKKOT' | 'SHMINI_ATZERET'
  | 'PESACH_1' | 'PESACH_7' | 'SHAVUOT' | 'INDEPENDENCE_DAY'
export interface Holiday { date: Day; type: HolidayType }

export type RestMode = 'SUNSET' | 'FIXED'
export interface RestConfig {
  mode: RestMode
  city: City
  minutesBeforeSunset: number
  minutesAfterSunset: number
  fixedStartMinute: number
  fixedEndMinute: number
  includeHolidays: boolean
}

/** Sunset (epoch millis) by the NOAA/Almanac approximation, ±2 minutes. */
export function sunset(day: Day, lat: number, lon: number, zenith = 90.833): number | null {
  const rad = (d: number) => d * Math.PI / 180
  const deg = (r: number) => r * 180 / Math.PI
  const norm = (v: number, m: number) => ((v % m) + m) % m
  const p = ymd(day)
  const n = day - dayOf(p.y, 1, 1) + 1
  const lngHour = lon / 15
  const t = n + (18 - lngHour) / 24
  const mAnom = 0.9856 * t - 3.289
  const l = norm(mAnom + 1.916 * Math.sin(rad(mAnom)) + 0.020 * Math.sin(rad(2 * mAnom)) + 282.634, 360)
  let ra = norm(deg(Math.atan(0.91764 * Math.tan(rad(l)))), 360)
  ra += Math.floor(l / 90) * 90 - Math.floor(ra / 90) * 90
  ra /= 15
  const sinDec = 0.39782 * Math.sin(rad(l))
  const cosDec = Math.cos(Math.asin(sinDec))
  const cosH = (Math.cos(rad(zenith)) - sinDec * Math.sin(rad(lat))) / (cosDec * Math.cos(rad(lat)))
  if (cosH > 1 || cosH < -1) return null
  const h = deg(Math.acos(cosH)) / 15
  const localMean = h + ra - 0.06571 * t - 6.622
  const ut = norm(localMean - lngHour, 24)
  return day * DAY_MS + Math.floor(ut * 3600) * 1000
}

const hebFmt = new Intl.DateTimeFormat('en-u-ca-hebrew', { timeZone: 'UTC', day: 'numeric', month: 'long' })
const holidayCache = new Map<number, Holiday[]>()

/** The 9 Yom Tov days relevant to labor law, for a Gregorian year. */
export function holidays(year: number): Holiday[] {
  const hit = holidayCache.get(year)
  if (hit) return hit
  const out: Holiday[] = []
  const first = dayOf(year, 1, 1), last = dayOf(year, 12, 31)
  // Scan one week past each end so Independence Day moves across the year boundary are not missed.
  for (let d = first - 7; d <= last + 7; d++) {
    let month = '', dd = 0
    for (const x of hebFmt.formatToParts(new Date(d * DAY_MS))) {
      if (x.type === 'month') month = x.value.toLowerCase()
      else if (x.type === 'day') dd = +x.value
    }
    const add = (type: HolidayType, date = d) => { if (date >= first && date <= last) out.push({ date, type }) }
    if (month.startsWith('tishri')) {
      if (dd === 1) add('ROSH_HASHANA_1')
      else if (dd === 2) add('ROSH_HASHANA_2')
      else if (dd === 10) add('YOM_KIPPUR')
      else if (dd === 15) add('SUKKOT')
      else if (dd === 22) add('SHMINI_ATZERET')
    } else if (month.startsWith('nisan')) {
      if (dd === 15) add('PESACH_1')
      else if (dd === 21) add('PESACH_7')
    } else if (month.startsWith('sivan') && dd === 6) add('SHAVUOT')
    else if (month.startsWith('iyar') && dd === 5) {
      // 5 Iyar, moved: Fri→Thu, Sat→Thu, Mon→Tue.
      const w = dow(d)
      add('INDEPENDENCE_DAY', w === 5 ? d - 1 : w === 6 ? d - 2 : w === 1 ? d + 1 : d)
    }
  }
  out.sort((a, b) => a.date - b.date)
  holidayCache.set(year, out)
  return out
}

export function holidaysBetween(from: Day, to: Day, provider: (y: number) => Holiday[] = holidays): Holiday[] {
  const out: Holiday[] = []
  for (let y = ymd(from).y; y <= ymd(to).y; y++) for (const h of provider(y)) if (h.date >= from && h.date <= to) out.push(h)
  return out.sort((a, b) => a.date - b.date)
}

export function mergeWindows(list: RestWindow[]): RestWindow[] {
  const out: RestWindow[] = []
  for (const w of [...list].sort((a, b) => a.startMillis - b.startMillis)) {
    const last = out[out.length - 1]
    if (last && w.startMillis <= last.endMillis) {
      out[out.length - 1] = {
        startMillis: last.startMillis, endMillis: Math.max(last.endMillis, w.endMillis),
        label: last.label === w.label ? last.label : `${last.label}+${w.label}`,
      }
    } else out.push({ ...w })
  }
  return out
}

/** Rest windows overlapping [from, to] (inclusive days), merged where they touch. */
export function restWindows(cfg: RestConfig, from: Day, to: Day, provider: (y: number) => Holiday[] = holidays): RestWindow[] {
  const [lat, lon] = CITIES[cfg.city] ?? CITIES.TEL_AVIV
  const sunsetMs = (d: Day) => sunset(d, lat, lon) ?? dayTimeMillis(d, 18 * 60)
  const win = (eve: Day, day: Day, label: string): RestWindow => cfg.mode === 'SUNSET'
    ? { startMillis: sunsetMs(eve) - cfg.minutesBeforeSunset * 60_000, endMillis: sunsetMs(day) + cfg.minutesAfterSunset * 60_000, label }
    : { startMillis: dayTimeMillis(eve, cfg.fixedStartMinute), endMillis: dayTimeMillis(day, cfg.fixedEndMinute), label }
  const out: RestWindow[] = []
  for (let d = from - 1; d <= to + 1; d++) if (dow(d) === 6) out.push(win(d - 1, d, 'shabbat'))
  if (cfg.includeHolidays) for (const h of holidaysBetween(from - 1, to + 1, provider)) out.push(win(h.date - 1, h.date, h.type))
  return mergeWindows(out)
}

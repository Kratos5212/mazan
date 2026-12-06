/**
 * Reads shifts out of another app's backup/export file (e.g. "המשמרות שלי" .myshifts) without knowing its format:
 * unwraps gzip/zip, reads JSON / XML / CSV, and recognizes rows that look like shifts by their field names.
 * Same rules as the Android ShiftBackup.kt.
 */
import type { ParsedShift } from './ai'
import { mergeShifts } from './importLogic'
import { type Day, dayOf, ilParts, isoDay } from './domain/time'

export type Row = Record<string, unknown>

/** Shifts found in the file, or null when the format isn't recognized (or nothing in it looks like a shift). */
export async function parseShiftBackup(bytes: Uint8Array): Promise<ParsedShift[] | null> {
  const rows = await collectRows(bytes, 0)
  if (!rows) return null
  const shifts = mergeShifts(rows.map(rowToShift).filter((s): s is ParsedShift => !!s))
    .sort((a, b) => (a.date + a.start).localeCompare(b.date + b.start))
  return shifts.length ? shifts : null
}

/** UTF-8 text of the file, or null if it isn't text (for the AI fallback). */
export function asText(bytes: Uint8Array): string | null {
  try {
    const s = new TextDecoder('utf-8', { fatal: true }).decode(bytes).replace(/^\uFEFF/, '')
    // eslint-disable-next-line no-control-regex
    return /[\x00-\x08\x0E-\x1F]/.test(s.slice(0, 4000)) ? null : s
  } catch { return null }
}

// ---------- Containers ----------

const startsWith = (b: Uint8Array, sig: number[]) => sig.every((x, i) => b[i] === x)

async function inflate(data: Uint8Array, format: 'gzip' | 'deflate-raw'): Promise<Uint8Array> {
  const stream = new Blob([data as BlobPart]).stream().pipeThrough(new DecompressionStream(format))
  return new Uint8Array(await new Response(stream).arrayBuffer())
}

async function collectRows(b: Uint8Array, depth: number): Promise<Row[] | null> {
  if (depth > 3 || b.length < 2) return null
  try {
    if (startsWith(b, [0x1f, 0x8b])) return collectRows(await inflate(b, 'gzip'), depth + 1)
    if (startsWith(b, [0x50, 0x4b, 0x03, 0x04])) {
      let all: Row[] | null = null
      for (const entry of await unzip(b)) {
        const rows = await collectRows(entry, depth + 1)
        if (rows) all = [...(all ?? []), ...rows]
      }
      return all
    }
  } catch { return null }
  const text = asText(b)
  return text === null ? null : textRows(text)
}

/** Every file in a ZIP archive (stored or deflated). */
export async function unzip(b: Uint8Array): Promise<Uint8Array[]> {
  const v = new DataView(b.buffer, b.byteOffset, b.byteLength)
  let eocd = -1
  for (let i = b.length - 22; i >= Math.max(0, b.length - 65_557); i--) if (v.getUint32(i, true) === 0x06054b50) { eocd = i; break }
  if (eocd < 0) return []
  const count = v.getUint16(eocd + 10, true)
  let p = v.getUint32(eocd + 16, true)
  const out: Uint8Array[] = []
  for (let n = 0; n < count && p + 46 <= b.length; n++) {
    if (v.getUint32(p, true) !== 0x02014b50) break
    const method = v.getUint16(p + 10, true)
    const size = v.getUint32(p + 20, true)
    const nameLen = v.getUint16(p + 28, true), extraLen = v.getUint16(p + 30, true), commentLen = v.getUint16(p + 32, true)
    const local = v.getUint32(p + 42, true)
    const isDir = b[p + 46 + nameLen - 1] === 0x2f
    p += 46 + nameLen + extraLen + commentLen
    if (isDir || local + 30 > b.length) continue
    const start = local + 30 + v.getUint16(local + 26, true) + v.getUint16(local + 28, true)
    const data = b.subarray(start, start + size)
    if (method === 0) out.push(data)
    else if (method === 8) { try { out.push(await inflate(data, 'deflate-raw')) } catch { /* skip */ } }
  }
  return out
}

// ---------- Text formats ----------

export function textRows(text: string): Row[] | null {
  const s = text.trim()
  if (!s) return null
  if (s[0] === '{' || s[0] === '[') {
    try { const rows: Row[] = []; walkJson(JSON.parse(s), rows); return rows } catch { /* not JSON */ }
  }
  if (s[0] === '<') return xmlRows(s)
  return csvRows(s)
}

const isPrim = (v: unknown) => v === null || ['string', 'number', 'boolean'].includes(typeof v)

function walkJson(v: unknown, out: Row[]) {
  if (Array.isArray(v)) { v.forEach((x) => walkJson(x, out)); return }
  if (!v || typeof v !== 'object') return
  const row: Row = {}
  for (const [k, x] of Object.entries(v as Row)) {
    if (isPrim(x)) row[k] = x
    else if (x && typeof x === 'object' && !Array.isArray(x)) {
      // One level of nesting, e.g. { "time": { "start": …, "end": … } } → "time.start".
      for (const [ck, cx] of Object.entries(x as Row)) if (isPrim(cx)) row[`${k}.${ck}`] = cx
    }
  }
  if (Object.keys(row).length) out.push(row)
  for (const x of Object.values(v as Row)) if (x && typeof x === 'object') walkJson(x, out)
}

function xmlRows(s: string): Row[] {
  const rows: Row[] = []
  const unesc = (x: string) => x.replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&quot;/g, '"').replace(/&apos;/g, "'").replace(/&amp;/g, '&')
  // Elements with attributes: <shift start="…" end="…"/>
  for (const m of s.matchAll(/<([\w:.-]+)(\s[^<>]*?)\/?>/g)) {
    const row: Row = {}
    for (const a of m[2].matchAll(/([\w:.-]+)\s*=\s*("([^"]*)"|'([^']*)')/g)) row[a[1]] = unesc(a[3] ?? a[4] ?? '')
    if (Object.keys(row).length) rows.push(row)
  }
  // Elements whose children are all simple: <shift><start>…</start><end>…</end></shift>
  for (const m of s.matchAll(/<([\w:.-]+)[^<>]*>((?:\s*<([\w:.-]+)[^<>]*>[^<]*<\/\3>)+)\s*<\/\1>/g)) {
    const row: Row = {}
    for (const c of m[2].matchAll(/<([\w:.-]+)[^<>]*>([^<]*)<\/\1>/g)) row[c[1]] = unesc(c[2].trim())
    if (Object.keys(row).length) rows.push(row)
  }
  // Android SharedPreferences style: <string name="start">…</string> inside a parent → one row per file.
  const named: Row = {}
  for (const m of s.matchAll(/<(string|long|int|float)\s+name="([^"]+)"(?:\s+value="([^"]*)")?\s*(?:\/>|>([^<]*)<\/\1>)/g)) named[m[2]] = unesc(m[3] ?? m[4] ?? '')
  if (Object.keys(named).length) rows.push(named)
  return rows
}

function splitCsv(line: string, d: string): string[] {
  const out: string[] = []
  let cur = '', q = false
  for (let i = 0; i < line.length; i++) {
    const c = line[i]
    if (q) { if (c === '"' && line[i + 1] === '"') { cur += '"'; i++ } else if (c === '"') q = false; else cur += c }
    else if (c === '"') q = true
    else if (c === d) { out.push(cur); cur = '' }
    else cur += c
  }
  out.push(cur)
  return out.map((x) => x.trim())
}

function csvRows(s: string): Row[] | null {
  const lines = s.split(/\r?\n/).filter((l) => l.trim())
  if (lines.length < 2) return null
  const d = [',', ';', '\t'].map((c) => [c, splitCsv(lines[0], c).length] as const).sort((a, b) => b[1] - a[1])[0]
  if (d[1] < 2) return null
  const head = splitCsv(lines[0], d[0])
  return lines.slice(1).map((l) => { const c = splitCsv(l, d[0]); return Object.fromEntries(head.map((h, i) => [h, c[i] ?? ''])) })
}

// ---------- Rows → shifts ----------

const normKey = (k: string) => k.toLowerCase().replace(/[^a-z0-9\u0590-\u05ff]/g, '')
const BREAK = /break|pause|הפסק/
const START = /start|begin|from|clockin|checkin|entry|timein|^in$|כניסה|התחלה/
const END = /end|finish|until|^to$|clockout|checkout|exit|timeout|^out$|יציאה|סיום/
const DATE = /date|day|תאריך|יום/
const NOT_DATE = /created|updated|modified|synced|deleted|timestamp|birth/
const DURATION = /duration|totalhours|^hours$|שעות|משך/
const NOTE = /note|comment|remark|desc|הערה/
const TIPS = /tip|טיפ/
const BONUS = /bonus|בונוס/

/** A point in time as Israel-local day and minute; either part may be unknown. */
export interface Stamp { day: Day | null; min: number | null }

function fromMillis(ms: number): Stamp { const p = ilParts(ms); return { day: dayOf(p.y, p.m, p.d), min: p.h * 60 + p.mi } }
const year = (y: string) => (y.length <= 2 ? 2000 + +y : +y)
const validDay = (y: number, m: number, d: number) => m >= 1 && m <= 12 && d >= 1 && d <= 31 && y >= 1990 && y <= 2100

export function parseStamp(v: unknown): Stamp | null {
  if (typeof v === 'number' && Number.isFinite(v)) {
    if (v > 1e11 && v < 1e14) return fromMillis(v)
    if (v > 1e8 && v <= 1e11) return fromMillis(v * 1000)
    return null
  }
  if (typeof v !== 'string') return null
  const s = v.trim()
  if (/^\d{9,13}$/.test(s)) return parseStamp(+s)
  let m = s.match(/^(\d{4})-(\d{1,2})-(\d{1,2})(?:[T ](\d{1,2}):(\d{2})(?::(\d{2})(?:\.\d+)?)?\s*(Z|[+-]\d{2}:?\d{2})?)?$/)
  if (m) {
    if (!validDay(+m[1], +m[2], +m[3])) return null
    if (m[7] && m[4]) { const t = Date.parse(s.replace(' ', 'T')); if (!isNaN(t)) return fromMillis(t) }
    return { day: dayOf(+m[1], +m[2], +m[3]), min: m[4] ? +m[4] * 60 + +m[5] : null }
  }
  m = s.match(/^(\d{1,2})[./-](\d{1,2})[./-](\d{2}|\d{4})(?:[ T,]+(\d{1,2}):(\d{2})(?::\d{2})?)?$/)
  if (m) {
    const y = year(m[3])
    if (!validDay(y, +m[2], +m[1])) return null
    return { day: dayOf(y, +m[2], +m[1]), min: m[4] ? +m[4] * 60 + +m[5] : null }
  }
  m = s.match(/^(\d{1,2}):(\d{2})(?::\d{2})?\s*(am|pm)?$/i)
  if (m) {
    let h = +m[1]
    if (m[3]) h = (h % 12) + (m[3].toLowerCase() === 'pm' ? 12 : 0)
    return h < 24 && +m[2] < 60 ? { day: null, min: h * 60 + +m[2] } : null
  }
  if (/[a-z]{3}/i.test(s) && /\d{4}/.test(s) && /\d:\d\d/.test(s)) { const t = Date.parse(s); if (!isNaN(t)) return fromMillis(t) }
  return null
}

function numOf(v: unknown): number | null {
  if (typeof v === 'number' && Number.isFinite(v)) return v
  if (typeof v === 'string' && /^-?\d+(\.\d+)?$/.test(v.trim())) return +v.trim()
  return null
}

/** Picks the most complete stamp among the matching fields: date and time may come from separate fields. */
function pick(entries: [string, unknown][], re: RegExp, dateFallback: Day | null): Stamp | null {
  const stamps = entries.filter(([k]) => re.test(k) && !BREAK.test(k)).map(([, v]) => parseStamp(v)).filter((x): x is Stamp => !!x)
  const full = stamps.find((s) => s.day !== null && s.min !== null)
  if (full) return full
  const min = stamps.find((s) => s.min !== null)?.min ?? null
  const day = stamps.find((s) => s.day !== null)?.day ?? dateFallback
  return min === null ? null : { day, min }
}

const hhmm = (min: number) => `${String(Math.floor(min / 60)).padStart(2, '0')}:${String(min % 60).padStart(2, '0')}`

export function rowToShift(row: Row): ParsedShift | null {
  const entries = Object.entries(row).map(([k, v]) => [normKey(k), v] as [string, unknown])
  const dateDay = entries.filter(([k]) => DATE.test(k) && !NOT_DATE.test(k) && !START.test(k) && !END.test(k))
    .map(([, v]) => parseStamp(v)).find((s) => s?.day != null)?.day ?? null
  const start = pick(entries, START, dateDay)
  if (!start || start.day === null || start.min === null) return null
  let end = pick(entries, END, null)
  let endAbs: number
  const startAbs = start.day * 1440 + start.min
  if (end && end.min !== null) {
    endAbs = (end.day ?? start.day) * 1440 + end.min
    if (end.day === null && endAbs <= startAbs) endAbs += 1440
  } else {
    const dur = entries.filter(([k]) => DURATION.test(k)).map(([, v]) => numOf(v)).find((x) => x !== null && x > 0)
    if (dur == null) return null
    endAbs = startAbs + Math.round(dur <= 24 ? dur * 60 : dur)
    end = null
  }
  if (endAbs - startAbs <= 0 || endAbs - startAbs > 24 * 60) return null

  let breakMinutes: number | null = null
  for (const [k, v] of entries) {
    if (!BREAK.test(k)) continue
    const n = numOf(v)
    if (n === null || n < 0) continue
    breakMinutes = Math.round(k.includes('min') ? n : k.includes('hour') ? n * 60 : n >= 60_000 ? n / 60_000 : n < 10 ? n * 60 : n)
    break
  }
  const note = entries.find(([k, v]) => NOTE.test(k) && typeof v === 'string' && v.trim())?.[1] as string | undefined
  const money = (re: RegExp) => entries.filter(([k]) => re.test(k)).map(([, v]) => numOf(v)).find((x) => x !== null && x > 0) ?? null
  return {
    date: isoDay(start.day), start: hhmm(start.min), end: hhmm(((endAbs % 1440) + 1440) % 1440),
    breakMinutes, note: note?.trim() ?? null, tips: money(TIPS), bonus: money(BONUS),
  }
}

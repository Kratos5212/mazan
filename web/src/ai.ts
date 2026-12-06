/** Gemini (free tier, the user's own key) — called straight from the phone. Port of GeminiClient.kt. */
import { isoDay, today } from './domain/time'

export type AiErrorKind = 'NO_KEY' | 'BAD_KEY' | 'QUOTA' | 'NETWORK' | 'PARSE' | 'TOO_LARGE' | 'OTHER'
export class AiError extends Error { constructor(public kind: AiErrorKind, msg: string) { super(msg) } }

export interface ParsedPayslip {
  employer?: string | null; year?: number | null; month?: number | null; gross?: number | null; net?: number | null
  incomeTax?: number | null; nationalInsurance?: number | null; healthTax?: number | null; pensionEmployee?: number | null
  studyFundEmployee?: number | null; hoursTotal?: number | null; hours100?: number | null; hours125?: number | null
  hours150?: number | null; hours175?: number | null; hours200?: number | null; hourlyRate?: number | null
  monthlySalary?: number | null; travel?: number | null; creditPoints?: number | null; advances?: number | null
  pensionProvider?: string | null; studyFundProvider?: string | null
  travelPerDay?: number | null; workDays?: number | null; pensionEmployeePct?: number | null; studyFundEmployeePct?: number | null
  jobScopePct?: number | null; startDate?: string | null; fixedTaxRatePct?: number | null; globalOvertimePay?: number | null
  netSalary?: number | null; meals?: number | null; otherDeductions?: number | null; bonus?: number | null
  travelIsMonthly?: boolean | null; pensionableSalary?: number | null; employerPension?: number | null; severance?: number | null
  vacationBalance?: number | null; sickBalance?: number | null
}
export interface ParsedShift {
  date: string; start: string; end: string; breakMinutes?: number | null; note?: string | null
  tips?: number | null; bonus?: number | null
}
export interface ParsedPayment {
  title: string; amount: number; dueDate?: string | null; recurrence?: string | null; intervalCount?: number | null
  installments?: number | null; category?: string | null; isIncome?: boolean | null; provider?: string | null
  policyNumber?: string | null; insuranceType?: string | null; renewalDate?: string | null
  method?: string | null; chequeNumber?: string | null; chequeCount?: number | null
}
export interface ImportResult { documentType: string; summary: string; payslips: ParsedPayslip[]; shifts: ParsedShift[]; payments: ParsedPayment[] }

const BASE = 'https://generativelanguage.googleapis.com/v1beta'

async function call(url: string, key: string, body?: unknown): Promise<any> {
  let resp: Response
  try {
    resp = await fetch(url, {
      method: body ? 'POST' : 'GET',
      headers: { 'x-goog-api-key': key, ...(body ? { 'Content-Type': 'application/json' } : {}) },
      body: body ? JSON.stringify(body) : undefined,
    })
  } catch (e) { throw new AiError('NETWORK', (e as Error).message) }
  const text = await resp.text()
  if (!resp.ok) {
    let msg = `HTTP ${resp.status}`
    try { msg = JSON.parse(text).error.message ?? msg } catch { /* */ }
    const kind: AiErrorKind = resp.status === 400 ? (/API.?key/i.test(text) ? 'BAD_KEY' : 'OTHER')
      : resp.status === 401 || resp.status === 403 ? 'BAD_KEY' : resp.status === 429 ? 'QUOTA' : resp.status === 413 ? 'TOO_LARGE' : 'OTHER'
    throw new AiError(kind, msg)
  }
  try { return JSON.parse(text) } catch { throw new AiError('PARSE', 'Unexpected response') }
}

export async function listModels(key: string): Promise<string[]> {
  if (!key.trim()) throw new AiError('NO_KEY', 'No API key')
  const root = await call(`${BASE}/models?pageSize=200`, key.trim())
  return (root.models ?? [])
    .filter((m: any) => (m.supportedGenerationMethods ?? []).includes('generateContent'))
    .map((m: any) => String(m.name).replace(/^models\//, ''))
    .filter((n: string) => n.startsWith('gemini'))
    .sort((a: string, b: string) => Number(b.includes('flash')) - Number(a.includes('flash')) || b.localeCompare(a))
}

export interface Attachment { mime: string; base64: string; size: number }

/** Images are downscaled (long side ≤ 2400px, JPEG) to keep uploads small; PDFs pass through. */
export async function prepare(file: File): Promise<Attachment> {
  if (!file.type.startsWith('image/') || file.type === 'image/gif') return { mime: file.type || 'application/pdf', base64: await toBase64(file), size: file.size }
  try {
    const bmp = await createImageBitmap(file)
    const scale = Math.min(1, 2400 / Math.max(bmp.width, bmp.height))
    const c = document.createElement('canvas')
    c.width = Math.round(bmp.width * scale); c.height = Math.round(bmp.height * scale)
    c.getContext('2d')!.drawImage(bmp, 0, 0, c.width, c.height)
    const blob: Blob = await new Promise((res, rej) => c.toBlob((b) => (b ? res(b) : rej(new Error('encode'))), 'image/jpeg', 0.88))
    return { mime: 'image/jpeg', base64: await toBase64(blob), size: blob.size }
  } catch {
    return { mime: file.type, base64: await toBase64(file), size: file.size }
  }
}

function toBase64(b: Blob): Promise<string> {
  return new Promise((res, rej) => {
    const r = new FileReader()
    r.onload = () => res(String(r.result).split(',')[1] ?? '')
    r.onerror = () => rej(r.error)
    r.readAsDataURL(b)
  })
}

export interface FileOutcome { index: number; result?: ImportResult; error?: unknown }

/**
 * One request per file (more reliable than many files at once, and one bad file doesn't sink the rest).
 * Rate limits (free tier) are retried after a pause.
 */
export async function analyzeEach(
  key: string, model: string, files: File[], ctx: { personName: string; jobNames: string[] },
  onProgress: (done: number, total: number) => void, wait: (ms: number) => Promise<void> = (ms) => new Promise((r) => setTimeout(r, ms)),
  runOne: (file: File) => Promise<ImportResult> = async (file) => analyze(key, model, [await prepare(file)], ctx),
): Promise<FileOutcome[]> {
  const out: FileOutcome[] = []
  for (let i = 0; i < files.length; i++) {
    onProgress(i, files.length)
    let attempt = 0
    for (;;) {
      try {
        out.push({ index: i, result: await runOne(files[i]) })
        break
      } catch (e) {
        if (e instanceof AiError && e.kind === 'QUOTA' && attempt < 3) { attempt++; await wait(20_000); continue }
        out.push({ index: i, error: e })
        if (e instanceof AiError && (e.kind === 'NO_KEY' || e.kind === 'BAD_KEY')) return out
        break
      }
    }
  }
  onProgress(files.length, files.length)
  return out
}

export async function analyze(key: string, model: string, files: Attachment[], ctx: { personName: string; jobNames: string[] }): Promise<ImportResult> {
  if (!key.trim()) throw new AiError('NO_KEY', 'No API key')
  if (files.reduce((a, f) => a + f.size, 0) > 18 * 1024 * 1024) throw new AiError('TOO_LARGE', 'Files too large')
  const payload = {
    contents: [{ role: 'user', parts: [{ text: prompt(ctx) }, ...files.map((f) => ({ inline_data: { mime_type: f.mime, data: f.base64 } }))] }],
    generationConfig: { temperature: 0, responseMimeType: 'application/json' },
  }
  const root = await call(`${BASE}/models/${model.trim() || 'gemini-flash-latest'}:generateContent`, key.trim(), payload)
  const text: string = (root.candidates?.[0]?.content?.parts ?? []).map((p: any) => p.text ?? '').join('')
  return parseResult(text)
}

const BACKUP_NOTE = '\n- This file is a backup/export from a shift-tracking app: return every work shift in it (all dates).'

/** A text file (e.g. a shift app's backup in an unknown format): Gemini reads it as text. */
export async function analyzeText(key: string, model: string, text: string, ctx: { personName: string; jobNames: string[] }): Promise<ImportResult> {
  if (!key.trim()) throw new AiError('NO_KEY', 'No API key')
  const payload = {
    contents: [{ role: 'user', parts: [{ text: prompt(ctx) + BACKUP_NOTE }, { text: text.slice(0, 400_000) }] }],
    generationConfig: { temperature: 0, responseMimeType: 'application/json' },
  }
  const root = await call(`${BASE}/models/${model.trim() || 'gemini-flash-latest'}:generateContent`, key.trim(), payload)
  return parseResult((root.candidates?.[0]?.content?.parts ?? []).map((p: any) => p.text ?? '').join(''))
}

export function parseResult(text: string): ImportResult {
  const cleaned = text.trim().replace(/^```(json)?/, '').replace(/```$/, '').trim()
  try {
    const o = JSON.parse(cleaned)
    return {
      documentType: o.documentType ?? 'other', summary: o.summary ?? '',
      payslips: (Array.isArray(o.payslips) ? o.payslips : o.payslip ? [o.payslip] : []).filter((p: any) => p && typeof p === 'object'),
      shifts: Array.isArray(o.shifts) ? o.shifts.filter((s: any) => s?.date && s?.start && s?.end) : [],
      payments: Array.isArray(o.payments) ? o.payments.filter((p: any) => p?.title && typeof p.amount === 'number') : [],
    }
  } catch { throw new AiError('PARSE', 'Could not read the AI answer') }
}

function prompt(c: { personName: string; jobNames: string[] }): string {
  return `You extract structured data for an Israeli personal work-hours & finance app. The user uploaded one or more images/PDFs.
They may be in Hebrew or English. Today is ${isoDay(today())}. Classify the document and return ONLY JSON matching this schema:

{
  "documentType": "payslip" | "shift_schedule" | "bill" | "receipt" | "insurance_policy" | "bank_statement" | "other",
  "summary": "one short sentence in Hebrew describing what you found",
  "payslips": [ {
     "employer": string|null, "year": int|null, "month": int|null (1-12, the pay month, not the print date),
     "gross": number|null  (ברוטו / סה"כ תשלומים),
     "net": number|null    (נטו לתשלום — the final amount transferred, after advances),
     "incomeTax": number|null (מס הכנסה),
     "nationalInsurance": number|null (ביטוח לאומי),
     "healthTax": number|null (מס בריאות),
     "pensionEmployee": number|null (employee share only: פנסיה/תגמולי עובד),
     "studyFundEmployee": number|null (קרן השתלמות - employee share),
     "advances": number|null (מפרעה / מקדמה על חשבון שכר deducted this month),
     "hoursTotal": number|null, "hours100": number|null, "hours125": number|null,
     "hours150": number|null, "hours175": number|null, "hours200": number|null,
     "hourlyRate": number|null (תעריף לשעה), "monthlySalary": number|null (שכר בסיס for monthly employees),
     "travel": number|null (נסיעות), "creditPoints": number|null (נקודות זיכוי),
     "pensionProvider": string|null, "studyFundProvider": string|null,
     "travelPerDay": number|null (daily travel rate, if shown), "workDays": number|null (ימי עבודה this month),
     "pensionEmployeePct": number|null (employee pension %, if printed), "studyFundEmployeePct": number|null,
     "jobScopePct": number|null (חלקיות / אחוז משרה, 1-100), "startDate": "YYYY-MM-DD"|null (תאריך תחילת עבודה),
     "fixedTaxRatePct": number|null (ONLY if a fixed / coordinated tax rate is printed, e.g. 47 or 10),
     "globalOvertimePay": number|null (שעות נוספות גלובליות amount),
     "netSalary": number|null (שכר נטו — after mandatory deductions, before voluntary ones),
     "meals": number|null (ארוחות / אוכל / כלכלה deducted),
     "otherDeductions": number|null (sum of all OTHER voluntary deductions, excluding advances and meals),
     "bonus": number|null (sum of בונוס / פרמיה / מענק / תוספת lines in the payments table),
     "travelIsMonthly": boolean|null (true when the נסיעות line is a fixed monthly sum, e.g. quantity 1),
     "pensionableSalary": number|null (שכר לקופ"ג / שכר מבוטח),
     "employerPension": number|null (קופ"ג מעסיק / תגמולי מעסיק),
     "severance": number|null (פיצויים חודשי / פיצויי מעסיק),
     "vacationBalance": number|null (current vacation-days balance: יתרה of חופש),
     "sickBalance": number|null (current sick-days balance: יתרה of מחלה)
  } ],
  "shifts": [ { "date": "YYYY-MM-DD", "start": "HH:MM", "end": "HH:MM", "breakMinutes": int|null, "note": string|null, "tips": number|null, "bonus": number|null } ],
  "payments": [ {
     "title": string, "amount": number, "dueDate": "YYYY-MM-DD"|null,
     "recurrence": "once"|"weekly"|"monthly"|"yearly"|"every_n_months"|"installments"|null,
     "intervalCount": int|null, "installments": int|null,
     "category": "housing"|"arnona"|"utilities"|"phone_internet"|"insurance"|"car"|"transport"|"loan"|"credit_card"|"subscriptions"|"education"|"kids"|"health"|"groceries"|"savings"|"donations"|"taxes"|"income"|"other",
     "isIncome": boolean,
     "provider": string|null (company name, e.g. insurance company like כלל, מגדל, הראל, הפניקס, מנורה, איילון, ביטוח ישיר),
     "policyNumber": string|null,
     "insuranceType": "health"|"life"|"car_mandatory"|"car_comprehensive"|"car_third_party"|"home_structure"|"home_contents"|"mortgage_life"|"disability"|"critical_illness"|"nursing"|"travel"|"dental"|"pet"|"other"|null,
     "renewalDate": "YYYY-MM-DD"|null,
     "method": "transfer"|"standing_order"|"credit_card"|"cheque"|"cash"|null,
     "chequeNumber": string|null (first cheque number, digits only), "chequeCount": int|null
  } ]
}

Rules:
- Numbers are plain numbers (no currency symbols or thousands separators). Use null when a value is not visible; never guess.
- Shift schedules: an end time earlier than the start time means the shift ends the next day (keep the start date).
  ${c.personName.trim() ? `The schedule may list several people: return ONLY shifts for "${c.personName.trim()}" (match Hebrew/English spelling variants).` : 'If the schedule lists several people and you cannot tell which is the user, return all shifts and say so in summary.'}
  If the year is not shown, assume the nearest date to today.
- Bills/receipts/insurance: one entry per distinct charge. Monthly direct debits (הוראת קבע) are "monthly". Payment plans (תשלומים) are "installments" with the count.
- Tax advance payments (מקדמות מס הכנסה / ביטוח לאומי / מע"מ) use category "taxes".
- Payslips: one entry per pay month (a PDF may contain several). Empty array if this is not a payslip.
- Israeli payslips have ניכויי חובה (mandatory) and ניכויי רשות (voluntary) boxes. Mandatory lines named after a fund company
  (כלל, הראל, מגדל, מנורה, הפניקס, אלטשולר שחם, מיטב, מור, אנליסט, ילין לפידות, הלמן אלדובי, מקפת, מבטחים…) are the employee
  pension: pensionEmployee = the amount, pensionProvider = the name. A line containing השתלמות is studyFundEmployee.
- In ניכויי רשות: מקדמה / מפרעה = advances; ארוחות / אוכל / כלכלה / מזון = meals; all the rest add up to otherDeductions.
- net = נטו לתשלום (the final transfer). netSalary = שכר נטו.
- travel = the amount of the נסיעות line. If its quantity is a number of days, travelPerDay = its rate; if the quantity is 1
  (a fixed monthly sum), travelIsMonthly = true and travelPerDay = null.
- hourlyRate = תעריף שעה. For שכר יסוד with an hourly rate, its quantity is the hours at 100% (hours100); hoursTotal = שעות עבודה.
  workDays = ימי עבודה (the first number when written like 25/0).
- creditPoints = נ. זיכוי / נקודות זיכוי. startDate = תחילת עבודה (DD/MM/YY means 20YY).
- Cheques (צ'קים): if several cheques to the same payee with monthly dates are shown, return ONE payment: recurrence "monthly", method "cheque", dueDate = earliest cheque date, chequeNumber = lowest number, chequeCount = how many. Rent (שכר דירה) is category "housing".
- A rental contract: one monthly "housing" payment with the amount and start date; if it says payment by cheques, method "cheque" and chequeCount if stated.
- Insurance policies: category "insurance", fill provider, policyNumber, insuranceType, and renewalDate (end of the policy period) when shown.
${c.jobNames.length ? `- The user's jobs: ${c.jobNames.join(', ')}.` : ''}`
}

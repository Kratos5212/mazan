import { useEffect, useRef, useState } from 'preact/hooks'
import { Camera, FileText, ImagePlus, ScanText, X } from 'lucide-preact'
import { t } from '../i18n'
import { addPayments, addShifts, getData, saveJob, savePayslip, setSettings, useData } from '../store'
import { analyze, analyzeEach, analyzeText, prepare, type FileJob, type ImportResult, type ParsedPayslip, type ParsedShift } from '../ai'
import { asText, parseShiftBackup } from '../backup'
import { dayTimeMillis, parseHm, parseIsoDay, today, ymOfDay, ymOf, type YM } from '../domain/time'
import { dateMedium, dayShort, ltr, money, num } from '../format'
import { catLabel, methodLabel, recLabel } from '../labels'
import { PAYSLIP_FIELDS, newJob, type Data, type Job, type Payslip, type Shift } from '../model'
import { Banner, Card, CheckBox, Page, Select, TopBar, nav, navTab, replace } from '../ui/kit'
import { pendingFiles, selectedMonth, toast } from '../ui-state'
import { jobFromPayslip, mergeResults, payslipChanges, toPayment, type Change, type ChangeKey, type ChangeValue } from '../importLogic'
import { aiErrorText } from './settings'
import { isEmbedded } from '../platform'
import { putPayslipFile } from '../files'

type St = { k: 'idle' } | { k: 'working'; done: number; total: number } | { k: 'error'; msg: string } | { k: 'review'; r: ImportResult; errors: string[] }

const MAX_FILES = 20

/** Images and PDFs go to Gemini; anything else is treated as another app's backup/export file. */
export const isAiFile = (f: File) => f.type.startsWith('image/') || f.type === 'application/pdf' || /\.(pdf|jpe?g|png|heic|heif|webp|gif)$/i.test(f.name)

export class FileError extends Error {}

/** A file the app reads itself (a backup it understands), or a request for Gemini. */
export async function jobFor(f: File, key: string, ctx: { personName: string; jobNames: string[] }): Promise<FileJob> {
  const bytes = new Uint8Array(await f.arrayBuffer())
  if (isAiFile(f)) return { bytes, request: async (m) => analyze(key, m, [await prepare(f)], ctx) }
  const shifts = await parseShiftBackup(bytes)
  if (shifts) return { local: { documentType: 'shift_schedule', summary: t('backup_found_shifts', shifts.length), payslips: [], shifts, payments: [] } }
  const text = asText(bytes)
  if (text && key.trim()) return { bytes, request: (m) => analyzeText(key, m, text, ctx) }
  throw new FileError(t('backup_unknown', f.name))
}

/** Keeps the screen on while scanning: a locked phone cuts the connection and the scan is lost (but paid for). */
export async function keepAwake(): Promise<() => void> {
  try {
    const lock = await (navigator as any).wakeLock?.request('screen')
    return () => { lock?.release?.().catch?.(() => {}) }
  } catch { return () => {} }
}

export function Importer() {
  const d = useData()
  const [files, setFiles] = useState<File[]>(() => { const f = pendingFiles.get(); pendingFiles.set([]); return f })
  const [st, setSt] = useState<St>({ k: 'idle' })
  const pick = useRef<HTMLInputElement>(null)
  const cam = useRef<HTMLInputElement>(null)
  const hasKey = !!d.settings.geminiKey

  const add = (list: FileList | null) => {
    if (!list) return
    setFiles((f) => [...f, ...Array.from(list)].slice(0, MAX_FILES)); setSt({ k: 'idle' })
  }
  const run = async () => {
    setSt({ k: 'working', done: 0, total: files.length })
    try {
      const s = getData().settings
      const ctx = { personName: s.displayName, jobNames: getData().jobs.filter((j) => !j.archived).map((j) => j.name) }
      const release = await keepAwake()
      const outs = await analyzeEach(s.geminiKey, s.geminiModel, files, ctx,
        (done, total) => setSt({ k: 'working', done, total }), {}, (f) => jobFor(f, s.geminiKey, ctx)).finally(release)
      // Remember which file each payslip came from, so the file can be kept for a later rescan.
      const results = outs.flatMap((o) => (o.result ? [{ ...o.result, payslips: o.result.payslips.map((p) => ({ ...p, _src: o.index })) }] : []))
      const errText = (e: unknown) => (e instanceof FileError ? e.message : aiErrorText(e))
      const errors = outs.filter((o) => o.error).map((o) => (files.length > 1 ? t('file_failed', o.index + 1, errText(o.error)) : errText(o.error)))
      if (!results.length) setSt({ k: 'error', msg: errors.join('\n') })
      else setSt({ k: 'review', r: mergeResults(results), errors })
    } catch (e) { setSt({ k: 'error', msg: aiErrorText(e) }) }
  }
  const reset = () => { setFiles([]); setSt({ k: 'idle' }) }

  return (
    <Page sub>
      <TopBar title={t('import_title')} />
      {isEmbedded() && <Banner kind="warn">{t('preview_note')}</Banner>}
      {!hasKey && <Banner kind="warn" title={t('import_need_key_title')} action={<button class="btn text" style={{ paddingInline: 0 }} onClick={() => nav('prefs')}>{t('open_settings')}</button>}>{t('import_need_key')}</Banner>}
      {st.k !== 'review' && <>
        {!files.length ? (
          <div class="empty"><div class="circle"><ScanText /></div><h2>{t('import_title')}</h2><p>{t('import_body')}</p><p class="small muted">{t('import_files_hint')}</p></div>
        ) : (
          <Card title={t('selected_files')}>
            <div class="files">{files.map((f, i) => <Thumb file={f} onRemove={() => setFiles(files.filter((_, j) => j !== i))} />)}</div>
          </Card>
        )}
        <div class="btns">
          <button class="btn outline" onClick={() => pick.current?.click()}><ImagePlus />{t('pick_files')}</button>
          <button class="btn outline" onClick={() => cam.current?.click()}><Camera />{t('take_photo')}</button>
        </div>
        <input ref={pick} type="file" multiple hidden onChange={(e) => { add((e.target as HTMLInputElement).files); (e.target as HTMLInputElement).value = '' }} />
        <input ref={cam} type="file" accept="image/*" capture="environment" hidden onChange={(e) => { add((e.target as HTMLInputElement).files); (e.target as HTMLInputElement).value = '' }} />
        {st.k === 'working'
          ? <div class="empty"><div class="spinner" /><p>{st.total > 1 ? t('analyzing_n', Math.min(st.done + 1, st.total), st.total) : t('analyzing')}</p><p class="small muted">{t('ai_keep_open')}</p></div>
          : <button class="btn wide" style={{ minHeight: '52px' }} disabled={!files.length || (!hasKey && files.some(isAiFile))} onClick={run}>{t('analyze')}</button>}
        {st.k === 'error' && <Banner kind="err"><span style={{ whiteSpace: 'pre-line' }}>{st.msg}</span></Banner>}
        <p class="small muted" style={{ margin: '4px' }}>{t('ai_web_note')}</p>
      </>}
      {st.k === 'review' && <>
        {st.errors.length > 0 && <Banner kind="warn"><span style={{ whiteSpace: 'pre-line' }}>{st.errors.join('\n')}</span></Banner>}
        <Review r={st.r} files={files} onDone={reset} />
      </>}
    </Page>
  )
}

function Thumb({ file, onRemove }: { file: File; onRemove: () => void }) {
  const [url, setUrl] = useState<string | null>(null)
  useEffect(() => {
    if (!file.type.startsWith('image/')) return
    const u = URL.createObjectURL(file); setUrl(u)
    return () => URL.revokeObjectURL(u)
  }, [file])
  return (
    <div class="thumb" style={url ? { backgroundImage: `url(${url})` } : undefined}>
      {!url && <span style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', gap: '4px', padding: '4px', textAlign: 'center' }}><FileText />{file.name.slice(0, 18)}</span>}
      <button aria-label={t('remove')} onClick={onRemove}><X /></button>
    </div>
  )
}

function toShift(jobId: number, p: ParsedShift): Shift | null {
  const day = parseIsoDay(p.date), s = parseHm(p.start), e = parseHm(p.end)
  if (day === null || s === null || e === null) return null
  return { id: 0, jobId, startMillis: dayTimeMillis(day, s), endMillis: dayTimeMillis(e <= s ? day + 1 : day, e), breakMinutes: p.breakMinutes ?? 0, kind: 'WORK', bonus: p.bonus ?? 0, tips: p.tips ?? 0, travel: true, note: p.note ?? '' }
}

const NEW_JOB = -1
const lastMonth = () => ymOfDay(today()) - 1
const ymOfSlip = (p: ParsedPayslip): YM => (p.year && p.month && p.month >= 1 && p.month <= 12 ? ymOf(p.year, p.month) : lastMonth())
const normName = (s: string | null | undefined) => (s ?? '').trim().toLowerCase().replace(/\s+/g, ' ')
const slipYm = (s: Payslip): YM => ymOf(s.year, s.month)

function matchJob(jobs: Job[], employer: string | null | undefined): Job | undefined {
  const e = normName(employer)
  if (!e) return undefined
  return jobs.find((j) => [j.employer, j.name].some((n) => { const x = normName(n); return x && (x.includes(e) || e.includes(x)) }))
}

function defaultJobFor(d: Data, p: ParsedPayslip): number {
  const jobs = d.jobs.filter((j) => !j.archived)
  const hit = matchJob(jobs, p.employer)
  if (hit) return hit.id
  if (!jobs.length) return NEW_JOB
  if (p.employer?.trim() && jobs.every((j) => j.employer.trim())) return NEW_JOB
  return (jobs.find((j) => j.id === d.settings.primaryJobId) ?? jobs[0]).id
}

export const CHANGE_LABEL: Record<ChangeKey, string> = {
  hourlyRate: 'hourly_rate', monthlySalary: 'monthly_salary_gross', travelPerDay: 'travel_per_day', pensionPct: 'chg_pension_pct',
  pensionProvider: 'chg_pension_provider', studyPct: 'chg_study_pct', studyProvider: 'chg_study_provider', creditPoints: 'credit_points',
  taxMain: 'chg_tax_main', taxFixed: 'chg_tax_fixed', jobScope: 'job_scope', startDate: 'start_date', employer: 'employer',
  globalOtPay: 'global_ot_pay', fixedAdvance: 'fixed_advance', travelMonthly: 'travel_monthly', mealPerShift: 'meal_per_shift',
  mealMonthly: 'meal_monthly', monthlyBonus: 'monthly_bonus',
}

export function showValue(v: ChangeValue): string {
  switch (v.kind) {
    case 'money': return money(v.v, true)
    case 'num': return num(v.v)
    case 'pct': return num(v.v) + '%'
    case 'day': return dateMedium(v.v)
    case 'text': return v.v === 'PRIMARY' ? t('tax_primary') : v.v === 'SECONDARY' ? t('tax_secondary') : v.v
    default: return '—'
  }
}

interface Plan {
  /** Grouping key for the target job: "j<id>" or "new:<employer>". */
  key: string
  job: Job
  isNew: boolean
  ym: YM
  newest: boolean
  changes: Change[]
}

/** Works out, per payslip, which job it goes to, whether it's the newest for that job, and what it would change. */
function planAll(d: Data, slips: ParsedPayslip[], jobFor: number[]): Plan[] {
  const keyOf = (i: number) => (jobFor[i] === NEW_JOB ? 'new:' + normName(slips[i].employer) : 'j' + jobFor[i])
  return slips.map((p, i) => {
    const key = keyOf(i)
    const ym = ymOfSlip(p)
    const isNew = jobFor[i] === NEW_JOB
    const job = isNew ? jobFromPayslip(p, newJob({ name: t('job'), colorIndex: d.jobs.length % 8 })) : d.jobs.find((j) => j.id === jobFor[i])!
    const batchLater = slips.some((q, k) => k !== i && keyOf(k) === key && ymOfSlip(q) > ym)
    const storedLater = !isNew && d.payslips.some((s) => s.jobId === job.id && slipYm(s) > ym)
    const prevBatch = slips.find((q, k) => k !== i && keyOf(k) === key && ymOfSlip(q) === ym - 1)
    const prevStored = isNew ? undefined : d.payslips.find((s) => s.jobId === job.id && slipYm(s) === ym - 1)
    const prevAdvances = prevBatch ? prevBatch.advances ?? null : prevStored ? prevStored.advances ?? null : undefined
    const prevBonus = prevBatch ? prevBatch.bonus ?? null : prevStored ? prevStored.bonus ?? null : undefined
    const newest = !batchLater && !storedLater
    const newestOverall = newest && !slips.some((q) => ymOfSlip(q) > ym) && !d.payslips.some((s) => slipYm(s) > ym)
    return { key, job, isNew, ym, newest, changes: payslipChanges(job, d.settings, p, { newest, newestOverall, prevAdvances, prevBonus }) }
  })
}

export function toPayslipFields(p: ParsedPayslip) {
  return {
    gross: p.gross ?? null, net: p.net ?? null, incomeTax: p.incomeTax ?? null, nationalInsurance: p.nationalInsurance ?? null,
    healthTax: p.healthTax ?? null, pensionEmployee: p.pensionEmployee ?? null, studyFund: p.studyFundEmployee ?? null,
    hoursTotal: p.hoursTotal ?? null, hours100: p.hours100 ?? null, hours125: p.hours125 ?? null, hours150: p.hours150 ?? null,
    hours175: p.hours175 ?? null, hours200: p.hours200 ?? null, travel: p.travel ?? null, hourlyRate: p.hourlyRate ?? null, advances: p.advances ?? null,
    netSalary: p.netSalary ?? null, bonus: p.bonus ?? null, meals: p.meals ?? null, otherDeductions: p.otherDeductions ?? null,
    employerPension: p.employerPension ?? null, severance: p.severance ?? null, pensionableSalary: p.pensionableSalary ?? null,
    vacationBalance: p.vacationBalance ?? null, sickBalance: p.sickBalance ?? null,
  }
}

/** What Gemini read, as stored with the payslip (without app-only fields). */
export const rawOf = (p: ParsedPayslip) => { const { _src, ...rest } = p; return JSON.stringify(rest) }

const hasValues = (p: ParsedPayslip) => PAYSLIP_FIELDS.some((f) => (f === 'studyFund' ? p.studyFundEmployee : (p as any)[f]) != null)

function Review({ r, files, onDone }: { r: ImportResult; files: File[]; onDone: () => void }) {
  const d = useData()
  const jobs = d.jobs.filter((j) => !j.archived)
  const slips = r.payslips.filter(hasValues)
  const [jobFor, setJobFor] = useState<number[]>(() => slips.map((p) => defaultJobFor(d, p)))
  const [off, setOff] = useState<Set<string>>(() => new Set())
  const [slipsDone, setSlipsDone] = useState(false)
  const [shiftJob, setShiftJob] = useState(() => (jobs.find((j) => j.id === d.settings.primaryJobId) ?? jobs[0])?.id ?? 0)
  const [selShifts, setSelShifts] = useState(() => r.shifts.map(() => true))
  const [selPays, setSelPays] = useState(() => r.payments.map(() => true))
  const [shiftsDone, setShiftsDone] = useState(false)
  const [paysDone, setPaysDone] = useState(false)
  const plans = planAll(d, slips, jobFor)
  const nothing = !slips.length && !r.shifts.length && !r.payments.length
  const jobOptions: [number, string][] = [...jobs.map((j): [number, string] => [j.id, j.name]), [NEW_JOB, t('new_job_from_payslip')]]

  const saveAll = () => {
    const created = new Map<string, number>()
    let changed = 0
    let lastId = 0
    const order = slips.map((_, i) => i).sort((a, b) => plans[a].ym - plans[b].ym) // newest applied last
    for (const i of order) {
      const plan = plans[i]
      let jobId = plan.job.id
      if (plan.isNew) {
        if (!created.has(plan.key)) created.set(plan.key, saveJob({ ...plan.job, id: 0, createdAt: Date.now() }))
        jobId = created.get(plan.key)!
      }
      const cur = getData()
      let job = cur.jobs.find((j) => j.id === jobId)!
      let settings = cur.settings
      for (const ch of plan.changes) {
        if (!plan.isNew && off.has(`${i}:${ch.key}`)) continue
        ;[job, settings] = ch.apply(job, settings)
        changed++
      }
      saveJob(job)
      setSettings(() => settings)
      const y = Math.floor(plan.ym / 12), m = (plan.ym % 12) + 1
      const existing = getData().payslips.find((s) => s.jobId === jobId && s.year === y && s.month === m)
      lastId = savePayslip({
        ...(existing ?? { id: 0, filePath: null, notes: '', createdAt: Date.now() }),
        jobId, year: y, month: m, ...toPayslipFields(slips[i]), raw: rawOf(slips[i]),
      })
      const src = slips[i]._src
      if (src != null && files[src] && isAiFile(files[src])) void putPayslipFile({ id: lastId, jobId, year: y, month: m }, files[src])
    }
    setSlipsDone(true)
    if (changed) toast(t('auto_updated', changed))
    // Shifts or payments from the same batch still waiting: stay on the review.
    if ((r.shifts.length && !shiftsDone) || r.payments.length) toast(t('payslips_saved', slips.length) + (changed ? ' · ' + t('auto_updated', changed) : ''))
    else if (slips.length === 1) replace('check-' + lastId)
    else {
      toast(t('payslips_saved', slips.length) + (changed ? ' · ' + t('auto_updated', changed) : ''))
      selectedMonth.set(Math.max(...plans.map((p) => p.ym)))
      navTab('pay')
    }
  }

  return (
    <>
      {r.summary && <Card title={t('found')}><div>{r.summary}</div></Card>}
      {nothing && <Banner kind="warn">{t('found_nothing')}</Banner>}

      {slips.map((p, i) => {
        const plan = plans[i]
        const y = Math.floor(plan.ym / 12), m = (plan.ym % 12) + 1
        return (
          <Card title={t('payslip') + ' · ' + `${m}/${y}` + (p.employer ? ' · ' + p.employer : '')}>
            <Select label={t('job')} value={jobFor[i]} options={jobOptions} onValue={(v) => setJobFor(jobFor.map((x, k) => (k === i ? v : x)))} />
            {p.gross != null && <div class="row"><span>{t('gross')}</span><span class="v">{money(p.gross)}</span></div>}
            {p.net != null && <div class="row"><span>{t('net_to_pay')}</span><span class="v">{money(p.net)}</span></div>}
            {p.advances != null && p.advances > 0 && <div class="row"><span>{t('advances')}</span><span class="v">{money(p.advances)}</span></div>}
            {p.meals != null && p.meals > 0 && <div class="row"><span>{t('meals')}</span><span class="v">{money(p.meals)}</span></div>}
            {p.hoursTotal != null && <div class="row"><span>{t('hours_total')}</span><span class="v">{num(p.hoursTotal)}</span></div>}
            {plan.changes.length > 0 && <>
              <div class="sub-head">{t('auto_updates')}</div>
              <div class="list">
                {plan.changes.map((ch) => {
                  const k = `${i}:${ch.key}`
                  const on = plan.isNew || !off.has(k)
                  const toggle = () => { if (plan.isNew) return; const n = new Set(off); if (on) n.add(k); else n.delete(k); setOff(n) }
                  const label = ch.key === 'monthlySalary' && plan.job.payType === 'GLOBAL' ? t('base_salary') : t(CHANGE_LABEL[ch.key])
                  return (
                    <div class="item" onClick={toggle}>
                      <CheckBox on={on} label={label} onToggle={toggle} />
                      <span class="main"><span class="t">{label}</span><span class="s num">{ltr(showValue(ch.from) + ' → ' + showValue(ch.to))}</span></span>
                    </div>
                  )
                })}
              </div>
            </>}
            {!plan.newest && !plan.isNew && <div class="small muted">{t('old_payslip_note')}</div>}
          </Card>
        )
      })}
      {slips.length > 0 && (
        <button class="btn wide" style={{ minHeight: '52px' }} disabled={slipsDone} onClick={saveAll}>
          {slips.length === 1 ? t('save_and_check') : t('save_all_payslips', slips.length)}
        </button>
      )}

      {r.shifts.length > 0 && (
        <Card title={t('shifts_found', r.shifts.length)}>
          {jobs.length > 1 && <Select label={t('job')} value={shiftJob} options={jobs.map((j): [number, string] => [j.id, j.name])} onValue={setShiftJob} />}
          {!jobs.length && <Banner kind="warn">{t('need_job_first')}</Banner>}
          <div class="list">
            {r.shifts.map((s, i) => {
              const day = parseIsoDay(s.date)
              const toggle = () => setSelShifts(selShifts.map((v, j) => (j === i ? !v : v)))
              return (
                <div class="item" onClick={toggle}>
                  <CheckBox on={selShifts[i]} label={s.date} onToggle={toggle} />
                  <span class="main"><span class="t">{(day !== null ? dayShort(day) : s.date) + '  ·  '}<span class="num">{ltr(s.start + '–' + s.end)}</span></span>{s.note && <span class="s">{s.note}</span>}</span>
                </div>
              )
            })}
          </div>
          <button class="btn" disabled={shiftsDone || !shiftJob || !selShifts.some(Boolean)} onClick={() => {
            const existing = new Set(getData().shifts.filter((s) => s.jobId === shiftJob).map((s) => s.startMillis))
            const list = r.shifts.filter((_, i) => selShifts[i]).map((s) => toShift(shiftJob, s)).filter((s): s is Shift => !!s && !existing.has(s.startMillis))
            const picked = selShifts.filter(Boolean).length
            addShifts(list); setShiftsDone(true); toast(t('shifts_added', list.length) + (picked > list.length ? ' · ' + t('shifts_overlap_skipped', picked - list.length) : ''))
          }}>{t('add_selected_shifts', selShifts.filter(Boolean).length)}</button>
        </Card>
      )}

      {r.payments.length > 0 && (
        <Card title={t('payments_found', r.payments.length)}>
          <div class="list">
            {r.payments.map((p, i) => {
              const pay = toPayment(p)
              const toggle = () => setSelPays(selPays.map((v, j) => (j === i ? !v : v)))
              const cheque = pay.method === 'CHEQUE'
                ? `${methodLabel('CHEQUE')} ×${pay.chequeCount ?? 1}` + (pay.chequeFirstNumber ? ' · ' + t('cheque_no', ltr(pay.chequeFirstNumber)) : '')
                : pay.method !== 'OTHER' ? methodLabel(pay.method) : ''
              return (
                <div class="item" onClick={toggle}>
                  <CheckBox on={selPays[i]} label={p.title} onToggle={toggle} />
                  <span class="main"><span class="t">{pay.title}</span><span class="s">{[catLabel(pay.category), recLabel(pay.recurrence), cheque, pay.provider, dayShort(pay.startEpochDay)].filter(Boolean).join(' · ')}</span></span>
                  <span class="end money">{money(pay.amount)}</span>
                </div>
              )
            })}
          </div>
          <div class="small muted">{t('payments_review_hint')}</div>
          <button class="btn" disabled={paysDone || !selPays.some(Boolean)} onClick={() => {
            const list = r.payments.filter((_, i) => selPays[i]).map(toPayment)
            addPayments(list); setPaysDone(true); toast(t('payments_added', list.length))
          }}>{t('add_selected_payments', selPays.filter(Boolean).length)}</button>
        </Card>
      )}
      <button class="btn outline" onClick={onDone}>{t('import_another')}</button>
    </>
  )
}

import { useMemo, useState } from 'preact/hooks'
import { Trash2 } from 'lucide-preact'
import { t } from '../i18n'
import { deleteShift, getData, saveShift, useData } from '../store'
import { computeShifts, byPercent, type ShiftKind } from '../domain/engine'
import { restWindows } from '../domain/calendar'
import { lawForYear } from '../domain/law'
import { dayTimeMillis, ilDay, ilParts, isoDay, parseHm, parseIsoDay, today, ymd } from '../domain/time'
import { hm, money, numText, parseNum } from '../format'
import { kindLabel } from '../labels'
import { jobRules, restConfig, type Shift } from '../model'
import { Area, Banner, Card, Field, NumField, Page, Row, Select, SaveBar, Toggle, TopBar, back, jobColor, useConfirm } from '../ui/kit'
import { toast } from '../ui-state'

const KINDS: ShiftKind[] = ['WORK', 'SICK', 'VACATION', 'HOLIDAY', 'RESERVE']
const hmText = (ms: number) => { const p = ilParts(ms); return `${String(p.h).padStart(2, '0')}:${String(p.mi).padStart(2, '0')}` }

export function ShiftEdit({ id, jobId, day: presetDay, kind: presetKind }: { id: number | null; jobId?: number; day?: number; kind?: ShiftKind }) {
  const d = useData()
  const existing = id ? d.shifts.find((s) => s.id === id) : undefined
  const jobs = d.jobs.filter((j) => !j.archived || j.id === existing?.jobId)
  const initialJob = existing?.jobId ?? jobId ?? (jobs.find((j) => j.id === d.settings.primaryJobId) ?? jobs[0])?.id ?? 0
  const lastForJob = (jid: number) => [...d.shifts].filter((s) => s.jobId === jid && s.endMillis !== null).sort((a, b) => b.startMillis - a.startMillis)[0]

  const [jid, setJid] = useState(initialJob)
  const startKind: ShiftKind = existing?.kind ?? (presetKind && KINDS.includes(presetKind) ? presetKind : 'WORK')
  const [kind, setKind] = useState<ShiftKind>(startKind)
  const [date, setDate] = useState(isoDay(existing ? ilDay(existing.startMillis) : presetDay ?? today()))
  const last = !existing && startKind === 'WORK' ? lastForJob(initialJob) : undefined
  // A vacation/sick day is recorded as a standard workday (08:00 + the job's daily hours).
  const leaveEnd = () => { const j = d.jobs.find((x) => x.id === initialJob); const law = lawForYear(ymd(today()).y, d.settings.lawOverrides); const h = j ? (j.customDailyHours ?? (j.workWeek === 'SIX' ? law.dailyHours6Day : law.dailyHours5Day)) : 8; const m = 8 * 60 + Math.round(h * 60); return `${String(Math.floor(m / 60)).padStart(2, '0')}:${String(m % 60).padStart(2, '0')}` }
  const [start, setStart] = useState(existing ? hmText(existing.startMillis) : last ? hmText(last.startMillis) : '08:00')
  const [end, setEnd] = useState(existing ? (existing.endMillis !== null ? hmText(existing.endMillis) : '') : last?.endMillis ? hmText(last.endMillis) : startKind !== 'WORK' ? leaveEnd() : '16:00')
  const [brk, setBrk] = useState(existing ? numText(existing.breakMinutes) : startKind !== 'WORK' ? '0' : numText(d.jobs.find((j) => j.id === initialJob)?.defaultBreakMinutes ?? 0))
  const [bonus, setBonus] = useState(numText(existing?.bonus))
  const [tips, setTips] = useState(numText(existing?.tips))
  const [travel, setTravel] = useState(existing?.travel ?? (d.jobs.find((j) => j.id === initialJob)?.travelPerDay ?? 0) > 0)
  const [note, setNote] = useState(existing?.note ?? '')
  const [confirm, dialog] = useConfirm()
  const running = existing?.endMillis === null && !end

  const build = (): Shift | null => {
    const day = parseIsoDay(date)
    const s = parseHm(start)
    if (day === null || s === null || !jid) return null
    const startMs = dayTimeMillis(day, s)
    let endMs: number | null = null
    const e = parseHm(end)
    if (e !== null) endMs = dayTimeMillis(e <= s ? day + 1 : day, e)
    else if (!running) return null
    return {
      id: existing?.id ?? 0, jobId: jid, startMillis: startMs, endMillis: endMs, breakMinutes: Math.max(0, Math.round(parseNum(brk) ?? 0)),
      kind, bonus: parseNum(bonus) ?? 0, tips: parseNum(tips) ?? 0, travel, note: note.trim(),
    }
  }
  const draft = build()
  const job = d.jobs.find((j) => j.id === jid)

  const preview = useMemo(() => {
    if (!draft || !job) return null
    const end = draft.endMillis ?? Date.now()
    if (end <= draft.startMillis) return null
    const day = ilDay(draft.startMillis)
    const law = lawForYear(ymd(day).y, d.settings.lawOverrides)
    const res = computeShifts(jobRules(job), [{ ...draft, id: -1, endMillis: end }], restWindows(restConfig(d.settings), day - 1, day + 2), law)[0]
    return res
  }, [JSON.stringify(draft), job, d.settings])

  const save = () => {
    if (!draft) return
    saveShift(draft)
    toast(t('saved'))
    back()
  }

  if (!jobs.length) return <Page sub><TopBar title={t('new_shift')} /><Banner kind="warn">{t('need_job_first')}</Banner></Page>

  return (
    <Page sub>
      <TopBar title={existing ? t('edit_shift') : t('new_shift')} actions={existing && (
        <button class="icon-btn" aria-label={t('delete')} onClick={() => confirm({ title: t('delete_shift_q'), text: t('cannot_undo'), ok: t('delete'), danger: true, onOk: () => { deleteShift(existing.id); back() } })}><Trash2 /></button>
      )} />
      <div class="form">
        {jobs.length > 1 && <Select label={t('job')} value={jid} options={jobs.map((j) => [j.id, j.name])} onValue={(v) => { setJid(v); const j = getData().jobs.find((x) => x.id === v); if (!existing && j) { setTravel(j.travelPerDay > 0); setBrk(numText(j.defaultBreakMinutes)) } }} />}
        {jobs.length === 1 && <div class="row"><span style={{ display: 'flex', gap: '8px', alignItems: 'center' }}><i class="dot" style={{ background: jobColor(jobs[0].colorIndex) }} />{jobs[0].name}</span></div>}
        <div class="chips">{KINDS.map((k) => <button class={'chip' + (kind === k ? ' on' : '')} onClick={() => setKind(k)}>{kindLabel(k)}</button>)}</div>
        <Field label={t('date')} type="date" value={date} onValue={setDate} />
        <div class="pair">
          <Field label={t('start')} type="time" value={start} onValue={setStart} />
          <Field label={t('end')} type="time" value={end} onValue={setEnd} />
        </div>
        {running && <Banner>{t('shift_running')}</Banner>}
        <NumField label={t('break_minutes')} value={brk} onValue={setBrk} decimal={false} hint={t('break_hint')} />
        {kind === 'WORK' && <div class="pair">
          <NumField label={t('bonus')} value={bonus} onValue={setBonus} prefix="₪" />
          <NumField label={t('tips')} value={tips} onValue={setTips} prefix="₪" />
        </div>}
        {kind === 'WORK' && <Toggle label={t('travel_today')} on={travel} onToggle={setTravel} />}
        <Area label={t('note')} value={note} onValue={setNote} rows={2} />
        {kind === 'SICK' && <Banner>{t('sick_note')}</Banner>}
        {preview && job && (
          <Card class="soft" title={t('preview')}>
            <Row label={t('worked')} value={hm(preview.workedMinutes)} />
            {kind === 'WORK' && Object.entries(byPercent(preview.grid)).filter(([, m]) => m > 0).map(([p, m]) => <Row label={`${p}%`} value={hm(m)} />)}
            <Row label={job.payType === 'HOURLY' ? t('estimated_pay') : t('extra_over_salary')} value={money(preview.pay)} strong />
            {preview.isNightShift && <div class="small muted">{t('night_shift_note')}</div>}
            <div class="small muted">{t('preview_note')}</div>
          </Card>
        )}
      </div>
      <SaveBar><button class="btn wide" disabled={!draft} onClick={save}>{t('save')}</button></SaveBar>
      {dialog}
    </Page>
  )
}

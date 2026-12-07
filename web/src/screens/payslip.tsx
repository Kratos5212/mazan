import { useState } from 'preact/hooks'
import { CircleAlert, Check, Pencil, RefreshCw, SlidersHorizontal, Trash2, ThumbsUp } from 'lucide-preact'
import { t } from '../i18n'
import { deletePayslip, getData, saveJob, savePayslip, setSettings, useData } from '../store'
import { analyzeEach } from '../ai'
import { getPayslipFile } from '../files'
import { pickRescanned, savedSlipChanges, type Change } from '../importLogic'
import { CHANGE_LABEL, jobFor, keepAwake, rawOf, showValue, toPayslipFields, FileError } from './importer'
import { aiErrorText } from './settings'
import { monthReport, payslipCheck } from '../report'
import { type CheckField, type CheckItem } from '../domain/check'
import { ymOf, ymMonth, ymYear } from '../domain/time'
import { money, monthName, num, parseNum, ltr } from '../format'
import { fieldLabel } from '../labels'
import { PAYSLIP_FIELDS, type Payslip } from '../model'
import { selectedMonth, toast } from '../ui-state'
import { Banner, Card, CheckBox, NumField, Page, Row, SaveBar, Select, Sheet, TopBar, back, nav, replace, useConfirm } from '../ui/kit'

const FIELD_LABEL: Record<(typeof PAYSLIP_FIELDS)[number], string> = {
  gross: 'gross', net: 'net_to_pay', advances: 'advances', incomeTax: 'income_tax', nationalInsurance: 'national_insurance', healthTax: 'health_tax',
  pensionEmployee: 'pension_employee', studyFund: 'study_fund_employee', hoursTotal: 'hours_total', hours100: 'hours_100',
  hours125: 'hours_125', hours150: 'hours_150', hours175: 'hours_175', hours200: 'hours_200', travel: 'travel', hourlyRate: 'hourly_rate',
  netSalary: 'net_salary', bonus: 'bonus', meals: 'meals', otherDeductions: 'other_deductions', employerPension: 'employer_pension',
  severance: 'severance', pensionableSalary: 'pensionable_salary', vacationBalance: 'vacation_balance', sickBalance: 'sick_balance',
}
const MONEY_FIELDS = new Set(['gross', 'netSalary', 'net', 'advances', 'meals', 'otherDeductions', 'bonus', 'incomeTax', 'nationalInsurance', 'healthTax', 'pensionEmployee', 'studyFund', 'employerPension', 'severance', 'pensionableSalary', 'travel', 'hourlyRate'])
const DAY_FIELDS = new Set(['vacationBalance', 'sickBalance'])
const ORDER = ['gross', 'netSalary', 'net', 'advances', 'meals', 'otherDeductions', 'bonus', 'incomeTax', 'nationalInsurance', 'healthTax', 'pensionEmployee', 'studyFund', 'employerPension', 'severance', 'pensionableSalary', 'travel', 'hourlyRate'] as const

export function PayslipEdit({ id }: { id: number | null }) {
  const d = useData()
  const existing = id ? d.payslips.find((p) => p.id === id) : undefined
  const month = selectedMonth.get()
  const jobs = d.jobs
  const [jobId, setJobId] = useState(existing?.jobId ?? (jobs.find((j) => j.id === d.settings.primaryJobId) ?? jobs[0])?.id ?? 0)
  const [ym, setYm] = useState(existing ? ymOf(existing.year, existing.month) : month)
  const [vals, setVals] = useState<Record<string, string>>(() => Object.fromEntries(PAYSLIP_FIELDS.map((f) => [f, existing?.[f] != null ? String(existing[f]) : ''])))
  const months: [number, string][] = Array.from({ length: 25 }, (_, i) => month - 18 + i).map((m) => [m, monthName(m)])

  const save = () => {
    const p: Payslip = {
      id: existing?.id ?? 0, jobId, year: ymYear(ym), month: ymMonth(ym), filePath: null, notes: existing?.notes ?? '', createdAt: existing?.createdAt ?? Date.now(), raw: existing?.raw ?? null,
      ...Object.fromEntries(PAYSLIP_FIELDS.map((f) => [f, vals[f].trim() ? parseNum(vals[f]) : null])),
    }
    const newId = savePayslip(p)
    replace('check-' + newId)
  }
  if (!jobs.length) return <Page sub><TopBar title={t('payslip')} /><Banner kind="warn">{t('need_job_first')}</Banner></Page>
  return (
    <Page sub>
      <TopBar title={t('payslip')} />
      <div class="form">
        <Select label={t('job')} value={jobId} options={jobs.map((j) => [j.id, j.name])} onValue={setJobId} />
        <Select label={t('date')} value={ym} options={months} onValue={setYm} />
        <div class="section-h">{t('amounts')}</div>
        <div class="pair">
          {ORDER.map((f) => <NumField label={t(FIELD_LABEL[f])} value={vals[f]} onValue={(v) => setVals({ ...vals, [f]: v })} prefix="₪" />)}
        </div>
        <div class="section-h">{t('hours')}</div>
        <div class="pair">
          {PAYSLIP_FIELDS.filter((f) => !MONEY_FIELDS.has(f) && !DAY_FIELDS.has(f)).map((f) => <NumField label={t(FIELD_LABEL[f])} value={vals[f]} onValue={(v) => setVals({ ...vals, [f]: v })} />)}
        </div>
        <div class="section-h">{t('balances_title')}</div>
        <div class="pair">
          {PAYSLIP_FIELDS.filter((f) => DAY_FIELDS.has(f)).map((f) => <NumField label={t(FIELD_LABEL[f])} value={vals[f]} onValue={(v) => setVals({ ...vals, [f]: v })} />)}
        </div>
      </div>
      <SaveBar><button class="btn wide" disabled={!jobId} onClick={save}>{t('save_and_check')}</button></SaveBar>
    </Page>
  )
}

const HINT: Partial<Record<CheckField, string>> = {
  GROSS: 'hint_gross', NET: 'hint_gross', NET_SALARY: 'hint_gross', BONUS: 'hint_bonus', MEALS: 'hint_meals',
  EMPLOYER_PENSION: 'hint_employer', SEVERANCE: 'hint_employer', INCOME_TAX: 'hint_tax', NATIONAL_INSURANCE: 'hint_bl', HEALTH_TAX: 'hint_bl',
  PENSION: 'hint_pension', TRAVEL: 'hint_travel', HOURLY_RATE: 'hint_rate', HOURS_TOTAL: 'hint_hours', HOURS_100: 'hint_hours',
  HOURS_125: 'hint_overtime', HOURS_150: 'hint_overtime', HOURS_175: 'hint_overtime', HOURS_200: 'hint_overtime',
}

export function PayslipCheck({ id }: { id: number }) {
  const d = useData()
  const p = d.payslips.find((x) => x.id === id)
  const [confirm, dialog] = useConfirm()
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState('')
  const [sheet, setSheet] = useState<Change[] | null>(null)
  if (!p) return <Page sub><TopBar title={t('payslip_check')} /></Page>
  const newest = !d.payslips.some((s) => s.jobId === p.jobId && ymOf(s.year, s.month) > ymOf(p.year, p.month))

  const updateSettings = () => {
    const ch = savedSlipChanges(getData(), p)
    if (!ch.length) toast(t('settings_up_to_date'))
    else setSheet(ch)
  }
  const rescan = async () => {
    setErr('')
    const file = await getPayslipFile(p)
    if (!file) { toast(t('rescan_upload_again')); nav('import'); return }
    setBusy(true)
    const release = await keepAwake()
    try {
      const s = getData().settings
      const ctx = { personName: s.displayName, jobNames: getData().jobs.filter((j) => !j.archived).map((j) => j.name) }
      const [o] = await analyzeEach(s.geminiKey, s.geminiModel, [file], ctx, () => {}, { fresh: true }, (f) => jobFor(f, s.geminiKey, ctx))
      if (o.error) throw o.error
      const q = pickRescanned(o.result?.payslips ?? [], p.year, p.month)
      if (!q) throw new FileError(t('found_nothing'))
      const cur = getData().payslips.find((x) => x.id === p.id) ?? p
      const updated = { ...cur, ...toPayslipFields(q), raw: rawOf(q) }
      savePayslip(updated)
      toast(t('rescanned'))
      const ch = savedSlipChanges(getData(), updated)
      if (ch.length) setSheet(ch)
    } catch (e) {
      setErr(e instanceof FileError ? e.message : aiErrorText(e))
    } finally { release(); setBusy(false) }
  }
  const job = d.jobs.find((j) => j.id === p.jobId)
  const month = ymOf(p.year, p.month)
  const res = monthReport(d, month, Date.now()).results.get(p.jobId)
  const items = res ? payslipCheck(d, p, Date.now()) : []
  const against = items.filter((i) => i.status === 'AGAINST_YOU')
  const fmt = (i: CheckItem, v: number) => (FIELD_MONEY.has(i.field) ? money(v) : num(v, 2))
  return (
    <Page sub>
      <TopBar title={monthName(month)} actions={<>
        <button class="icon-btn" aria-label={t('edit')} onClick={() => nav('payslip-' + p.id)}><Pencil /></button>
        <button class="icon-btn" aria-label={t('delete')} onClick={() => confirm({ title: t('delete_payslip_q'), ok: t('delete'), danger: true, onOk: () => { deletePayslip(p.id); back() } })}><Trash2 /></button>
      </>} />
      <b style={{ fontSize: '18px', fontWeight: 500 }}>{t('payslip_check') + (job ? ' · ' + job.name : '')}</b>
      {!p.raw && <Banner>{t('old_payslip_banner')}</Banner>}
      <div class="btns">
        {newest && <button class="btn outline" disabled={busy} onClick={updateSettings}><SlidersHorizontal />{t('update_settings_from_slip')}</button>}
        <button class="btn outline" disabled={busy} onClick={rescan}>{busy ? <span class="spinner sm" /> : <RefreshCw />}{t('rescan')}</button>
      </div>
      {busy && <p class="small muted" style={{ margin: '0 4px' }}>{t('ai_keep_open')}</p>}
      {err && <Banner kind="err"><span style={{ whiteSpace: 'pre-line' }}>{err}</span></Banner>}
      {!res || !items.length ? <Banner>{t('check_no_data')}</Banner>
        : against.length ? <Banner kind="warn" title={t('payslip_issues', against.length)}>{t('check_issues_text')}</Banner>
          : <Banner kind="ok" title={t('check_all_good_title')}>{t('check_all_good')}</Banner>}
      {items.length > 0 && (
        <Card>
          <table class="check-t">
            <thead><tr><th style={{ textAlign: 'start' }} /><th>{t('expected')}</th><th>{t('on_payslip')}</th></tr></thead>
            <tbody>
              {items.map((i) => (
                <tr>
                  <td>
                    <span style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
                      <span class={'st ' + (i.status === 'OK' ? 'ok' : i.status === 'AGAINST_YOU' ? 'bad' : 'good')}>
                        {i.status === 'OK' ? <Check /> : i.status === 'AGAINST_YOU' ? <CircleAlert /> : <ThumbsUp />}
                      </span>{fieldLabel(i.field)}
                    </span>
                  </td>
                  <td class="n">{fmt(i, i.expected)}</td>
                  <td class="n">{fmt(i, i.actual)}{i.status !== 'OK' && <div class="small" style={{ color: i.status === 'AGAINST_YOU' ? 'var(--err)' : 'var(--pos)' }}>{FIELD_MONEY.has(i.field) ? money(i.actual - i.expected) : ltr((i.actual - i.expected > 0 ? '+' : '') + num(i.actual - i.expected, 2))}</div>}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </Card>
      )}
      {(p.vacationBalance != null || p.sickBalance != null) && (
        <Card title={t('balances_title')}>
          {p.vacationBalance != null && <Row label={t('vacation_balance')} value={t('days_n', num(p.vacationBalance, 2))} />}
          {p.sickBalance != null && <Row label={t('sick_balance')} value={t('days_n', num(p.sickBalance, 2))} />}
        </Card>
      )}
      {items.some((i) => i.field === 'BONUS' && i.status === 'IN_YOUR_FAVOR') && <Banner>{t('hint_bonus')}</Banner>}
      {[...new Set(against.map((i) => HINT[i.field]).filter(Boolean))].map((h) => <Banner>{t(h!)}</Banner>)}
      <p class="small muted" style={{ margin: '4px' }}>{t('check_disclaimer')}</p>
      {dialog}
      {sheet && <ChangesSheet changes={sheet} jobId={p.jobId} onClose={() => setSheet(null)} />}
    </Page>
  )
}

/** The settings a saved payslip would change, each with a checkbox (like the importer review). */
function ChangesSheet({ changes, jobId, onClose }: { changes: Change[]; jobId: number; onClose: () => void }) {
  const [off, setOff] = useState<Set<string>>(() => new Set())
  const job = getData().jobs.find((j) => j.id === jobId)
  const on = changes.filter((c) => !off.has(c.key))
  const apply = () => {
    const cur = getData()
    let j = cur.jobs.find((x) => x.id === jobId)
    let st = cur.settings
    if (!j) { onClose(); return }
    for (const c of on) [j, st] = c.apply(j, st)
    saveJob(j)
    setSettings(() => st)
    toast(t('auto_updated', on.length))
    onClose()
  }
  return (
    <Sheet onClose={onClose}>
      <h2>{t('update_settings_from_slip')}</h2>
      <div class="list">
        {changes.map((c) => {
          const checked = !off.has(c.key)
          const toggle = () => { const n = new Set(off); if (checked) n.add(c.key); else n.delete(c.key); setOff(n) }
          const label = c.key === 'monthlySalary' && job?.payType === 'GLOBAL' ? t('base_salary') : t(CHANGE_LABEL[c.key])
          return (
            <div class="item" onClick={toggle}>
              <CheckBox on={checked} label={label} onToggle={toggle} />
              <span class="main"><span class="t">{label}</span><span class="s num">{ltr(showValue(c.from) + ' → ' + showValue(c.to))}</span></span>
            </div>
          )
        })}
      </div>
      <div class="btns" style={{ justifyContent: 'flex-end' }}>
        <button class="btn text" onClick={onClose}>{t('cancel')}</button>
        <button class="btn" disabled={!on.length} onClick={apply}>{t('apply_n', on.length)}</button>
      </div>
    </Sheet>
  )
}
const FIELD_MONEY = new Set<CheckField>(['GROSS', 'NET_SALARY', 'NET', 'EMPLOYER_PENSION', 'SEVERANCE', 'BONUS', 'MEALS', 'INCOME_TAX', 'NATIONAL_INSURANCE', 'HEALTH_TAX', 'PENSION', 'STUDY_FUND', 'TRAVEL', 'HOURLY_RATE'])

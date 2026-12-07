import { useState } from 'preact/hooks'
import { ChevronDown, ChevronUp, Plus, ScanText } from 'lucide-preact'
import { t } from '../i18n'
import { deleteAdvance, saveAdvance, useData, useTicker } from '../store'
import { monthReport, payslipCheck, type AdvanceInfo, type VoluntaryInfo } from '../report'
import { byPercent, deductionsOf, type JobMonthResult } from '../domain/engine'
import { isoDay, parseIsoDay, today as todayFn, ymFirstDay, ymLastDay, ymMonth, ymOfDay, ymYear } from '../domain/time'
import { dayShort, hm, ltr, money, monthName, num, numText, parseNum } from '../format'
import { fieldLabel } from '../labels'
import { selectedMonth } from '../ui-state'
import { Banner, Card, Field, MonthNav, NumField, Page, Row, Sheet, jobColor, nav } from '../ui/kit'
import type { Advance, Data, Job, Payslip } from '../model'
import type { LawParams } from '../domain/law'

export function Pay() {
  const d = useData()
  const [month, setMonth] = selectedMonth.use()
  const running = d.shifts.some((s) => s.endMillis === null)
  const now = useTicker(60_000, running)
  const r = monthReport(d, month, now)
  const c = r.combined
  const res = [...r.results.values()]
  const deductions = res.reduce((a, x) => a + deductionsOf(x), 0)
  const slips = d.payslips.filter((p) => p.year === ymYear(month) && p.month === ymMonth(month))
  const vol = [...r.voluntary.values()]
  const meals = vol.reduce((a, v) => a + v.meals, 0), other = vol.reduce((a, v) => a + v.other, 0)

  return (
    <Page>
      <div class="head">
        <h1>{t('tab_pay')}</h1>
        <button class="icon-btn" aria-label={t('scan_payslip')} onClick={() => nav('import')}><ScanText /></button>
      </div>
      <MonthNav value={month} onChange={setMonth} />
      {!res.length ? <Card><div class="muted">{t('no_pay_data')}</div></Card> : (
        <Card>
          <div class="label">{t('net_estimate')}</div>
          <div class="big money" style={{ fontSize: 'clamp(40px, 12vw, 56px)' }}>{money(c.net)}</div>
          <Row label={t('gross')} value={money(c.gross)} />
          <Row label={t('deductions')} value={money(-deductions)} />
          {r.advancesTotal > 0 && <Row label={t('advances')} value={money(-r.advancesTotal)} />}
          {meals > 0 && <Row label={t('meals')} value={money(-meals)} />}
          {other > 0 && <Row label={t('other_deductions')} value={money(-other)} />}
          {r.advancesTotal + r.voluntaryTotal > 0 && <Row label={t('net_to_pay')} value={money(c.net - r.advancesTotal - r.voluntaryTotal)} strong />}
          {c.tips > 0 && <Row label={t('tips_cash')} value={money(c.tips)} />}
        </Card>
      )}
      {res.length > 1 && c.taxOverpaid > 50 && <Banner title={t('insight_tax_title')}>{t('insight_tax_overpaid', money(c.taxOverpaid))}</Banner>}
      {res.map((x) => { const job = d.jobs.find((j) => j.id === x.jobId); return job && <JobCard job={job} res={x} law={r.law} month={month} adv={r.advances.get(job.id) ?? null} vol={r.voluntary.get(job.id) ?? null} slipBonus={r.payslipBonus.has(job.id)} /> })}
      {slips.some((p) => r.results.has(p.jobId)) && <EstVsSlipCard d={d} slips={slips.filter((p) => r.results.has(p.jobId))} />}
      <PayslipsCard d={d} slips={slips} month={month} results={r.results} advances={r.advances} />
      <p class="small muted" style={{ margin: '4px 4px' }}>{t('disclaimer')}</p>
    </Page>
  )
}

function JobCard({ job, res, law, month, adv, vol, slipBonus }: { job: Job; res: JobMonthResult; law: LawParams; month: number; adv: AdvanceInfo | null; vol: VoluntaryInfo | null; slipBonus: boolean }) {
  const [open, setOpen] = useState(false)
  const d = useData()
  const advances = d.advances.filter((a) => a.jobId === job.id && ymOfDay(a.epochDay) === month).sort((a, b) => a.epochDay - b.epochDay)
  const advTotal = adv?.amount ?? 0
  const offNet = advTotal + (vol ? vol.meals + vol.other : 0)
  const [editAdv, setEditAdv] = useState<Advance | null>(null)
  const pct = byPercent(res.grid)
  return (
    <Card>
      <div class="row" style={{ cursor: 'pointer' }} onClick={() => setOpen(!open)} role="button" aria-expanded={open}>
        <span style={{ display: 'flex', alignItems: 'center', gap: '12px' }}>
          <i class="dot" style={{ background: jobColor(job.colorIndex), width: '12px', height: '12px' }} />
          <span style={{ display: 'flex', flexDirection: 'column' }}>
            <b style={{ fontSize: '18px' }}>{job.name}</b>
            <span class="muted small">{t('days_hours', res.workDays, hm(res.workedMinutes))}</span>
          </span>
        </span>
        <span style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
          <span style={{ display: 'flex', flexDirection: 'column', alignItems: 'flex-end' }}>
            <b class="money" style={{ fontSize: '18px' }}>{money(res.net)}</b><span class="muted small">{t('net')}</span>
          </span>
          {open ? <ChevronUp /> : <ChevronDown />}
        </span>
      </div>
      {res.belowMinimumWage && <Banner kind="warn">{t('below_min_wage')}</Banner>}
      {open && (
        <>
          <div class="divider" />
          <div class="label">{t('earnings')}</div>
          <Row label={job.payType === 'HOURLY' ? t('regular_hours_pay') : t('base_salary')} value={money(res.regularPay)} />
          {res.restPremium > 0 && <Row label={t('rest_premium')} value={money(res.restPremium)} />}
          {res.overtimePay > 0 && <Row label={t('overtime_pay')} value={money(res.overtimePay)} />}
          {res.nightPay > 0 && <Row label={t('night_bonus')} value={money(res.nightPay)} />}
          {res.leavePay > 0 && <Row label={t('paid_leave')} value={money(res.leavePay)} />}
          {res.sickDeduction > 0 && <Row label={t('sick_deduction')} value={money(-res.sickDeduction)} />}
          {res.bonuses > 0 && <Row label={t('bonuses') + (slipBonus ? ' · ' + t('adv_from_payslip') : '')} value={money(res.bonuses)} />}
          {res.travel > 0 && <Row label={t('travel')} value={money(res.travel)} />}
          <Row label={t('gross')} value={money(res.gross)} strong />
          <div class="divider" />
          <div class="label">{t('deductions')}</div>
          <Row label={t('income_tax')} value={money(-res.incomeTax)} />
          <Row label={t('national_insurance')} value={money(-res.nationalInsurance)} />
          <Row label={t('health_tax')} value={money(-res.healthTax)} />
          {res.pensionEmployee > 0 && <Row label={t('pension_employee')} value={money(-res.pensionEmployee)} />}
          {res.studyFundEmployee > 0 && <Row label={t('study_fund_employee')} value={money(-res.studyFundEmployee)} />}
          <Row label={t('net_salary')} value={money(res.net)} strong color={offNet ? undefined : 'var(--pri)'} />
          {advances.map((a) => (
            <div class="row" style={{ cursor: 'pointer', opacity: adv?.source === 'PAYSLIP' ? 0.6 : 1 }} onClick={() => setEditAdv(a)}><span>{t('advance')} · {dayShort(a.epochDay)}{a.note ? ' · ' + a.note : ''}</span><span class="v">{money(-a.amount)}</span></div>
          ))}
          {adv && adv.source !== 'MANUAL' && <Row label={t('advances') + ' · ' + t(adv.source === 'PAYSLIP' ? 'adv_from_payslip' : 'adv_fixed')} value={money(-adv.amount)} />}
          {adv?.source === 'PAYSLIP' && adv.recorded > 0 && Math.abs(adv.recorded - adv.amount) > 1 && <div class="small muted">{t('adv_recorded_differs', money(adv.recorded), money(adv.amount))}</div>}
          {vol && vol.meals > 0 && <Row label={t('meals') + ' · ' + t(vol.mealsSource === 'PAYSLIP' ? 'adv_from_payslip' : 'meals_estimate')} value={money(-vol.meals)} />}
          {vol && vol.other > 0 && <Row label={t('other_deductions')} value={money(-vol.other)} />}
          {offNet > 0 && <Row label={t('net_to_pay')} value={money(res.net - offNet)} strong color="var(--pri)" />}
          <button class="btn text" style={{ alignSelf: 'flex-start', paddingInline: 0 }} onClick={() => setEditAdv({ id: 0, jobId: job.id, epochDay: Math.min(todayFn(), ymLastDay(month)) < ymFirstDay(month) ? ymFirstDay(month) : Math.min(todayFn(), ymLastDay(month)), amount: 0, note: '' })}><Plus />{t('add_advance')}</button>
          {res.workedMinutes > 0 && <>
            <div class="divider" />
            <div class="label">{t('hours_by_rate')}</div>
            {Object.entries(pct).filter(([, m]) => m > 0).map(([p, m]) => <Row label={`${p}%`} value={hm(m)} />)}
          </>}
          {job.payType === 'GLOBAL' && <Row label={t('actual_ot')} value={`${num(res.actualOvertimeHours, 1)} / ${num(job.globalOvertimeHours, 1)}`} />}
          {job.pensionEnabled && <>
            <div class="divider" />
            <Row label={t('employer_contrib')} value={money(res.employerPension + res.employerSeverance)} />
            <div class="small muted">{t('employer_contrib_sub', num(law.employerPensionPct), num(law.employerSeverancePct))}</div>
          </>}
          <button class="btn text" style={{ alignSelf: 'flex-start' }} onClick={() => nav('job-' + job.id)}>{t('edit_job')}</button>
        </>
      )}
      {editAdv && <AdvanceSheet advance={editAdv} onClose={() => setEditAdv(null)} />}
    </Card>
  )
}

function PayslipsCard({ d, slips, month, results, advances }: { d: Data; slips: Payslip[]; month: number; results: Map<number, JobMonthResult>; advances: Map<number, AdvanceInfo> }) {
  return (
    <Card title={t('payslips')}>
      {!slips.length && <div class="muted">{t('payslips_hint')}</div>}
      <div class="list">
        {slips.map((p) => {
          const job = d.jobs.find((j) => j.id === p.jobId)
          const res = results.get(p.jobId)
          const issues = res ? payslipCheck(d, p, Date.now()).filter((i) => i.status === 'AGAINST_YOU').length : 0
          return (
            <button class="item" onClick={() => nav('check-' + p.id)}>
              <i class="dot" style={{ background: jobColor(job?.colorIndex ?? 0) }} />
              <span class="main"><span class="t">{job?.name ?? '—'}</span><span class="s">{monthName(month)}</span></span>
              <span class={'pill-s ' + (issues ? 'err' : '')}>{issues ? t('payslip_issues', issues) : t('payslip_ok')}</span>
            </button>
          )
        })}
      </div>
      <div class="btns">
        <button class="btn outline" onClick={() => nav('import')}><ScanText />{t('scan_payslip')}</button>
        <button class="btn outline" onClick={() => nav('payslip-new')}><Plus />{t('enter_manually')}</button>
      </div>
    </Card>
  )
}

function AdvanceSheet({ advance, onClose }: { advance: Advance; onClose: () => void }) {
  const [amount, setAmount] = useState(numText(advance.amount))
  const [date, setDate] = useState(isoDay(advance.epochDay))
  const [note, setNote] = useState(advance.note)
  const amt = parseNum(amount)
  const day = parseIsoDay(date)
  return (
    <Sheet onClose={onClose}>
      <h2>{advance.id ? t('advance') : t('add_advance')}</h2>
      <p class="small">{t('advance_hint')}</p>
      <NumField label={t('amount')} value={amount} onValue={setAmount} prefix="₪" />
      <Field label={t('date')} type="date" value={date} onValue={setDate} />
      <Field label={t('note')} value={note} onValue={setNote} />
      <div class="btns" style={{ justifyContent: 'flex-end' }}>
        {advance.id > 0 && <button class="btn danger" style={{ marginInlineEnd: 'auto' }} onClick={() => { deleteAdvance(advance.id); onClose() }}>{t('delete')}</button>}
        <button class="btn text" onClick={onClose}>{t('cancel')}</button>
        <button class="btn" disabled={!amt || amt <= 0 || day === null} onClick={() => { saveAdvance({ ...advance, amount: amt!, epochDay: day!, note: note.trim() }); onClose() }}>{t('save')}</button>
      </div>
    </Sheet>
  )
}

/** The app's numbers next to the payslip's, for the month's payslips. */
function EstVsSlipCard({ d, slips }: { d: Data; slips: Payslip[] }) {
  return (
    <Card title={t('est_vs_slip')}>
      {slips.map((p) => {
        const job = d.jobs.find((j) => j.id === p.jobId)
        const items = payslipCheck(d, p, Date.now()).filter((i) => i.field === 'GROSS' || i.field === 'NET_SALARY' || i.field === 'NET')
        return (
          <>
            {slips.length > 1 && <div class="sub-head">{job?.name ?? '—'}</div>}
            <table class="check-t">
              <thead><tr><th style={{ textAlign: 'start' }} /><th>{t('app_estimate')}</th><th>{t('on_payslip')}</th></tr></thead>
              <tbody>
                {items.map((i) => {
                  const diff = i.actual - i.expected
                  return (
                    <tr>
                      <td>{fieldLabel(i.field)}</td>
                      <td class="n">{money(i.expected)}</td>
                      <td class="n">{money(i.actual)}{i.status !== 'OK' && <div class="small" style={{ color: i.status === 'AGAINST_YOU' ? 'var(--err)' : 'var(--pos)' }}>{ltr((diff > 0 ? '+' : '') + money(diff))}</div>}</td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
            <button class="btn text" style={{ alignSelf: 'flex-start', paddingInline: 0 }} onClick={() => nav('check-' + p.id)}>{t('full_check')}</button>
          </>
        )
      })}
    </Card>
  )
}

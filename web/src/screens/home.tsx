import { useState } from 'preact/hooks'
import { Play, Plus, ScanText, Settings as Gear, Square, Smartphone } from 'lucide-preact'
import { t } from '../i18n'
import { clockIn, clockOut, setPaid, useData, useTicker } from '../store'
import { chequesLeft, dueItems, monthReport, paycheck, paydayFor, salaryArriving, type DueItem } from '../report'
import { gridOvertime, gridRest } from '../domain/engine'
import { daysInMonth, dayOf, today as todayFn, ymOfDay, ymd, type Day } from '../domain/time'
import { dayShort, hm, ltr, money, monthName, num } from '../format'
import { holidayLabel } from '../labels'
import { Banner, Card, CheckBox, Page, Row, Stat, jobColor, nav, navTab } from '../ui/kit'
import { selectedMonth } from '../ui-state'
import type { Data, Job } from '../model'
import { isStandalone } from '../platform'
import { missingDays, monthDays } from '../workdays'

export function Home() {
  const d = useData()
  const running = d.shifts.filter((s) => s.endMillis === null)
  const now = useTicker(running.length ? 1000 : 60_000)
  const today = todayFn()
  const month = ymOfDay(today)
  const r = monthReport(d, month, now)
  const s = d.settings
  const allDues = dueItems(d, today - 31, today + 45, today)
  const upcoming = allDues.filter((x) => x.date >= today - 3 && x.date <= today + 14 && (!x.paid || x.date >= today) && !x.payment.isIncome).slice(0, 6)
  const monthDues = allDues.filter((x) => ymOfDay(x.date) === month)

  return (
    <Page>
      <div class="head">
        <div style={{ flex: 1 }}>
          <h1>{s.displayName ? t('hello_name', s.displayName) : t('hello')}</h1>
          <div class="sub">{dayShort(today)}</div>
        </div>
        <button class="icon-btn" aria-label={t('smart_import')} onClick={() => nav('import')}><ScanText /></button>
        <button class="icon-btn" aria-label={t('settings')} onClick={() => nav('prefs')}><Gear /></button>
      </div>

      {!isStandalone() && <InstallHint />}
      <ClockCard d={d} now={now} report={r} />
      <PaycheckCard d={d} month={month - 1} today={today} now={now} />
      <MonthCard r={r} />
      <CashflowCard dues={monthDues} salary={salaryArriving(d, month, now)} lastMonth={month - 1} />
      <Card title={t('upcoming_payments')} action={<button class="link" onClick={() => navTab('payments')}>{t('see_all')}</button>}>
        {upcoming.length === 0 && <div class="muted">{t('no_upcoming')}</div>}
        <div class="list">{upcoming.map((it) => <DueRow item={it} today={today} />)}</div>
      </Card>
      <Insights d={d} r={r} today={today} />
    </Page>
  )
}

function InstallHint() {
  const [hidden, setHidden] = useState(() => { try { return localStorage.getItem('mazan.installHint') === '0' } catch { return false } })
  if (hidden) return null
  return (
    <Banner kind="info" title={t('install_banner')} action={
      <div class="btns">
        <button class="btn tonal" onClick={() => nav('install')}><Smartphone />{t('install_short')}</button>
        <button class="btn text" onClick={() => { setHidden(true); try { localStorage.setItem('mazan.installHint', '0') } catch { /* */ } }}>{t('later')}</button>
      </div>
    }>{t('install_why')}</Banner>
  )
}

function ClockCard({ d, now, report }: { d: Data; now: number; report: ReturnType<typeof monthReport> }) {
  const jobs = d.jobs.filter((j) => !j.archived)
  const running = d.shifts.filter((s) => s.endMillis === null)
  const idle = jobs.filter((j) => !running.some((s) => s.jobId === j.id))
  const [sel, setSel] = useState<number>(d.settings.primaryJobId)
  if (!jobs.length) {
    return (
      <Card title={t('no_jobs_title')}>
        <div>{t('no_jobs_body')}</div>
        <div class="btns"><button class="btn" onClick={() => nav('job-new')}><Plus />{t('add_job')}</button></div>
      </Card>
    )
  }
  const selected = idle.find((j) => j.id === sel) ?? idle[0]
  return (
    <Card class={running.length ? 'tint' : ''}>
      {running.map((sh) => {
        const job = d.jobs.find((j) => j.id === sh.jobId)
        const sec = Math.max(0, Math.floor((now - sh.startMillis) / 1000))
        const res = report.shiftResults.get(sh.id)
        return (
          <div style={{ display: 'flex', flexDirection: 'column', gap: '4px', marginBottom: '8px' }}>
            <div class="row">
              <span style={{ display: 'flex', alignItems: 'center', gap: '8px', fontWeight: 500 }}>
                <i class="dot" style={{ background: jobColor(job?.colorIndex ?? 0) }} />{t('on_shift_at', job?.name ?? '')}
              </span>
              {res && job?.payType === 'HOURLY' && <span class="v money">{money(res.pay)}</span>}
            </div>
            <div class="clock" dir="ltr" style={{ textAlign: 'start' }}>{`${Math.floor(sec / 3600)}:${String(Math.floor(sec % 3600 / 60)).padStart(2, '0')}:${String(sec % 60).padStart(2, '0')}`}</div>
            {res && gridOvertime(res.grid) > 0 && <div class="small amber-t">{t('in_overtime')}</div>}
            {res && gridRest(res.grid) > 0 && <div class="small amber-t">{t('in_rest_rate')}</div>}
            <div class="btns">
              <button class="btn" onClick={() => clockOut(sh.id)}><Square />{t('end_shift')}</button>
              <button class="btn text" onClick={() => nav('shift-' + sh.id)}>{t('edit')}</button>
            </div>
          </div>
        )
      })}
      {selected && (
        <>
          {!running.length && <div style={{ fontSize: '18px', fontWeight: 500 }}>{t('ready_to_work')}</div>}
          {idle.length > 1 && (
            <div class="chips scroll">
              {idle.map((j) => (
                <button class={'chip' + (j.id === selected.id ? ' on' : '')} onClick={() => setSel(j.id)}>
                  <i class="dot" style={{ background: jobColor(j.colorIndex) }} />{j.name}
                </button>
              ))}
            </div>
          )}
          <div class="btns">
            <button class="btn tonal" onClick={() => clockIn(selected.id)}><Play />
              {idle.length > 1 || running.length ? t('start_shift_at', selected.name) : t('start_shift')}
            </button>
            <button class="btn text" onClick={() => nav('shift-new-j' + selected.id)}>{t('add_manually')}</button>
          </div>
        </>
      )}
    </Card>
  )
}

function MonthCard({ r }: { r: ReturnType<typeof monthReport> }) {
  const res = [...r.results.values()]
  const minutes = res.reduce((a, x) => a + x.workedMinutes, 0)
  const shifts = res.reduce((a, x) => a + x.shifts.filter((s) => s.kind === 'WORK').length, 0)
  const ot = res.reduce((a, x) => a + gridOvertime(x.grid), 0)
  return (
    <Card title={t('this_month')} onClick={() => navTab('pay')}>
      <div class="label">{t('net_estimate')}</div>
      <div class="big money">{money(r.combined.net)}</div>
      <div class="muted small">{t('gross_x', money(r.combined.gross))}</div>
      <div class="stats" style={{ marginTop: '8px' }}>
        <Stat label={t('hours')} value={hm(minutes)} />
        <Stat label={t('shifts')} value={shifts} />
        <Stat label={t('overtime')} value={hm(ot)} />
      </div>
      {r.advancesTotal + r.voluntaryTotal > 0 && <Row label={t('net_to_pay')} value={money(r.combined.net - r.advancesTotal - r.voluntaryTotal)} />}
      {r.combined.tips > 0 && <Row label={t('tips')} value={money(r.combined.tips)} />}
    </Card>
  )
}

/** Last month's salary: an estimate until its payslip is uploaded, then the payslip next to the estimate. */
function PaycheckCard({ d, month, today, now }: { d: Data; month: number; today: Day; now: number }) {
  const pc = paycheck(d, month, now)
  if (!pc.lines.length) return null
  const main = pc.lines.map((l) => d.jobs.find((j) => j.id === l.jobId)).find((j) => j?.id === d.settings.primaryJobId) ?? d.jobs.find((j) => j.id === pc.lines[0].jobId)
  const pay = main ? paydayFor(main, month) : null
  const diff = pc.actualTotal - pc.estimateTotal
  const open = () => {
    const slips = pc.lines.filter((l) => l.slipId !== null)
    if (pc.complete && slips.length === 1) nav('check-' + slips[0].slipId)
    else { selectedMonth.set(month); navTab('pay') }
  }
  return (
    <Card title={t('paycheck_title', monthName(month))} onClick={open}>
      {pay !== null && <div class="muted small" style={{ marginTop: '-6px' }}>{pay > today ? t('paycheck_on', dayShort(pay)) : t('paycheck_was', dayShort(pay))}</div>}
      <div class="label">{pc.complete ? t('paycheck_actual') : t('paycheck_estimate')}</div>
      <div class="big money">{money(pc.actualTotal)}</div>
      {pc.lines.length > 1 && pc.lines.map((l) => {
        const job = d.jobs.find((j) => j.id === l.jobId)
        return <Row label={<span style={{ display: 'flex', alignItems: 'center', gap: '8px' }}><i class="dot" style={{ background: jobColor(job?.colorIndex ?? 0) }} />{job?.name ?? '—'} · <span class="muted">{t(l.actual !== null ? 'from_payslip_short' : 'estimate_short')}</span></span>} value={money(l.actual ?? l.estimate)} />
      })}
      {pc.complete ? <>
        <Row label={t('app_estimate')} value={money(pc.estimateTotal)} />
        <Row label={t('difference')} value={<span style={{ color: Math.abs(diff) <= 10 ? undefined : diff > 0 ? 'var(--pos)' : 'var(--err)' }}>{ltr((diff > 0 ? '+' : '') + money(diff))}</span>} />
        <div style={{ marginTop: '6px' }}><span class={'pill-s ' + (pc.issues ? 'err' : '')}>{pc.issues ? t('payslip_issues', pc.issues) : t('payslip_ok')}</span></div>
      </> : <>
        <div class="muted small" style={{ marginTop: '4px' }}>{t('waiting_payslip')}</div>
        <div class="btns" style={{ marginTop: '6px' }}><button class="btn outline" onClick={(e) => { e.stopPropagation(); nav('import') }}><ScanText />{t('scan_payslip')}</button></div>
      </>}
    </Card>
  )
}

function CashflowCard({ dues, salary, lastMonth }: { dues: DueItem[]; salary: { fromLastMonth: number; fromThisMonth: number }; lastMonth: number }) {
  const bills = dues.filter((x) => !x.payment.isIncome)
  const otherIncome = dues.filter((x) => x.payment.isIncome).reduce((a, x) => a + x.amount, 0)
  if (!bills.length && !otherIncome) return null
  const total = bills.reduce((a, x) => a + x.amount, 0)
  const paid = bills.filter((x) => x.paid).reduce((a, x) => a + x.amount, 0)
  const income = salary.fromLastMonth + salary.fromThisMonth + otherIncome
  const left = income - total
  return (
    <Card title={t('cashflow_month')}>
      {salary.fromLastMonth > 0 && <Row label={t('salary_of', monthName(lastMonth))} value={money(salary.fromLastMonth)} />}
      <Row label={t('expected_income')} value={money(income)} />
      <Row label={t('bills_and_dues')} value={money(-total)} />
      <Row label={t('left_after_bills')} value={money(left)} strong color={left < 0 ? 'var(--err)' : 'var(--pri)'} />
      {total > 0 && <>
        <div class="progress" style={{ marginTop: '6px' }}><i style={{ width: `${Math.min(100, paid / total * 100)}%` }} /></div>
        <div class="muted small">{t('paid_of', money(paid), money(total))}</div>
      </>}
    </Card>
  )
}

export function DueRow({ item, today, showDate }: { item: DueItem; today: Day; showDate?: boolean }) {
  const days = item.date - today
  const when = showDate ? dayShort(item.date)
    : days < 0 ? t('overdue') : days === 0 ? t('today') : days === 1 ? t('tomorrow') : dayShort(item.date)
  const overdue = days < 0 && !item.paid
  const chq = item.cheque ? t('cheque_no', ltr(item.cheque)) : item.cheque === '' ? t('method_cheque') : ''
  const sub = [when, item.payment.autoPay ? t('auto_pay_short') : '', chq, showDate && overdue ? t('overdue') : ''].filter(Boolean).join(' · ')
  return (
    <div class="item" role="button" tabIndex={0} onClick={() => nav('payment-' + item.payment.id)}>
      <CheckBox on={item.paid} label={t('paid')} onToggle={() => setPaid(item.payment, item.date, !item.paid, item.auto)} />
      <div class="main">
        <span class="t" style={{ fontWeight: item.paid ? 400 : 500 }}>{item.payment.title}</span>
        <span class="s" style={overdue ? { color: 'var(--err)' } : undefined}>{sub}{item.needsCheque && !item.paid && <> · <span style={{ color: 'var(--warn, var(--err))' }}>{t('cheque_missing')}</span></>}</span>
      </div>
      <span class="end money" style={{ color: item.paid ? 'var(--ink2)' : undefined }}>{(item.payment.isIncome ? '+' : '') + money(item.amount)}</span>
    </div>
  )
}

function Insights({ d, r, today }: { d: Data; r: ReturnType<typeof monthReport>; today: Day }) {
  const items: preact.ComponentChildren[] = []
  // Workdays with no hours: this month, and last month early in the month (before its payslip).
  for (const m of ymd(today).d <= 12 ? [r.month - 1, r.month] : [r.month]) {
    const n = missingDays(monthDays(d, m === r.month ? r : monthReport(d, m, Date.now()), 0, today)).length
    if (n) items.push(<Banner kind="warn" action={<button class="btn text" style={{ paddingInline: 0 }} onClick={() => { selectedMonth.set(m); navTab('shifts') }}>{t('fill_in')}</button>}>{t('insight_missing', n, monthName(m))}</Banner>)
  }
  for (const res of r.results.values()) {
    const job = d.jobs.find((j) => j.id === res.jobId)
    if (!job) continue
    if (res.belowMinimumWage) items.push(<Banner kind="warn">{t('insight_min_wage', job.name, money(r.law.minimumWageHourly, true))}</Banner>)
    if (job.payType === 'GLOBAL' && job.globalOvertimeHours > 0 && res.actualOvertimeHours > job.globalOvertimeHours + 0.01) {
      items.push(<Banner kind="warn">{t('insight_global_ot', job.name, num(res.actualOvertimeHours, 1), num(job.globalOvertimeHours, 1), money(res.actualOvertimeValue), money(job.globalOvertimePay))}</Banner>)
    }
  }
  for (const p of d.payments) {
    const left = chequesLeft(p, today)
    if (left === null || left > 2) continue
    items.push(<Banner kind="warn" title={left === 0 ? t('cheques_out', p.title) : (left === 1 ? t('cheque_left_one', p.title) : t('cheques_left', left, p.title))}
      action={<button class="btn text" style={{ paddingInline: 0 }} onClick={() => nav('payment-' + p.id)}>{t('new_cheques')}</button>}>{t('cheques_left_body')}</Banner>)
  }
  if (r.results.size > 1 && r.combined.taxOverpaid > 50) items.push(<Banner title={t('insight_tax_title')}>{t('insight_tax_overpaid', money(r.combined.taxOverpaid))}</Banner>)
  const h = r.holidays.find((x) => x.date >= today)
  if (h) items.push(<Banner>{t('insight_holiday', holidayLabel(h.type), h.date - today)}</Banner>)
  const main = d.jobs.find((j) => j.id === d.settings.primaryJobId && !j.archived) ?? d.jobs.find((j) => !j.archived)
  const pd = main && payday(main, today)
  if (main && pd !== null && pd !== undefined) items.push(<Banner kind="ok">{pd === 0 ? t('payday_today', main.name) : t('payday_in', main.name, pd)}</Banner>)
  if (!items.length) return null
  return <Card title={t('insights')}><div style={{ display: 'flex', flexDirection: 'column', gap: '8px' }}>{items}</div></Card>
}

function payday(job: Job, today: Day): number | null {
  if (job.paydayOfMonth < 1 || job.paydayOfMonth > 31) return null
  const p = ymd(today)
  let next = dayOf(p.y, p.m, Math.min(job.paydayOfMonth, daysInMonth(p.y, p.m)))
  if (next < today) {
    const y = p.m === 12 ? p.y + 1 : p.y, m = p.m === 12 ? 1 : p.m + 1
    next = dayOf(y, m, Math.min(job.paydayOfMonth, daysInMonth(y, m)))
  }
  return next - today
}

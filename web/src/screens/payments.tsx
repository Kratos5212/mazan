import { CalendarPlus, Plus, Receipt, Shield } from 'lucide-preact'
import { t } from '../i18n'
import { useData } from '../store'
import { chequesLeft, dueItems } from '../report'
import { monthlyFactor, nextOnOrAfter, lastDue } from '../domain/recurrence'
import { today as todayFn, ymFirstDay, ymLastDay } from '../domain/time'
import { dayShort, money, dateMedium } from '../format'
import { catLabel, insLabel, recLabel } from '../labels'
import { paymentRule, type Payment } from '../model'
import { selectedMonth } from '../ui-state'
import { Card, Empty, Fab, MonthNav, Page, Row, Seg, Stat, nav } from '../ui/kit'
import { DueRow } from './home'
import { useState } from 'preact/hooks'
import { buildIcs } from '../ics'
import { shareOrDownload, isEmbedded } from '../platform'
import { toast } from '../ui-state'

type Tab = 'month' | 'all' | 'ins'
let lastTab: Tab = 'month'

export function Payments() {
  const d = useData()
  const [tab, setTabState] = useState<Tab>(lastTab)
  const setTab = (v: Tab) => { lastTab = v; setTabState(v) }
  const [month, setMonth] = selectedMonth.use()
  const today = todayFn()

  return (
    <Page>
      <div class="head"><h1>{t('tab_payments')}</h1>
        <button class="icon-btn" aria-label={t('calendar_export')} onClick={() => exportCalendar(d)}><CalendarPlus /></button>
      </div>
      <Seg value={tab} onValue={setTab} options={[['month', t('by_month')], ['all', t('all_payments')], ['ins', t('insurance')]]} />
      {tab === 'month' && <MonthTab month={month} setMonth={setMonth} today={today} />}
      {tab === 'all' && <AllTab payments={d.payments} today={today} />}
      {tab === 'ins' && <InsuranceTab payments={d.payments.filter((p) => p.category === 'INSURANCE')} today={today} />}
      <Fab label={tab === 'ins' ? t('add_policy') : t('add_payment')} icon={<Plus />} onClick={() => nav(tab === 'ins' ? 'policy-new' : 'payment-new')} />
    </Page>
  )
}

export async function exportCalendar(d: ReturnType<typeof useData>, only?: Payment) {
  if (isEmbedded()) { toast(t('not_available_here')); return }
  await shareOrDownload(only ? `mazan-${only.id}.ics` : 'mazan-reminders.ics', 'text/calendar', buildIcs(d, only))
}

function MonthTab({ month, setMonth, today }: { month: number; setMonth: (m: number) => void; today: number }) {
  const d = useData()
  const items = dueItems(d, ymFirstDay(month), ymLastDay(month), today)
  const bills = items.filter((i) => !i.payment.isIncome)
  const total = bills.reduce((a, x) => a + x.amount, 0)
  const paid = bills.filter((x) => x.paid).reduce((a, x) => a + x.amount, 0)
  return (
    <>
      <MonthNav value={month} onChange={setMonth} />
      <div class="stats">
        <Stat label={t('total_due')} value={money(total)} />
        <Stat label={t('paid')} value={money(paid)} />
        <Stat label={t('remaining')} value={money(total - paid)} />
      </div>
      {!items.length ? <Empty icon={<Receipt />} title={t('no_payments_title')} body={t('no_payments_body')} />
        : <Card><div class="list">{items.map((i) => <DueRow item={i} today={today} showDate />)}</div></Card>}
    </>
  )
}

function AllTab({ payments, today }: { payments: Payment[]; today: number }) {
  const active = payments.filter((p) => !p.archived).sort((a, b) => a.title.localeCompare(b.title))
  const archived = payments.filter((p) => p.archived)
  const monthly = active.filter((p) => !p.isIncome).reduce((a, p) => a + p.amount * monthlyFactor(paymentRule(p)), 0)
  if (!payments.length) return <Empty icon={<Receipt />} title={t('no_payments_title')} body={t('no_payments_body')} />
  const line = (p: Payment) => {
    const next = nextOnOrAfter(paymentRule(p), today)
    const sched = p.recurrence === 'INSTALLMENTS' ? t('installments_x', p.installments ?? 1)
      : p.recurrence === 'WEEKLY' && p.intervalCount > 1 ? t('every_n_weeks', p.intervalCount)
        : p.recurrence === 'EVERY_N_MONTHS' ? t('every_n_months', p.intervalCount)
          : p.recurrence === 'YEARLY' && p.intervalCount > 1 ? t('every_n_years', p.intervalCount) : recLabel(p.recurrence)
    const left = chequesLeft(p, today)
    const chq = p.method === 'CHEQUE' ? (left === 1 ? t('cheque_left_one', p.title) : left !== null ? t('cheques_left', left, p.title) : t('method_cheque')) : ''
    const sub = [catLabel(p.category), sched, chq, next !== null ? t('next_x', dayShort(next)) : t('ended')].filter(Boolean).join(' · ')
    return (
      <button class="item" onClick={() => nav('payment-' + p.id)}>
        <span class="main"><span class="t">{p.title}</span><span class="s">{sub}</span></span>
        <span class="end money">{(p.isIncome ? '+' : '') + money(p.amount)}</span>
      </button>
    )
  }
  return (
    <>
      <Card><Row label={t('fixed_monthly')} value={money(monthly)} strong /></Card>
      <Card><div class="list">{active.map(line)}</div></Card>
      {archived.length > 0 && <Card title={t('archived')}><div class="list">{archived.map(line)}</div></Card>}
    </>
  )
}

function InsuranceTab({ payments, today }: { payments: Payment[]; today: number }) {
  const active = payments.filter((p) => !p.archived)
  if (!active.length) return <Empty icon={<Shield />} title={t('no_policies_title')} body={t('no_policies_body')} />
  const yearly = active.reduce((a, p) => a + p.amount * monthlyFactor(paymentRule(p)) * 12, 0)
  return (
    <>
      <Card><Row label={t('per_year')} value={money(yearly)} strong /><Row label={t('per_month')} value={money(yearly / 12)} /></Card>
      {active.map((p) => {
        const renewIn = p.renewalEpochDay != null ? p.renewalEpochDay - today : null
        const ended = (lastDue(paymentRule(p)) ?? Infinity) < today
        return (
          <Card onClick={() => nav('payment-' + p.id)}>
            <div style={{ display: 'flex', gap: '12px', alignItems: 'flex-start' }}>
              <div class="feature"><div class="ic"><Shield /></div></div>
              <div style={{ flex: 1, display: 'flex', flexDirection: 'column', gap: '2px' }}>
                <b style={{ fontSize: '17px' }}>{p.title}</b>
                <span class="muted small">{[p.provider, p.insuranceType ? insLabel(p.insuranceType) : ''].filter(Boolean).join(' · ')}</span>
                {p.policyNumber && <span class="muted small">{t('policy_no_x', p.policyNumber)}</span>}
                {renewIn !== null && (
                  <span class="small" style={{ color: renewIn < 0 ? 'var(--err)' : renewIn <= 30 ? 'var(--amber)' : 'var(--ink2)' }}>
                    {renewIn < 0 ? t('expired') : t('renews_in', renewIn)} · {dateMedium(p.renewalEpochDay!)}
                  </span>
                )}
                {ended && <span class="small err-t">{t('ended')}</span>}
              </div>
              <span style={{ display: 'flex', flexDirection: 'column', alignItems: 'flex-end' }}>
                <b class="money">{money(p.amount)}</b><span class="muted small">{recLabel(p.recurrence)}</span>
              </span>
            </div>
          </Card>
        )
      })}
    </>
  )
}

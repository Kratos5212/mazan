import { useState } from 'preact/hooks'
import { CalendarPlus, Trash2 } from 'lucide-preact'
import { t } from '../i18n'
import { deletePayment, savePayment, useData } from '../store'
import { isoDay, parseIsoDay, today } from '../domain/time'
import type { Recurrence } from '../domain/recurrence'
import { money, numText, parseNum } from '../format'
import { INSURERS, catLabel, insLabel, methodLabel, recLabel } from '../labels'
import { CATEGORIES, INSURANCE_TYPES, PAY_METHODS, newPayment, type InsuranceType, type PayMethod, type Payment, type PaymentCategory } from '../model'
import { nextChequeBatch } from '../report'
import { Area, Field, NumField, Page, SaveBar, Select, Toggle, TopBar, back, useConfirm } from '../ui/kit'
import { toast } from '../ui-state'
import { exportCalendar } from './payments'

const RECS: Recurrence[] = ['MONTHLY', 'ONCE', 'WEEKLY', 'YEARLY', 'EVERY_N_MONTHS', 'INSTALLMENTS']

export function PaymentEdit({ id, policy }: { id: number | null; policy?: boolean }) {
  const d = useData()
  const existing = id ? d.payments.find((p) => p.id === id) : undefined
  const init = existing ?? newPayment(policy ? { category: 'INSURANCE', insuranceType: 'HEALTH' } : {})
  const [p, setP] = useState<Payment>(init)
  const [amount, setAmount] = useState(numText(init.amount))
  const [interval, setInterval] = useState(String(init.intervalCount || 1))
  const [inst, setInst] = useState(String(init.installments ?? 3))
  const [chqCount, setChqCount] = useState(init.chequeCount != null ? String(init.chequeCount) : '12')
  const [confirm, dialog] = useConfirm()
  const set = (o: Partial<Payment>) => setP({ ...p, ...o })
  const isIns = p.category === 'INSURANCE'
  const amt = parseNum(amount)
  const valid = p.title.trim() && amt !== null && amt >= 0

  const build = (): Payment => ({
    ...p, title: p.title.trim(), amount: amt ?? 0, isIncome: p.category === 'INCOME',
    intervalCount: Math.max(1, Math.round(parseNum(interval) ?? 1)),
    installments: p.recurrence === 'INSTALLMENTS' ? Math.max(1, Math.round(parseNum(inst) ?? 1)) : null,
    insuranceType: p.category === 'INSURANCE' ? p.insuranceType ?? 'OTHER' : null,
    chequeFirstNumber: p.method === 'CHEQUE' ? p.chequeFirstNumber.replace(/\D/g, '') : '',
    chequeCount: p.method === 'CHEQUE' ? Math.max(1, Math.round(parseNum(chqCount) ?? 1)) : null,
    chequeFromEpochDay: p.method === 'CHEQUE' ? p.chequeFromEpochDay ?? p.startEpochDay : null,
  })
  const save = () => { if (!valid) return; savePayment(build()); toast(t('saved')); back() }
  const askDelete = () => existing && confirm({ title: t('delete_payment_q'), text: t('delete_payment_text'), ok: t('delete'), danger: true, onOk: () => { deletePayment(existing.id); toast(t('deleted')); back() } })
  const intervalLabel = p.recurrence === 'WEEKLY' ? t('every_how_many_weeks') : p.recurrence === 'YEARLY' ? t('every_how_many_years') : t('every_how_many_months')
  const instTotal = p.recurrence === 'INSTALLMENTS' && amt ? amt * Math.max(1, parseNum(inst) ?? 1) : 0

  return (
    <Page sub>
      <TopBar title={existing ? t('edit_payment') : isIns ? t('add_policy') : t('add_payment')} actions={existing && <>
        <button class="icon-btn" aria-label={t('calendar_one')} onClick={() => exportCalendar(d, build())}><CalendarPlus /></button>
        <button class="icon-btn" aria-label={t('delete')} onClick={askDelete}><Trash2 /></button>
      </>} />
      <div class="form">
        <Field label={t('title')} value={p.title} onValue={(v) => set({ title: v })} hint={isIns ? t('policy_title_hint') : undefined} />
        <NumField label={t('amount')} value={amount} onValue={setAmount} prefix="₪" hint={instTotal ? t('installments_total', money(instTotal)) : undefined} />
        <Select<PaymentCategory> label={t('category')} value={p.category} options={CATEGORIES.map((c) => [c, catLabel(c)])} onValue={(v) => set({ category: v, insuranceType: v === 'INSURANCE' ? p.insuranceType ?? 'HEALTH' : null })} />
        {isIns && <>
          <div class="section-h">{t('policy_details')}</div>
          <Field label={t('insurance_company')} value={p.provider} onValue={(v) => set({ provider: v })} list="insurers" />
          <datalist id="insurers">{INSURERS.map((i) => <option value={i} />)}</datalist>
          <Select<InsuranceType> label={t('insurance_type')} value={p.insuranceType ?? 'OTHER'} options={INSURANCE_TYPES.map((i) => [i, insLabel(i)])} onValue={(v) => set({ insuranceType: v })} />
          <Field label={t('policy_number')} value={p.policyNumber} onValue={(v) => set({ policyNumber: v })} inputMode="numeric" />
          <Field label={t('renewal_date')} type="date" value={p.renewalEpochDay != null ? isoDay(p.renewalEpochDay) : ''} onValue={(v) => set({ renewalEpochDay: parseIsoDay(v) })} />
        </>}
        <div class="section-h">{t('schedule')}</div>
        <Select<Recurrence> label={t('repeats')} value={p.recurrence} options={RECS.map((r) => [r, recLabel(r)])} onValue={(v) => { set({ recurrence: v }); if (v === 'EVERY_N_MONTHS' && interval === '1') setInterval('2') }} />
        {(p.recurrence === 'WEEKLY' || p.recurrence === 'EVERY_N_MONTHS' || p.recurrence === 'YEARLY') && <NumField label={intervalLabel} value={interval} onValue={setInterval} decimal={false} />}
        {p.recurrence === 'INSTALLMENTS' && <NumField label={t('number_of_installments')} value={inst} onValue={setInst} decimal={false} />}
        <Field label={p.recurrence === 'ONCE' ? t('due_date') : t('first_due_date')} type="date" value={isoDay(p.startEpochDay)} onValue={(v) => set({ startEpochDay: parseIsoDay(v) ?? today() })} />
        {p.recurrence !== 'ONCE' && p.recurrence !== 'INSTALLMENTS' && <Field label={t('end_date_optional')} type="date" value={p.endEpochDay != null ? isoDay(p.endEpochDay) : ''} onValue={(v) => set({ endEpochDay: parseIsoDay(v) })} />}
        <Select<number> label={t('remind_me')} value={p.reminderDaysBefore} options={[[0, t('on_due_day')], [1, t('days_before', 1)], [2, t('days_before', 2)], [3, t('days_before', 3)], [7, t('days_before', 7)], [14, t('days_before', 14)]]} onValue={(v) => set({ reminderDaysBefore: v })} />
        {!p.isIncome && p.category !== 'INCOME' && <Select<PayMethod> label={t('pay_method')} value={p.method} options={PAY_METHODS.map((m) => [m, methodLabel(m)])}
          onValue={(v) => set({ method: v, autoPay: v === 'STANDING_ORDER' || v === 'CREDIT_CARD' ? true : v === 'CHEQUE' ? false : p.autoPay, chequeFromEpochDay: v === 'CHEQUE' ? p.chequeFromEpochDay ?? p.startEpochDay : p.chequeFromEpochDay })} />}
        {p.method === 'CHEQUE' && <>
          <div class="pair">
            <Field label={t('cheque_first_number')} value={p.chequeFirstNumber} inputMode="numeric" onValue={(v) => set({ chequeFirstNumber: v.replace(/\D/g, '') })} />
            <NumField label={t('cheque_count')} value={chqCount} onValue={setChqCount} decimal={false} />
          </div>
          <Field label={t('cheque_from')} type="date" value={isoDay(p.chequeFromEpochDay ?? p.startEpochDay)} onValue={(v) => set({ chequeFromEpochDay: parseIsoDay(v) })} />
          <div class="small muted">{t('cheque_hint')}</div>
          {existing && <button class="btn outline" onClick={() => {
            const nb = nextChequeBatch(build())
            set({ chequeFromEpochDay: nb.from, chequeFirstNumber: nb.firstNumber })
          }}>{t('new_cheques')}</button>}
        </>}
        {p.method !== 'CHEQUE' && <Toggle label={t('auto_pay')} sub={t('auto_pay_hint')} on={p.autoPay} onToggle={(v) => set({ autoPay: v })} />}
        <Area label={t('note')} value={p.note} onValue={(v) => set({ note: v })} rows={2} />
        {existing && <Toggle label={t('archive')} sub={t('archive_payment_hint')} on={p.archived} onToggle={(v) => set({ archived: v })} />}
        {existing && <button class="btn danger" onClick={askDelete}><Trash2 />{isIns ? t('delete_policy') : t('delete_payment')}</button>}
      </div>
      <SaveBar><button class="btn wide" disabled={!valid} onClick={save}>{t('save')}</button></SaveBar>
      {dialog}
    </Page>
  )
}

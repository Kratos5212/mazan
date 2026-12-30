import { useState } from 'preact/hooks'
import { Plus, Star, Trash2 } from 'lucide-preact'
import { t } from '../i18n'
import { deleteJob, saveJob, setSettings, useData } from '../store'
import { isoDay, parseIsoDay, today, ymYear, ymOfDay } from '../domain/time'
import { lawForYear } from '../domain/law'
import type { PayType, TaxMode, WorkWeek } from '../domain/engine'
import { money, num, numText, parseNum } from '../format'
import { FUNDS, payTypeLabel } from '../labels'
import { jobDaysOff, newJob, type Job } from '../model'
import { weekdayNames } from './workCalendar'
import { Banner, Card, Field, NumField, Page, SaveBar, Seg, Toggle, TopBar, back, jobColor, JOB_COLORS, nav, useConfirm, Fab, Empty } from '../ui/kit'
import { toast } from '../ui-state'
import { Briefcase } from 'lucide-preact'

export function Jobs() {
  const d = useData()
  const sorted = [...d.jobs].sort((a, b) => Number(a.archived) - Number(b.archived) || a.createdAt - b.createdAt)
  return (
    <Page sub>
      <TopBar title={t('my_jobs')} />
      {!sorted.length && <Empty icon={<Briefcase />} title={t('no_jobs_title')} body={t('no_jobs_body')} />}
      {sorted.map((j) => {
        const primary = d.settings.primaryJobId === j.id
        const rate = j.payType === 'HOURLY' ? t('per_hour_x', money(j.hourlyRate, true)) : t('per_month_x', money(j.monthlySalary))
        return (
          <Card onClick={() => nav('job-' + j.id)} class={j.archived ? 'soft' : ''}>
            <div style={{ display: 'flex', alignItems: 'center', gap: '12px' }}>
              <i class="dot" style={{ background: jobColor(j.colorIndex), width: '14px', height: '14px' }} />
              <div style={{ flex: 1, display: 'flex', flexDirection: 'column' }}>
                <b style={{ fontSize: '18px' }}>{j.name}</b>
                <span class="muted small">{[payTypeLabel(j.payType), rate, j.archived ? t('archived') : ''].filter(Boolean).join(' · ')}</span>
              </div>
              <button class="icon-btn" aria-label={t('primary_job')} aria-pressed={primary} onClick={(e) => { e.stopPropagation(); setSettings((s) => ({ ...s, primaryJobId: j.id })) }}>
                <Star style={primary ? { fill: 'var(--pri)', color: 'var(--pri)' } : undefined} />
              </button>
            </div>
          </Card>
        )
      })}
      {sorted.length > 0 && <p class="small muted" style={{ margin: '4px' }}>{t('primary_job_hint')}</p>}
      <Fab sub label={t('add_job')} icon={<Plus />} onClick={() => nav('job-new')} />
    </Page>
  )
}

export function JobEdit({ id }: { id: number | null }) {
  const d = useData()
  const existing = id ? d.jobs.find((j) => j.id === id) : undefined
  const law = lawForYear(ymYear(ymOfDay(today())), d.settings.lawOverrides)
  return <JobForm key={id ?? 'new'} initial={existing ?? newJob({ colorIndex: d.jobs.length % JOB_COLORS.length })} isNew={!existing} law={law}
    onSave={(j) => { saveJob(j); toast(t('saved')); back() }} onDelete={existing ? () => { deleteJob(existing.id); back() } : undefined} />
}

/** Shared by the editor and onboarding. */
export function JobForm({ initial, isNew, law, onSave, onDelete, compact, saveLabel }: {
  initial: Job; isNew: boolean; law: ReturnType<typeof lawForYear>; onSave: (j: Job) => void; onDelete?: () => void; compact?: boolean; saveLabel?: string
}) {
  const [j, setJ] = useState<Job>(initial)
  const set = (o: Partial<Job>) => setJ({ ...j, ...o })
  const [txt, setTxt] = useState<Record<string, string>>({
    hourlyRate: numText(initial.hourlyRate), monthlySalary: numText(initial.monthlySalary), globalOvertimeHours: numText(initial.globalOvertimeHours),
    globalOvertimePay: numText(initial.globalOvertimePay), customDailyHours: numText(initial.customDailyHours), nightBonusPct: numText(initial.nightBonusPct),
    travelPerDay: numText(initial.travelPerDay), travelMonthlyCap: numText(initial.travelMonthlyCap), pensionEmployeePct: numText(initial.pensionEmployeePct),
    studyFundEmployeePct: numText(initial.studyFundEmployeePct), secondaryTaxRatePct: numText(initial.secondaryTaxRatePct),
    paydayOfMonth: numText(initial.paydayOfMonth), defaultBreakMinutes: numText(initial.defaultBreakMinutes), jobScopePct: numText(initial.jobScopePct),
    fixedAdvance: numText(initial.fixedAdvance), travelMonthly: numText(initial.travelMonthly), monthlyBonus: numText(initial.monthlyBonus),
    mealPerShift: numText(initial.mealPerShift), mealMonthly: numText(initial.mealMonthly),
  })
  const tx = (k: string) => ({ value: txt[k], onValue: (v: string) => setTxt({ ...txt, [k]: v }) })
  const n = (k: string, def = 0) => parseNum(txt[k]) ?? def
  const [confirm, dialog] = useConfirm()
  const [more, setMore] = useState(!isNew && !compact)

  const build = (): Job => ({
    ...j, name: j.name.trim(), employer: j.employer.trim(),
    hourlyRate: n('hourlyRate'), monthlySalary: n('monthlySalary'), globalOvertimeHours: n('globalOvertimeHours'), globalOvertimePay: n('globalOvertimePay'),
    customDailyHours: parseNum(txt.customDailyHours), nightBonusPct: n('nightBonusPct'), travelPerDay: n('travelPerDay'), travelMonthlyCap: n('travelMonthlyCap'),
    pensionEmployeePct: n('pensionEmployeePct', 6), studyFundEmployeePct: n('studyFundEmployeePct', 2.5), secondaryTaxRatePct: n('secondaryTaxRatePct', 47),
    paydayOfMonth: Math.round(n('paydayOfMonth', 9)), defaultBreakMinutes: Math.round(n('defaultBreakMinutes')),
    jobScopePct: Math.min(100, Math.max(1, n('jobScopePct', 100))),
    fixedAdvance: Math.max(0, n('fixedAdvance')), travelMonthly: Math.max(0, n('travelMonthly')), monthlyBonus: Math.max(0, n('monthlyBonus')),
    mealPerShift: Math.max(0, n('mealPerShift')), mealMonthly: Math.max(0, n('mealMonthly')),
  })
  const b = build()
  const valid = b.name && (b.payType === 'HOURLY' ? b.hourlyRate > 0 : b.monthlySalary > 0)
  const belowMin = b.payType === 'HOURLY' ? b.hourlyRate > 0 && b.hourlyRate < law.minimumWageHourly - 0.005 : b.monthlySalary > 0 && b.monthlySalary / (law.monthlyHoursDivisor * b.jobScopePct / 100) < law.minimumWageHourly - 0.005

  return (
    <>
      {!compact && <TopBar title={isNew ? t('new_job') : t('edit_job')} actions={onDelete && (
        <button class="icon-btn" aria-label={t('delete')} onClick={() => confirm({ title: t('delete_job_q'), text: t('delete_job_text'), ok: t('delete'), danger: true, onOk: onDelete })}><Trash2 /></button>
      )} />}
      <div class="form">
        <Field label={t('job_name')} value={j.name} onValue={(v) => set({ name: v })} hint={t('job_name_hint')} />
        <Field label={t('employer')} value={j.employer} onValue={(v) => set({ employer: v })} />
        <div class="swatches" role="radiogroup">{JOB_COLORS.map((c, i) => <button class={'swatch' + (j.colorIndex === i ? ' on' : '')} style={{ background: c }} role="radio" aria-checked={j.colorIndex === i} aria-label={c} onClick={() => set({ colorIndex: i })} />)}</div>

        <div class="section-h">{t('how_paid')}</div>
        <Seg<PayType> value={j.payType} onValue={(v) => set({ payType: v })} options={(['HOURLY', 'MONTHLY', 'GLOBAL'] as PayType[]).map((p) => [p, payTypeLabel(p)])} />
        {j.payType === 'HOURLY'
          ? <NumField label={t('hourly_rate')} {...tx('hourlyRate')} prefix="₪" hint={t('min_wage_hint', money(law.minimumWageHourly, true))} />
          : <>
            <NumField label={t('monthly_salary_gross')} {...tx('monthlySalary')} prefix="₪" hint={j.payType === 'MONTHLY' ? t('monthly_hint') : undefined} />
            <NumField label={t('job_scope')} {...tx('jobScopePct')} placeholder="100" hint={t('job_scope_hint', num(law.monthlyHoursDivisor))} />
          </>}
        {j.payType === 'GLOBAL' && <>
          <div class="pair">
            <NumField label={t('global_ot_hours')} {...tx('globalOvertimeHours')} />
            <NumField label={t('global_ot_pay')} {...tx('globalOvertimePay')} prefix="₪" />
          </div>
          <div class="small muted">{t('global_hint')}</div>
        </>}
        {belowMin && <Banner kind="warn">{t('below_min_wage')}</Banner>}
        {!compact && <NumField label={t('fixed_advance')} {...tx('fixedAdvance')} prefix="₪" hint={t('fixed_advance_hint')} />}
        {!compact && <NumField label={t('monthly_bonus')} {...tx('monthlyBonus')} prefix="₪" hint={t('monthly_bonus_hint')} />}

        <div class="section-h">{t('hours_and_overtime')}</div>
        <Seg<WorkWeek> value={j.workWeek} onValue={(v) => set({ workWeek: v })} options={[['FIVE', t('week_five')], ['SIX', t('week_six')]]} />
        <div class="field"><span>{t('fixed_days_off')}</span>
          <div class="daypick">{weekdayNames('narrow').map((n, i) => {
            const on = jobDaysOff(j).includes(i)
            return <button class={on ? 'on' : ''} aria-pressed={on} aria-label={weekdayNames('short')[i]} onClick={() => set({ daysOff: on ? jobDaysOff(j).filter((x) => x !== i) : [...jobDaysOff(j), i].sort() })}>{n}</button>
          })}</div>
          <div class="hint">{t('fixed_days_off_hint')}</div>
        </div>
        <NumField label={t('daily_hours_custom')} {...tx('customDailyHours')} hint={t('daily_hours_hint', num(j.workWeek === 'FIVE' ? law.dailyHours5Day : law.dailyHours6Day), num(law.nightShiftHours))} />
        <Toggle label={t('weekly_ot')} sub={t('weekly_ot_hint', num(law.weeklyHours))} on={j.weeklyOvertime} onToggle={(v) => set({ weeklyOvertime: v })} />
        <Toggle label={t('rest_day_pay')} sub={t('rest_day_pay_hint')} on={j.restDayPay} onToggle={(v) => set({ restDayPay: v })} />
        <div class="pair">
          <NumField label={t('default_break')} {...tx('defaultBreakMinutes')} decimal={false} hint={t('min_suffix')} />
          <NumField label={t('night_bonus') + ' %'} {...tx('nightBonusPct')} />
        </div>

        <div class="section-h">{t('travel')}</div>
        <div class="pair">
          <NumField label={t('travel_per_day')} {...tx('travelPerDay')} prefix="₪" />
          <NumField label={t('travel_cap')} {...tx('travelMonthlyCap')} prefix="₪" />
        </div>
        <div class="small muted">{t('travel_hint', money(law.travelDailyMax, true))}</div>
        <NumField label={t('travel_monthly')} {...tx('travelMonthly')} prefix="₪" hint={t('travel_monthly_hint')} />

        <div class="section-h">{t('meals_title')}</div>
        <div class="pair">
          <NumField label={t('meal_per_shift')} {...tx('mealPerShift')} prefix="₪" />
          <NumField label={t('meal_monthly')} {...tx('mealMonthly')} prefix="₪" />
        </div>
        <div class="small muted">{t('meals_hint')}</div>

        {!more && <button class="btn outline" onClick={() => setMore(true)}>{t('more')}</button>}
        {more && <>
          <div class="section-h">{t('pension_and_funds')}</div>
          <Toggle label={t('pension')} sub={t('pension_hint')} on={j.pensionEnabled} onToggle={(v) => set({ pensionEnabled: v })} />
          {j.pensionEnabled && <div class="pair">
            <NumField label={t('employee_pct')} {...tx('pensionEmployeePct')} />
            <Field label={t('fund_provider')} value={j.pensionProvider} onValue={(v) => set({ pensionProvider: v })} list="funds" />
          </div>}
          <Toggle label={t('study_fund')} on={j.studyFundEnabled} onToggle={(v) => set({ studyFundEnabled: v })} />
          {j.studyFundEnabled && <div class="pair">
            <NumField label={t('employee_pct')} {...tx('studyFundEmployeePct')} />
            <Field label={t('fund_provider')} value={j.studyFundProvider} onValue={(v) => set({ studyFundProvider: v })} list="funds" />
          </div>}
          <datalist id="funds">{FUNDS.map((f) => <option value={f} />)}</datalist>

          <div class="section-h">{t('income_tax')}</div>
          <Seg<TaxMode> value={j.taxMode} onValue={(v) => set({ taxMode: v })} options={[['PRIMARY', t('tax_primary')], ['SECONDARY', t('tax_secondary')]]} />
          {j.taxMode === 'PRIMARY' ? <div class="small muted">{t('primary_hint')}</div>
            : <NumField label={t('secondary_rate') + ' %'} {...tx('secondaryTaxRatePct')} hint={t('secondary_hint')} />}

          <div class="section-h">{t('more')}</div>
          <div class="pair">
            <NumField label={t('payday')} {...tx('paydayOfMonth')} decimal={false} hint={t('payday_hint')} />
            <Field label={t('start_date')} type="date" value={isoDay(j.startEpochDay)} onValue={(v) => set({ startEpochDay: parseIsoDay(v) ?? j.startEpochDay })} />
          </div>
          {!isNew && <Toggle label={t('archive_job')} sub={t('archive_hint')} on={j.archived} onToggle={(v) => set({ archived: v })} />}
        </>}
      </div>
      {compact
        ? <button class="btn wide" style={{ marginTop: '8px' }} disabled={!valid} onClick={() => onSave(build())}>{saveLabel ?? t('save')}</button>
        : <SaveBar><button class="btn wide" disabled={!valid} onClick={() => onSave(build())}>{saveLabel ?? t('save')}</button></SaveBar>}
      {dialog}
    </>
  )
}

export function JobEditPage(p: { id: number | null }) { return <Page sub><JobEdit id={p.id} /></Page> }

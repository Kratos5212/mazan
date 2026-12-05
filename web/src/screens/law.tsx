import { useState } from 'preact/hooks'
import { t } from '../i18n'
import { setSettings, useData } from '../store'
import { BUILT_IN, TOP, lawForYear, type LawParams } from '../domain/law'
import { numText, parseNum } from '../format'
import { Banner, Card, NumField, Page, SaveBar, Select, TopBar, back } from '../ui/kit'
import { toast } from '../ui-state'

type NumKey = { [K in keyof LawParams]: LawParams[K] extends number ? K : never }[keyof LawParams]
const PCT: NumKey[] = ['blReducedRate', 'blFullRate', 'healthReducedRate', 'healthFullRate']
const FIELDS: [NumKey, string][] = [
  ['creditPointValue', 'lp_credit_point'], ['surtaxMonthlyThreshold', 'lp_surtax_threshold'],
  ['blReducedThreshold', 'lp_bl_reduced_threshold'], ['blMaxIncome', 'lp_bl_max'], ['blReducedRate', 'lp_bl_reduced_rate'],
  ['blFullRate', 'lp_bl_full_rate'], ['healthReducedRate', 'lp_health_reduced_rate'], ['healthFullRate', 'lp_health_full_rate'],
  ['minimumWageHourly', 'lp_min_wage_hourly'], ['minimumWageMonthly', 'lp_min_wage_monthly'], ['travelDailyMax', 'lp_travel_max'],
  ['recuperationDayValue', 'lp_recuperation'], ['monthlyHoursDivisor', 'lp_divisor'], ['weeklyHours', 'lp_weekly_hours'],
  ['dailyHours5Day', 'lp_daily_5'], ['dailyHours6Day', 'lp_daily_6'], ['nightShiftHours', 'lp_night_hours'],
  ['pensionCreditSalaryCap', 'lp_pension_cap'], ['employerPensionPct', 'lp_employer_pension'], ['employerSeverancePct', 'lp_employer_severance'],
]

export function LawScreen({ year: initialYear }: { year: number }) {
  const d = useData()
  const [year, setYear] = useState(initialYear)
  return <LawForm key={year} year={year} setYear={setYear} overrides={d.settings.lawOverrides} />
}

function LawForm({ year, setYear, overrides }: { year: number; setYear: (y: number) => void; overrides: Record<string, LawParams> }) {
  const law = lawForYear(year, overrides)
  const custom = !!overrides[String(year)]
  const copied = !BUILT_IN[year] && !custom
  const show = (k: NumKey, v: number) => numText(PCT.includes(k) ? +(v * 100).toFixed(4) : v) || '0'
  const [vals, setVals] = useState<Record<string, string>>(() => Object.fromEntries(FIELDS.map(([k]) => [k, show(k, law[k])])))
  const [br, setBr] = useState(law.taxBrackets.map((b) => ({ upTo: b.upTo >= TOP ? '' : String(b.upTo), rate: String(+(b.rate * 100).toFixed(2)) })))
  const years: [number, string][] = Array.from({ length: 6 }, (_, i) => initialYears(year)[i]).map((y) => [y, String(y)])

  const save = () => {
    const next: LawParams = { ...law, year }
    for (const [k] of FIELDS) { const v = parseNum(vals[k]); if (v !== null) (next as any)[k] = PCT.includes(k) ? v / 100 : v }
    next.taxBrackets = br.map((b, i) => ({ upTo: i === br.length - 1 || !b.upTo.trim() ? TOP : parseNum(b.upTo) ?? TOP, rate: (parseNum(b.rate) ?? 0) / 100 }))
    setSettings((s) => ({ ...s, lawOverrides: { ...s.lawOverrides, [String(year)]: next } }))
    toast(t('saved')); back()
  }
  const reset = () => {
    setSettings((s) => { const o = { ...s.lawOverrides }; delete o[String(year)]; return { ...s, lawOverrides: o } })
    toast(t('saved')); back()
  }
  return (
    <Page sub>
      <TopBar title={t('law_params')} />
      <Select label={t('tax_year_x', year).replace(String(year), '').trim() || 'Year'} value={year} options={years} onValue={setYear} />
      {copied ? <Banner kind="warn">{t('lp_intro_copied')}</Banner> : <div class="small muted">{t('lp_intro')}</div>}
      <span class={'pill-s' + (custom ? ' amber' : '')} style={{ alignSelf: 'flex-start' }}>{custom ? t('customized') : t('built_in')}</span>
      <Card title={t('lp_brackets')}>
        {br.map((b, i) => (
          <div class="pair">
            <NumField label={t('lp_up_to')} value={b.upTo} placeholder={i === br.length - 1 ? '∞' : ''} prefix="₪" onValue={(v) => setBr(br.map((x, j) => (j === i ? { ...x, upTo: v } : x)))} hint={i === br.length - 1 ? t('lp_top_bracket') : undefined} />
            <NumField label={t('lp_rate') + ' %'} value={b.rate} onValue={(v) => setBr(br.map((x, j) => (j === i ? { ...x, rate: v } : x)))} />
          </div>
        ))}
      </Card>
      <Card title={t('lp_other')}>
        <div class="form">
          {FIELDS.map(([k, label]) => <NumField label={t(label) + (PCT.includes(k) ? ' %' : '')} value={vals[k]} onValue={(v) => setVals({ ...vals, [k]: v })} />)}
        </div>
      </Card>
      {custom && <button class="btn danger" onClick={reset}>{t('lp_reset')}</button>}
      <SaveBar><button class="btn wide" onClick={save}>{t('save')}</button></SaveBar>
    </Page>
  )
}
function initialYears(y: number) { const now = new Date().getFullYear(); const base = Math.min(y, now - 2); return Array.from({ length: 6 }, (_, i) => base + i) }

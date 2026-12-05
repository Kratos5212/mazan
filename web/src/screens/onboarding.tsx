import { useState } from 'preact/hooks'
import { Clock, Receipt, ScanText, Wallet } from 'lucide-preact'
import { getLang, t } from '../i18n'
import { saveJob, setSettings, useData, resetAll } from '../store'
import { lawForYear } from '../domain/law'
import { today, ymOfDay, ymYear } from '../domain/time'
import { numText, parseNum } from '../format'
import { newJob } from '../model'
import { Field, NumField, Page, navTab } from '../ui/kit'
import { JobForm } from './jobs'
import { toast } from '../ui-state'
import { demoData } from '../demo'
import logo from '../../public/icon.svg'

export function Onboarding() {
  const d = useData()
  const [step, setStep] = useState(0)
  const [cp, setCp] = useState(numText(d.settings.creditPoints))
  const finish = () => { setSettings((s) => ({ ...s, onboardingDone: true })); navTab('home') }
  const law = lawForYear(ymYear(ymOfDay(today())), d.settings.lawOverrides)

  if (step === 0) return (
    <Page sub>
      <div class="chips lang-pick" role="group" aria-label={t('language')}>
        {(['he', 'en'] as const).map((l) => (
          <button class={'chip' + (getLang() === l ? ' on' : '')} lang={l} aria-pressed={getLang() === l}
            onClick={() => setSettings((s) => ({ ...s, language: l }))}>{l === 'he' ? 'עברית' : 'English'}</button>
        ))}
      </div>
      <div class="hero">
        <img class="logo" src={logo} alt="" />
        <h1>{t('app_name')}</h1>
        <div class="muted">{t('ob_tagline')}</div>
      </div>
      {[[<Clock />, 'ob_f1'], [<Wallet />, 'ob_f2'], [<Receipt />, 'ob_f3'], [<ScanText />, 'ob_f4']].map(([ic, k]) => (
        <div class="feature"><div class="ic">{ic}</div><div><b>{t(k + '_title')}</b><p>{t(k + '_body')}</p></div></div>
      ))}
      <button class="btn wide" style={{ marginTop: '12px', minHeight: '52px' }} onClick={() => setStep(1)}>{t('ob_start')}</button>
      <button class="btn text wide" onClick={() => { resetAll(demoData()); toast(t('demo_loaded')); navTab('home') }}>{t('demo_data')}</button>
    </Page>
  )
  if (step === 1) return (
    <Page sub>
      <div class="head"><h1>{t('ob_about_title')}</h1></div>
      <div class="muted">{t('ob_about_body')}</div>
      <div class="form">
        <Field label={t('your_name')} value={d.settings.displayName} onValue={(v) => setSettings((s) => ({ ...s, displayName: v }))} hint={t('your_name_hint')} />
        <NumField label={t('credit_points')} value={cp} onValue={(v) => { setCp(v); const n = parseNum(v); if (n !== null) setSettings((s) => ({ ...s, creditPoints: n })) }} hint={t('credit_points_hint')} />
        <div class="chips">
          <button class={'chip' + (d.settings.creditPoints === 2.25 ? ' on' : '')} onClick={() => { setCp('2.25'); setSettings((s) => ({ ...s, creditPoints: 2.25 })) }}>{t('cp_man')}</button>
          <button class={'chip' + (d.settings.creditPoints === 2.75 ? ' on' : '')} onClick={() => { setCp('2.75'); setSettings((s) => ({ ...s, creditPoints: 2.75 })) }}>{t('cp_woman')}</button>
        </div>
        <div class="small muted">{t('cp_more')}</div>
      </div>
      <div class="btns" style={{ marginTop: '8px' }}>
        <button class="btn wide" onClick={() => setStep(2)}>{t('next')}</button>
      </div>
    </Page>
  )
  return (
    <Page sub>
      <div class="head"><h1>{t('ob_job_title')}</h1></div>
      <div class="muted">{t('ob_job_body')}</div>
      <JobForm compact isNew initial={newJob({ name: '', hourlyRate: 0 })} law={law} saveLabel={t('ob_finish')} onSave={(j) => { saveJob(j); finish() }} />
      <button class="btn text wide" onClick={finish}>{t('skip')}</button>
    </Page>
  )
}

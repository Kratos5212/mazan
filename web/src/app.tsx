import { useEffect, useState } from 'preact/hooks'
import { Clock, House, Receipt, Wallet } from 'lucide-preact'
import { getLang, resolveLang, setLang, t } from './i18n'
import { isStorageOk, requestPersistence, useData } from './store'
import { dueItems } from './report'
import { today } from './domain/time'
import { setBadge, isEmbedded } from './platform'
import { Toast, navTab } from './ui/kit'
import { Home } from './screens/home'
import { Shifts } from './screens/shifts'
import { ShiftEdit } from './screens/shiftEdit'
import { Pay } from './screens/pay'
import { PayslipCheck, PayslipEdit } from './screens/payslip'
import { Payments } from './screens/payments'
import { PaymentEdit } from './screens/paymentEdit'
import { JobEditPage, Jobs } from './screens/jobs'
import { SettingsScreen } from './screens/settings'
import { LawScreen } from './screens/law'
import { Onboarding } from './screens/onboarding'
import { Importer } from './screens/importer'
import { Install } from './screens/install'

const TABS = ['home', 'shifts', 'pay', 'payments'] as const

function useHash(): string {
  const [h, setH] = useState(location.hash.slice(1))
  useEffect(() => {
    const f = () => { setH(location.hash.slice(1)); window.scrollTo(0, 0) }
    addEventListener('hashchange', f)
    return () => removeEventListener('hashchange', f)
  }, [])
  return h
}

function route(h: string) {
  let m: RegExpMatchArray | null
  switch (true) {
    case h === 'shifts': return <Shifts />
    case h === 'pay': return <Pay />
    case h === 'payments': return <Payments />
    case h === 'prefs': return <SettingsScreen />
    case h === 'jobs': return <Jobs />
    case h === 'import': return <Importer />
    case h === 'install': return <Install />
    case h === 'welcome': return <Onboarding />
    case h === 'job-new': return <JobEditPage id={null} />
    case !!(m = h.match(/^job-(\d+)$/)): return <JobEditPage id={+m![1]} />
    case !!(m = h.match(/^shift-new(?:-j(\d+))?(?:-d(\d+))?(?:-k([A-Z]+))?$/)): return <ShiftEdit key={h} id={null} jobId={m![1] ? +m![1] : undefined} day={m![2] ? +m![2] : undefined} kind={m![3] as any} />
    case !!(m = h.match(/^shift-(\d+)$/)): return <ShiftEdit key={h} id={+m![1]} />
    case h === 'payment-new': return <PaymentEdit key={h} id={null} />
    case h === 'policy-new': return <PaymentEdit key={h} id={null} policy />
    case !!(m = h.match(/^payment-(\d+)$/)): return <PaymentEdit key={h} id={+m![1]} />
    case h === 'payslip-new': return <PayslipEdit key={h} id={null} />
    case !!(m = h.match(/^payslip-(\d+)$/)): return <PayslipEdit key={h} id={+m![1]} />
    case !!(m = h.match(/^check-(\d+)$/)): return <PayslipCheck id={+m![1]} />
    case !!(m = h.match(/^law-(\d{4})$/)): return <LawScreen year={+m![1]} />
    default: return <Home />
  }
}

export function App() {
  const d = useData()
  const hash = useHash()
  const s = d.settings

  // Language & theme follow settings.
  const lang = resolveLang(s.language)
  if (getLang() !== lang || document.documentElement.dir === '') setLang(lang)
  useEffect(() => {
    const root = document.documentElement
    if (s.themeMode === 'SYSTEM') { if (!isEmbedded()) root.removeAttribute('data-theme') }
    else root.setAttribute('data-theme', s.themeMode.toLowerCase())
  }, [s.themeMode])

  useEffect(() => { requestPersistence() }, [])
  // Icon badge: unpaid dues due today or overdue (last 30 days).
  useEffect(() => {
    const t0 = today()
    setBadge(dueItems(d, t0 - 30, t0, t0).filter((x) => !x.paid && !x.payment.isIncome).length)
  }, [d])

  const h = !s.onboardingDone && !hash.startsWith('import') && hash !== 'install' ? 'welcome' : hash || 'home'
  const tab = (TABS as readonly string[]).includes(h) ? h : null

  return (
    <div class="app" key={lang}>
      {!isStorageOk() && <div class="banner warn" style={{ margin: '8px 16px 0' }}><p>{t('storage_warning')}</p></div>}
      {route(h)}
      {tab && (
        <div class="tabbar">
          <nav>
            {([['home', House, 'tab_home'], ['shifts', Clock, 'tab_shifts'], ['pay', Wallet, 'tab_pay'], ['payments', Receipt, 'tab_payments']] as const).map(([id, Icon, label]) => (
              <button class={'tab' + (tab === id ? ' on' : '')} aria-current={tab === id ? 'page' : undefined} onClick={() => navTab(id)}>
                <span class="pill"><Icon /></span>{t(label)}
              </button>
            ))}
          </nav>
        </div>
      )}
      <Toast />
    </div>
  )
}

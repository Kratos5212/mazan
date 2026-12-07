import { useRef, useState } from 'preact/hooks'
import { CalendarPlus, ChevronLeft, Copy, Eye, EyeOff, Share2, Smartphone, Upload } from 'lucide-preact'
import { t } from '../i18n'
import { exportJson, getData, importJson, resetAll, setSettings, useData } from '../store'
import { listModels, AiError } from '../ai'
import { CITIES, type City, type RestMode } from '../domain/calendar'
import { today, ymOfDay, ymYear } from '../domain/time'
import { numText, parseNum } from '../format'
import { cityLabel } from '../labels'
import { DEFAULT_MODEL, type ThemeMode } from '../model'
import { Area, Banner, Card, Field, NumField, Page, Select, Seg, Sheet, Toggle, TopBar, nav, useConfirm, navTab } from '../ui/kit'
import { toast } from '../ui-state'
import { isEmbedded, shareOrDownload } from '../platform'
import { exportCalendar } from './payments'

const hmToMin = (s: string) => { const m = /^(\d{1,2}):(\d{2})$/.exec(s); return m ? +m[1] * 60 + +m[2] : null }
const minToHm = (m: number) => `${String(Math.floor(m / 60)).padStart(2, '0')}:${String(m % 60).padStart(2, '0')}`

export function aiErrorText(e: unknown): string {
  if (e instanceof AiError) {
    return { NO_KEY: t('ai_err_no_key'), BAD_KEY: t('ai_err_bad_key'), QUOTA: t('ai_err_quota'), QUOTA_DAY: t('ai_err_quota_day'), BUSY: t('ai_err_busy'), DROPPED: t('ai_err_dropped'), NOT_FOUND: t('ai_err_other', e.message), NETWORK: t('ai_err_network'), PARSE: t('ai_err_parse'), TOO_LARGE: t('ai_err_too_large'), OTHER: t('ai_err_other', e.message) }[e.kind]
  }
  return t('ai_err_other', String((e as Error)?.message ?? e))
}

export function SettingsScreen() {
  const d = useData()
  const s = d.settings
  const [cp, setCp] = useState(numText(s.creditPoints))
  const [showKey, setShowKey] = useState(false)
  const [models, setModels] = useState<string[]>([])
  const [testing, setTesting] = useState(false)
  const [aiMsg, setAiMsg] = useState<{ ok: boolean; text: string } | null>(null)
  const [paste, setPaste] = useState<string | null>(null)
  const fileRef = useRef<HTMLInputElement>(null)
  const [confirm, dialog] = useConfirm()
  const year = ymYear(ymOfDay(today()))

  const test = async () => {
    setTesting(true); setAiMsg(null)
    try { const m = await listModels(s.geminiKey); setModels(m); setAiMsg({ ok: true, text: t('ai_key_ok') }) }
    catch (e) { setAiMsg({ ok: false, text: aiErrorText(e) }) }
    finally { setTesting(false) }
  }
  const doImport = (text: string) => {
    confirm({ title: t('restore_backup'), text: t('cannot_undo'), ok: t('import_backup'), onOk: () => {
      try { importJson(text); toast(t('backup_imported')); setPaste(null) } catch { toast(t('backup_failed')) }
    } })
  }

  return (
    <Page sub>
      <TopBar title={t('settings')} />
      <Card onClick={() => nav('jobs')}>
        <div class="row"><span style={{ display: 'flex', flexDirection: 'column' }}><b style={{ fontSize: '17px' }}>{t('my_jobs')}</b><span class="muted small">{t('my_jobs_sub')}</span></span><ChevronLeft class="flip-ltr" /></div>
      </Card>

      <Card title={t('profile_tax')}>
        <div class="form">
          <Field label={t('your_name')} value={s.displayName} onValue={(v) => setSettings((x) => ({ ...x, displayName: v }))} hint={t('your_name_hint')} />
          <NumField label={t('credit_points')} value={cp} onValue={(v) => { setCp(v); const n = parseNum(v); if (n !== null) setSettings((x) => ({ ...x, creditPoints: n })) }} hint={t('credit_points_hint')} />
          <div class="chips">
            <button class={'chip' + (s.creditPoints === 2.25 ? ' on' : '')} onClick={() => { setCp('2.25'); setSettings((x) => ({ ...x, creditPoints: 2.25 })) }}>{t('cp_man')}</button>
            <button class={'chip' + (s.creditPoints === 2.75 ? ' on' : '')} onClick={() => { setCp('2.75'); setSettings((x) => ({ ...x, creditPoints: 2.75 })) }}>{t('cp_woman')}</button>
          </div>
          <div class="small muted">{t('cp_more')}</div>
        </div>
      </Card>

      <Card title={t('shabbat_holidays')}>
        <div class="form">
          <div class="small muted">{t('shabbat_intro')}</div>
          <Seg<RestMode> value={s.restMode} onValue={(v) => setSettings((x) => ({ ...x, restMode: v }))} options={[['SUNSET', t('by_sunset')], ['FIXED', t('fixed_hours')]]} />
          {s.restMode === 'SUNSET' ? <>
            <Select<City> label={t('city')} value={s.city} options={(Object.keys(CITIES) as City[]).map((c) => [c, cityLabel(c)])} onValue={(v) => setSettings((x) => ({ ...x, city: v }))} />
            <div class="pair">
              <NumField label={t('min_before_sunset')} value={String(s.minutesBeforeSunset)} decimal={false} onValue={(v) => setSettings((x) => ({ ...x, minutesBeforeSunset: Math.round(parseNum(v) ?? 0) }))} />
              <NumField label={t('min_after_sunset')} value={String(s.minutesAfterSunset)} decimal={false} onValue={(v) => setSettings((x) => ({ ...x, minutesAfterSunset: Math.round(parseNum(v) ?? 0) }))} />
            </div>
          </> : <div class="pair">
            <Field label={t('friday_from')} type="time" value={minToHm(s.fixedStartMinute)} onValue={(v) => { const m = hmToMin(v); if (m !== null) setSettings((x) => ({ ...x, fixedStartMinute: m })) }} />
            <Field label={t('saturday_until')} type="time" value={minToHm(s.fixedEndMinute)} onValue={(v) => { const m = hmToMin(v); if (m !== null) setSettings((x) => ({ ...x, fixedEndMinute: m })) }} />
          </div>}
          <Toggle label={t('include_holidays')} on={s.includeHolidays} onToggle={(v) => setSettings((x) => ({ ...x, includeHolidays: v }))} />
        </div>
      </Card>

      <Card title={t('ai_import')}>
        <div class="form">
          <div>{t('ai_intro')}</div>
          <a class="btn text" style={{ alignSelf: 'flex-start', padding: 0 }} href="https://aistudio.google.com/apikey" target="_blank" rel="noopener">{t('ai_get_key')}</a>
          <label class="field"><span>{t('ai_key')}</span>
            <div style={{ position: 'relative' }}>
              <input class="input" type={showKey ? 'text' : 'password'} autocomplete="off" autocapitalize="off" spellcheck={false} value={s.geminiKey} style={{ paddingInlineEnd: '52px' }}
                onInput={(e) => setSettings((x) => ({ ...x, geminiKey: (e.target as HTMLInputElement).value.trim() }))} />
              <button class="icon-btn" style={{ position: 'absolute', insetInlineEnd: '4px', top: '4px' }} aria-label="show" onClick={() => setShowKey(!showKey)}>{showKey ? <EyeOff /> : <Eye />}</button>
            </div>
          </label>
          {models.length ? <Select label={t('ai_model')} value={s.geminiModel} options={[...new Set([s.geminiModel, DEFAULT_MODEL, ...models])].map((m) => [m, m])} onValue={(v) => setSettings((x) => ({ ...x, geminiModel: v }))} />
            : <Field label={t('ai_model')} value={s.geminiModel} onValue={(v) => setSettings((x) => ({ ...x, geminiModel: v.trim() || DEFAULT_MODEL }))} autocapitalize="off" />}
          <button class="btn outline" disabled={!s.geminiKey || testing || isEmbedded()} onClick={test}>{testing ? '…' : t('ai_test')}</button>
          {aiMsg && <Banner kind={aiMsg.ok ? 'ok' : 'err'}>{aiMsg.text}</Banner>}
          <div class="small muted">{t('ai_privacy')} {t('ai_web_note')}</div>
        </div>
      </Card>

      <Card title={t('reminders')}>
        <div class="small muted">{t('reminders_web')}</div>
        <Select<number> label={t('reminder_time')} value={s.reminderHour} options={Array.from({ length: 16 }, (_, i) => i + 6).map((h) => [h, `${String(h).padStart(2, '0')}:00`])} onValue={(v) => setSettings((x) => ({ ...x, reminderHour: v }))} />
        <button class="btn tonal" onClick={() => exportCalendar(getData())}><CalendarPlus />{t('calendar_export')}</button>
        <div class="small muted">{t('calendar_export_sub')}</div>
      </Card>

      <Card title={t('appearance')}>
        <div class="form">
          <Seg<ThemeMode> value={s.themeMode} onValue={(v) => setSettings((x) => ({ ...x, themeMode: v }))} options={[['SYSTEM', t('theme_system')], ['LIGHT', t('theme_light')], ['DARK', t('theme_dark')]]} />
          <Select<string> label={t('language')} value={s.language ?? ''} options={[['', t('system_language')], ['he', t('language_he')], ['en', t('language_en')]]} onValue={(v) => setSettings((x) => ({ ...x, language: v }))} />
        </div>
      </Card>

      <Card onClick={() => nav('law-' + year)}>
        <div class="row"><span style={{ display: 'flex', flexDirection: 'column' }}><b style={{ fontSize: '17px' }}>{t('law_params')}</b><span class="muted small">{t('law_params_sub')}</span></span><ChevronLeft class="flip-ltr" /></div>
      </Card>

      <Card title={t('backup')}>
        <div class="small muted">{t('backup_sub')} {t('backup_compat')}</div>
        <div class="btns">
          <button class="btn tonal" onClick={async () => { if (isEmbedded()) { toast(t('not_available_here')); return } if (!(await shareOrDownload(`mazan-backup-${new Date().toISOString().slice(0, 10)}.json`, 'application/json', exportJson()))) toast(t('backup_failed')) }}><Share2 />{t('share_backup')}</button>
          <button class="btn outline" onClick={async () => { try { await navigator.clipboard.writeText(exportJson()); toast(t('copied')) } catch { toast(t('backup_failed')) } }}><Copy />{t('copy')}</button>
        </div>
        <div class="btns">
          <button class="btn outline" onClick={() => fileRef.current?.click()}><Upload />{t('restore_backup')}</button>
          <button class="btn text" onClick={() => setPaste('')}>{t('paste_backup')}</button>
        </div>
        <input ref={fileRef} type="file" accept="application/json,.json,text/plain" hidden onChange={async (e) => {
          const f = (e.target as HTMLInputElement).files?.[0]; (e.target as HTMLInputElement).value = ''
          if (f) doImport(await f.text())
        }} />
      </Card>

      <Card onClick={() => nav('install')}>
        <div class="row"><span style={{ display: 'flex', gap: '12px', alignItems: 'center' }}><Smartphone /><b style={{ fontSize: '17px' }}>{t('install_title')}</b></span><ChevronLeft class="flip-ltr" /></div>
      </Card>

      <Card title={t('about')}>
        <div>{t('about_text')}</div>
        <div class="small muted">{t('disclaimer')}</div>
        <div class="small muted">{t('version')} {__APP_VERSION__}</div>
        <button class="btn danger" onClick={() => confirm({ title: t('delete_all_q'), text: t('delete_all_text'), ok: t('delete'), danger: true, onOk: () => { resetAll(); navTab('home') } })}>{t('delete_all')}</button>
      </Card>

      {paste !== null && (
        <Sheet onClose={() => setPaste(null)}>
          <h2>{t('paste_backup')}</h2>
          <Area label={t('paste_backup_hint')} value={paste} onValue={setPaste} rows={6} />
          <div class="btns" style={{ justifyContent: 'flex-end' }}>
            <button class="btn text" onClick={() => setPaste(null)}>{t('cancel')}</button>
            <button class="btn" disabled={!paste.trim()} onClick={() => doImport(paste)}>{t('import_backup')}</button>
          </div>
        </Sheet>
      )}
      {dialog}
    </Page>
  )
}

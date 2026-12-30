import { useState } from 'preact/hooks'
import { CalendarOff, Copy, Plus, ScanText, Stethoscope, TreePalm, Undo2 } from 'lucide-preact'
import { t } from '../i18n'
import { saveShift, setDayOff } from '../store'
import type { MonthReport } from '../report'
import { dow, ymd, type Day } from '../domain/time'
import { dayShort, hm, ltr, time } from '../format'
import { holidayLabel, kindLabel } from '../labels'
import { getLang } from '../i18n'
import type { Data } from '../model'
import { Banner, Card, Select, Sheet, jobColor, nav } from '../ui/kit'
import { toast } from '../ui-state'
import { lastWorkShift, missingDays, monthDays, repeatOn, type DayInfo, type DayStatus } from '../workdays'

const LEGEND: [DayStatus, string][] = [['FULL', 'cal_full'], ['SHORT', 'cal_short'], ['OVERTIME', 'cal_overtime'], ['REST', 'cal_rest'], ['LEAVE', 'cal_leave'], ['OFF', 'cal_off'], ['MISSING', 'cal_missing']]

/** Narrow weekday names, Sunday first. */
export function weekdayNames(style: 'narrow' | 'short' = 'narrow'): string[] {
  const f = new Intl.DateTimeFormat(getLang() === 'he' ? 'he-IL' : 'en-GB', { weekday: style, timeZone: 'UTC' })
  return Array.from({ length: 7 }, (_, i) => f.format(Date.UTC(2023, 0, 1 + i)).replace(/׳/g, '')) // 1 Jan 2023 was a Sunday
}

/** The month as a calendar: colour per day, missing workdays flagged; a tap opens what can be done with that day. */
export function WorkCalendar({ d, r, jobId, today }: { d: Data; r: MonthReport; jobId: number; today: Day }) {
  const days = monthDays(d, r, jobId, today)
  const missing = missingDays(days)
  const [open, setOpen] = useState<Day | null>(null)
  const lead = dow(days[0].day)
  const names = weekdayNames()
  const info = open !== null ? days.find((x) => x.day === open) ?? null : null
  return (
    <>
      {missing.length > 0 && (
        <Banner kind="warn" title={missing.length === 1 ? t('missing_day_one') : t('missing_days_title', missing.length)}>
          {t('missing_days_body')}
          <div class="small" style={{ marginTop: '4px' }}>{missing.map((x) => dayShort(x)).join(' · ')}</div>
        </Banner>
      )}
      <Card>
        <div class="cal">
          {names.map((n) => <div class="wd">{n}</div>)}
          {Array.from({ length: lead }, () => <div class="blank" />)}
          {days.map((x) => {
            const dim = x.status === 'WEEKLY_OFF' || x.status === 'HOLIDAY' || (x.status === 'NONE' && x.day > today)
            const bar = x.status !== 'NONE' && x.status !== 'WEEKLY_OFF'
            const cls = 'c' + (x.status === 'MISSING' ? ' miss' : '') + (dim ? ' dim' : '') + (x.day === today ? ' today' : '') + (open === x.day ? ' sel' : '')
            return (
              <button class={cls} onClick={() => setOpen(x.day)} aria-label={dayShort(x.day)}>
                <span class="n">{ymd(x.day).d}</span>
                {x.minutes > 0 && <span class="h">{hm(x.minutes)}</span>}
                {bar && <i class={'bar st-' + x.status} />}
              </button>
            )
          })}
        </div>
        <div class="legend">{LEGEND.map(([s, k]) => <span><i class={'st-' + s} />{t(k)}</span>)}</div>
      </Card>
      {info && <DaySheet d={d} info={info} jobId={jobId} onClose={() => setOpen(null)} />}
    </>
  )
}

function statusText(x: DayInfo): string {
  switch (x.status) {
    case 'MISSING': return t('cal_missing')
    case 'OFF': return t('marked_off')
    case 'WEEKLY_OFF': return t('weekly_off')
    case 'HOLIDAY': return x.holiday ? holidayLabel(x.holiday) : ''
    case 'FULL': return t('cal_full')
    case 'SHORT': return t('cal_short')
    case 'OVERTIME': return t('cal_overtime')
    case 'REST': return t('cal_rest')
    case 'LEAVE': return x.shifts.map((s) => kindLabel(s.kind)).join(' · ')
    default: return ''
  }
}

function DaySheet({ d, info, jobId, onClose }: { d: Data; info: DayInfo; jobId: number; onClose: () => void }) {
  const jobs = d.jobs.filter((j) => !j.archived)
  const [jid, setJid] = useState(jobId || (jobs.find((j) => j.id === d.settings.primaryJobId) ?? jobs[0])?.id || 0)
  const day = info.day
  const last = jid ? lastWorkShift(d, jid) : null
  const isOff = info.offs.some((o) => o.jobId === jid)
  const go = (to: string) => { onClose(); nav(to) }
  const repeat = () => {
    if (!last) return
    saveShift({ ...repeatOn(last, day), jobId: jid })
    toast(t('filled_day'))
    onClose()
  }
  const sub = statusText(info)
  return (
    <Sheet onClose={onClose}>
      <h2>{dayShort(day)}</h2>
      {sub && <p class="muted" style={{ marginTop: '-8px' }}>{sub}{info.minutes > 0 ? ' · ' + t('hours_x', hm(info.minutes)) : ''}</p>}
      {jobs.length > 1 && !jobId && <Select label={t('job')} value={jid} options={jobs.map((j) => [j.id, j.name])} onValue={setJid} />}
      {info.shifts.length > 0 && (
        <div class="list">
          {info.shifts.map((s) => {
            const job = d.jobs.find((j) => j.id === s.jobId)
            const times = s.endMillis !== null ? ltr(time(s.startMillis) + ' – ' + time(s.endMillis)) : t('since_time', ltr(time(s.startMillis)))
            return (
              <button class="item" onClick={() => go('shift-' + s.id)}>
                <i class="dot" style={{ background: jobColor(job?.colorIndex ?? 0) }} />
                <span class="main"><span class="t">{s.kind === 'WORK' ? times : kindLabel(s.kind)}</span><span class="s">{[job?.name, s.kind !== 'WORK' ? times : ''].filter(Boolean).join(' · ')}</span></span>
              </button>
            )
          })}
        </div>
      )}
      {!info.shifts.length && !info.offs.length && <p class="small muted">{t('day_nothing')}</p>}
      <div class="list">
        {last && !info.shifts.some((s) => s.kind === 'WORK') && (
          <button class="item" onClick={repeat}><Copy /><span class="main"><span class="t">{t('day_same_as_last', ltr(time(last.startMillis) + ' – ' + time(last.endMillis!)))}</span></span></button>
        )}
        <button class="item" onClick={() => go(`shift-new-j${jid}-d${day}`)}><Plus /><span class="main"><span class="t">{t('day_add_hours')}</span></span></button>
        {isOff
          ? <button class="item" onClick={() => { setDayOff(jid, day, false); onClose() }}><Undo2 /><span class="main"><span class="t">{t('day_unmark_off')}</span></span></button>
          : !info.shifts.length && <button class="item" onClick={() => { setDayOff(jid, day, true); toast(t('marked_off')); onClose() }}><CalendarOff /><span class="main"><span class="t">{t('day_mark_off')}</span></span></button>}
        {!info.shifts.length && <>
          <button class="item" onClick={() => go(`shift-new-j${jid}-d${day}-kVACATION`)}><TreePalm /><span class="main"><span class="t">{t('day_vacation')}</span></span></button>
          <button class="item" onClick={() => go(`shift-new-j${jid}-d${day}-kSICK`)}><Stethoscope /><span class="main"><span class="t">{t('day_sick')}</span></span></button>
        </>}
        <button class="item" onClick={() => go('import')}><ScanText /><span class="main"><span class="t">{t('day_scan')}</span></span></button>
      </div>
    </Sheet>
  )
}

import { useState } from 'preact/hooks'
import { Clock, Plus } from 'lucide-preact'
import { t } from '../i18n'
import { useData, useTicker } from '../store'
import { monthReport } from '../report'
import { gridOvertime, gridRest } from '../domain/engine'
import { hm, money, time, dayShort, ltr } from '../format'
import { kindLabel } from '../labels'
import { selectedMonth } from '../ui-state'
import { Card, Empty, Fab, MonthNav, Page, Stat, jobColor, nav } from '../ui/kit'
import { ilDay, today } from '../domain/time'
import { WorkCalendar } from './workCalendar'

export function Shifts() {
  const d = useData()
  const [month, setMonth] = selectedMonth.use()
  const [filter, setFilter] = useState(0)
  const running = d.shifts.some((s) => s.endMillis === null)
  const now = useTicker(running ? 30_000 : 600_000, running)
  const r = monthReport(d, month, now)
  const shifts = r.shifts.filter((s) => !filter || s.jobId === filter).sort((a, b) => b.startMillis - a.startMillis)
  const res = [...r.results.values()].filter((x) => !filter || x.jobId === filter)
  const minutes = res.reduce((a, x) => a + x.workedMinutes, 0)
  const days = res.reduce((a, x) => a + x.workDays, 0)
  const gross = res.reduce((a, x) => a + x.gross, 0)
  const jobs = d.jobs.filter((j) => !j.archived || r.shifts.some((s) => s.jobId === j.id))

  const groups = new Map<number, typeof shifts>()
  for (const s of shifts) { const k = ilDay(s.startMillis); groups.set(k, [...(groups.get(k) ?? []), s]) }

  return (
    <Page>
      <div class="head"><h1>{t('shifts')}</h1></div>
      <MonthNav value={month} onChange={setMonth} />
      {jobs.length > 1 && (
        <div class="chips scroll">
          <button class={'chip' + (!filter ? ' on' : '')} onClick={() => setFilter(0)}>{t('all_jobs')}</button>
          {jobs.map((j) => <button class={'chip' + (filter === j.id ? ' on' : '')} onClick={() => setFilter(j.id)}><i class="dot" style={{ background: jobColor(j.colorIndex) }} />{j.name}</button>)}
        </div>
      )}
      <div class="stats">
        <Stat label={t('hours')} value={hm(minutes)} />
        <Stat label={t('work_days')} value={days} />
        <Stat label={t('gross')} value={money(gross)} />
      </div>
      {d.jobs.length > 0 && <WorkCalendar d={d} r={r} jobId={filter} today={today()} />}
      {!shifts.length && <Empty icon={<Clock />} title={t('no_shifts_title')} body={t('no_shifts_body')} />}
      {[...groups.entries()].map(([day, list]) => (
        <>
          <div class="day-h">{dayShort(day)}</div>
          {list.map((s) => {
            const job = d.jobs.find((j) => j.id === s.jobId)
            const sr = r.shiftResults.get(s.id)
            const times = s.endMillis !== null ? ltr(time(s.startMillis) + ' – ' + time(s.endMillis)) : t('since_time', ltr(time(s.startMillis)))
            const worked = sr?.workedMinutes ?? 0
            const sub = [job?.name, s.kind === 'WORK' ? t('hours_x', hm(worked)) : kindLabel(s.kind), s.breakMinutes ? t('break_x', s.breakMinutes) : ''].filter(Boolean).join(' · ')
            return (
              <Card onClick={() => nav('shift-' + s.id)}>
                <div style={{ display: 'flex', alignItems: 'center', gap: '12px' }}>
                  <i class="dot" style={{ background: jobColor(job?.colorIndex ?? 0) }} />
                  <div style={{ flex: 1, display: 'flex', flexDirection: 'column', gap: '2px' }}>
                    <b style={{ fontSize: '18px', fontWeight: 700 }} class="num">{s.kind === 'WORK' ? times : kindLabel(s.kind)}</b>
                    <span class="muted small">{sub}</span>
                    {sr && (
                      <div class="chips" style={{ marginTop: '4px', gap: '6px' }}>
                        {s.endMillis === null && <span class="pill-s pri">{t('running')}</span>}
                        {gridRest(sr.grid) > 0 && <span class="pill-s amber">{t('rest_day_pill')}</span>}
                        {sr.isNightShift && <span class="pill-s">{t('night')}</span>}
                        {gridOvertime(sr.grid) > 0 && <span class="pill-s">{t('overtime_x', hm(gridOvertime(sr.grid)))}</span>}
                        {s.kind === 'SICK' && sr.leaveFraction < 1 && <span class="pill-s">{Math.round(sr.leaveFraction * 100)}%</span>}
                      </div>
                    )}
                  </div>
                  {sr && <b class="money" style={{ fontSize: '18px' }}>{money(sr.pay)}</b>}
                </div>
              </Card>
            )
          })}
        </>
      ))}
      <Fab label={t('add_shift')} icon={<Plus />} onClick={() => nav(d.jobs.length ? 'shift-new' : 'job-new')} />
    </Page>
  )
}

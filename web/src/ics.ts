/** Calendar (.ics) export — on iPhone this is how payment reminders become real alerts. */
import { t } from './i18n'
import { addYears, isoDay, today, type Day } from './domain/time'
import { lastDue, occurrences } from './domain/recurrence'
import { chequeNumber } from './report'
import { paymentRule, type Data, type Payment } from './model'

const esc = (s: string) => s.replace(/\\/g, '\\\\').replace(/;/g, '\;').replace(/,/g, '\\,').replace(/\n/g, '\\n')
const dt = (d: Day) => isoDay(d).replace(/-/g, '')

function rrule(p: Payment): string | null {
  const n = Math.max(1, p.intervalCount || 1)
  const until = p.endEpochDay != null ? `;UNTIL=${dt(p.endEpochDay)}` : ''
  switch (p.recurrence) {
    case 'ONCE': return null
    case 'WEEKLY': return `FREQ=WEEKLY;INTERVAL=${n}${until}`
    case 'MONTHLY': return `FREQ=MONTHLY;INTERVAL=${n}${until}`
    case 'EVERY_N_MONTHS': return `FREQ=MONTHLY;INTERVAL=${n}${until}`
    case 'YEARLY': return `FREQ=YEARLY;INTERVAL=${n}${until}`
    case 'INSTALLMENTS': return `FREQ=MONTHLY;COUNT=${Math.max(1, p.installments ?? 1)}`
  }
}

function event(uid: string, day: Day, title: string, desc: string, rule: string | null, alarmDays: number, hour: number): string {
  const lines = [
    'BEGIN:VEVENT', `UID:${uid}@mazan`, `DTSTAMP:${new Date().toISOString().replace(/[-:]/g, '').slice(0, 15)}Z`,
    `DTSTART;VALUE=DATE:${dt(day)}`, `DTEND;VALUE=DATE:${dt(day + 1)}`, `SUMMARY:${esc(title)}`, `DESCRIPTION:${esc(desc)}`,
  ]
  if (rule) lines.push(`RRULE:${rule}`)
  // All-day event: trigger relative to 00:00, so −days + reminder hour.
  const mins = alarmDays * 1440 - hour * 60
  lines.push('BEGIN:VALARM', 'ACTION:DISPLAY', `DESCRIPTION:${esc(title)}`, `TRIGGER:${mins >= 0 ? '-' : ''}PT${Math.abs(mins)}M`, 'END:VALARM', 'END:VEVENT')
  return lines.join('\r\n')
}

export function buildIcs(d: Data, only?: Payment): string {
  const hour = d.settings.reminderHour ?? 9
  const list = only ? [only] : d.payments.filter((p) => !p.archived)
  const events: string[] = []
  for (const p of list) {
    const last = lastDue(paymentRule(p))
    if (last !== null && last < today() && p.recurrence !== 'ONCE') continue
    const amount = `₪${p.amount.toLocaleString('he-IL')}`
    if (p.method === 'CHEQUE' && p.chequeCount != null && p.chequeFromEpochDay != null) {
      // One event per cheque (each has its own number), plus a heads-up before the last one.
      const dates = occurrences(paymentRule(p), p.chequeFromEpochDay, p.chequeFromEpochDay + 400 * p.chequeCount).slice(0, p.chequeCount)
      dates.forEach((day, i) => {
        if (day < today()) return
        const no = chequeNumber(p.chequeFirstNumber, i)
        events.push(event(`chq-${p.id}-${day}`, day, `${no ? t('cheque_due_title', no, p.title) : p.title} · ${amount}`, p.note, null, Math.max(0, p.reminderDaysBefore), hour))
      })
      const lastDay = dates[dates.length - 1]
      if (lastDay !== undefined && lastDay - 21 >= today()) events.push(event(`chq-end-${p.id}`, lastDay - 21, t('cheque_left_one', p.title), t('cheques_left_body'), null, 0, hour))
      continue
    }
    events.push(event(`pay-${p.id}`, p.startEpochDay, `${p.title} · ${amount}`, [p.provider, p.policyNumber && t('policy_no_x', p.policyNumber), p.note].filter(Boolean).join(' · '), rrule(p), Math.max(0, p.reminderDaysBefore), hour))
    if (p.renewalEpochDay != null && p.renewalEpochDay >= today() && p.renewalEpochDay < addYears(today(), 5)) {
      events.push(event(`renew-${p.id}`, p.renewalEpochDay, t('notif_renewal_title', p.title), p.provider, null, 14, hour))
    }
  }
  return ['BEGIN:VCALENDAR', 'VERSION:2.0', 'PRODID:-//Mazan//HE', 'CALSCALE:GREGORIAN', 'X-WR-CALNAME:מאזן', ...events, 'END:VCALENDAR'].join('\r\n')
}

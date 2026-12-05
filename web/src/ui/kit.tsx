import type { ComponentChildren, JSX } from 'preact'
import { useState } from 'preact/hooks'
import { ArrowRight, Check, ChevronLeft, ChevronRight, CircleAlert, CircleCheck, Info, TriangleAlert, X } from 'lucide-preact'
import { t } from '../i18n'
import { toastCell } from '../ui-state'
import { monthName } from '../format'
import type { YM } from '../domain/time'

export const JOB_COLORS = ['#0F766E', '#2563EB', '#B45309', '#9333EA', '#DB2777', '#16A34A', '#0891B2', '#64748B']
export const jobColor = (i: number) => JOB_COLORS[((i % 8) + 8) % 8]

// ---------- navigation ----------
let depth = 0
export function nav(to: string) { depth++; location.hash = to }
export function replace(to: string) { history.replaceState(null, '', '#' + to); dispatchEvent(new HashChangeEvent('hashchange')) }
export function back() {
  if (depth > 0) { depth--; history.back() } else replace('home')
}
export function navTab(to: string) { depth = 0; replace(to) }

// ---------- layout ----------
export function Page(p: { children: ComponentChildren; sub?: boolean }) {
  return <main class={'page' + (p.sub ? ' sub' : '')}>{p.children}</main>
}

export function TopBar(p: { title: string; actions?: ComponentChildren; onBack?: () => void }) {
  return (
    <div class="topbar">
      <button class="icon-btn" aria-label={t('back')} onClick={p.onBack ?? back}><ArrowRight class="flip-ltr" /></button>
      <h1>{p.title}</h1>
      {p.actions}
    </div>
  )
}

export function Card(p: { title?: ComponentChildren; action?: ComponentChildren; children?: ComponentChildren; class?: string; onClick?: () => void }) {
  return (
    <section class={'card ' + (p.class ?? '') + (p.onClick ? ' click' : '')} onClick={p.onClick}>
      {(p.title || p.action) && <div class="card-title"><span>{p.title}</span>{p.action}</div>}
      {p.children}
    </section>
  )
}

export function Row(p: { label: ComponentChildren; value: ComponentChildren; strong?: boolean; color?: string }) {
  return <div class={'row' + (p.strong ? ' strong' : '')}><span>{p.label}</span><span class="v" style={p.color ? { color: p.color } : undefined}>{p.value}</span></div>
}

export function Stat(p: { label: string; value: ComponentChildren }) {
  return <div class="stat"><div class="label">{p.label}</div><div class="v">{p.value}</div></div>
}

export function Banner(p: { kind?: 'info' | 'warn' | 'ok' | 'err'; title?: string; children?: ComponentChildren; action?: ComponentChildren }) {
  const k = p.kind ?? 'info'
  const Icon = k === 'warn' ? TriangleAlert : k === 'ok' ? CircleCheck : k === 'err' ? CircleAlert : Info
  return (
    <div class={'banner ' + k} role={k === 'err' || k === 'warn' ? 'alert' : undefined}>
      <Icon aria-hidden="true" />
      <div>{p.title && <b>{p.title}</b>}<p>{p.children}</p>{p.action}</div>
    </div>
  )
}

export function Empty(p: { icon: ComponentChildren; title: string; body?: string; children?: ComponentChildren }) {
  return <div class="empty"><div class="circle">{p.icon}</div><h2>{p.title}</h2>{p.body && <p>{p.body}</p>}{p.children}</div>
}

export function MonthNav(p: { value: YM; onChange: (v: YM) => void }) {
  return (
    <div class="month-nav">
      <button class="icon-btn" aria-label={t('prev_month')} onClick={() => p.onChange(p.value - 1)}><ChevronRight class="flip-ltr" /></button>
      <b>{monthName(p.value)}</b>
      <button class="icon-btn" aria-label={t('next_month')} onClick={() => p.onChange(p.value + 1)}><ChevronLeft class="flip-ltr" /></button>
    </div>
  )
}

export function Fab(p: { label: string; icon: ComponentChildren; onClick: () => void; sub?: boolean }) {
  return <button class={'fab' + (p.sub ? ' sub' : '')} onClick={p.onClick}>{p.icon}<span>{p.label}</span></button>
}

export function CheckBox(p: { on: boolean; onToggle: () => void; label: string }) {
  return (
    <button class={'check' + (p.on ? ' on' : '')} role="checkbox" aria-checked={p.on} aria-label={p.label}
      onClick={(e) => { e.stopPropagation(); p.onToggle() }}>
      {p.on && <Check />}
    </button>
  )
}

// ---------- form controls ----------
type InputProps = Omit<JSX.InputHTMLAttributes<HTMLInputElement>, 'onChange' | 'value' | 'label' | 'prefix'> & {
  label: string; value: string; onValue: (v: string) => void; hint?: ComponentChildren; prefix?: string
}

export function Field({ label, value, onValue, hint, prefix, ...rest }: InputProps) {
  const input = <input class="input" value={value} onInput={(e) => onValue((e.target as HTMLInputElement).value)} {...rest} />
  return (
    <label class="field">
      <span>{label}</span>
      {prefix ? <div class="prefix"><b>{prefix}</b>{input}</div> : input}
      {hint && <div class="hint">{hint}</div>}
    </label>
  )
}

export function NumField(p: { label: string; value: string; onValue: (v: string) => void; hint?: ComponentChildren; prefix?: string; suffix?: string; decimal?: boolean; placeholder?: string }) {
  return <Field label={p.label} value={p.value} onValue={p.onValue} hint={p.hint} prefix={p.prefix} inputMode={p.decimal === false ? 'numeric' : 'decimal'} placeholder={p.placeholder} />
}

export function Area(p: { label: string; value: string; onValue: (v: string) => void; placeholder?: string; rows?: number }) {
  return (
    <label class="field"><span>{p.label}</span>
      <textarea class="input" rows={p.rows ?? 3} value={p.value} placeholder={p.placeholder} onInput={(e) => p.onValue((e.target as HTMLTextAreaElement).value)} />
    </label>
  )
}

export function Select<T extends string | number>(p: { label: string; value: T; options: [T, string][]; onValue: (v: T) => void; hint?: string }) {
  return (
    <label class="field"><span>{p.label}</span>
      <select class="input" value={String(p.value)} onChange={(e) => {
        const raw = (e.target as HTMLSelectElement).value
        const opt = p.options.find(([v]) => String(v) === raw)
        if (opt) p.onValue(opt[0])
      }}>
        {p.options.map(([v, l]) => <option value={String(v)}>{l}</option>)}
      </select>
      {p.hint && <div class="hint">{p.hint}</div>}
    </label>
  )
}

export function Toggle(p: { label: string; sub?: string; on: boolean; onToggle: (v: boolean) => void }) {
  return (
    <label class="toggle">
      <span class="tx">{p.label}{p.sub && <small>{p.sub}</small>}</span>
      <input type="checkbox" checked={p.on} onChange={(e) => p.onToggle((e.target as HTMLInputElement).checked)} />
      <span class="switch" aria-hidden="true" />
    </label>
  )
}

export function Seg<T extends string>(p: { value: T; options: [T, string][]; onValue: (v: T) => void; label?: string }) {
  return (
    <div class="seg" role="radiogroup" aria-label={p.label}>
      {p.options.map(([v, l]) => (
        <button role="radio" aria-checked={p.value === v} class={p.value === v ? 'on' : ''} onClick={() => p.onValue(v)}>
          {p.value === v && <Check />}{l}
        </button>
      ))}
    </div>
  )
}

// ---------- dialogs ----------
export function Sheet(p: { onClose: () => void; children: ComponentChildren }) {
  return <div class="scrim" onClick={p.onClose}><div class="sheet" role="dialog" aria-modal="true" onClick={(e) => e.stopPropagation()}>{p.children}</div></div>
}

export function useConfirm(): [(o: { title: string; text?: string; ok: string; danger?: boolean; onOk: () => void }) => void, ComponentChildren] {
  const [st, setSt] = useState<{ title: string; text?: string; ok: string; danger?: boolean; onOk: () => void } | null>(null)
  const el = st && (
    <Sheet onClose={() => setSt(null)}>
      <h2>{st.title}</h2>
      {st.text && <p>{st.text}</p>}
      <div class="btns" style={{ justifyContent: 'flex-end' }}>
        <button class="btn text" onClick={() => setSt(null)}>{t('cancel')}</button>
        <button class={'btn' + (st.danger ? ' danger' : '')} onClick={() => { const f = st.onOk; setSt(null); f() }}>{st.ok}</button>
      </div>
    </Sheet>
  )
  return [setSt, el]
}

export function Toast() {
  const [v] = toastCell.use()
  return v ? <div class="toast" role="status" key={v.id}>{v.text}</div> : null
}

export const CloseIcon = X

export function SaveBar(p: { children: ComponentChildren }) {
  return (
    <div style={{ position: 'fixed', bottom: 0, left: 0, right: 0, padding: '12px 16px calc(var(--safe-b) + 12px)', background: 'var(--bg)', borderTop: '1px solid var(--line)', zIndex: 6 }}>
      <div class="btns" style={{ maxWidth: '528px', margin: '0 auto', flexWrap: 'nowrap' }}>{p.children}</div>
    </div>
  )
}

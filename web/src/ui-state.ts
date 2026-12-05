/** Small UI-only state shared between tabs (selected month, toasts). */
import { useEffect, useState } from 'preact/hooks'
import { type YM, today, ymOfDay } from './domain/time'

type L = () => void
function cell<T>(initial: T) {
  let v = initial
  const ls = new Set<L>()
  return {
    get: () => v,
    set: (n: T) => { v = n; ls.forEach((l) => l()) },
    use(): [T, (n: T) => void] {
      const [, f] = useState(0)
      useEffect(() => { const l = () => f((x) => x + 1); ls.add(l); return () => { ls.delete(l) } }, [])
      return [v, this.set]
    },
  }
}

export const selectedMonth = cell<YM>(ymOfDay(today()))
export const toastCell = cell<{ text: string; id: number } | null>(null)

let toastTimer: number | undefined
export function toast(text: string) {
  toastCell.set({ text, id: Date.now() })
  clearTimeout(toastTimer)
  toastTimer = setTimeout(() => toastCell.set(null), 2600) as unknown as number
}

/** Files shared or picked before the import screen opened. */
export const pendingFiles = cell<File[]>([])

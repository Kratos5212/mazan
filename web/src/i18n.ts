import he from './i18n/he.json'
import en from './i18n/en.json'
import { WEB } from './i18n/web'

export type Lang = 'he' | 'en'
const TABLES: Record<Lang, Record<string, string>> = { he: { ...he, ...WEB.he }, en: { ...en, ...WEB.en } }

let lang: Lang = 'he'

export function resolveLang(setting: string | undefined): Lang {
  if (setting === 'he' || setting === 'en') return setting
  const nav = (typeof navigator !== 'undefined' && navigator.language) || 'he'
  return nav.toLowerCase().startsWith('en') ? 'en' : 'he'
}

export function setLang(l: Lang) {
  lang = l
  document.documentElement.lang = l
  document.documentElement.dir = l === 'he' ? 'rtl' : 'ltr'
}
export const getLang = () => lang
export const locale = () => (lang === 'he' ? 'he-IL' : 'en-IL')

/** t('days_hours', 3, '24:00') → "3 ימים · 24:00 שעות" */
export function t(key: string, ...args: (string | number)[]): string {
  const s = TABLES[lang][key] ?? TABLES.he[key] ?? key
  return args.length ? s.replace(/\{(\d+)\}/g, (_, i) => String(args[+i - 1] ?? '')) : s
}

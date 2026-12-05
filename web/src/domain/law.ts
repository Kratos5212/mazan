/** All the numbers Israeli law changes from year to year. Field names match the Android app (backups are shared). */
export interface TaxBracket { upTo: number; rate: number }

export interface LawParams {
  year: number
  taxBrackets: TaxBracket[]
  surtaxMonthlyThreshold: number
  surtaxRate: number
  creditPointValue: number
  blReducedThreshold: number
  blMaxIncome: number
  blReducedRate: number
  blFullRate: number
  healthReducedRate: number
  healthFullRate: number
  minimumWageHourly: number
  minimumWageMonthly: number
  travelDailyMax: number
  recuperationDayValue: number
  monthlyHoursDivisor: number
  weeklyHours: number
  dailyHours5Day: number
  dailyHours6Day: number
  nightShiftHours: number
  pensionCreditRate: number
  pensionCreditSalaryPct: number
  pensionCreditSalaryCap: number
  employerPensionPct: number
  employerSeverancePct: number
}

export const TOP = Number.MAX_VALUE

const COMMON = {
  surtaxRate: 0.03, blReducedRate: 0.0104, blFullRate: 0.07, healthReducedRate: 0.0323, healthFullRate: 0.0517,
  monthlyHoursDivisor: 182, weeklyHours: 42, dailyHours5Day: 8.6, dailyHours6Day: 8, nightShiftHours: 7,
  pensionCreditRate: 0.35, pensionCreditSalaryPct: 0.07, pensionCreditSalaryCap: 9_700,
  employerPensionPct: 6.5, employerSeverancePct: 6,
}

export const Y2025: LawParams = {
  ...COMMON, year: 2025,
  taxBrackets: [
    { upTo: 7_010, rate: 0.10 }, { upTo: 10_060, rate: 0.14 }, { upTo: 16_150, rate: 0.20 },
    { upTo: 22_440, rate: 0.31 }, { upTo: 46_690, rate: 0.35 }, { upTo: TOP, rate: 0.47 },
  ],
  surtaxMonthlyThreshold: 60_130, creditPointValue: 242, blReducedThreshold: 7_522, blMaxIncome: 50_695,
  minimumWageHourly: 34.32, minimumWageMonthly: 6_247.67, travelDailyMax: 22.60, recuperationDayValue: 418,
}

/** 2026: 20% bracket widened to 19,000 and 31% to 25,100. Minimum wage from 1.4.2026: 35.40/h, 6,443.85/month. */
export const Y2026: LawParams = {
  ...COMMON, year: 2026,
  taxBrackets: [
    { upTo: 7_010, rate: 0.10 }, { upTo: 10_060, rate: 0.14 }, { upTo: 19_000, rate: 0.20 },
    { upTo: 25_100, rate: 0.31 }, { upTo: 46_690, rate: 0.35 }, { upTo: TOP, rate: 0.47 },
  ],
  surtaxMonthlyThreshold: 60_130, creditPointValue: 242, blReducedThreshold: 7_703, blMaxIncome: 51_910,
  minimumWageHourly: 35.40, minimumWageMonthly: 6_443.85, travelDailyMax: 22.60, recuperationDayValue: 418,
}

export const BUILT_IN: Record<number, LawParams> = { 2025: Y2025, 2026: Y2026 }

/** User override, else built-in, else the closest earlier year (copied), else the earliest built-in. */
export function lawForYear(year: number, overrides: Record<string, LawParams> = {}): LawParams {
  const o = overrides[String(year)]
  if (o) return { ...COMMON, ...o, year }
  if (BUILT_IN[year]) return BUILT_IN[year]
  const all: Record<number, LawParams> = { ...BUILT_IN }
  for (const k of Object.keys(overrides)) all[+k] = { ...COMMON, ...overrides[k] }
  const earlier = Object.keys(all).map(Number).filter((y) => y <= year).sort((a, b) => b - a)[0]
  if (earlier !== undefined) return { ...all[earlier], year }
  return { ...Y2025, year }
}

export const isBuiltInYear = (year: number) => !!BUILT_IN[year]

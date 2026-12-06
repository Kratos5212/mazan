import { t } from './i18n'
import type { CheckField } from './domain/check'
import type { HolidayType, City } from './domain/calendar'
import type { PayType, ShiftKind } from './domain/engine'
import type { Recurrence } from './domain/recurrence'
import type { InsuranceType, PayMethod, PaymentCategory } from './model'

export const payTypeLabel = (p: PayType) => t({ HOURLY: 'pay_hourly', MONTHLY: 'pay_monthly', GLOBAL: 'pay_global' }[p])
export const kindLabel = (k: ShiftKind) => t({ WORK: 'kind_work', SICK: 'kind_sick', VACATION: 'kind_vacation', HOLIDAY: 'kind_holiday', RESERVE: 'kind_reserve' }[k])
export const recLabel = (r: Recurrence) => t({ ONCE: 'rec_once', WEEKLY: 'rec_weekly', MONTHLY: 'rec_monthly', YEARLY: 'rec_yearly', EVERY_N_MONTHS: 'rec_every_n_months', INSTALLMENTS: 'rec_installments' }[r])
export const cityLabel = (c: City) => t({ JERUSALEM: 'city_jerusalem', TEL_AVIV: 'city_tel_aviv', HAIFA: 'city_haifa', BEER_SHEVA: 'city_beer_sheva', EILAT: 'city_eilat' }[c])
export const holidayLabel = (h: HolidayType) => t({
  ROSH_HASHANA_1: 'h_rosh_hashana_1', ROSH_HASHANA_2: 'h_rosh_hashana_2', YOM_KIPPUR: 'h_yom_kippur', SUKKOT: 'h_sukkot',
  SHMINI_ATZERET: 'h_shmini_atzeret', PESACH_1: 'h_pesach_1', PESACH_7: 'h_pesach_7', SHAVUOT: 'h_shavuot', INDEPENDENCE_DAY: 'h_independence',
}[h])
export const catLabel = (c: PaymentCategory) => t({
  HOUSING: 'cat_housing', ARNONA: 'cat_arnona', UTILITIES: 'cat_utilities', PHONE_INTERNET: 'cat_phone', INSURANCE: 'cat_insurance',
  CAR: 'cat_car', TRANSPORT: 'cat_transport', LOAN: 'cat_loan', CREDIT_CARD: 'cat_credit_card', SUBSCRIPTIONS: 'cat_subscriptions',
  EDUCATION: 'cat_education', KIDS: 'cat_kids', HEALTH: 'cat_health', GROCERIES: 'cat_groceries', SAVINGS: 'cat_savings',
  DONATIONS: 'cat_donations', TAXES: 'cat_taxes', INCOME: 'cat_income', OTHER: 'cat_other',
}[c])
export const insLabel = (i: InsuranceType) => t('ins_' + i.toLowerCase())
export const fieldLabel = (f: CheckField) => t({
  GROSS: 'gross', NET_SALARY: 'net_salary', NET: 'net_to_pay', EMPLOYER_PENSION: 'employer_pension', SEVERANCE: 'severance', BONUS: 'bonus', MEALS: 'meals', INCOME_TAX: 'income_tax', NATIONAL_INSURANCE: 'national_insurance', HEALTH_TAX: 'health_tax',
  PENSION: 'pension_employee', STUDY_FUND: 'study_fund_employee', TRAVEL: 'travel', HOURLY_RATE: 'hourly_rate',
  HOURS_TOTAL: 'hours_total', HOURS_100: 'hours_100', HOURS_125: 'hours_125', HOURS_150: 'hours_150', HOURS_175: 'hours_175', HOURS_200: 'hours_200',
}[f])

export const INSURERS = ['כלל', 'מגדל', 'הראל', 'הפניקס', 'מנורה מבטחים', 'איילון', 'הכשרה', 'ביטוח ישיר', 'AIG', 'שומרה', 'ליברה', 'WeSure', '9 מיליון', 'שלמה ביטוח', 'פספורטכארד', 'ביטוח חקלאי', 'מכבי (שב"ן)', 'כללית (שב"ן)', 'מאוחדת (שב"ן)', 'לאומית (שב"ן)']
export const FUNDS = ['מגדל מקפת', 'כלל פנסיה', 'הראל פנסיה', 'הפניקס', 'מנורה מבטחים', 'מיטב', 'אלטשולר שחם', 'מור', 'אנליסט', 'ילין לפידות', 'אינפיניטי', 'הלמן אלדובי']
export const methodLabel = (m: PayMethod) => t({ TRANSFER: 'method_transfer', STANDING_ORDER: 'method_standing_order', CREDIT_CARD: 'method_credit_card', CHEQUE: 'method_cheque', CASH: 'method_cash', OTHER: 'method_other' }[m])

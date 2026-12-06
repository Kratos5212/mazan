package com.mazan.app.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.ChildCare
import androidx.compose.material.icons.filled.VolunteerActivism
import androidx.compose.material.icons.filled.Apartment
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import com.mazan.app.R
import com.mazan.app.data.InsuranceType
import com.mazan.app.data.PayMethod
import com.mazan.app.data.PaymentCategory
import com.mazan.app.data.ThemeMode
import com.mazan.app.domain.CheckField
import com.mazan.app.domain.City
import com.mazan.app.domain.HolidayType
import com.mazan.app.domain.PayType
import com.mazan.app.domain.Recurrence
import com.mazan.app.domain.ShiftKind
import com.mazan.app.domain.TaxMode
import com.mazan.app.domain.WorkWeek

@Composable fun PayType.label() = stringResource(when (this) {
    PayType.HOURLY -> R.string.pay_hourly
    PayType.MONTHLY -> R.string.pay_monthly
    PayType.GLOBAL -> R.string.pay_global
})

@Composable fun WorkWeek.label() = stringResource(if (this == WorkWeek.FIVE) R.string.week_five else R.string.week_six)

@Composable fun TaxMode.label() = stringResource(if (this == TaxMode.PRIMARY) R.string.tax_primary else R.string.tax_secondary)

@Composable fun ShiftKind.label() = stringResource(when (this) {
    ShiftKind.WORK -> R.string.kind_work
    ShiftKind.SICK -> R.string.kind_sick
    ShiftKind.VACATION -> R.string.kind_vacation
    ShiftKind.HOLIDAY -> R.string.kind_holiday
    ShiftKind.RESERVE -> R.string.kind_reserve
})

@Composable fun Recurrence.label() = stringResource(when (this) {
    Recurrence.ONCE -> R.string.rec_once
    Recurrence.WEEKLY -> R.string.rec_weekly
    Recurrence.MONTHLY -> R.string.rec_monthly
    Recurrence.YEARLY -> R.string.rec_yearly
    Recurrence.EVERY_N_MONTHS -> R.string.rec_every_n_months
    Recurrence.INSTALLMENTS -> R.string.rec_installments
})

@Composable fun City.label() = stringResource(when (this) {
    City.JERUSALEM -> R.string.city_jerusalem
    City.TEL_AVIV -> R.string.city_tel_aviv
    City.HAIFA -> R.string.city_haifa
    City.BEER_SHEVA -> R.string.city_beer_sheva
    City.EILAT -> R.string.city_eilat
})

@Composable fun ThemeMode.label() = stringResource(when (this) {
    ThemeMode.SYSTEM -> R.string.theme_system
    ThemeMode.LIGHT -> R.string.theme_light
    ThemeMode.DARK -> R.string.theme_dark
})

@Composable fun HolidayType.label() = stringResource(when (this) {
    HolidayType.ROSH_HASHANA_1 -> R.string.h_rosh_hashana_1
    HolidayType.ROSH_HASHANA_2 -> R.string.h_rosh_hashana_2
    HolidayType.YOM_KIPPUR -> R.string.h_yom_kippur
    HolidayType.SUKKOT -> R.string.h_sukkot
    HolidayType.SHMINI_ATZERET -> R.string.h_shmini_atzeret
    HolidayType.PESACH_1 -> R.string.h_pesach_1
    HolidayType.PESACH_7 -> R.string.h_pesach_7
    HolidayType.SHAVUOT -> R.string.h_shavuot
    HolidayType.INDEPENDENCE_DAY -> R.string.h_independence
})

@Composable fun PaymentCategory.label() = stringResource(when (this) {
    PaymentCategory.HOUSING -> R.string.cat_housing
    PaymentCategory.ARNONA -> R.string.cat_arnona
    PaymentCategory.UTILITIES -> R.string.cat_utilities
    PaymentCategory.PHONE_INTERNET -> R.string.cat_phone
    PaymentCategory.INSURANCE -> R.string.cat_insurance
    PaymentCategory.CAR -> R.string.cat_car
    PaymentCategory.TRANSPORT -> R.string.cat_transport
    PaymentCategory.LOAN -> R.string.cat_loan
    PaymentCategory.CREDIT_CARD -> R.string.cat_credit_card
    PaymentCategory.SUBSCRIPTIONS -> R.string.cat_subscriptions
    PaymentCategory.EDUCATION -> R.string.cat_education
    PaymentCategory.KIDS -> R.string.cat_kids
    PaymentCategory.HEALTH -> R.string.cat_health
    PaymentCategory.GROCERIES -> R.string.cat_groceries
    PaymentCategory.SAVINGS -> R.string.cat_savings
    PaymentCategory.DONATIONS -> R.string.cat_donations
    PaymentCategory.TAXES -> R.string.cat_taxes
    PaymentCategory.INCOME -> R.string.cat_income
    PaymentCategory.OTHER -> R.string.cat_other
})

val PaymentCategory.icon: ImageVector get() = when (this) {
    PaymentCategory.HOUSING -> Icons.Default.Home
    PaymentCategory.ARNONA -> Icons.Default.Apartment
    PaymentCategory.UTILITIES -> Icons.Default.Bolt
    PaymentCategory.PHONE_INTERNET -> Icons.Default.PhoneAndroid
    PaymentCategory.INSURANCE -> Icons.Default.Shield
    PaymentCategory.CAR -> Icons.Default.DirectionsCar
    PaymentCategory.TRANSPORT -> Icons.Default.DirectionsBus
    PaymentCategory.LOAN -> Icons.Default.AccountBalance
    PaymentCategory.CREDIT_CARD -> Icons.Default.CreditCard
    PaymentCategory.SUBSCRIPTIONS -> Icons.Default.Subscriptions
    PaymentCategory.EDUCATION -> Icons.Default.School
    PaymentCategory.KIDS -> Icons.Default.ChildCare
    PaymentCategory.HEALTH -> Icons.Default.LocalHospital
    PaymentCategory.GROCERIES -> Icons.Default.ShoppingCart
    PaymentCategory.SAVINGS -> Icons.Default.Savings
    PaymentCategory.DONATIONS -> Icons.Default.VolunteerActivism
    PaymentCategory.TAXES -> Icons.Default.AccountBalanceWallet
    PaymentCategory.INCOME -> Icons.Default.Payments
    PaymentCategory.OTHER -> Icons.Default.MoreHoriz
}

@Composable fun PayMethod.label() = stringResource(when (this) {
    PayMethod.TRANSFER -> R.string.method_transfer
    PayMethod.STANDING_ORDER -> R.string.method_standing_order
    PayMethod.CREDIT_CARD -> R.string.method_credit_card
    PayMethod.CHEQUE -> R.string.method_cheque
    PayMethod.CASH -> R.string.method_cash
    PayMethod.OTHER -> R.string.method_other
})

@Composable fun InsuranceType.label() = stringResource(when (this) {
    InsuranceType.HEALTH -> R.string.ins_health
    InsuranceType.LIFE -> R.string.ins_life
    InsuranceType.CAR_MANDATORY -> R.string.ins_car_mandatory
    InsuranceType.CAR_COMPREHENSIVE -> R.string.ins_car_comprehensive
    InsuranceType.CAR_THIRD_PARTY -> R.string.ins_car_third_party
    InsuranceType.HOME_STRUCTURE -> R.string.ins_home_structure
    InsuranceType.HOME_CONTENTS -> R.string.ins_home_contents
    InsuranceType.MORTGAGE_LIFE -> R.string.ins_mortgage_life
    InsuranceType.DISABILITY -> R.string.ins_disability
    InsuranceType.CRITICAL_ILLNESS -> R.string.ins_critical_illness
    InsuranceType.NURSING -> R.string.ins_nursing
    InsuranceType.TRAVEL -> R.string.ins_travel
    InsuranceType.DENTAL -> R.string.ins_dental
    InsuranceType.PET -> R.string.ins_pet
    InsuranceType.OTHER -> R.string.ins_other
})

@Composable fun CheckField.label() = stringResource(when (this) {
    CheckField.GROSS -> R.string.gross
    CheckField.NET -> R.string.net_to_pay
    CheckField.NET_SALARY -> R.string.net_salary
    CheckField.EMPLOYER_PENSION -> R.string.employer_pension
    CheckField.SEVERANCE -> R.string.severance
    CheckField.BONUS -> R.string.bonus
    CheckField.MEALS -> R.string.meals
    CheckField.INCOME_TAX -> R.string.income_tax
    CheckField.NATIONAL_INSURANCE -> R.string.national_insurance
    CheckField.HEALTH_TAX -> R.string.health_tax
    CheckField.PENSION -> R.string.pension_employee
    CheckField.STUDY_FUND -> R.string.study_fund_employee
    CheckField.TRAVEL -> R.string.travel
    CheckField.HOURLY_RATE -> R.string.hourly_rate
    CheckField.HOURS_TOTAL -> R.string.hours_total
    CheckField.HOURS_100 -> R.string.hours_100
    CheckField.HOURS_125 -> R.string.hours_125
    CheckField.HOURS_150 -> R.string.hours_150
    CheckField.HOURS_175 -> R.string.hours_175
    CheckField.HOURS_200 -> R.string.hours_200
})

/** Common Israeli insurers / funds, offered as suggestions (free text is always allowed). */
object Providers {
    val insurers = listOf(
        "כלל", "מגדל", "הראל", "הפניקס", "מנורה מבטחים", "איילון", "הכשרה", "ביטוח ישיר", "AIG",
        "שומרה", "ליברה", "WeSure", "9 מיליון", "שלמה ביטוח", "פספורטכארד", "ביטוח חקלאי",
        "מכבי (שב\"ן)", "כללית (שב\"ן)", "מאוחדת (שב\"ן)", "לאומית (שב\"ן)",
    )
    val funds = listOf(
        "מגדל מקפת", "כלל פנסיה", "הראל פנסיה", "הפניקס", "מנורה מבטחים", "מיטב", "אלטשולר שחם",
        "מור", "אנליסט", "ילין לפידות", "אינפיניטי", "הלמן אלדובי",
    )
}

package com.mazan.app.screens

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToKey
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.mazan.app.MainActivity
import com.mazan.app.MazanApp
import com.mazan.app.data.AdvanceEntity
import com.mazan.app.data.InsuranceType
import com.mazan.app.data.PayMethod
import com.mazan.app.data.JobEntity
import com.mazan.app.data.PaymentCategory
import com.mazan.app.data.PaymentEntity
import com.mazan.app.data.PayslipEntity
import com.mazan.app.data.ShiftEntity
import com.mazan.app.domain.IL_ZONE
import com.mazan.app.domain.PayType
import com.mazan.app.domain.Recurrence
import com.mazan.app.domain.TaxMode
import com.mazan.app.ui.Routes
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import com.mazan.app.data.WorkDays
import com.mazan.app.domain.ShiftKind
import kotlinx.coroutines.flow.first
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

/**
 * Renders the real app screens on the JVM (no emulator) with seeded demo data.
 * Output: PNG files in app/build/screens
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "iw-rIL-w400dp-h880dp-xxhdpi")
class ScreenshotTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private val out = "build/screens"

    private fun seed(onboarded: Boolean = true) = runBlocking {
        val app = ApplicationProvider.getApplicationContext<MazanApp>()
        val repo = app.container.repository
        if (!onboarded) return@runBlocking
        val cafe = repo.saveJob(JobEntity(name = "בית קפה", employer = "", colorIndex = 0, payType = PayType.HOURLY, hourlyRate = 42.0, travelPerDay = 22.6, defaultBreakMinutes = 30, pensionProvider = "מגדל מקפת"))
        val office = repo.saveJob(JobEntity(name = "משרד", colorIndex = 1, payType = PayType.MONTHLY, monthlySalary = 4_500.0, jobScopePct = 50.0, taxMode = TaxMode.SECONDARY, secondaryTaxRatePct = 47.0, pensionEnabled = false))
        app.container.settings.update { it.copy(onboardingDone = true, displayName = "נועה", creditPoints = 2.25, primaryJobId = cafe) }

        val today = LocalDate.now(IL_ZONE)
        val month = YearMonth.from(today)
        fun ms(d: LocalDate, h: Int, m: Int = 0) = d.atTime(LocalTime.of(h, m)).atZone(IL_ZONE).toInstant().toEpochMilli()
        val days = (1 until today.dayOfMonth).map { month.atDay(it) }
        days.forEachIndexed { i, d ->
            when {
                d.dayOfWeek.value == 6 -> repo.saveShift(ShiftEntity(jobId = cafe, startMillis = ms(d, 9), endMillis = ms(d, 17), breakMinutes = 30))
                i % 3 == 2 -> repo.saveShift(ShiftEntity(jobId = cafe, startMillis = ms(d, 17), endMillis = ms(d.plusDays(1), 2), breakMinutes = 30, tips = 120.0))
                else -> repo.saveShift(ShiftEntity(jobId = cafe, startMillis = ms(d, 8), endMillis = ms(d, 18), breakMinutes = 30))
            }
        }
        repo.saveShift(ShiftEntity(jobId = cafe, startMillis = System.currentTimeMillis() - 3 * 3_600_000L - 17 * 60_000L))
        // Last month: shifts at the cafe (no payslip yet) and the office payslip already in.
        val last = month.minusMonths(1)
        (1..last.lengthOfMonth()).map { last.atDay(it) }.filter { it.dayOfWeek.value in 1..4 }.forEach { d ->
            repo.saveShift(ShiftEntity(jobId = cafe, startMillis = ms(d, 8), endMillis = ms(d, 16), breakMinutes = 30))
        }
        val lastOffice = repo.reportFor(last).results.getValue(office)
        repo.savePayslip(PayslipEntity(jobId = office, year = last.year, month = last.monthValue, gross = lastOffice.gross, netSalary = lastOffice.net, net = lastOffice.net - 60))
        repo.saveAdvance(AdvanceEntity(jobId = cafe, epochDay = month.atDay(1).toEpochDay(), amount = 500.0, note = "מפרעה"))

        val first = month.atDay(1)
        val rentStart = first.plusDays(9).minusMonths(10)
        repo.savePayment(PaymentEntity(title = "שכר דירה", amount = 4_200.0, category = PaymentCategory.HOUSING, startEpochDay = rentStart.toEpochDay(),
            method = PayMethod.CHEQUE, chequeFirstNumber = "000231", chequeCount = 12, chequeFromEpochDay = rentStart.toEpochDay()))
        repo.savePayment(PaymentEntity(title = "חשמל", amount = 380.0, category = PaymentCategory.UTILITIES, recurrence = Recurrence.EVERY_N_MONTHS, intervalCount = 2, startEpochDay = today.plusDays(3).toEpochDay()))
        repo.savePayment(PaymentEntity(title = "ארנונה", amount = 450.0, category = PaymentCategory.ARNONA, recurrence = Recurrence.EVERY_N_MONTHS, intervalCount = 2, startEpochDay = today.plusDays(6).toEpochDay()))
        repo.savePayment(PaymentEntity(title = "Netflix", amount = 54.9, category = PaymentCategory.SUBSCRIPTIONS, startEpochDay = today.minusDays(2).toEpochDay(), autoPay = true))
        repo.savePayment(PaymentEntity(title = "סלולר", amount = 39.9, category = PaymentCategory.PHONE_INTERNET, startEpochDay = today.plusDays(1).toEpochDay()))
        repo.savePayment(PaymentEntity(title = "מקרר חדש", amount = 350.0, category = PaymentCategory.OTHER, recurrence = Recurrence.INSTALLMENTS, installments = 12, startEpochDay = first.plusDays(14).toEpochDay()))
        repo.savePayment(PaymentEntity(title = "ביטוח רכב מקיף", amount = 3_100.0, category = PaymentCategory.INSURANCE, recurrence = Recurrence.YEARLY, startEpochDay = today.plusDays(20).toEpochDay(), provider = "כלל", policyNumber = "4471-22", insuranceType = InsuranceType.CAR_COMPREHENSIVE, renewalEpochDay = today.plusDays(20).toEpochDay()))
        repo.savePayment(PaymentEntity(title = "ביטוח בריאות", amount = 189.0, category = PaymentCategory.INSURANCE, startEpochDay = first.plusDays(1).toEpochDay(), provider = "מגדל", insuranceType = InsuranceType.HEALTH, autoPay = true))
        repo.savePayment(PaymentEntity(title = "מקדמות מס הכנסה", amount = 620.0, category = PaymentCategory.TAXES, startEpochDay = today.plusDays(10).toEpochDay()))
        repo.savePayment(PaymentEntity(title = "ביטוח דירה", amount = 74.0, category = PaymentCategory.INSURANCE, startEpochDay = first.plusDays(4).toEpochDay(), provider = "הראל", insuranceType = InsuranceType.HOME_CONTENTS, autoPay = true))
    }

    private fun shot(name: String, route: String? = null) {
        if (route != null) {
            compose.runOnUiThread { compose.activity.pendingRoute.value = route }
        }
        compose.waitForIdle()
        Thread.sleep(300)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("$out/$name.png")
    }

    /** A month with gaps: the calendar shows colours, a day off, a vacation day and the missing days. */
    @Test fun workCalendar() {
        val app = ApplicationProvider.getApplicationContext<MazanApp>()
        runBlocking {
            val repo = app.container.repository
            val cafe = repo.saveJob(JobEntity(name = "בית קפה", colorIndex = 0, payType = PayType.HOURLY, hourlyRate = 42.0))
            app.container.settings.update { it.copy(onboardingDone = true, displayName = "נועה", primaryJobId = cafe) }
            val today = LocalDate.now(IL_ZONE)
            val month = YearMonth.from(today)
            fun ms(d: LocalDate, h: Int, m: Int = 0) = d.atTime(LocalTime.of(h, m)).atZone(IL_ZONE).toInstant().toEpochMilli()
            for (n in 1 until today.dayOfMonth) {
                val d = month.atDay(n)
                val wd = d.dayOfWeek.value % 7
                when {
                    n == 10 -> repo.setDayOff(cafe, d, true)
                    n == 22 -> repo.saveShift(ShiftEntity(jobId = cafe, startMillis = ms(d, 8), endMillis = ms(d, 16, 36), kind = ShiftKind.VACATION))
                    n % 9 == 6 -> Unit // missing
                    wd == 5 -> Unit
                    wd == 6 -> if (n < 8) repo.saveShift(ShiftEntity(jobId = cafe, startMillis = ms(d, 9), endMillis = ms(d, 15)))
                    n % 4 == 1 -> repo.saveShift(ShiftEntity(jobId = cafe, startMillis = ms(d, 8), endMillis = ms(d, 19), breakMinutes = 30))
                    n % 5 == 2 -> repo.saveShift(ShiftEntity(jobId = cafe, startMillis = ms(d, 10), endMillis = ms(d, 15)))
                    else -> repo.saveShift(ShiftEntity(jobId = cafe, startMillis = ms(d, 8), endMillis = ms(d, 17), breakMinutes = 30))
                }
            }
        }
        compose.activityRule.scenario.recreate()
        shot("17_home_missing")
        shot("18_work_calendar", "shifts")
        compose.onNode(androidx.compose.ui.test.hasScrollToKeyAction()).performScrollToKey("calendar")
        shot("19_work_calendar_grid")
        shot("21_job_days_off", Routes.job(1))
        compose.onNode(androidx.compose.ui.test.hasText(app.getString(com.mazan.app.R.string.fixed_days_off))).performScrollTo()
        shot("21_job_days_off")
        shot("19b_back_to_shifts", "shifts")
        val missing = WorkDays.missing(runBlocking {
            val r = app.container.repository.reportFor(YearMonth.now(IL_ZONE))
            WorkDays.monthDays(r, app.container.repository.dayOffs.first(), WorkDays.firstRecords(app.container.repository.firstShiftDays.first(), emptyList()), 0L, LocalDate.now(IL_ZONE))
        })
        if (missing.isNotEmpty()) {
            compose.onAllNodes(androidx.compose.ui.test.hasText(missing.first().dayOfMonth.toString(), substring = false)).onLast().performClick()
            shot("20_day_sheet")
        }
    }

    @Test fun onboarding() {
        seed(onboarded = false)
        compose.activityRule.scenario.recreate()
        shot("01_onboarding")
    }

    @Test fun mainScreens() {
        seed()
        compose.activityRule.scenario.recreate()
        shot("02_home")
        shot("03_shifts", "shifts")
        shot("04_pay", "pay")
        shot("05_payments", "payments")
        shot("06_settings", "settings")
        shot("07_new_shift", Routes.shift())
        shot("08_new_policy", Routes.payment(insurance = true))
        shot("09_jobs", "jobs")
        shot("10_job_editor", Routes.job(1))
        shot("11_import", "import")
        shot("13_job_part_time", Routes.job(2))
        shot("14_rent_cheques", Routes.payment(1))
        val app = ApplicationProvider.getApplicationContext<MazanApp>()
        app.container.payMonth.value = YearMonth.now(IL_ZONE).minusMonths(1)
        shot("15_pay_last_month", "pay")
        compose.onNode(androidx.compose.ui.test.hasScrollToKeyAction()).performScrollToKey("estVsSlip")
        shot("16_est_vs_slip")
    }

    @Test fun payslipCheck() {
        seed()
        val app = ApplicationProvider.getApplicationContext<MazanApp>()
        val id = runBlocking {
            val m = YearMonth.now(IL_ZONE)
            val r = app.container.repository.reportFor(m).results.getValue(1L)
            // A payslip that "forgot" some overtime hours and travel.
            app.container.repository.savePayslip(PayslipEntity(
                jobId = 1, year = m.year, month = m.monthValue, gross = r.gross - 420, net = r.net - 500 - 380,
                incomeTax = r.incomeTax, nationalInsurance = r.nationalInsurance, healthTax = r.healthTax,
                pensionEmployee = r.pensionEmployee, hoursTotal = r.workedMinutes / 60.0, hours125 = (r.grid.byPercent()[125]!! / 60.0) - 4,
                hours150 = r.grid.byPercent()[150]!! / 60.0, travel = 0.0, hourlyRate = 42.0,
            ))
        }
        compose.activityRule.scenario.recreate()
        shot("12_payslip_check", Routes.payslipCheck(id))
    }
}

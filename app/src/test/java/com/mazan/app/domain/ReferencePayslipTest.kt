package com.mazan.app.domain

import com.mazan.app.ai.ImportLogic
import com.mazan.app.ai.ParsedPayslip
import com.mazan.app.ai.PrevSlip
import com.mazan.app.data.AppSettings
import com.mazan.app.data.JobEntity
import com.mazan.app.data.MealsSource
import com.mazan.app.data.VoluntaryInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

/**
 * A typical Israeli payslip layout (sample numbers), Oct 2026: hourly 51 ₪ × 173.8 h, bonus 356, travel 169 a month,
 * pension 6% (כלל), 2.25 credit points.
 * Gross 9,389 · tax 304 · BL 198 · health 336 · pension 532 → net salary 8,019; advance 1,106 and meals 405 → 6,508 to pay.
 */
class ReferencePayslipTest {
    private val law = LawParams.Y2026
    private val month = YearMonth.of(2026, 10)

    private val rules = JobRules(
        id = 1, payType = PayType.HOURLY, hourlyRate = 51.0, monthlySalary = 0.0, globalOvertimeHours = 0.0,
        globalOvertimePay = 0.0, workWeek = WorkWeek.FIVE, customDailyHours = null, weeklyOvertime = true, restDayPay = true,
        nightBonusPct = 0.0, travelPerDay = 0.0, travelMonthlyCap = 0.0, pensionEnabled = true, pensionEmployeePct = 6.0,
        studyFundEnabled = false, studyFundEmployeePct = 2.5, taxMode = TaxMode.PRIMARY, secondaryTaxRate = 0.47,
        travelMonthly = 169.0, monthlyBonus = 356.0, mealPerShift = 16.2,
    )

    /** 25 workdays in October (no Saturdays, not Oct 30), 24 × 6:57 + 1 × 7:00 = 173.8 h, no overtime. */
    private fun shifts(): List<ShiftInput> {
        val days = (1..31).map { LocalDate.of(2026, 10, it) }.filter { it.dayOfWeek != java.time.DayOfWeek.SATURDAY && it.dayOfMonth != 30 }
        assertEquals(25, days.size)
        return days.mapIndexed { i, d ->
            val start = d.atTime(9, 0).atZone(IL_ZONE).toInstant().toEpochMilli()
            val minutes = if (i == 0) 420 else 417
            ShiftInput(i + 1L, start, start + minutes * 60_000L, 0, ShiftKind.WORK, 0.0, 0.0, true)
        }
    }

    private fun result(): JobMonthResult {
        val inputs = shifts()
        return PayEngine.month(rules, inputs, PayEngine.computeShifts(rules, inputs, emptyList(), law), month, law, 2.25)
    }

    private val slip = PayslipValues(
        gross = 9389.0, net = 6508.0, incomeTax = 304.0, nationalInsurance = 198.0, healthTax = 336.0, pensionEmployee = 532.0,
        hoursTotal = 173.8, travel = 169.0, hourlyRate = 51.0, advances = 1106.0, netSalary = 8019.0, meals = 405.0,
        bonus = 356.0, employerPension = 576.0, severance = 532.0, pensionableSalary = 8864.0, vacationBalance = 7.87, sickBalance = 14.8,
    )

    @Test fun engineMatchesThePayslip() {
        val r = result()
        assertEquals(25, r.workDays)
        assertEquals(9388.8, r.gross, 0.01)
        assertEquals(169.0, r.travel, 0.0)
        assertEquals(356.0, r.bonuses, 0.0)
        assertEquals(304.0, r.incomeTax, 2.0)
        assertEquals(198.0, r.nationalInsurance, 2.0)
        assertEquals(336.0, r.healthTax, 2.0)
        assertEquals(532.0, r.pensionEmployee, 1.0)
        assertEquals(8019.0, r.net, 2.0)
        assertEquals(405.0, r.meals, 0.01)
        assertEquals(576.0, r.employerPension, 1.0)
        assertEquals(532.0, r.employerSeverance, 1.0)
    }

    @Test fun payslipCheckIsAllGood() {
        val r = result()
        val items = PayslipCheck.compare(r, slip, 51.0, advances = 0.0)
        val fields = items.map { it.field }.toSet()
        assertTrue(CheckField.NET_SALARY in fields && CheckField.MEALS in fields && CheckField.BONUS in fields && CheckField.SEVERANCE in fields)
        assertEquals(emptyList<CheckItem>(), items.filter { it.status != CheckStatus.OK })
        assertEquals(6508.0, items.first { it.field == CheckField.NET }.expected, 2.0)
    }

    @Test fun missingMealsShowsAsANetGap() {
        val r = result().copy(meals = 0.0)
        val items = PayslipCheck.compare(r, slip.copy(meals = null), 51.0)
        assertEquals(CheckStatus.AGAINST_YOU, items.first { it.field == CheckField.NET }.status) // no meal estimate → the payslip looks short
        assertFalse(items.any { it.field == CheckField.MEALS })
    }

    @Test fun voluntaryDeductionsPreferThePayslip() {
        val v = VoluntaryInfo.of(400.0, 405.0, 20.0)!!
        assertEquals(400.0, v.meals, 0.0); assertEquals(MealsSource.PAYSLIP, v.mealsSource); assertEquals(420.0, v.total, 0.0)
        assertEquals(MealsSource.ESTIMATE, VoluntaryInfo.of(null, 405.0, null)!!.mealsSource)
        assertNull(VoluntaryInfo.of(null, 0.0, null))
    }

    private val parsed = ParsedPayslip(
        employer = "מסעדה לדוגמה בע\"מ", year = 2026, month = 10, gross = 9389.0, net = 6508.0, incomeTax = 304.0,
        nationalInsurance = 198.0, healthTax = 336.0, pensionEmployee = 532.0, hoursTotal = 173.8, hours100 = 173.8,
        hourlyRate = 51.0, travel = 169.0, creditPoints = 2.25, advances = 1106.0, workDays = 25.0, startDate = "2025-01-01",
        pensionProvider = "כלל", netSalary = 8019.0, meals = 405.0, bonus = 356.0, employerPension = 576.0, severance = 532.0,
        pensionableSalary = 8864.0, vacationBalance = 7.87, sickBalance = 14.8, travelIsMonthly = true,
    )

    @Test fun payslipUpdatesTheJob() {
        val job = JobEntity(id = 1, name = "עבודה", hourlyRate = 0.0, pensionEnabled = false)
        val changes = ImportLogic.payslipChanges(job, AppSettings(creditPoints = 2.0), parsed, newest = true, prev = null)
        val keys = changes.map { it.key }.toSet()
        assertEquals(setOf("employer", "start", "rate", "travelMonthly", "mealPerShift", "pension", "pensionProvider", "credit"), keys)
        var j = job; var s = AppSettings(creditPoints = 2.0)
        changes.forEach { val (a, b) = it.apply(j, s); j = a; s = b }
        assertEquals(51.0, j.hourlyRate, 0.0)
        assertEquals(169.0, j.travelMonthly, 0.0); assertEquals(0.0, j.travelPerDay, 0.0)
        assertEquals(16.2, j.mealPerShift, 0.0)
        assertTrue(j.pensionEnabled); assertEquals(6.0, j.pensionEmployeePct, 0.0); assertEquals("כלל", j.pensionProvider)
        assertEquals(2.25, s.creditPoints, 0.0)
        assertEquals(LocalDate.of(2025, 1, 1).toEpochDay(), j.startEpochDay)
    }

    @Test fun pensionBaseLeavesOutBonusAndTravel() {
        val job = JobEntity(id = 1, name = "x", hourlyRate = 51.0, pensionEnabled = false)
        val c = ImportLogic.payslipChanges(job, AppSettings(), parsed.copy(pensionableSalary = null), newest = true, prev = null)
        assertEquals("6%", c.first { it.key == "pension" }.to)
    }

    @Test fun recurringBonusAndAdvanceNeedTwoMonths() {
        val job = JobEntity(id = 1, name = "x", hourlyRate = 51.0)
        val c = ImportLogic.payslipChanges(job, AppSettings(), parsed, newest = true, prev = PrevSlip(1106.0, 356.0))
        var j = job
        c.filter { it.key in setOf("monthlyBonus", "fixedAdvance") }.forEach { j = it.apply(j, AppSettings()).first }
        assertEquals(356.0, j.monthlyBonus, 0.0); assertEquals(1106.0, j.fixedAdvance, 0.0)
        val off = ImportLogic.payslipChanges(j, AppSettings(), parsed.copy(bonus = 0.0), newest = true, prev = PrevSlip(1106.0, 0.0))
        assertEquals("—", off.first { it.key == "monthlyBonus" }.to)
    }

    @Test fun perDayTravelClearsMonthly() {
        val job = JobEntity(id = 1, name = "x", hourlyRate = 51.0, travelMonthly = 169.0)
        val c = ImportLogic.payslipChanges(job, AppSettings(), parsed.copy(travelIsMonthly = false, travelPerDay = 11.8), newest = true, prev = null)
        val j = c.first { it.key == "travel" }.apply(job, AppSettings()).first
        assertEquals(11.8, j.travelPerDay, 0.0); assertEquals(0.0, j.travelMonthly, 0.0)
        assertFalse(c.any { it.key == "travelMonthly" })
    }
}

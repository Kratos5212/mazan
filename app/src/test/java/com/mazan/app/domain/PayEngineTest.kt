package com.mazan.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth

class PayEngineTest {
    private val law = LawParams.Y2026

    private fun job(
        payType: PayType = PayType.HOURLY,
        rate: Double = 50.0,
        salary: Double = 0.0,
        weekly: Boolean = true,
        week: WorkWeek = WorkWeek.FIVE,
    ) = JobRules(
        id = 1, payType = payType, hourlyRate = rate, monthlySalary = salary,
        globalOvertimeHours = 0.0, globalOvertimePay = 0.0, workWeek = week, customDailyHours = null,
        weeklyOvertime = weekly, restDayPay = true, nightBonusPct = 0.0, travelPerDay = 0.0,
        travelMonthlyCap = 0.0, pensionEnabled = false, pensionEmployeePct = 6.0, studyFundEnabled = false,
        studyFundEmployeePct = 2.5, taxMode = TaxMode.PRIMARY, secondaryTaxRate = 0.47,
    )

    private var nextId = 1L
    private fun ms(s: String) = LocalDateTime.parse(s).atZone(IL_ZONE).toInstant().toEpochMilli()
    private fun shift(start: String, end: String, brk: Int = 0, kind: ShiftKind = ShiftKind.WORK) =
        ShiftInput(nextId++, ms(start), ms(end), brk, kind, 0.0, 0.0, true)

    // 2026-12-07 is a Monday.
    @Test fun regularDayWithOvertime() {
        val r = PayEngine.computeShifts(job(), listOf(shift("2026-12-07T08:00", "2026-12-07T18:00")), emptyList(), law).single()
        assertEquals(516, r.grid[0, 0])
        assertEquals(84, r.grid[0, 1])
        assertEquals(0, r.grid[0, 2])
        assertEquals(8.6 * 50 + 1.4 * 62.5, r.pay, 0.01)
    }

    @Test fun longDayHits150() {
        val r = PayEngine.computeShifts(job(), listOf(shift("2026-12-07T06:00", "2026-12-07T18:00")), emptyList(), law).single()
        assertEquals(516, r.grid[0, 0]); assertEquals(120, r.grid[0, 1]); assertEquals(84, r.grid[0, 2])
    }

    @Test fun breakIsNotPaid() {
        val r = PayEngine.computeShifts(job(), listOf(shift("2026-12-07T08:00", "2026-12-07T17:00", brk = 30)), emptyList(), law).single()
        assertEquals(510, r.workedMinutes); assertEquals(0, r.grid.overtime)
    }

    @Test fun nightShiftStandardIsSevenHours() {
        val r = PayEngine.computeShifts(job(), listOf(shift("2026-12-07T22:00", "2026-12-08T07:00")), emptyList(), law).single()
        assertTrue(r.isNightShift)
        assertEquals(420, r.grid[0, 0]); assertEquals(120, r.grid[0, 1])
    }

    @Test fun shortEveningIsNotNight() {
        // Only 1 hour after 22:00 -> not a night shift.
        val r = PayEngine.computeShifts(job(), listOf(shift("2026-12-07T14:00", "2026-12-07T23:00")), emptyList(), law).single()
        assertTrue(!r.isNightShift); assertEquals(516, r.grid[0, 0])
    }

    @Test fun shabbatRates() {
        val rest = listOf(RestWindow(ms("2026-12-11T16:00"), ms("2026-12-12T17:30")))
        val r = PayEngine.computeShifts(job(), listOf(shift("2026-12-12T08:00", "2026-12-12T18:00")), rest, law).single()
        assertEquals(516, r.grid[1, 0]); assertEquals(54, r.grid[1, 1]); assertEquals(30, r.grid[0, 1])
        assertEquals(8.6 * 75 + 0.9 * 87.5 + 0.5 * 62.5, r.pay, 0.01)
    }

    @Test fun weeklyOvertimeBeyond42() {
        val days = listOf("2026-12-06", "2026-12-07", "2026-12-08", "2026-12-09", "2026-12-10")
        val shifts = days.map { shift("${it}T08:00", "${it}T16:36") } // exactly 8.6h each = 43h
        val res = PayEngine.computeShifts(job(), shifts, emptyList(), law)
        assertEquals(42 * 60, res.sumOf { it.grid.tier0 })
        assertEquals(60, res.last().grid[0, 1])
        val noWeekly = PayEngine.computeShifts(job(weekly = false), shifts, emptyList(), law)
        assertEquals(43 * 60, noWeekly.sumOf { it.grid.tier0 })
    }

    @Test fun sickDaysSequence() {
        val shifts = (7..11).map { shift("2026-12-%02dT08:00".format(it), "2026-12-%02dT16:00".format(it), kind = ShiftKind.SICK) }
        val res = PayEngine.computeShifts(job(), shifts, emptyList(), law)
        assertEquals(listOf(0.0, 0.5, 0.5, 1.0, 1.0), res.map { it.leaveFraction })
        assertEquals(0.0, res[0].pay, 0.001); assertEquals(200.0, res[1].pay, 0.001)
    }

    @Test fun monthlySalaryShabbatPremium() {
        val j = job(payType = PayType.MONTHLY, rate = 0.0, salary = 9_100.0)
        val rest = listOf(RestWindow(ms("2026-12-11T16:00"), ms("2026-12-12T17:30")))
        val shifts = listOf(shift("2026-12-12T08:00", "2026-12-12T16:00"))
        val res = PayEngine.computeShifts(j, shifts, rest, law)
        assertEquals(200.0, res.single().pay, 0.01) // 8h * 50 * 0.5
        val m = PayEngine.month(j, shifts, res, YearMonth.of(2026, 12), law, 2.25)
        assertEquals(9_300.0, m.gross, 0.01)
    }

    @Test fun incomeTaxAndNationalInsurance2026() {
        assertEquals(575.1, Tax.incomeTax(10_000.0, 2.25, 0.0, 0.0, law), 0.01)
        val (bl, health) = Tax.nationalInsurance(10_000.0, law)
        assertEquals(240.90, bl, 0.01)
        assertEquals(367.56, health, 0.01)
        // Widened 20% bracket in 2026.
        assertEquals(701 + 427.0 + (19_000 - 10_060) * 0.2, Tax.bracketTax(19_000.0, law), 0.01)
    }

    @Test fun monthTotalsWithTravelCapAndPension() {
        val j = job().copy(travelPerDay = 22.6, travelMonthlyCap = 50.0, pensionEnabled = true)
        val shifts = listOf(
            shift("2026-12-07T08:00", "2026-12-07T16:00"),
            shift("2026-12-08T08:00", "2026-12-08T16:00"),
            shift("2026-12-09T08:00", "2026-12-09T16:00"),
        )
        val res = PayEngine.computeShifts(j, shifts, emptyList(), law)
        val m = PayEngine.month(j, shifts, res, YearMonth.of(2026, 12), law, 2.25)
        assertEquals(3, m.workDays)
        assertEquals(50.0, m.travel, 0.001)
        assertEquals(1200.0 + 50.0, m.gross, 0.001)
        assertEquals(72.0, m.pensionEmployee, 0.001)
        assertEquals(0.0, m.incomeTax, 0.001) // below credit points
    }

    @Test fun recurrence() {
        val monthly = RecurrenceRule(Recurrence.MONTHLY, 1, LocalDate.of(2026, 1, 31))
        assertEquals(
            listOf(LocalDate.of(2026, 2, 28), LocalDate.of(2026, 3, 31)),
            monthly.occurrences(LocalDate.of(2026, 2, 1), LocalDate.of(2026, 3, 31)),
        )
        val inst = RecurrenceRule(Recurrence.INSTALLMENTS, 1, LocalDate.of(2026, 1, 10), installments = 3)
        assertEquals(3, inst.occurrences(LocalDate.of(2025, 1, 1), LocalDate.of(2027, 1, 1)).size)
        assertEquals(LocalDate.of(2026, 3, 10), inst.lastDue())
        val weekly = RecurrenceRule(Recurrence.WEEKLY, 2, LocalDate.of(2026, 1, 1))
        assertEquals(LocalDate.of(2026, 1, 29), weekly.nextOnOrAfter(LocalDate.of(2026, 1, 20)))
        val yearly = RecurrenceRule(Recurrence.YEARLY, 1, LocalDate.of(2024, 3, 1))
        assertEquals(listOf(LocalDate.of(2026, 3, 1)), yearly.occurrences(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)))
    }

    @Test fun sunsetTelAviv() {
        val summer = Sun.sunset(LocalDate.of(2026, 6, 21), City.TEL_AVIV.lat, City.TEL_AVIV.lon)!!.atZone(IL_ZONE)
        val winter = Sun.sunset(LocalDate.of(2026, 12, 5), City.TEL_AVIV.lat, City.TEL_AVIV.lon)!!.atZone(IL_ZONE)
        val sMin = summer.hour * 60 + summer.minute
        val wMin = winter.hour * 60 + winter.minute
        assertTrue("summer $summer", sMin in (19 * 60 + 45)..(19 * 60 + 53))
        assertTrue("winter $winter", wMin in (16 * 60 + 33)..(16 * 60 + 41))
    }

    @Test fun restCalendarShabbatAndHolidayMerge() {
        val provider = HolidayProvider { y -> if (y == 2026) listOf(Holiday(LocalDate.of(2026, 9, 12), HolidayType.ROSH_HASHANA_1), Holiday(LocalDate.of(2026, 9, 13), HolidayType.ROSH_HASHANA_2)) else emptyList() }
        val cal = RestCalendar(provider, RestConfig(mode = RestMode.FIXED))
        // Sat 12.9 (Shabbat + RH1) and Sun 13.9 (RH2) merge into one window Fri 16:00 -> Sun 20:00.
        val w = cal.windows(LocalDate.of(2026, 9, 10), LocalDate.of(2026, 9, 14))
        val merged = w.single { it.startMillis == ms("2026-09-11T16:00") }
        assertEquals(ms("2026-09-13T20:00"), merged.endMillis)
    }

    @Test fun payslipCheckFlagsMissingOvertime() {
        val j = job()
        val shifts = listOf(shift("2026-12-07T08:00", "2026-12-07T18:00"))
        val res = PayEngine.computeShifts(j, shifts, emptyList(), law)
        val m = PayEngine.month(j, shifts, res, YearMonth.of(2026, 12), law, 2.25)
        val items = PayslipCheck.compare(m, PayslipValues(gross = 500.0, hours125 = 0.0, hours100 = 10.0), 50.0)
        assertEquals(CheckStatus.AGAINST_YOU, items.first { it.field == CheckField.HOURS_125 }.status)
        assertEquals(CheckStatus.AGAINST_YOU, items.first { it.field == CheckField.GROSS }.status)
    }
}

package com.mazan.app.ai

import com.mazan.app.data.AdvanceSource
import com.mazan.app.data.AppSettings
import com.mazan.app.data.Cheques
import com.mazan.app.data.JobAdvance
import com.mazan.app.data.JobEntity
import com.mazan.app.data.PayMethod
import com.mazan.app.data.PaymentEntity
import com.mazan.app.domain.PayType
import com.mazan.app.domain.Recurrence
import com.mazan.app.domain.TaxMode
import com.mazan.app.ui.importer.ImportViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ImportLogicTest {
    private val settings = AppSettings(creditPoints = 2.25)

    // ---------- Advances are counted once ----------

    @Test fun payslipWinsOverRecordedAndFixed() {
        val a = JobAdvance.of(payslipAdvances = 700.0, recorded = 500.0, fixed = 1000.0, hasResult = true)
        assertEquals(700.0, a.amount, 0.0); assertEquals(AdvanceSource.PAYSLIP, a.source)
        assertEquals(500.0, a.recorded, 0.0); assertEquals(500.0, a.withoutPayslip, 0.0)
    }

    @Test fun recordedWinsOverFixedNotSummed() {
        val a = JobAdvance.of(null, 500.0, 1000.0, true)
        assertEquals(500.0, a.amount, 0.0); assertEquals(AdvanceSource.MANUAL, a.source)
    }

    @Test fun fixedOnlyWhenNothingElseAndJobHasPay() {
        assertEquals(1000.0, JobAdvance.of(null, 0.0, 1000.0, true).amount, 0.0)
        assertEquals(AdvanceSource.FIXED, JobAdvance.of(null, 0.0, 1000.0, true).source)
        assertEquals(0.0, JobAdvance.of(null, 0.0, 1000.0, false).amount, 0.0)
        assertEquals(0.0, JobAdvance.of(0.0, 0.0, 1000.0, true).amount, 0.0) // payslip with 0 overrides fixed
    }

    // ---------- Cheques ----------

    private val start = LocalDate.of(2026, 3, 10)
    private val rent = PaymentEntity(
        title = "שכר דירה", amount = 4200.0, recurrence = Recurrence.MONTHLY, startEpochDay = start.toEpochDay(),
        method = PayMethod.CHEQUE, chequeFirstNumber = "000231", chequeCount = 12, chequeFromEpochDay = start.toEpochDay(),
    )

    @Test fun chequeNumbersKeepLeadingZeros() {
        assertEquals("000231", Cheques.number(rent, 0))
        assertEquals("000242", Cheques.number(rent, 11))
        assertNull(Cheques.number(rent.copy(chequeFirstNumber = "A12"), 1))
    }

    @Test fun chequeIndexAndCoverage() {
        assertEquals(0, Cheques.index(rent, start))
        assertEquals(2, Cheques.index(rent, LocalDate.of(2026, 5, 10)))
        assertTrue(Cheques.covered(rent, LocalDate.of(2027, 2, 10)))
        assertFalse(Cheques.covered(rent, LocalDate.of(2027, 3, 10)))
        assertFalse(Cheques.covered(rent, LocalDate.of(2026, 2, 10)))
    }

    @Test fun chequesLeftAndNextBatch() {
        assertEquals(2, Cheques.left(rent, LocalDate.of(2027, 1, 1)))
        assertEquals(0, Cheques.left(rent, LocalDate.of(2027, 3, 1)))
        val next = Cheques.newBatch(rent, LocalDate.of(2027, 1, 1))
        assertEquals(LocalDate.of(2027, 3, 10).toEpochDay(), next.chequeFromEpochDay)
        assertEquals("000243", next.chequeFirstNumber)
        assertEquals(12, next.chequeCount)
    }

    @Test fun scannedChequesBecomeOneMonthlySeries() {
        val merged = ImportLogic.mergeCheques(ImportLogic.dedupePayments(listOf(
            ParsedPayment("שכר דירה", 4200.0, dueDate = "2026-02-10", method = "cheque", chequeNumber = "1002"),
            ParsedPayment("שכר דירה", 4200.0, dueDate = "2026-01-10", method = "cheque", chequeNumber = "1001"),
            ParsedPayment("שכר דירה", 4200.0, dueDate = "2026-03-10", method = "cheque", chequeNumber = "1003"),
            ParsedPayment("חשמל", 380.0, dueDate = "2026-01-20"),
        )))
        assertEquals(2, merged.size)
        val c = merged.first { it.method == "cheque" }
        assertEquals(3, c.chequeCount); assertEquals("1001", c.chequeNumber); assertEquals("2026-01-10", c.dueDate); assertEquals("monthly", c.recurrence)
        val p = ImportViewModel.toPayment(c)
        assertEquals(PayMethod.CHEQUE, p.method); assertEquals(Recurrence.MONTHLY, p.recurrence)
        assertEquals(3, p.chequeCount); assertEquals("1001", p.chequeFirstNumber); assertFalse(p.autoPay)
    }

    @Test fun singleChequeWithCountIsMonthly() {
        val p = ImportViewModel.toPayment(ParsedPayment("שכר דירה", 4200.0, dueDate = "2026-01-10", recurrence = "once", method = "cheque", chequeNumber = "77", chequeCount = 12))
        assertEquals(Recurrence.MONTHLY, p.recurrence)
        assertEquals(12, p.chequeCount)
    }

    // ---------- Payslip merge ----------

    @Test fun samePayslipPhotosMergeDifferentMonthsStayApart() {
        val out = ImportLogic.mergePayslips(listOf(
            ParsedPayslip(employer = "לנדוור", year = 2026, month = 10, gross = 8000.0),
            ParsedPayslip(employer = " לנדוור ", year = 2026, month = 10, net = 6500.0),
            ParsedPayslip(employer = "לנדוור", year = 2026, month = 11, gross = 8100.0),
        ))
        assertEquals(2, out.size)
        assertEquals(8000.0, out[0].gross!!, 0.0); assertEquals(6500.0, out[0].net!!, 0.0)
    }

    @Test fun legacySinglePayslipIsAccepted() {
        val r = GeminiClient().parseResult("""{"documentType":"payslip","payslip":{"gross":5000,"year":2026,"month":1}}""")
        assertEquals(1, r.allPayslips.size)
        val r2 = GeminiClient().parseResult("""{"payslips":[{"gross":5000,"month":1,"year":2026},{"net":4000,"month":2,"year":2026}]}""")
        assertEquals(2, ImportLogic.merge(listOf(r2)).payslips.size)
    }

    // ---------- Settings from a payslip ----------

    private val job = JobEntity(id = 1, name = "Cafe", payType = PayType.HOURLY, hourlyRate = 40.0, pensionEnabled = false, travelPerDay = 0.0)

    private fun applyAll(ch: List<SettingChange>, j0: JobEntity = job): Pair<JobEntity, AppSettings> =
        ch.fold(j0 to settings) { (j, s), c -> c.apply(j, s) }

    @Test fun derivesRateTravelPerDayAndSnappedPension() {
        val ch = ImportLogic.payslipChanges(job, settings, ParsedPayslip(hourlyRate = 42.0, travel = 452.0, workDays = 20.0, gross = 7452.0, pensionEmployee = 420.0, creditPoints = 2.75), true, null)
        val keys = ch.map { it.key }.toSet()
        assertTrue(keys.containsAll(setOf("rate", "travel", "pension", "credit")))
        val (j, s) = applyAll(ch)
        assertEquals(42.0, j.hourlyRate, 0.0); assertEquals(22.6, j.travelPerDay, 0.001)
        assertTrue(j.pensionEnabled); assertEquals(6.0, j.pensionEmployeePct, 0.0)
        assertEquals(2.75, s.creditPoints, 0.0)
    }

    @Test fun oddPensionRatioIsNotGuessed() {
        val ch = ImportLogic.payslipChanges(job, settings, ParsedPayslip(gross = 7000.0, pensionEmployee = 301.0), true, null)
        assertTrue(ch.none { it.key == "pension" })
    }

    @Test fun anOlderPayslipChangesNothing() {
        val ch = ImportLogic.payslipChanges(job, settings, ParsedPayslip(hourlyRate = 35.0, employer = "קפה", startDate = "2024-05-01", creditPoints = 3.0), false, null)
        assertEquals(emptyList<String>(), ch.map { it.key })
    }

    @Test fun creditPointsOnlyFromTheNewestPayslipOfAllJobs() {
        val p = ParsedPayslip(creditPoints = 3.0)
        assertEquals(null, ImportLogic.payslipChanges(job, settings, p, true, null, newestOverall = false).firstOrNull { it.key == "credit" })
        assertEquals("credit", ImportLogic.payslipChanges(job, settings, p, true, null, newestOverall = true).firstOrNull { it.key == "credit" }?.key)
    }

    @Test fun fixedAdvanceOnlyWhenItRepeats() {
        fun fa(j: JobEntity, p: ParsedPayslip, prev: PrevSlip?) = ImportLogic.payslipChanges(j, settings, p, true, prev).firstOrNull { it.key == "fixedAdvance" }
        val c = fa(job, ParsedPayslip(advances = 1000.0), PrevSlip(1000.0))!!
        assertEquals(1000.0, c.apply(job, settings).first.fixedAdvance, 0.0)
        assertNull(fa(job, ParsedPayslip(advances = 1000.0), PrevSlip(null)))
        assertNull(fa(job, ParsedPayslip(advances = 1000.0), null))
        val fixed = job.copy(fixedAdvance = 1000.0)
        assertEquals(0.0, fa(fixed, ParsedPayslip(net = 5000.0), PrevSlip(null))!!.apply(fixed, settings).first.fixedAdvance, 0.0)
    }

    @Test fun fixedTaxRateMarksJobSecondary() {
        val (j, _) = applyAll(ImportLogic.payslipChanges(job, settings, ParsedPayslip(fixedTaxRatePct = 10.0), true, null))
        assertEquals(TaxMode.SECONDARY, j.taxMode); assertEquals(10.0, j.secondaryTaxRatePct, 0.0)
    }

    @Test fun newestOnlyAcrossBatchAndStored() {
        val plans = listOf(
            ImportViewModel.SlipPlan(ParsedPayslip(gross = 1.0), 1, java.time.YearMonth.of(2026, 9)),
            ImportViewModel.SlipPlan(ParsedPayslip(gross = 1.0), 1, java.time.YearMonth.of(2026, 10)),
        )
        assertFalse(ImportViewModel.newestIn(0, plans, emptyList()))
        assertTrue(ImportViewModel.newestIn(1, plans, emptyList()))
        val stored = listOf(com.mazan.app.data.PayslipEntity(jobId = 1, year = 2026, month = 11))
        assertFalse(ImportViewModel.newestIn(1, plans, stored))
    }

    @Test fun sourceIndexSurvivesMergeAndRawRoundTrips() {
        val a = ImportResult(payslips = listOf(ParsedPayslip(year = 2026, month = 10, gross = 1.0))).taggedWith(0)
        val b = ImportResult(payslips = listOf(ParsedPayslip(year = 2026, month = 10, net = 2.0), ParsedPayslip(year = 2026, month = 11, gross = 3.0))).taggedWith(1)
        val merged = ImportLogic.merge(listOf(a, b)).allPayslips
        assertEquals(listOf(0, 1), merged.map { it.sourceIndex })
        assertEquals(2.0, merged[0].net!!, 0.0)
        val raw = com.mazan.app.data.PayslipStore.rawOf(merged[0].copy(meals = 405.0, travelIsMonthly = true))
        assertFalse("sourceIndex" in raw)
        val back = com.mazan.app.data.PayslipStore.parseRaw(raw)!!
        assertEquals(405.0, back.meals!!, 0.0)
        assertEquals(true, back.travelIsMonthly)
        val saved = com.mazan.app.data.PayslipStore.applyParsed(com.mazan.app.data.PayslipEntity(id = 5, jobId = 1, year = 2026, month = 10), back)
        assertEquals(5L, saved.id)
        assertEquals(405.0, com.mazan.app.data.PayslipStore.toParsed(saved).meals!!, 0.0)
        // Without raw (older payslips) the reading is rebuilt from the saved values.
        assertEquals(1.0, com.mazan.app.data.PayslipStore.toParsed(saved.copy(raw = null)).gross!!, 0.0)
    }
}

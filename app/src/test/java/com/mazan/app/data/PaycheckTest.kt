package com.mazan.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mazan.app.domain.CheckField
import com.mazan.app.domain.PayType
import com.mazan.app.domain.TaxMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.YearMonth

/** Last month's paycheck (estimate vs payslip), the payday rule and the money that arrives in a month. Sample data only. */
@RunWith(AndroidJUnit4::class)
class PaycheckTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private val nov = YearMonth.of(2026, 11)
    private val dec = YearMonth.of(2026, 12)
    private val settings = AppSettings(creditPoints = 2.25)

    /** Paid on the 9th of the next month; no advances or meals. */
    private val a = JobEntity(id = 1, name = "Job A", payType = PayType.MONTHLY, monthlySalary = 6_000.0, paydayOfMonth = 9)
    /** Paid at the end of the month; a fixed advance of 300 and meals of 100 a month. */
    private val b = JobEntity(
        id = 2, name = "Job B", payType = PayType.MONTHLY, monthlySalary = 4_000.0, paydayOfMonth = 28, taxMode = TaxMode.SECONDARY,
        pensionEnabled = false, fixedAdvance = 300.0, mealMonthly = 100.0,
    )

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = Repository(db, SettingsRepository(ctx))
    }

    @After fun tearDown() = db.close()

    private fun report(m: YearMonth, slips: List<PayslipEntity> = emptyList()) =
        repo.computeReport(m, listOf(a, b), emptyList(), settings, m.atDay(15).startMillis(), emptyList(), slips)

    @Test fun paycheckEstimateUntilEveryPayslipIsIn() {
        val bare = report(nov)
        val netA = bare.results.getValue(1).net
        val netB = bare.results.getValue(2).net
        // Job A's payslip: gross as expected, net to pay 200 less than the app thinks.
        val slipA = PayslipEntity(id = 11, jobId = 1, year = 2026, month = 11, gross = bare.results.getValue(1).gross, net = netA - 200)
        val r = report(nov, listOf(slipA))
        val pc = r.paycheck

        val la = pc.line(1)!!
        assertEquals(r.checkPayslip(slipA).first { it.field == CheckField.NET }.expected, la.estimate, 0.001)
        assertEquals(netA, la.estimate, 0.001)
        assertEquals(netA - 200, la.actual!!, 0.001)
        assertEquals(11L, la.slipId)
        assertEquals(1, la.issues)
        assertTrue(la.fromPayslip)

        val lb = pc.line(2)!!
        assertEquals(netB - 300 - 100, lb.estimate, 0.001)
        assertNull(lb.actual)
        assertNull(lb.slipId)
        assertFalse(lb.fromPayslip)

        assertEquals(netA + netB - 400, pc.estimateTotal, 0.001)
        assertEquals(netA - 200 + netB - 400, pc.actualTotal, 0.001)
        assertEquals(-200.0, pc.difference, 0.001)
        assertEquals(1, pc.issues)
        assertFalse(pc.complete)

        // With job B's payslip too (its own advance and meals win), the paycheck is complete.
        val slipB = PayslipEntity(id = 12, jobId = 2, year = 2026, month = 11, net = netB - 250 - 80, advances = 250.0, meals = 80.0)
        val full = report(nov, listOf(slipA, slipB)).paycheck
        assertTrue(full.complete)
        assertEquals(netB - 250 - 80, full.line(2)!!.estimate, 0.001)
        assertEquals(netA - 200 + netB - 330, full.actualTotal, 0.001)
    }

    @Test fun paydayRule() {
        assertTrue(Payday.paidNextMonth(a))
        assertFalse(Payday.paidNextMonth(b))
        assertEquals(LocalDate.of(2026, 12, 9), Payday.dateFor(a, nov))
        assertEquals(LocalDate.of(2027, 1, 9), Payday.dateFor(a, dec))
        assertEquals(LocalDate.of(2026, 11, 28), Payday.dateFor(b, nov))
        assertEquals(LocalDate.of(2027, 2, 28), Payday.dateFor(b.copy(paydayOfMonth = 31), YearMonth.of(2027, 2)))
        assertEquals(LocalDate.of(2027, 3, 24), Payday.dateFor(a.copy(paydayOfMonth = 24), YearMonth.of(2027, 2)))
    }

    @Test fun cashFlowIncomeSplit() {
        val prevBare = report(nov)
        val slipA = PayslipEntity(jobId = 1, year = 2026, month = 11, net = 4_321.0)
        val prev = report(nov, listOf(slipA))
        val cur = report(dec)
        val (fromPrev, fromCur) = Payday.incomeIn(prev, cur)
        // Job A (paid on the 9th): November's payslip. Job B (paid on the 28th): December's own net to pay.
        assertEquals(4_321.0, fromPrev, 0.001)
        assertEquals(cur.results.getValue(2).net - 300 - 100, fromCur, 0.001)
        // Without a payslip, the estimate for November is used.
        assertEquals(prevBare.paycheck.line(1)!!.estimate, Payday.incomeIn(prevBare, cur).first, 0.001)
        assertEquals(0.0, Payday.incomeIn(null, cur).first, 0.0)
    }
}

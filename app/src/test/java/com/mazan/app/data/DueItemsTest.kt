package com.mazan.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** Ticking and unticking payments, including ones that count as paid by themselves (standing orders). */
@RunWith(AndroidJUnit4::class)
class DueItemsTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private val today = LocalDate.of(2026, 11, 20)

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = Repository(db, SettingsRepository(ctx))
    }

    @After fun tearDown() = db.close()

    private val standing = PaymentEntity(id = 1, title = "Gym", amount = 120.0, startEpochDay = LocalDate.of(2026, 1, 10).toEpochDay(), method = PayMethod.STANDING_ORDER, autoPay = true)
    private val manual = PaymentEntity(id = 2, title = "Phone", amount = 40.0, startEpochDay = LocalDate.of(2026, 1, 12).toEpochDay())

    private fun item(p: PaymentEntity, marks: List<PaymentMarkEntity>) =
        repo.dueItems(listOf(p), marks, today.withDayOfMonth(1), today.withDayOfMonth(30), today).single()

    @Test fun standingOrderInThePastIsPaidUnlessUnticked() {
        val due = LocalDate.of(2026, 11, 10).toEpochDay()
        val auto = item(standing, emptyList())
        assertTrue(auto.auto)
        assertTrue(auto.paid)
        val unticked = item(standing, listOf(PaymentMarkEntity(paymentId = 1, dueEpochDay = due, paidEpochDay = due, amount = 99.0, unpaid = true)))
        assertFalse(unticked.paid)
        assertEquals(120.0, unticked.effectiveAmount, 0.0)
        // A future standing-order date isn't paid yet.
        val future = repo.dueItems(listOf(standing), emptyList(), LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), today).single()
        assertFalse(future.auto)
        assertFalse(future.paid)
    }

    @Test fun togglingStoresTheRightMarks() = runBlocking {
        db.payments().upsert(standing); db.payments().upsert(manual)
        // Standing order: untick stores an "unpaid" mark, tick again removes it.
        repo.markPaid(item(standing, db.payments().marks()), false)
        assertEquals(listOf(true), db.payments().marks().map { it.unpaid })
        assertFalse(item(standing, db.payments().marks()).paid)
        repo.markPaid(item(standing, db.payments().marks()), true)
        assertTrue(db.payments().marks().isEmpty())
        assertTrue(item(standing, db.payments().marks()).paid)
        // Normal payment: tick stores a paid mark, untick removes it.
        repo.markPaid(item(manual, db.payments().marks()), true)
        assertTrue(item(manual, db.payments().marks()).paid)
        assertEquals(listOf(false), db.payments().marks().map { it.unpaid })
        repo.markPaid(item(manual, db.payments().marks()), false)
        assertFalse(item(manual, db.payments().marks()).paid)
        assertTrue(db.payments().marks().isEmpty())
        Unit
    }
}

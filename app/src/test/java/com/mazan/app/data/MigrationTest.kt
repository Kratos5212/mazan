package com.mazan.app.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Builds a version-1 database (with an old-style payment row too) from the exported schema, then opens it with the current Room setup. */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    @Test
    fun migrate1to7_keepsData() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-test.db"
        ctx.deleteDatabase(name)
        val schema = Json.parseToJsonElement(File("schemas/com.mazan.app.data.AppDatabase/1.json").readText())
            .jsonObject.getValue("database").jsonObject
        val raw = SQLiteDatabase.openOrCreateDatabase(ctx.getDatabasePath(name).apply { parentFile?.mkdirs() }, null)
        for (e in schema.getValue("entities").jsonArray) {
            val o = e.jsonObject
            val table = o.getValue("tableName").jsonPrimitive.content
            raw.execSQL(o.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
            o["indices"]?.jsonArray?.forEach { i ->
                raw.execSQL(i.jsonObject.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
            }
        }
        schema.getValue("setupQueries").jsonArray.forEach { raw.execSQL(it.jsonPrimitive.content) }
        raw.execSQL("INSERT INTO jobs (id, name, employer, colorIndex, payType, hourlyRate, monthlySalary, globalOvertimeHours, globalOvertimePay, workWeek, customDailyHours, weeklyOvertime, restDayPay, nightBonusPct, travelPerDay, travelMonthlyCap, startEpochDay, pensionEnabled, pensionEmployeePct, pensionProvider, studyFundEnabled, studyFundEmployeePct, studyFundProvider, taxMode, secondaryTaxRatePct, paydayOfMonth, defaultBreakMinutes, archived, createdAt) VALUES (1, 'Cafe', '', 0, 'MONTHLY', 0, 6000, 0, 0, 'FIVE', NULL, 1, 1, 0, 0, 0, 20000, 1, 6, '', 0, 2.5, '', 'PRIMARY', 47, 9, 0, 0, 0)")
        raw.execSQL("INSERT INTO payments (id, title, amount, category, isIncome, recurrence, intervalCount, startEpochDay, endEpochDay, installments, reminderDaysBefore, autoPay, note, provider, policyNumber, insuranceType, renewalEpochDay, archived, createdAt) VALUES (1, 'Phone', 40, 'PHONE_INTERNET', 0, 'MONTHLY', 1, 20000, NULL, NULL, 1, 1, '', '', '', NULL, NULL, 0, 0)")
        raw.execSQL("INSERT INTO payment_marks (id, paymentId, dueEpochDay, paidEpochDay, amount) VALUES (1, 1, 20030, 20030, 40)")
        raw.execSQL("INSERT INTO payslips (id, jobId, year, month, net, notes, createdAt) VALUES (1, 1, 2026, 11, 5000, '', 0)")
        raw.version = 1
        raw.close()

        val db = Room.databaseBuilder(ctx, AppDatabase::class.java, name).addMigrations(*AppDatabase.MIGRATIONS)
            .allowMainThreadQueries().build()
        val job = db.jobs().get(1)!!
        assertEquals("Cafe", job.name)
        assertEquals(100.0, job.jobScopePct, 0.0)
        assertEquals(0.0, job.fixedAdvance, 0.0)
        assertEquals(0.0, job.travelMonthly, 0.0)
        assertEquals(0.0, job.mealPerShift, 0.0)
        assertEquals(0.0, job.monthlyBonus, 0.0)
        val pid = db.payments().upsert(PaymentEntity(title = "Rent", amount = 4200.0, startEpochDay = 20500, method = PayMethod.CHEQUE, chequeFirstNumber = "000231", chequeCount = 12, chequeFromEpochDay = 20500))
        val pay = db.payments().get(pid)!!
        assertEquals(PayMethod.CHEQUE, pay.method)
        assertEquals("000231", pay.chequeFirstNumber)
        assertEquals(12, pay.chequeCount)
        val slip = db.payslips().get(1)!!
        assertEquals(5000.0, slip.net!!, 0.0)
        assertNull(slip.advances)
        assertNull(slip.meals)
        assertNull(slip.vacationBalance)
        assertNull(slip.raw)
        db.payslips().upsert(slip.copy(meals = 405.0, netSalary = 8019.0, sickBalance = 14.8, raw = "{\"net\":5000.0}"))
        val slip2 = db.payslips().get(1)!!
        assertEquals(405.0, slip2.meals!!, 0.0)
        assertEquals(8019.0, slip2.netSalary!!, 0.0)
        assertEquals(14.8, slip2.sickBalance!!, 0.0)
        assertEquals(5000.0, PayslipStore.toParsed(slip2).net!!, 0.0)
        assertEquals(listOf(false), db.payments().marks().map { it.unpaid })
        db.payments().mark(db.payments().marks().first().copy(unpaid = true))
        assertEquals(listOf(true), db.payments().marks().map { it.unpaid })
        val old = db.payments().get(1)!!
        assertEquals(PayMethod.OTHER, old.method)
        assertNull(old.chequeCount)
        assertNull(job.daysOff)
        assertEquals(setOf(5, 6), job.effectiveDaysOff)
        db.jobs().upsert(job.copy(daysOff = listOf(6)))
        assertEquals(listOf(6), db.jobs().get(1)!!.daysOff)
        db.dayOffs().insert(DayOffEntity(jobId = 1, epochDay = 20500))
        assertEquals(1, db.dayOffs().all().size)
        db.advances().upsert(AdvanceEntity(jobId = 1, epochDay = 20500, amount = 500.0))
        assertEquals(1, db.advances().all().size)
        db.jobs().delete(job)
        assertEquals(0, db.advances().all().size) // cascades
        assertEquals(0, db.dayOffs().all().size) // cascades
        db.close()
    }
}

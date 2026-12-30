package com.mazan.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mazan.app.domain.IL_ZONE
import com.mazan.app.domain.ShiftKind
import com.mazan.app.domain.WorkWeek
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/** The work-days calendar: colours, missing days, fixed days off, repeating a shift. Same cases as the web app's workdays.test.ts. */
@RunWith(AndroidJUnit4::class)
class WorkDaysTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private val nov = YearMonth.of(2026, 11) // the 1st is a Sunday
    private val today = LocalDate.of(2026, 11, 20)
    private val now = today.atTime(12, 0).atZone(IL_ZONE).toInstant().toEpochMilli()
    private val settings = AppSettings(primaryJobId = 1)

    private fun ms(d: Int, h: Int, m: Int = 11) = LocalDate.of(2026, m, d).atTime(h, 0).atZone(IL_ZONE).toInstant().toEpochMilli()
    private fun shift(id: Long, d: Int, h0: Int, mins: Int, kind: ShiftKind = ShiftKind.WORK): ShiftEntity {
        val s = ms(d, h0)
        return ShiftEntity(id = id, jobId = 1, startMillis = s, endMillis = s + mins * 60_000L, kind = kind)
    }

    private val shifts = listOf(shift(1, 1, 9, 8 * 60), shift(2, 2, 9, 6 * 60), shift(3, 3, 8, 10 * 60), shift(4, 4, 9, 8 * 60, ShiftKind.VACATION), shift(5, 7, 10, 5 * 60))
    private val offs = listOf(DayOffEntity(id = 1, jobId = 1, epochDay = LocalDate.of(2026, 11, 5).toEpochDay()))
    private val first = mapOf(1L to LocalDate.of(2026, 11, 1))

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = Repository(db, SettingsRepository(ctx))
    }

    @After fun tearDown() = db.close()

    private fun days(job: JobEntity, m: YearMonth = nov) =
        WorkDays.monthDays(repo.computeReport(m, listOf(job), shifts, settings, now), offs, WorkDays.firstRecords(first, offs), 0L, today, now)

    private val job = JobEntity(id = 1, name = "A", hourlyRate = 50.0, workWeek = WorkWeek.FIVE)

    @Test fun coloursEachDayAndFindsMissingWorkdays() {
        val d = days(job)
        fun at(n: Int) = d[n - 1].status
        assertEquals(0, WorkDays.weekday(nov.atDay(1)))
        assertEquals(DayStatus.FULL, at(1))
        assertEquals(DayStatus.SHORT, at(2))
        assertEquals(DayStatus.OVERTIME, at(3))
        assertEquals(DayStatus.LEAVE, at(4))
        assertEquals(DayStatus.OFF, at(5))
        assertEquals(DayStatus.WEEKLY_OFF, at(6)) // Friday, 5-day week
        assertEquals(DayStatus.REST, at(7)) // Saturday work
        assertEquals(DayStatus.MISSING, at(8))
        assertEquals(DayStatus.WEEKLY_OFF, at(20)) // today is a Friday
        assertEquals(DayStatus.NONE, at(23)) // future Monday
        assertEquals(DayStatus.NONE, at(25))
        assertEquals(listOf(8, 9, 10, 11, 12, 15, 16, 17, 18, 19), WorkDays.missing(d).map { it.dayOfMonth })
        assertEquals(480, d[0].minutes)
    }

    @Test fun fixedDaysOffAreNeverMissingAndNothingBeforeTheFirstRecord() {
        val mondaysOnly = job.copy(daysOff = (0..6).filter { it != 1 })
        assertEquals(listOf(9, 16), WorkDays.missing(days(mondaysOnly)).map { it.dayOfMonth })
        assertEquals(emptyList<LocalDate>(), WorkDays.missing(days(mondaysOnly, YearMonth.of(2026, 10))))
    }

    @Test fun firstRecordIsTheEarliestShiftOrDayOff() {
        val early = DayOffEntity(jobId = 1, epochDay = LocalDate.of(2026, 10, 20).toEpochDay())
        assertEquals(LocalDate.of(2026, 10, 20), WorkDays.firstRecords(first, offs + early)[1L])
        assertEquals(LocalDate.of(2026, 11, 1), WorkDays.firstRecords(first, offs)[1L])
    }

    @Test fun defaultDaysOffFollowTheWorkWeek() {
        assertEquals(setOf(5, 6), JobEntity(name = "x", workWeek = WorkWeek.FIVE).effectiveDaysOff)
        assertEquals(setOf(6), JobEntity(name = "x", workWeek = WorkWeek.SIX).effectiveDaysOff)
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        assertEquals(listOf(5, 6), json.decodeFromString(JobEntity.serializer(), """{"name":"x","daysOff":"6,5,x"}""").daysOff)
        assertEquals(listOf(0, 6), json.decodeFromString(JobEntity.serializer(), """{"name":"x","daysOff":[6,0,9]}""").daysOff)
        assertEquals(null, json.decodeFromString(JobEntity.serializer(), """{"name":"x"}""").daysOff)
        val back = json.decodeFromString(JobEntity.serializer(), json.encodeToString(JobEntity.serializer(), JobEntity(name = "x", daysOff = listOf(5, 6))))
        assertEquals(listOf(5, 6), back.daysOff)
        assertEquals(listOf(5, 6), Converters().textToDays(Converters().daysToText(listOf(5, 6))))
    }

    @Test fun repeatsTheLastShiftsHoursIncludingOvernight() {
        assertEquals(5L, WorkDays.lastWorkShift(shifts, 1)!!.id)
        val night = shift(9, 3, 22, 8 * 60).copy(tips = 50.0, note = "n")
        val r = WorkDays.repeatOn(night, LocalDate.of(2026, 11, 10))
        val st = Instant.ofEpochMilli(r.startMillis).atZone(IL_ZONE)
        val en = Instant.ofEpochMilli(r.endMillis!!).atZone(IL_ZONE)
        assertEquals(10, st.dayOfMonth); assertEquals(22, st.hour); assertEquals(0, st.minute)
        assertEquals(11, en.dayOfMonth); assertEquals(6, en.hour)
        assertEquals(0L, r.id); assertEquals(0.0, r.tips, 0.0); assertEquals("", r.note)
    }

    @Test fun dayOffsAreSavedClearedAndBackedUp() = kotlinx.coroutines.runBlocking {
        repo.saveJob(job)
        val d = LocalDate.of(2026, 11, 9)
        repo.setDayOff(1, d, true)
        repo.setDayOff(1, d, true) // no duplicates
        assertEquals(1, db.dayOffs().all().size)
        val json = repo.exportJson()
        repo.setDayOff(1, d, false)
        assertEquals(0, db.dayOffs().all().size)
        repo.importJson(json)
        assertEquals(listOf(d.toEpochDay()), db.dayOffs().all().map { it.epochDay })
    }
}

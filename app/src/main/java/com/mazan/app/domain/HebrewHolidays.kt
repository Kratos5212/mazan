package com.mazan.app.domain

import android.icu.util.HebrewCalendar
import android.icu.util.TimeZone
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Holiday dates computed with Android's built-in ICU Hebrew calendar (no network, works for any year). */
object HebrewHolidays : HolidayProvider {
    private val cache = HashMap<Int, List<Holiday>>()

    private fun toGregorian(hebYear: Int, month: Int, day: Int): LocalDate {
        val cal = HebrewCalendar(TimeZone.GMT_ZONE)
        cal.clear()
        cal.set(hebYear, month, day)
        return Instant.ofEpochMilli(cal.timeInMillis).atZone(ZoneOffset.UTC).toLocalDate()
    }

    private fun forHebrewYear(y: Int): List<Holiday> {
        val list = mutableListOf(
            Holiday(toGregorian(y, HebrewCalendar.TISHRI, 1), HolidayType.ROSH_HASHANA_1),
            Holiday(toGregorian(y, HebrewCalendar.TISHRI, 2), HolidayType.ROSH_HASHANA_2),
            Holiday(toGregorian(y, HebrewCalendar.TISHRI, 10), HolidayType.YOM_KIPPUR),
            Holiday(toGregorian(y, HebrewCalendar.TISHRI, 15), HolidayType.SUKKOT),
            Holiday(toGregorian(y, HebrewCalendar.TISHRI, 22), HolidayType.SHMINI_ATZERET),
            Holiday(toGregorian(y, HebrewCalendar.NISAN, 15), HolidayType.PESACH_1),
            Holiday(toGregorian(y, HebrewCalendar.NISAN, 21), HolidayType.PESACH_7),
            Holiday(toGregorian(y, HebrewCalendar.SIVAN, 6), HolidayType.SHAVUOT),
        )
        list += Holiday(independenceDay(y), HolidayType.INDEPENDENCE_DAY)
        return list
    }

    /** 5 Iyar, moved: Fri→Thu (4), Sat→Thu (3), Mon→Tue (6). */
    fun independenceDay(hebYear: Int): LocalDate {
        val d = toGregorian(hebYear, HebrewCalendar.IYAR, 5)
        return when (d.dayOfWeek) {
            DayOfWeek.FRIDAY -> d.minusDays(1)
            DayOfWeek.SATURDAY -> d.minusDays(2)
            DayOfWeek.MONDAY -> d.plusDays(1)
            else -> d
        }
    }

    override fun holidays(gregorianYear: Int): List<Holiday> = synchronized(cache) {
        cache.getOrPut(gregorianYear) {
            // Gregorian year Y overlaps Hebrew years Y+3760 and Y+3761.
            (forHebrewYear(gregorianYear + 3760) + forHebrewYear(gregorianYear + 3761))
                .filter { it.date.year == gregorianYear }
                .sortedBy { it.date }
        }
    }
}

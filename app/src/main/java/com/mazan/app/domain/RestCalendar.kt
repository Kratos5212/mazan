package com.mazan.app.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.tan

enum class City(val lat: Double, val lon: Double) {
    JERUSALEM(31.778, 35.235),
    TEL_AVIV(32.085, 34.781),
    HAIFA(32.794, 34.990),
    BEER_SHEVA(31.252, 34.791),
    EILAT(29.557, 34.952),
}

/** The 9 rest-day holidays (Yom Tov) in Israel relevant to labor law. */
enum class HolidayType {
    ROSH_HASHANA_1, ROSH_HASHANA_2, YOM_KIPPUR, SUKKOT, SHMINI_ATZERET,
    PESACH_1, PESACH_7, SHAVUOT, INDEPENDENCE_DAY,
}

data class Holiday(val date: LocalDate, val type: HolidayType)

fun interface HolidayProvider {
    fun holidays(gregorianYear: Int): List<Holiday>
}

enum class RestMode { SUNSET, FIXED }

data class RestConfig(
    val mode: RestMode = RestMode.SUNSET,
    val city: City = City.TEL_AVIV,
    /** Shabbat/holiday starts this many minutes before sunset on the eve. */
    val minutesBeforeSunset: Int = 20,
    /** And ends this many minutes after sunset on the day itself. */
    val minutesAfterSunset: Int = 40,
    val fixedStart: LocalTime = LocalTime.of(16, 0),
    val fixedEnd: LocalTime = LocalTime.of(20, 0),
    val includeHolidays: Boolean = true,
)

object Sun {
    /** Sunset (UTC instant) using the NOAA/Almanac approximation, ±2 minutes. */
    fun sunset(date: LocalDate, lat: Double, lon: Double, zenith: Double = 90.833): Instant? {
        fun rad(d: Double) = Math.toRadians(d)
        fun deg(r: Double) = Math.toDegrees(r)
        fun norm(v: Double, m: Double) = ((v % m) + m) % m

        val n = date.dayOfYear
        val lngHour = lon / 15.0
        val t = n + ((18 - lngHour) / 24.0)
        val mAnom = 0.9856 * t - 3.289
        val l = norm(mAnom + 1.916 * sin(rad(mAnom)) + 0.020 * sin(rad(2 * mAnom)) + 282.634, 360.0)
        var ra = norm(deg(atan(0.91764 * tan(rad(l)))), 360.0)
        ra += floor(l / 90) * 90 - floor(ra / 90) * 90
        ra /= 15.0
        val sinDec = 0.39782 * sin(rad(l))
        val cosDec = cos(asin(sinDec))
        val cosH = (cos(rad(zenith)) - sinDec * sin(rad(lat))) / (cosDec * cos(rad(lat)))
        if (cosH > 1 || cosH < -1) return null
        val h = deg(acos(cosH)) / 15.0
        val localMean = h + ra - 0.06571 * t - 6.622
        val ut = norm(localMean - lngHour, 24.0)
        val seconds = (ut * 3600).toLong()
        return date.atStartOfDay().toInstant(ZoneOffset.UTC).plusSeconds(seconds)
    }
}

class RestCalendar(private val provider: HolidayProvider, private val cfg: RestConfig) {

    private fun sunsetMillis(d: LocalDate): Long =
        (Sun.sunset(d, cfg.city.lat, cfg.city.lon)
            ?: d.atTime(18, 0).atZone(IL_ZONE).toInstant()).toEpochMilli()

    private fun window(eve: LocalDate, day: LocalDate, label: String): RestWindow = when (cfg.mode) {
        RestMode.SUNSET -> RestWindow(
            sunsetMillis(eve) - cfg.minutesBeforeSunset * 60_000L,
            sunsetMillis(day) + cfg.minutesAfterSunset * 60_000L,
            label,
        )
        RestMode.FIXED -> RestWindow(
            eve.atTime(cfg.fixedStart).atZone(IL_ZONE).toInstant().toEpochMilli(),
            day.atTime(cfg.fixedEnd).atZone(IL_ZONE).toInstant().toEpochMilli(),
            label,
        )
    }

    fun holidaysBetween(from: LocalDate, to: LocalDate): List<Holiday> =
        (from.year..to.year).flatMap { provider.holidays(it) }
            .filter { !it.date.isBefore(from) && !it.date.isAfter(to) }
            .sortedBy { it.date }

    /** Rest windows overlapping [from, to] (inclusive dates), merged where they touch. */
    fun windows(from: LocalDate, to: LocalDate): List<RestWindow> {
        val out = mutableListOf<RestWindow>()
        var d = from.minusDays(1)
        while (!d.isAfter(to.plusDays(1))) {
            if (d.dayOfWeek == DayOfWeek.SATURDAY) out += window(d.minusDays(1), d, "shabbat")
            d = d.plusDays(1)
        }
        if (cfg.includeHolidays) {
            holidaysBetween(from.minusDays(1), to.plusDays(1)).forEach {
                out += window(it.date.minusDays(1), it.date, it.type.name)
            }
        }
        return merge(out)
    }

    companion object {
        fun merge(list: List<RestWindow>): List<RestWindow> {
            val sorted = list.sortedBy { it.startMillis }
            val out = mutableListOf<RestWindow>()
            for (w in sorted) {
                val last = out.lastOrNull()
                if (last != null && w.startMillis <= last.endMillis) {
                    out[out.lastIndex] = last.copy(
                        endMillis = maxOf(last.endMillis, w.endMillis),
                        label = if (last.label == w.label) last.label else "${last.label}+${w.label}",
                    )
                } else out += w
            }
            return out
        }
    }
}

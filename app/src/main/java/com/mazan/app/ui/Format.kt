package com.mazan.app.ui

import java.text.NumberFormat
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

fun formatMoney(v: Double, decimals: Boolean = false): String {
    val nf = NumberFormat.getNumberInstance(Locale.getDefault()).apply {
        maximumFractionDigits = if (decimals) 2 else 0
        minimumFractionDigits = if (decimals) 2 else 0
    }
    val s = nf.format(abs(v))
    return ltr((if (v < -0.005) "-" else "") + "₪" + s)
}

/** Wraps text in a left-to-right isolate so signs/ranges keep their order inside RTL text. */
fun ltr(s: String): String = "\u2066" + s + "\u2069"

fun formatNumber(v: Double, maxDecimals: Int = 2): String =
    NumberFormat.getNumberInstance(Locale.getDefault()).apply { maximumFractionDigits = maxDecimals }.format(v)

/** 516 → "8:36" */
fun formatHm(minutes: Int): String {
    val m = abs(minutes)
    return ltr((if (minutes < 0) "-" else "") + "%d:%02d".format(m / 60, m % 60))
}

/** 516 → "8.6" */
fun formatHoursDec(minutes: Int): String = formatNumber(minutes / 60.0, 2)

fun formatMonth(m: YearMonth): String =
    m.month.getDisplayName(TextStyle.FULL_STANDALONE, Locale.getDefault()) + " " + m.year

fun formatMonthName(m: YearMonth): String = m.month.getDisplayName(TextStyle.FULL_STANDALONE, Locale.getDefault())

fun formatDate(d: LocalDate): String = d.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

fun formatDayShort(d: LocalDate): String =
    d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()) + " " + d.dayOfMonth + "/" + d.monthValue

fun formatTime(millis: Long): String =
    java.time.Instant.ofEpochMilli(millis).atZone(com.mazan.app.domain.IL_ZONE).toLocalTime()
        .format(DateTimeFormatter.ofPattern("HH:mm"))

fun parseDouble(s: String): Double? = s.replace("\u2066", "").replace("\u2069", "").trim().replace(",", "").replace("₪", "").toDoubleOrNull()

fun Double.cleanString(): String = if (this == 0.0) "" else if (this == rint(this)) this.roundToInt().toString() else formatPlain(this)

private fun rint(v: Double) = Math.rint(v)
private fun formatPlain(v: Double) = java.math.BigDecimal.valueOf(v).stripTrailingZeros().toPlainString()

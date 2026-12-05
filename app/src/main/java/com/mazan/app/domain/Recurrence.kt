package com.mazan.app.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit

enum class Recurrence { ONCE, WEEKLY, MONTHLY, YEARLY, EVERY_N_MONTHS, INSTALLMENTS }

data class RecurrenceRule(
    val recurrence: Recurrence,
    val interval: Int,
    val start: LocalDate,
    val end: LocalDate? = null,
    val installments: Int? = null,
) {
    private val step get() = interval.coerceAtLeast(1).toLong()

    private fun nth(k: Long): LocalDate = when (recurrence) {
        Recurrence.ONCE -> start
        Recurrence.WEEKLY -> start.plusWeeks(k * step)
        Recurrence.MONTHLY, Recurrence.INSTALLMENTS -> start.plusMonths(k * (if (recurrence == Recurrence.INSTALLMENTS) 1 else step))
        Recurrence.EVERY_N_MONTHS -> start.plusMonths(k * step)
        Recurrence.YEARLY -> start.plusYears(k * step)
    }

    private fun maxCount(): Long? = when (recurrence) {
        Recurrence.ONCE -> 1
        Recurrence.INSTALLMENTS -> (installments ?: 1).toLong()
        else -> null
    }

    /** Due dates within [from, to] inclusive. */
    fun occurrences(from: LocalDate, to: LocalDate): List<LocalDate> {
        if (to.isBefore(from)) return emptyList()
        val out = mutableListOf<LocalDate>()
        // Jump close to `from` instead of iterating from the start.
        var k = when (recurrence) {
            Recurrence.WEEKLY -> ChronoUnit.WEEKS.between(start, from) / step - 1
            Recurrence.MONTHLY, Recurrence.EVERY_N_MONTHS -> ChronoUnit.MONTHS.between(start, from) / step - 1
            Recurrence.INSTALLMENTS -> ChronoUnit.MONTHS.between(start, from) - 1
            Recurrence.YEARLY -> ChronoUnit.YEARS.between(start, from) / step - 1
            Recurrence.ONCE -> 0
        }.coerceAtLeast(0)
        val max = maxCount()
        var guard = 0
        while (guard++ < 10_000) {
            if (max != null && k >= max) break
            val d = nth(k)
            if (d.isAfter(to)) break
            if (end != null && d.isAfter(end)) break
            if (!d.isBefore(from)) out += d
            k++
        }
        return out
    }

    fun nextOnOrAfter(date: LocalDate): LocalDate? = occurrences(date, date.plusYears(6)).firstOrNull()

    fun lastDue(): LocalDate? = when {
        recurrence == Recurrence.ONCE -> start
        maxCount() != null -> nth(maxCount()!! - 1)
        else -> end
    }

    /** Average cost per month, for "fixed monthly commitments" totals. */
    fun monthlyFactor(): Double = when (recurrence) {
        Recurrence.ONCE -> 0.0
        Recurrence.WEEKLY -> 52.0 / 12.0 / step
        Recurrence.MONTHLY, Recurrence.INSTALLMENTS -> 1.0 / (if (recurrence == Recurrence.INSTALLMENTS) 1 else step)
        Recurrence.EVERY_N_MONTHS -> 1.0 / step
        Recurrence.YEARLY -> 1.0 / 12.0 / step
    }
}

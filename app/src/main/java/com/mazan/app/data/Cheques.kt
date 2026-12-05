package com.mazan.app.data

import java.math.BigInteger
import java.time.LocalDate

/** Cheque series on a payment: which occurrences are covered by cheques already handed over, and their numbers. */
object Cheques {
    private const val MAX = 600

    private fun from(p: PaymentEntity): LocalDate? =
        if (p.method == PayMethod.CHEQUE) p.chequeFromEpochDay?.let(LocalDate::ofEpochDay) else null

    /** 0-based index of the cheque for occurrence [d], or null when the payment has no cheque series / d is before it. */
    fun index(p: PaymentEntity, d: LocalDate): Int? {
        val f = from(p) ?: return null
        if (d.isBefore(f)) return null
        return p.rule().occurrences(f, d).size - 1
    }

    fun covered(p: PaymentEntity, d: LocalDate): Boolean {
        val i = index(p, d) ?: return false
        return i >= 0 && i < (p.chequeCount ?: 0)
    }

    /** Number of the cheque at [i] when the first number is all digits (keeps leading zeros). */
    fun number(p: PaymentEntity, i: Int): String? {
        val first = p.chequeFirstNumber.trim()
        if (first.isEmpty() || !first.all { it.isDigit() }) return null
        return (BigInteger(first) + BigInteger.valueOf(i.toLong())).toString().padStart(first.length, '0')
    }

    /** Dates covered by the current batch of cheques. */
    fun coveredDates(p: PaymentEntity): List<LocalDate> {
        val f = from(p) ?: return emptyList()
        val n = (p.chequeCount ?: 0).coerceIn(0, MAX)
        if (n == 0) return emptyList()
        val horizon = f.plusYears(n.toLong() * p.intervalCount.coerceAtLeast(1) + 1)
        return p.rule().occurrences(f, horizon).take(n)
    }

    /** Cheques not yet due (date after [today]). Null when the payment isn't a cheque series. */
    fun left(p: PaymentEntity, today: LocalDate): Int? {
        if (from(p) == null || p.chequeCount == null) return null
        return coveredDates(p).count { it.isAfter(today) }
    }

    /** "New cheques": the next batch starts right after the last covered cheque, numbers continue. */
    fun newBatch(p: PaymentEntity, today: LocalDate): PaymentEntity {
        val count = p.chequeCount ?: 12
        val last = coveredDates(p).lastOrNull()
        val start = (last ?: today.minusDays(1)).plusDays(1)
        val next = p.rule().occurrences(start, start.plusYears(p.intervalCount.coerceAtLeast(1).toLong() + 1)).firstOrNull() ?: start
        val nextNumber = if (last != null) number(p, p.chequeCount ?: 0) else null
        return p.copy(
            method = PayMethod.CHEQUE, chequeCount = count, chequeFromEpochDay = next.toEpochDay(),
            chequeFirstNumber = nextNumber ?: p.chequeFirstNumber,
        )
    }
}

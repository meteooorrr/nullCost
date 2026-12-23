package com.nullcost.core.model

import kotlin.math.abs

/**
 * Exact monetary representation in integer cents (分).
 * Avoids floating-point rounding drift across multi-year ledger aggregations.
 */
@JvmInline
value class Money(val cents: Long) : Comparable<Money> {
    operator fun plus(other: Money): Money = Money(cents + other.cents)

    operator fun minus(other: Money): Money = Money(cents - other.cents)

    operator fun unaryMinus(): Money = Money(-cents)

    override fun compareTo(other: Money): Int = cents.compareTo(other.cents)

    fun formatYuan(showSign: Boolean = false): String {
        val sign = when {
            cents < 0 -> "-"
            showSign && cents > 0 -> "+"
            else -> ""
        }
        val absCents = abs(cents)
        val yuan = absCents / 100
        val fen = absCents % 100
        return "$sign$yuan.${fen.toString().padStart(2, '0')}"
    }

    companion object {
        val ZERO = Money(0L)
    }
}

package com.nullcost.core.model

import kotlin.math.sign
import kotlinx.serialization.Serializable

/**
 * Exact monetary representation in integer cents (分).
 * Avoids floating-point rounding drift across multi-year ledger aggregations.
 */
@Serializable
@JvmInline
value class Money(val cents: Long) : Comparable<Money> {
    val isZero: Boolean
        get() = cents == 0L

    val isPositive: Boolean
        get() = cents > 0L

    val isNegative: Boolean
        get() = cents < 0L

    operator fun plus(other: Money): Money = Money(Math.addExact(cents, other.cents))

    operator fun minus(other: Money): Money = Money(Math.subtractExact(cents, other.cents))

    operator fun unaryMinus(): Money = Money(Math.negateExact(cents))

    operator fun unaryPlus(): Money = this

    operator fun times(multiplier: Long): Money = Money(Math.multiplyExact(cents, multiplier))

    operator fun times(multiplier: Int): Money = Money(Math.multiplyExact(cents, multiplier.toLong()))

    fun abs(): Money = if (cents < 0L) Money(Math.negateExact(cents)) else this

    fun sign(): Int = cents.sign

    override fun compareTo(other: Money): Int = cents.compareTo(other.cents)

    /**
     * Formats integer cents as a yuan decimal string with exact two-digit fractional part.
     * Safely handles all [Long] values including [Long.MIN_VALUE] without overflow.
     */
    fun formatYuan(
        showSign: Boolean = false,
        currencySymbol: String = "",
        withGrouping: Boolean = false,
    ): String {
        val signPrefix = when {
            cents < 0L -> "-"
            showSign && cents > 0L -> "+"
            else -> ""
        }
        val rawYuan = cents / CENTS_PER_YUAN
        val rawFen = cents % CENTS_PER_YUAN
        val absYuan = if (rawYuan < 0L) -rawYuan else rawYuan
        val absFen = if (rawFen < 0L) -rawFen else rawFen
        val yuanText = if (withGrouping) formatWithGrouping(absYuan) else absYuan.toString()
        val fenText = absFen.toString().padStart(2, '0')
        return "$signPrefix$currencySymbol$yuanText.$fenText"
    }

    companion object {
        const val CENTS_PER_YUAN: Long = 100L
        val ZERO: Money = Money(0L)

        fun ofCents(cents: Long): Money = Money(cents)

        fun ofYuan(yuan: Long): Money = Money(Math.multiplyExact(yuan, CENTS_PER_YUAN))

        /**
         * Parses a yuan string (e.g. "35.5", "-12.05", "¥1,234.50", "+0.50") into exact [Money] cents
         * using pure integer arithmetic. Rejects strings with more than 2 fractional digits or overflow.
         */
        fun parseYuan(input: String): Money? {
            val normalized = normalizeYuanInput(input) ?: return null
            val negative = normalized.negative
            val body = normalized.body
            val dotIndex = body.indexOf('.')
            val result = if (dotIndex == -1) {
                parseIntegerCents(body, negative)
            } else if (body.indexOf('.', dotIndex + 1) != -1) {
                null
            } else {
                parseDecimalCents(
                    integerPart = body.substring(0, dotIndex),
                    fractionalPart = body.substring(dotIndex + 1),
                    negative = negative,
                )
            }
            return result?.let(::Money)
        }

        private data class NormalizedYuan(
            val negative: Boolean,
            val body: String,
        )

        private fun normalizeYuanInput(input: String): NormalizedYuan? {
            var text = input.trim()
            if (text.isEmpty()) return null

            var signFound = false
            var negative = false
            if (text.startsWith('-') || text.startsWith('+')) {
                negative = text.startsWith('-')
                signFound = true
                text = text.substring(1).trimStart()
            }

            text = stripCurrencyPrefix(text).trimStart()

            if (!signFound && (text.startsWith('-') || text.startsWith('+'))) {
                negative = text.startsWith('-')
                text = text.substring(1).trimStart()
            }

            val dotIndex = text.indexOf('.')
            val invalidCommas = text.contains(",,") ||
                text.startsWith(',') ||
                text.endsWith(',') ||
                (dotIndex != -1 && text.indexOf(',', dotIndex) != -1)
            if (text.isEmpty() || invalidCommas) {
                return null
            }

            val withoutCommas = text.replace(",", "")
            return if (withoutCommas.isEmpty()) null else NormalizedYuan(negative = negative, body = withoutCommas)
        }

        private fun stripCurrencyPrefix(text: String): String = when {
            text.startsWith("¥") || text.startsWith("￥") -> text.substring(1)
            text.startsWith("CNY", ignoreCase = true) -> text.substring(3)
            text.startsWith("RMB", ignoreCase = true) -> text.substring(3)
            else -> text
        }

        private fun parseIntegerCents(integerPart: String, negative: Boolean): Long? =
            parseDecimalCents(integerPart = integerPart, fractionalPart = "00", negative = negative)

        private fun parseDecimalCents(
            integerPart: String,
            fractionalPart: String,
            negative: Boolean,
        ): Long? {
            val invalidParts = integerPart.isEmpty() ||
                fractionalPart.isEmpty() ||
                fractionalPart.length > 2 ||
                !integerPart.all(Char::isDigit) ||
                !fractionalPart.all(Char::isDigit)
            if (invalidParts) return null

            val fenDigits = if (fractionalPart.length == 1) "${fractionalPart}0" else fractionalPart
            val limit = if (negative) Long.MIN_VALUE else -Long.MAX_VALUE
            val multMin = limit / 10L
            var acc = 0L
            for (ch in integerPart + fenDigits) {
                val digit = ch - '0'
                if (acc < multMin) return null
                acc *= 10L
                if (acc < limit + digit) return null
                acc -= digit
            }
            return if (negative) acc else -acc
        }

        private fun formatWithGrouping(absYuan: Long): String {
            val digits = absYuan.toString()
            if (digits.length <= 3) return digits
            val sb = StringBuilder(digits.length + (digits.length - 1) / 3)
            val firstGroup = digits.length % 3
            var index = 0
            if (firstGroup > 0) {
                sb.append(digits, 0, firstGroup)
                index = firstGroup
            }
            while (index < digits.length) {
                if (sb.isNotEmpty()) sb.append(',')
                sb.append(digits, index, index + 3)
                index += 3
            }
            return sb.toString()
        }
    }
}

fun Iterable<Money>.sumMoney(): Money = fold(Money.ZERO) { acc, item -> acc + item }

inline fun <T> Iterable<T>.sumOfMoney(selector: (T) -> Money): Money {
    var total = Money.ZERO
    for (element in this) {
        total += selector(element)
    }
    return total
}

package com.nullcost.core.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MoneyTest {
    @Test
    fun exactAdditionAvoidsFloatingPointDrift() {
        val tenCents = Money(10L)
        val twentyCents = Money(20L)
        assertEquals(Money(30L), tenCents + twentyCents)
        assertEquals("0.30", (tenCents + twentyCents).formatYuan())

        val repeated = List(10_000) { Money(1L) }.sumMoney()
        assertEquals(Money(10_000L), repeated)
        assertEquals("100.00", repeated.formatYuan())
    }

    @Test
    fun subtractionUnaryAndMultiplicationWorkExactly() {
        val base = Money.ofYuan(12) + Money.ofCents(34)
        assertEquals(Money(1234L), base)
        assertEquals(Money(-1234L), -base)
        assertEquals(base, +base)
        assertEquals(Money(1234L), (-base).abs())
        assertEquals(Money(3702L), base * 3)
        assertEquals(Money(2468L), base * 2L)
        assertEquals(Money(234L), base - Money.ofYuan(10))
    }

    @Test
    fun signAndComparisonPredicatesCoverZeroPositiveNegative() {
        assertTrue(Money.ZERO.isZero)
        assertFalse(Money.ZERO.isPositive)
        assertFalse(Money.ZERO.isNegative)
        assertEquals(0, Money.ZERO.sign())

        assertTrue(Money(1L).isPositive)
        assertEquals(1, Money(1L).sign())

        assertTrue(Money(-1L).isNegative)
        assertEquals(-1, Money(-1L).sign())

        assertTrue(Money(-5L) < Money.ZERO)
        assertTrue(Money(5L) > Money.ZERO)
    }

    @Test
    fun formattingCoversSignCurrencyGroupingAndLongMinBoundary() {
        assertEquals("0.00", Money.ZERO.formatYuan())
        assertEquals("0.00", Money.ZERO.formatYuan(showSign = true))
        assertEquals("-12.05", Money(-1205L).formatYuan())
        assertEquals("+5.00", Money(500L).formatYuan(showSign = true))
        assertEquals("-¥1,234,567.89", Money(-123_456_789L).formatYuan(currencySymbol = "¥", withGrouping = true))
        assertEquals(
            "+¥1,000.00",
            Money(100_000L).formatYuan(showSign = true, currencySymbol = "¥", withGrouping = true),
        )
        assertEquals("999.99", Money(99_999L).formatYuan(withGrouping = true))

        assertEquals("92233720368547758.07", Money(Long.MAX_VALUE).formatYuan())
        assertEquals("-92233720368547758.08", Money(Long.MIN_VALUE).formatYuan())
    }

    @Test
    fun parseYuanSupportsValidFormatsAndExactLongExtremes() {
        assertEquals(Money(0L), Money.parseYuan("0"))
        assertEquals(Money(0L), Money.parseYuan("-0.00"))
        assertEquals(Money(3550L), Money.parseYuan("35.5"))
        assertEquals(Money(3505L), Money.parseYuan("35.05"))
        assertEquals(Money(-1205L), Money.parseYuan("-12.05"))
        assertEquals(Money(-1205L), Money.parseYuan("¥-12.05"))
        assertEquals(Money(-1205L), Money.parseYuan("-¥12.05"))
        assertEquals(Money(123_456_789L), Money.parseYuan("￥1,234,567.89"))
        assertEquals(Money(5000L), Money.parseYuan(" +CNY 50 "))
        assertEquals(Money(8800L), Money.parseYuan("RMB88.00"))
        assertEquals(Money(Long.MAX_VALUE), Money.parseYuan("92233720368547758.07"))
        assertEquals(Money(Long.MIN_VALUE), Money.parseYuan("-92233720368547758.08"))
    }

    @Test
    fun parseYuanRejectsMalformedPrecisionLossAndOverflow() {
        assertNull(Money.parseYuan(""))
        assertNull(Money.parseYuan("   "))
        assertNull(Money.parseYuan(".50"))
        assertNull(Money.parseYuan("12."))
        assertNull(Money.parseYuan("12.345"))
        assertNull(Money.parseYuan("1.2.3"))
        assertNull(Money.parseYuan("1,,234.00"))
        assertNull(Money.parseYuan(",123.00"))
        assertNull(Money.parseYuan("123,"))
        assertNull(Money.parseYuan("12.3,4"))
        assertNull(Money.parseYuan("abc"))
        assertNull(Money.parseYuan("92233720368547758.08"))
        assertNull(Money.parseYuan("-92233720368547758.09"))
    }

    @Test
    fun overflowThrowsArithmeticExceptionInsteadOfSilentWrap() {
        assertThrows(ArithmeticException::class.java) {
            Money(Long.MAX_VALUE) + Money(1L)
        }
        assertThrows(ArithmeticException::class.java) {
            Money(Long.MIN_VALUE) - Money(1L)
        }
        assertThrows(ArithmeticException::class.java) {
            -Money(Long.MIN_VALUE)
        }
        assertThrows(ArithmeticException::class.java) {
            Money(Long.MIN_VALUE).abs()
        }
        assertThrows(ArithmeticException::class.java) {
            Money.ofYuan(Long.MAX_VALUE)
        }
    }

    @Test
    fun sumOfMoneyAndJsonSerializationRoundTrip() {
        val values = listOf("0.10", "0.20", "0.30")
        assertEquals(Money(60L), values.sumOfMoney { Money.parseYuan(it)!! })

        val encoded = Json.encodeToString(Money(12_345L))
        assertEquals("12345", encoded)
        assertEquals(Money(12_345L), Json.decodeFromString<Money>(encoded))
    }
}

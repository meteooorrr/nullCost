package com.nullcost.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class MoneyTest {
    @Test
    fun exactAdditionAvoidsFloatingPointDrift() {
        val tenCents = Money(10L)
        val twentyCents = Money(20L)
        assertEquals(Money(30L), tenCents + twentyCents)
        assertEquals("0.30", (tenCents + twentyCents).formatYuan())
    }

    @Test
    fun negativeFormattingPreservesSignAndLeadingZero() {
        assertEquals("-12.05", Money(-1205L).formatYuan())
        assertEquals("+5.00", Money(500L).formatYuan(showSign = true))
    }
}

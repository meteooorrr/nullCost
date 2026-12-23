package com.nullcost.core.ui

import com.nullcost.core.model.Money
import org.junit.Assert.assertEquals
import org.junit.Test

class NullCostThemeTest {
    @Test
    fun hidesAmountWhenPrivacyToggleEnabled() {
        assertEquals("****", MoneyMaskFormatter.format(Money(12345L), hideAmounts = true))
        assertEquals("123.45", MoneyMaskFormatter.format(Money(12345L), hideAmounts = false))
    }
}

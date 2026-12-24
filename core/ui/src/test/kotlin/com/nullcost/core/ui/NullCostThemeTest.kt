package com.nullcost.core.ui

import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import com.nullcost.core.ui.components.CategoryIconCatalog
import com.nullcost.core.ui.components.formatDailySummaryDate
import com.nullcost.core.ui.theme.NullCostDarkColorScheme
import com.nullcost.core.ui.theme.NullCostDarkExtendedColors
import com.nullcost.core.ui.theme.NullCostLightColorScheme
import com.nullcost.core.ui.theme.NullCostLightExtendedColors
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NullCostThemeTest {
    @Test
    fun hidesAmountWhenPrivacyToggleEnabled() {
        assertEquals("****", MoneyMaskFormatter.format(Money(12345L), hideAmounts = true))
        assertEquals("123.45", MoneyMaskFormatter.format(Money(12345L), hideAmounts = false))
        assertEquals(
            "+¥1,234.56",
            MoneyMaskFormatter.format(
                money = Money(123456L),
                hideAmounts = false,
                showSign = true,
                currencySymbol = "¥",
                withGrouping = true,
            ),
        )
    }

    @Test
    fun formatsAmountsByTransactionTypeAndMasksWhenHidden() {
        assertEquals(
            "-¥35.50",
            MoneyMaskFormatter.formatForTransactionType(Money(3550L), TransactionType.EXPENSE, hideAmounts = false),
        )
        assertEquals(
            "+¥8,000.00",
            MoneyMaskFormatter.formatForTransactionType(Money(800000L), TransactionType.INCOME, hideAmounts = false),
        )
        assertEquals(
            "+¥12.00",
            MoneyMaskFormatter.formatForTransactionType(Money(1200L), TransactionType.REFUND, hideAmounts = false),
        )
        assertEquals(
            "¥500.00",
            MoneyMaskFormatter.formatForTransactionType(Money(50000L), TransactionType.TRANSFER, hideAmounts = false),
        )
        assertEquals(
            "-¥20.00",
            MoneyMaskFormatter.formatForTransactionType(
                Money(-2000L),
                TransactionType.BALANCE_ADJUSTMENT,
                hideAmounts = false,
            ),
        )
        assertEquals(
            "****",
            MoneyMaskFormatter.formatForTransactionType(Money(3550L), TransactionType.EXPENSE, hideAmounts = true),
        )
    }

    @Test
    fun lightAndDarkThemeTokensAreDistinct() {
        assertNotEquals(NullCostLightColorScheme.background, NullCostDarkColorScheme.background)
        assertNotEquals(NullCostLightColorScheme.primary, NullCostDarkColorScheme.primary)
        assertNotEquals(NullCostLightExtendedColors.income, NullCostDarkExtendedColors.income)
        assertNotEquals(NullCostLightExtendedColors.expense, NullCostDarkExtendedColors.expense)
    }

    @Test
    fun categoryIconCatalogResolvesKnownAndUnknownKeys() {
        assertTrue(CategoryIconCatalog.containsKey("food"))
        assertTrue(CategoryIconCatalog.containsKey("  SALARY "))
        assertFalse(CategoryIconCatalog.containsKey("unknown_custom_icon"))
        val fallback = CategoryIconCatalog.resolve("unknown_custom_icon")
        assertEquals(CategoryIconCatalog.resolve(CategoryIconCatalog.DEFAULT_ICON_KEY), fallback)
        assertEquals(CategoryIconCatalog.allOptions.size, CategoryIconCatalog.allOptions.map { it.key }.distinct().size)
    }

    @Test
    fun formatDailySummaryDateHandlesTodayYesterdayAndYear() {
        val today = LocalDate.of(2026, 12, 24).toEpochDay()
        val yesterday = LocalDate.of(2026, 12, 23).toEpochDay()
        val older = LocalDate.of(2025, 5, 1).toEpochDay()

        assertEquals("12月24日 周四 · 今天", formatDailySummaryDate(today, todayEpochDay = today))
        assertEquals("12月23日 周三 · 昨天", formatDailySummaryDate(yesterday, todayEpochDay = today))
        assertEquals("2025年5月1日 周四", formatDailySummaryDate(older, todayEpochDay = today, includeYear = true))
    }
}

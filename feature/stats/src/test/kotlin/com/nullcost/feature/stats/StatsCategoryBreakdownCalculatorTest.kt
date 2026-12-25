package com.nullcost.feature.stats

import com.nullcost.core.database.dao.CategorySummaryRow
import com.nullcost.core.model.Account
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.Category
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.Money
import com.nullcost.core.model.Transaction
import com.nullcost.core.model.TransactionType
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatsCategoryBreakdownCalculatorTest {
    @Test
    fun emptyRowsProduceZeroBreakdownWithNoPieSlices() {
        val expense = StatsCategoryBreakdownCalculator.buildBreakdown(
            direction = StatsCategoryDirection.EXPENSE,
            rows = emptyList(),
            categoriesById = emptyMap(),
        )
        assertTrue(expense.isEmpty)
        assertFalse(expense.hasPieSlices)
        assertEquals(Money.ZERO, expense.netTotal)
        assertEquals(Money.ZERO, expense.positiveTotal)
        assertEquals(0, expense.totalTransactionCount)
        assertFalse(expense.hasNegativeNetItems)

        val income = StatsCategoryBreakdownCalculator.buildBreakdown(
            direction = StatsCategoryDirection.INCOME,
            rows = emptyList(),
            categoriesById = emptyMap(),
        )
        assertEquals(StatsCategoryDirection.INCOME, income.direction)
        assertTrue(income.isEmpty)
    }

    @Test
    fun ranksDescendingAllocatesExact100PercentLargestRemainderAndFull360PieSweep() {
        val categories = mapOf(
            1L to category(1L, "餐饮", colorArgb = 0xFFE57373L),
            2L to category(2L, "交通", colorArgb = 0xFF64B5F6L),
            3L to category(3L, "购物", colorArgb = 0xFFFFB74DL),
        )
        // Three equal 1/3 shares -> largest-remainder allocates 33.4%, 33.3%, 33.3% (exact 100.0%)
        val rows = listOf(
            CategorySummaryRow(categoryId = 2L, totalAmountCents = 10_000L, transactionCount = 2),
            CategorySummaryRow(categoryId = 1L, totalAmountCents = 10_000L, transactionCount = 5),
            CategorySummaryRow(categoryId = 3L, totalAmountCents = 10_000L, transactionCount = 1),
        )

        val breakdown = StatsCategoryBreakdownCalculator.buildBreakdown(
            direction = StatsCategoryDirection.EXPENSE,
            rows = rows,
            categoriesById = categories,
        )

        assertEquals(Money.ofCents(30_000L), breakdown.netTotal)
        assertEquals(Money.ofCents(30_000L), breakdown.positiveTotal)
        assertEquals(8, breakdown.totalTransactionCount)
        // Tie-break by transactionCount desc -> 1L (5), 2L (2), 3L (1)
        assertEquals(listOf(1L, 2L, 3L), breakdown.items.map { it.categoryId })
        assertEquals(listOf(1, 2, 3), breakdown.items.map { it.rank })
        assertEquals(1_000L, breakdown.items.sumOf { it.shareTenthsPercent ?: 0L })
        assertEquals(listOf("33.4%", "33.3%", "33.3%"), breakdown.items.map { it.formattedShare })

        // Pie slices start at -90 deg, contiguous, non-negative, summing to 360 deg
        assertEquals(3, breakdown.pieSlices.size)
        assertEquals(-90f, breakdown.pieSlices.first().startAngleDeg, 0.001f)
        val totalSweep = breakdown.pieSlices.sumOf { it.sweepAngleDeg.toDouble() }.toFloat()
        assertEquals(360f, totalSweep, 0.01f)
        for (i in 1 until breakdown.pieSlices.size) {
            val prev = breakdown.pieSlices[i - 1]
            val curr = breakdown.pieSlices[i]
            assertEquals(prev.startAngleDeg + prev.sweepAngleDeg, curr.startAngleDeg, 0.01f)
        }
    }

    @Test
    fun handlesUncategorizedArchivedMissingTinyZeroAndNegativeNetRefundCategoriesSafely() {
        val categories = mapOf(
            1L to category(1L, "大额支出", colorArgb = 0xFFE57373L),
            2L to category(2L, "旧房租", colorArgb = 0x00123456L, archived = true),
            3L to category(3L, "微额杂项", colorArgb = 0L),
            4L to category(4L, "全额退货", colorArgb = 0xFF81C784L),
            5L to category(5L, "超额退款", colorArgb = 0xFF9575CDL),
        )
        val rows = listOf(
            CategorySummaryRow(categoryId = 1L, totalAmountCents = 100_000_000L, transactionCount = 1),
            CategorySummaryRow(categoryId = 2L, totalAmountCents = 50_000_000L, transactionCount = 1),
            CategorySummaryRow(categoryId = null, totalAmountCents = 25_000_000L, transactionCount = 2),
            CategorySummaryRow(categoryId = 99L, totalAmountCents = 25_000_000L, transactionCount = 1),
            CategorySummaryRow(categoryId = 3L, totalAmountCents = 1L, transactionCount = 1),
            CategorySummaryRow(categoryId = 4L, totalAmountCents = 0L, transactionCount = 2),
            CategorySummaryRow(categoryId = 5L, totalAmountCents = -3_000L, transactionCount = 2),
        )

        val breakdown = StatsCategoryBreakdownCalculator.buildBreakdown(
            direction = StatsCategoryDirection.EXPENSE,
            rows = rows,
            categoriesById = categories,
        )

        assertTrue(breakdown.hasNegativeNetItems)
        assertEquals(Money.ofCents(199_997_001L), breakdown.netTotal)
        assertEquals(Money.ofCents(200_000_001L), breakdown.positiveTotal)

        // Archived category preserves historical name and alpha-normalized color
        val archivedItem = breakdown.items.first { it.categoryId == 2L }
        assertTrue(archivedItem.isArchived)
        assertEquals("旧房租", archivedItem.categoryName)
        assertEquals(0xFF123456L, archivedItem.colorArgb)

        // Uncategorized maps cleanly
        val uncategorized = breakdown.items.first { it.categoryId == null }
        assertTrue(uncategorized.isUncategorized)
        assertEquals(StatsCategoryBreakdownCalculator.UNCATEGORIZED_LABEL, uncategorized.categoryName)
        assertEquals(StatsCategoryBreakdownCalculator.UNCATEGORIZED_COLOR_ARGB, uncategorized.colorArgb)

        // Missing category uses safe label + non-zero fallback color
        val missing = breakdown.items.first { it.categoryId == 99L }
        assertEquals(StatsCategoryBreakdownCalculator.UNKNOWN_CATEGORY_LABEL, missing.categoryName)
        assertTrue((missing.colorArgb ushr 24) == 0xFFL)

        // Tiny positive share renders "<0.1%" without crashing; fallback palette resolves 0L color
        val tiny = breakdown.items.first { it.categoryId == 3L }
        assertEquals("<0.1%", tiny.formattedShare)
        assertTrue((tiny.colorArgb ushr 24) == 0xFFL)

        // Zero-net category shows 0.0% and is excluded from pie slices
        val zeroNet = breakdown.items.first { it.categoryId == 4L }
        assertEquals("0.0%", zeroNet.formattedShare)
        assertEquals(0L, zeroNet.shareTenthsPercent)
        assertEquals(0f, zeroNet.barProgress, 0.0001f)

        // Negative-net category shows "净退款", null share, excluded from pie slices
        val negNet = breakdown.items.last()
        assertEquals(5L, negNet.categoryId)
        assertTrue(negNet.isNegativeNet)
        assertNull(negNet.shareTenthsPercent)
        assertEquals("净退款", negNet.formattedShare)
        assertEquals(0f, negNet.barProgress, 0.0001f)

        // Pie slices strictly positive only (5 positive categories) summing to 360f
        assertEquals(5, breakdown.pieSlices.size)
        assertTrue(breakdown.pieSlices.all { it.sweepAngleDeg >= 0f && it.amount.isPositive })
        assertEquals(360f, breakdown.pieSlices.sumOf { it.sweepAngleDeg.toDouble() }.toFloat(), 0.01f)
    }

    @Test
    fun allNegativeNetPeriodProducesEmptyPieSlicesWithoutCrashing() {
        val rows = listOf(
            CategorySummaryRow(categoryId = 1L, totalAmountCents = -5_000L, transactionCount = 1),
        )
        val breakdown = StatsCategoryBreakdownCalculator.buildBreakdown(
            direction = StatsCategoryDirection.EXPENSE,
            rows = rows,
            categoriesById = mapOf(1L to category(1L, "购物")),
        )

        assertFalse(breakdown.isEmpty)
        assertFalse(breakdown.hasPieSlices)
        assertTrue(breakdown.hasNegativeNetItems)
        assertEquals(Money.ofCents(-5_000L), breakdown.netTotal)
        assertEquals(Money.ZERO, breakdown.positiveTotal)
        assertEquals("净退款", breakdown.items.single().formattedShare)
    }

    @Test
    fun filtersCategoryDetailTransactionsWithUnifiedNetExpenseAccounting() {
        val day10 = LocalDate.of(2026, 5, 10).toEpochDay()
        val day12 = LocalDate.of(2026, 5, 12).toEpochDay()
        val accounts = mapOf(
            1L to Account(
                id = 1L,
                name = "旧招行卡",
                type = AccountType.BANK_CARD,
                archived = true,
            ),
        )
        val transactions = listOf(
            tx(1L, TransactionType.EXPENSE, 8_000L, day10, categoryId = 10L, accountId = 1L, note = "午饭"),
            tx(2L, TransactionType.REFUND, 2_000L, day12, categoryId = 10L, accountId = 1L, note = ""),
            tx(3L, TransactionType.EXPENSE, 5_000L, day12, categoryId = 10L, excludeFromStats = true),
            tx(4L, TransactionType.EXPENSE, 5_000L, day12, categoryId = 10L, deletedAt = 1_750_000_000_000L),
            tx(5L, TransactionType.TRANSFER, 9_000L, day12, categoryId = 10L, accountId = 1L, targetAccountId = 2L),
            tx(6L, TransactionType.INCOME, 4_000L, day12, categoryId = 10L),
            tx(7L, TransactionType.EXPENSE, 3_000L, day12, categoryId = null, merchant = "便利店"),
        )

        val expenseItems = StatsCategoryBreakdownCalculator.buildCategoryTransactions(
            direction = StatsCategoryDirection.EXPENSE,
            categoryId = 10L,
            categoryName = "餐饮",
            transactions = transactions,
            accountsById = accounts,
        )
        assertEquals(listOf(2L, 1L), expenseItems.map { it.transaction.id })
        assertTrue(expenseItems[0].isRefundOffset)
        assertEquals("退款冲抵", expenseItems[0].displayTitle)
        assertEquals("旧招行卡", expenseItems[0].accountName)
        assertEquals("午饭", expenseItems[1].displayTitle)
        assertEquals(
            Money.ofCents(6_000L),
            StatsCategoryBreakdownCalculator.computeNetCategoryAmount(
                direction = StatsCategoryDirection.EXPENSE,
                items = expenseItems,
            ),
        )

        val uncategorizedItems = StatsCategoryBreakdownCalculator.buildCategoryTransactions(
            direction = StatsCategoryDirection.EXPENSE,
            categoryId = null,
            categoryName = "未分类",
            transactions = transactions,
            accountsById = accounts,
        )
        assertEquals(listOf(7L), uncategorizedItems.map { it.transaction.id })
        assertEquals("便利店", uncategorizedItems.single().displayTitle)

        val incomeItems = StatsCategoryBreakdownCalculator.buildCategoryTransactions(
            direction = StatsCategoryDirection.INCOME,
            categoryId = 10L,
            categoryName = "餐饮",
            transactions = transactions,
            accountsById = accounts,
        )
        assertEquals(listOf(6L), incomeItems.map { it.transaction.id })
        assertEquals(
            Money.ofCents(4_000L),
            StatsCategoryBreakdownCalculator.computeNetCategoryAmount(
                direction = StatsCategoryDirection.INCOME,
                items = incomeItems,
            ),
        )
    }

    private fun category(
        id: Long,
        name: String,
        colorArgb: Long = 0xFFE57373L,
        archived: Boolean = false,
    ): Category = Category(
        id = id,
        name = name,
        type = CategoryType.EXPENSE,
        iconKey = "food",
        colorArgb = colorArgb,
        archived = archived,
    )

    private fun tx(
        id: Long,
        type: TransactionType,
        cents: Long,
        epochDay: Long,
        categoryId: Long? = null,
        accountId: Long? = null,
        targetAccountId: Long? = null,
        note: String = "",
        merchant: String = "",
        excludeFromStats: Boolean = false,
        deletedAt: Long? = null,
    ): Transaction = Transaction(
        id = id,
        type = type,
        amount = Money.ofCents(cents),
        occurredAtEpochMillis = epochDay * 86_400_000L + id * 1_000L,
        localDateEpochDay = epochDay,
        categoryId = categoryId,
        accountId = accountId,
        targetAccountId = targetAccountId,
        note = note,
        merchant = merchant,
        excludeFromStats = excludeFromStats,
        deletedAtEpochMillis = deletedAt,
    )
}

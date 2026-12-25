package com.nullcost.feature.stats

import com.nullcost.core.database.dao.CategorySummaryRow
import com.nullcost.core.model.Account
import com.nullcost.core.model.Category
import com.nullcost.core.model.Money
import com.nullcost.core.model.Transaction
import com.nullcost.core.model.TransactionType
import com.nullcost.core.ui.components.CategoryIconCatalog
import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate

/**
 * Active direction rendered inside the category share pie chart & ranking card.
 */
enum class StatsCategoryDirection(
    val shortLabel: String,
    val titleLabel: String,
    val centerTotalLabel: String,
    val detailTitleSuffix: String,
) {
    EXPENSE(
        shortLabel = "支出",
        titleLabel = "支出占比",
        centerTotalLabel = "净支出",
        detailTitleSuffix = "支出明细",
    ),
    INCOME(
        shortLabel = "收入",
        titleLabel = "收入占比",
        centerTotalLabel = "总收入",
        detailTitleSuffix = "收入明细",
    ),
}

/**
 * Single category entry in the descending ranking list.
 * All monetary amounts stay in exact integer [Money] (`Long` cents); [barProgress] is a
 * dimensionless `[0f, 1f]` UI rendering ratio only.
 */
data class StatsCategoryRankItem(
    val rank: Int,
    val categoryId: Long?,
    val categoryName: String,
    val iconKey: String,
    val colorArgb: Long,
    val isArchived: Boolean,
    val isUncategorized: Boolean,
    val amount: Money,
    val transactionCount: Int,
    /**
     * Exact integer tenths of a percent (`425` = `42.5%`) allocated via the largest-remainder
     * method across strictly positive categories, `0L` for zero-net categories, or `null` for
     * negative net-refund categories.
     */
    val shareTenthsPercent: Long?,
    val formattedShare: String,
    val barProgress: Float,
) {
    val isNegativeNet: Boolean
        get() = amount.isNegative

    fun toDetailSelection(direction: StatsCategoryDirection): StatsCategoryDetailSelection =
        StatsCategoryDetailSelection(
            direction = direction,
            categoryId = categoryId,
            categoryName = categoryName,
            iconKey = iconKey,
            colorArgb = colorArgb,
            isArchived = isArchived,
            isUncategorized = isUncategorized,
        )
}

/**
 * Pure-UI donut/pie chart slice geometry derived from strictly positive category items.
 * Sweep angles are strictly non-negative and sum to `360f` when slices are non-empty.
 */
data class StatsCategoryPieSlice(
    val categoryId: Long?,
    val label: String,
    val colorArgb: Long,
    val amount: Money,
    val shareTenthsPercent: Long,
    val startAngleDeg: Float,
    val sweepAngleDeg: Float,
)

/**
 * Immutable category breakdown model powering the pie chart & descending ranking card.
 */
data class StatsCategoryBreakdown(
    val direction: StatsCategoryDirection,
    val netTotal: Money,
    val positiveTotal: Money,
    val totalTransactionCount: Int,
    val items: List<StatsCategoryRankItem>,
    val pieSlices: List<StatsCategoryPieSlice>,
    val hasNegativeNetItems: Boolean,
) {
    val isEmpty: Boolean
        get() = items.isEmpty()

    val hasPieSlices: Boolean
        get() = pieSlices.isNotEmpty()

    companion object {
        val EMPTY_EXPENSE: StatsCategoryBreakdown = StatsCategoryBreakdown(
            direction = StatsCategoryDirection.EXPENSE,
            netTotal = Money.ZERO,
            positiveTotal = Money.ZERO,
            totalTransactionCount = 0,
            items = emptyList(),
            pieSlices = emptyList(),
            hasNegativeNetItems = false,
        )

        val EMPTY_INCOME: StatsCategoryBreakdown = EMPTY_EXPENSE.copy(
            direction = StatsCategoryDirection.INCOME,
        )
    }
}

/**
 * Identifies the category currently opened in the drill-down detail dialog.
 */
data class StatsCategoryDetailSelection(
    val direction: StatsCategoryDirection,
    val categoryId: Long?,
    val categoryName: String,
    val iconKey: String,
    val colorArgb: Long,
    val isArchived: Boolean,
    val isUncategorized: Boolean,
)

/**
 * Single qualifying transaction displayed inside the category drill-down detail dialog.
 */
data class StatsCategoryTransactionItem(
    val transaction: Transaction,
    val localDate: LocalDate,
    val accountName: String?,
    val displayTitle: String,
) {
    val isRefundOffset: Boolean
        get() = transaction.type == TransactionType.REFUND
}

/**
 * Reactive drill-down state for a single category within the active [StatsPeriod].
 */
data class StatsCategoryDetailState(
    val selection: StatsCategoryDetailSelection,
    val period: StatsPeriod,
    val netAmount: Money,
    val transactionCount: Int,
    val transactions: List<StatsCategoryTransactionItem>,
)

/**
 * Pure-Kotlin exact integer-cent calculator for category ranking, share percentages, pie sweep
 * angles, and category drill-down transaction filtering. Zero `Float`/`Double` monetary math.
 */
object StatsCategoryBreakdownCalculator {
    const val UNCATEGORIZED_LABEL: String = "未分类"
    const val UNKNOWN_CATEGORY_LABEL: String = "未知分类"
    const val UNCATEGORIZED_COLOR_ARGB: Long = 0xFF78909CL

    private const val OPAQUE_ALPHA_MASK: Long = 0xFF000000L
    private const val TENTHS_TOTAL: Long = 1_000L
    private val BIG_TENTHS_TOTAL: BigInteger = BigInteger.valueOf(TENTHS_TOTAL)
    private val BIG_FULL_CIRCLE_DEGREES: BigDecimal = BigDecimal(360)
    private val RATIO_MATH_CONTEXT: MathContext = MathContext(12, RoundingMode.HALF_UP)

    private val FALLBACK_PALETTE: LongArray = longArrayOf(
        0xFFE57373L,
        0xFF4DB6ACL,
        0xFF64B5F6L,
        0xFFFFB74DL,
        0xFF9575CDL,
        0xFF81C784L,
        0xFFF06292L,
        0xFF4DD0E1L,
        0xFFA1887FL,
        0xFF7986CBL,
        0xFFDCE775L,
        0xFF90A4AEL,
    )

    private data class ResolvedCategoryRow(
        val categoryId: Long?,
        val categoryName: String,
        val iconKey: String,
        val colorArgb: Long,
        val isArchived: Boolean,
        val isUncategorized: Boolean,
        val totalCents: Long,
        val transactionCount: Int,
    )

    fun buildBreakdown(
        direction: StatsCategoryDirection,
        rows: List<CategorySummaryRow>,
        categoriesById: Map<Long, Category>,
    ): StatsCategoryBreakdown {
        if (rows.isEmpty()) {
            return if (direction == StatsCategoryDirection.EXPENSE) {
                StatsCategoryBreakdown.EMPTY_EXPENSE
            } else {
                StatsCategoryBreakdown.EMPTY_INCOME
            }
        }

        val sortedRows = rows.sortedWith(
            compareByDescending<CategorySummaryRow> { it.totalAmountCents }
                .thenByDescending { it.transactionCount }
                .thenBy { it.categoryId == null }
                .thenBy { it.categoryId ?: Long.MAX_VALUE },
        )

        val resolved = sortedRows.mapIndexed { index, row ->
            resolveRow(row = row, categoriesById = categoriesById, fallbackIndex = index)
        }

        val netTotalBig = resolved.fold(BigInteger.ZERO) { acc, item ->
            acc.add(BigInteger.valueOf(item.totalCents))
        }
        val positiveRows = resolved.filter { it.totalCents > 0L }
        val positiveTotalBig = positiveRows.fold(BigInteger.ZERO) { acc, item ->
            acc.add(BigInteger.valueOf(item.totalCents))
        }
        val totalCount = resolved.fold(0) { acc, item -> Math.addExact(acc, item.transactionCount) }
        val maxPositiveBig = positiveRows.maxOfOrNull { BigInteger.valueOf(it.totalCents) }

        val shareMap = allocateTenthsPercent(
            positiveRows = positiveRows,
            positiveTotalBig = positiveTotalBig,
        )

        val rankItems = resolved.mapIndexed { index, row ->
            buildRankItem(
                rank = index + 1,
                row = row,
                allocatedTenths = shareMap[indexKey(row.categoryId)],
                maxPositiveBig = maxPositiveBig,
            )
        }

        val pieSlices = buildPieSlices(
            positiveItems = rankItems.filter { it.amount.isPositive },
            positiveTotalBig = positiveTotalBig,
        )

        return StatsCategoryBreakdown(
            direction = direction,
            netTotal = Money.ofCents(netTotalBig.coerceToLong()),
            positiveTotal = Money.ofCents(positiveTotalBig.coerceToLong()),
            totalTransactionCount = totalCount,
            items = rankItems,
            pieSlices = pieSlices,
            hasNegativeNetItems = rankItems.any { it.isNegativeNet },
        )
    }

    /**
     * Filters [transactions] using the exact same statistical accounting rules as
     * [com.nullcost.core.database.dao.TransactionSummaryDao] and resolves display labels and
     * account names (preserving archived accounts) in reverse-chronological order.
     */
    fun buildCategoryTransactions(
        direction: StatsCategoryDirection,
        categoryId: Long?,
        categoryName: String,
        transactions: List<Transaction>,
        accountsById: Map<Long, Account>,
    ): List<StatsCategoryTransactionItem> = transactions
        .asSequence()
        .filter { tx ->
            matchesCategoryDetailFilter(
                transaction = tx,
                direction = direction,
                categoryId = categoryId,
            )
        }
        .sortedWith(
            compareByDescending<Transaction> { it.localDateEpochDay }
                .thenByDescending { it.occurredAtEpochMillis }
                .thenByDescending { it.id },
        )
        .map { tx ->
            val fallbackTitle = if (tx.type == TransactionType.REFUND) "退款冲抵" else categoryName
            val displayTitle = tx.note.trim()
                .ifBlank { tx.merchant.trim() }
                .ifBlank { fallbackTitle }
            StatsCategoryTransactionItem(
                transaction = tx,
                localDate = LocalDate.ofEpochDay(tx.localDateEpochDay),
                accountName = tx.accountId?.let { accountsById[it]?.name },
                displayTitle = displayTitle,
            )
        }
        .toList()

    /**
     * Computes exact integer-cent net total for a category's filtered transactions:
     * - EXPENSE mode: `SUM(EXPENSE) - SUM(REFUND)`
     * - INCOME mode: `SUM(INCOME)`
     */
    fun computeNetCategoryAmount(
        direction: StatsCategoryDirection,
        items: List<StatsCategoryTransactionItem>,
    ): Money {
        var total = BigInteger.ZERO
        for (item in items) {
            val tx = item.transaction
            val delta = when {
                direction == StatsCategoryDirection.EXPENSE && tx.type == TransactionType.REFUND ->
                    BigInteger.valueOf(tx.amount.cents).negate()

                else -> BigInteger.valueOf(tx.amount.cents)
            }
            total = total.add(delta)
        }
        return Money.ofCents(total.coerceToLong())
    }

    fun matchesCategoryDetailFilter(
        transaction: Transaction,
        direction: StatsCategoryDirection,
        categoryId: Long?,
    ): Boolean {
        if (transaction.isDeleted || transaction.excludeFromStats) return false
        if (transaction.categoryId != categoryId) return false
        return when (direction) {
            StatsCategoryDirection.EXPENSE ->
                transaction.type == TransactionType.EXPENSE || transaction.type == TransactionType.REFUND

            StatsCategoryDirection.INCOME ->
                transaction.type == TransactionType.INCOME
        }
    }

    fun normalizeColorArgb(
        rawColorArgb: Long?,
        fallbackIndex: Int,
        isUncategorized: Boolean = false,
    ): Long {
        if (isUncategorized) return UNCATEGORIZED_COLOR_ARGB
        val raw = rawColorArgb ?: 0L
        if (raw == 0L) {
            return FALLBACK_PALETTE[fallbackIndex.mod(FALLBACK_PALETTE.size)]
        }
        return if ((raw ushr 24) == 0L) raw or OPAQUE_ALPHA_MASK else raw
    }

    fun formatTenthsPercent(tenths: Long): String = "${tenths / 10L}.${tenths % 10L}%"

    private fun resolveRow(
        row: CategorySummaryRow,
        categoriesById: Map<Long, Category>,
        fallbackIndex: Int,
    ): ResolvedCategoryRow {
        val catId = row.categoryId
        if (catId == null) {
            return ResolvedCategoryRow(
                categoryId = null,
                categoryName = UNCATEGORIZED_LABEL,
                iconKey = CategoryIconCatalog.DEFAULT_ICON_KEY,
                colorArgb = UNCATEGORIZED_COLOR_ARGB,
                isArchived = false,
                isUncategorized = true,
                totalCents = row.totalAmountCents,
                transactionCount = row.transactionCount,
            )
        }
        val category = categoriesById[catId]
        return ResolvedCategoryRow(
            categoryId = catId,
            categoryName = category?.name ?: UNKNOWN_CATEGORY_LABEL,
            iconKey = category?.iconKey ?: CategoryIconCatalog.DEFAULT_ICON_KEY,
            colorArgb = normalizeColorArgb(
                rawColorArgb = category?.colorArgb,
                fallbackIndex = fallbackIndex,
                isUncategorized = false,
            ),
            isArchived = category?.archived ?: false,
            isUncategorized = false,
            totalCents = row.totalAmountCents,
            transactionCount = row.transactionCount,
        )
    }

    private fun allocateTenthsPercent(
        positiveRows: List<ResolvedCategoryRow>,
        positiveTotalBig: BigInteger,
    ): Map<String, Long> {
        if (positiveRows.isEmpty() || positiveTotalBig.signum() <= 0) return emptyMap()

        data class QuotaRow(
            val index: Int,
            val key: String,
            val totalCents: Long,
            val floorTenths: Long,
            val remainder: BigInteger,
        )

        val quotas = positiveRows.mapIndexed { idx, row ->
            val scaled = BigInteger.valueOf(row.totalCents).multiply(BIG_TENTHS_TOTAL)
            val divRem = scaled.divideAndRemainder(positiveTotalBig)
            QuotaRow(
                index = idx,
                key = indexKey(row.categoryId),
                totalCents = row.totalCents,
                floorTenths = divRem[0].longValueExact(),
                remainder = divRem[1],
            )
        }

        val allocatedSum = quotas.sumOf { it.floorTenths }
        val leftover = (TENTHS_TOTAL - allocatedSum).toInt().coerceIn(0, quotas.size)
        val bonusKeys = quotas
            .sortedWith(
                compareByDescending<QuotaRow> { it.remainder }
                    .thenByDescending { it.totalCents }
                    .thenBy { it.index },
            )
            .take(leftover)
            .map { it.key }
            .toSet()

        return quotas.associate { q ->
            q.key to (q.floorTenths + if (q.key in bonusKeys) 1L else 0L)
        }
    }

    private fun buildRankItem(
        rank: Int,
        row: ResolvedCategoryRow,
        allocatedTenths: Long?,
        maxPositiveBig: BigInteger?,
    ): StatsCategoryRankItem {
        val money = Money.ofCents(row.totalCents)
        val shareTenths: Long?
        val formattedShare: String
        val barProgress: Float

        when {
            row.totalCents < 0L -> {
                shareTenths = null
                formattedShare = "净退款"
                barProgress = 0f
            }

            row.totalCents == 0L -> {
                shareTenths = 0L
                formattedShare = "0.0%"
                barProgress = 0f
            }

            else -> {
                val tenths = allocatedTenths ?: 0L
                shareTenths = tenths
                formattedShare = if (tenths == 0L) "<0.1%" else formatTenthsPercent(tenths)
                barProgress = if (maxPositiveBig != null && maxPositiveBig.signum() > 0) {
                    BigDecimal(BigInteger.valueOf(row.totalCents))
                        .divide(BigDecimal(maxPositiveBig), RATIO_MATH_CONTEXT)
                        .toFloat()
                        .coerceIn(0f, 1f)
                } else {
                    0f
                }
            }
        }

        return StatsCategoryRankItem(
            rank = rank,
            categoryId = row.categoryId,
            categoryName = row.categoryName,
            iconKey = row.iconKey,
            colorArgb = row.colorArgb,
            isArchived = row.isArchived,
            isUncategorized = row.isUncategorized,
            amount = money,
            transactionCount = row.transactionCount,
            shareTenthsPercent = shareTenths,
            formattedShare = formattedShare,
            barProgress = barProgress,
        )
    }

    private fun buildPieSlices(
        positiveItems: List<StatsCategoryRankItem>,
        positiveTotalBig: BigInteger,
    ): List<StatsCategoryPieSlice> {
        if (positiveItems.isEmpty() || positiveTotalBig.signum() <= 0) return emptyList()

        val totalDec = BigDecimal(positiveTotalBig)
        var currentStartDeg = -90f
        var accumulatedSweep = 0f

        return positiveItems.mapIndexed { index, item ->
            val sweepDeg = if (index == positiveItems.lastIndex) {
                (360f - accumulatedSweep).coerceAtLeast(0f)
            } else {
                BigDecimal(BigInteger.valueOf(item.amount.cents))
                    .multiply(BIG_FULL_CIRCLE_DEGREES)
                    .divide(totalDec, RATIO_MATH_CONTEXT)
                    .toFloat()
                    .coerceIn(0f, (360f - accumulatedSweep).coerceAtLeast(0f))
            }
            val slice = StatsCategoryPieSlice(
                categoryId = item.categoryId,
                label = item.categoryName,
                colorArgb = item.colorArgb,
                amount = item.amount,
                shareTenthsPercent = item.shareTenthsPercent ?: 0L,
                startAngleDeg = currentStartDeg,
                sweepAngleDeg = sweepDeg,
            )
            currentStartDeg += sweepDeg
            accumulatedSweep += sweepDeg
            slice
        }
    }

    private fun indexKey(categoryId: Long?): String = categoryId?.toString() ?: "uncategorized"

    private fun BigInteger.coerceToLong(): Long = when {
        this > BigInteger.valueOf(Long.MAX_VALUE) -> Long.MAX_VALUE
        this < BigInteger.valueOf(Long.MIN_VALUE) -> Long.MIN_VALUE
        else -> longValueExact()
    }
}

package com.nullcost.feature.ledger

import com.nullcost.core.model.Account
import com.nullcost.core.model.Category
import com.nullcost.core.model.DailySummary
import com.nullcost.core.model.LedgerCalculator
import com.nullcost.core.model.Money
import com.nullcost.core.model.PeriodSummary
import com.nullcost.core.model.Tag
import com.nullcost.core.model.Transaction
import com.nullcost.core.model.TransactionType
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * Presentation model for a single transaction row and its detail view on the home ledger screen.
 */
data class LedgerTransactionItem(
    val transaction: Transaction,
    val title: String,
    val iconKey: String,
    val colorArgb: Long,
    val categoryDisplayLabel: String,
    val accountSummary: String,
    val tagNames: List<String>,
    val timeLabel: String,
    val fullDateTimeLabel: String,
    val statsStatusLabel: String,
) {
    val isExcludedBadgeVisible: Boolean
        get() = transaction.excludeFromStats || transaction.type.isInternalTransfer

    val excludedBadgeText: String
        get() = when {
            transaction.excludeFromStats -> "不计统计"
            transaction.type == TransactionType.TRANSFER -> "内部转账"
            transaction.type == TransactionType.DEBT_REPAYMENT -> "信用还款"
            transaction.type == TransactionType.BALANCE_ADJUSTMENT -> "余额校准"
            else -> ""
        }
}

/**
 * A single calendar day's summary header paired with its transactions (newest first).
 */
data class LedgerDayGroup(
    val summary: DailySummary,
    val items: List<LedgerTransactionItem>,
)

/**
 * Immutable UI state for the home daily-grouped ledger screen.
 */
data class LedgerHomeUiState(
    val selectedYearMonth: YearMonth = YearMonth.now(),
    val currentYearMonth: YearMonth = selectedYearMonth,
    val todayEpochDay: Long = selectedYearMonth.atDay(1).toEpochDay(),
    val monthlySummary: PeriodSummary = PeriodSummary(
        totalIncome = Money.ZERO,
        totalExpense = Money.ZERO,
        netBalance = Money.ZERO,
        transactionCount = 0,
    ),
    val totalTransactionCount: Int = 0,
    val dayGroups: List<LedgerDayGroup> = emptyList(),
    val inspectedTransaction: LedgerTransactionItem? = null,
    val statusMessage: String? = null,
) {
    val selectedMonthLabel: String
        get() = formatYearMonthLabel(selectedYearMonth)

    val isCurrentMonth: Boolean
        get() = selectedYearMonth == currentYearMonth

    val includeYearInDayHeaders: Boolean
        get() = selectedYearMonth.year != currentYearMonth.year
}

internal data class LedgerCatalogSnapshot(
    val allCategories: List<Category>,
    val allTags: List<Tag>,
    val allAccounts: List<Account>,
)

internal data class LocalLedgerHomeState(
    val inspectedTransactionId: Long? = null,
    val statusMessage: String? = null,
)

fun formatYearMonthLabel(yearMonth: YearMonth): String =
    "${yearMonth.year}年${yearMonth.monthValue}月"

internal fun transactionTypeLabel(type: TransactionType): String = when (type) {
    TransactionType.EXPENSE -> "支出"
    TransactionType.INCOME -> "收入"
    TransactionType.TRANSFER -> "转账"
    TransactionType.DEBT_REPAYMENT -> "还信用卡/花呗"
    TransactionType.REFUND -> "退款"
    TransactionType.BALANCE_ADJUSTMENT -> "余额校准"
}

internal fun buildLedgerHomeUiState(
    transactions: List<Transaction>,
    catalog: LedgerCatalogSnapshot,
    selectedYearMonth: YearMonth,
    currentYearMonth: YearMonth,
    todayEpochDay: Long,
    localState: LocalLedgerHomeState,
    zoneId: ZoneId,
): LedgerHomeUiState {
    val activeTransactions = transactions.filterNot { it.isDeleted }
    val categoriesById = catalog.allCategories.associateBy { it.id }
    val accountsById = catalog.allAccounts.associateBy { it.id }
    val tagsById = catalog.allTags.associateBy { it.id }

    val monthlySummary = LedgerCalculator.summarizePeriod(activeTransactions)
    val dailySummaries = LedgerCalculator.summarizeByDay(activeTransactions)
    val itemsByDay = activeTransactions
        .groupBy { it.localDateEpochDay }
        .mapValues { (_, dayList) ->
            dayList
                .sortedWith(
                    compareByDescending<Transaction> { it.occurredAtEpochMillis }
                        .thenByDescending { it.id },
                )
                .map { tx ->
                    tx.toLedgerTransactionItem(
                        categoriesById = categoriesById,
                        accountsById = accountsById,
                        tagsById = tagsById,
                        zoneId = zoneId,
                    )
                }
        }

    val dayGroups = dailySummaries.map { summary ->
        LedgerDayGroup(
            summary = summary,
            items = itemsByDay[summary.localDateEpochDay].orEmpty(),
        )
    }

    val inspectedItem = localState.inspectedTransactionId?.let { targetId ->
        dayGroups.asSequence()
            .flatMap { it.items.asSequence() }
            .firstOrNull { it.transaction.id == targetId }
    }

    return LedgerHomeUiState(
        selectedYearMonth = selectedYearMonth,
        currentYearMonth = currentYearMonth,
        todayEpochDay = todayEpochDay,
        monthlySummary = monthlySummary,
        totalTransactionCount = activeTransactions.size,
        dayGroups = dayGroups,
        inspectedTransaction = inspectedItem,
        statusMessage = localState.statusMessage,
    )
}

private fun Transaction.toLedgerTransactionItem(
    categoriesById: Map<Long, Category>,
    accountsById: Map<Long, Account>,
    tagsById: Map<Long, Tag>,
    zoneId: ZoneId,
): LedgerTransactionItem {
    val category = categoryId?.let(categoriesById::get)
    val visual = resolveLedgerVisual(type = type, category = category)
    val localDate = LocalDate.ofEpochDay(localDateEpochDay)
    val zoned = Instant.ofEpochMilli(occurredAtEpochMillis).atZone(zoneId)
    val timeLabel = "%02d:%02d".format(zoned.hour, zoned.minute)
    val fullDateTimeLabel = "%04d年%d月%d日 %02d:%02d".format(
        localDate.year,
        localDate.monthValue,
        localDate.dayOfMonth,
        zoned.hour,
        zoned.minute,
    )

    return LedgerTransactionItem(
        transaction = this,
        title = visual.title,
        iconKey = visual.iconKey,
        colorArgb = visual.colorArgb,
        categoryDisplayLabel = formatCategoryDisplayLabel(type = type, category = category),
        accountSummary = formatAccountSummary(accountsById),
        tagNames = tagIds.mapNotNull { tagsById[it]?.name },
        timeLabel = timeLabel,
        fullDateTimeLabel = fullDateTimeLabel,
        statsStatusLabel = formatStatsStatusLabel(),
    )
}

private data class LedgerItemVisual(
    val title: String,
    val iconKey: String,
    val colorArgb: Long,
)

private fun resolveLedgerVisual(
    type: TransactionType,
    category: Category?,
): LedgerItemVisual = when (type) {
    TransactionType.EXPENSE,
    TransactionType.INCOME,
    -> LedgerItemVisual(
        title = category?.name ?: transactionTypeLabel(type),
        iconKey = category?.iconKey ?: "other",
        colorArgb = category?.colorArgb ?: LEDGER_TRANSFER_COLOR_ARGB,
    )
    TransactionType.TRANSFER -> LedgerItemVisual(
        title = "转账",
        iconKey = "refund",
        colorArgb = LEDGER_TRANSFER_COLOR_ARGB,
    )
    TransactionType.DEBT_REPAYMENT -> LedgerItemVisual(
        title = "还信用卡/花呗",
        iconKey = "reimbursement",
        colorArgb = LEDGER_REPAYMENT_COLOR_ARGB,
    )
    TransactionType.REFUND -> LedgerItemVisual(
        title = category?.let { "退款 · ${it.name}" } ?: "退款",
        iconKey = category?.iconKey ?: "refund",
        colorArgb = category?.colorArgb ?: LEDGER_REPAYMENT_COLOR_ARGB,
    )
    TransactionType.BALANCE_ADJUSTMENT -> LedgerItemVisual(
        title = "余额校准",
        iconKey = "other",
        colorArgb = LEDGER_TRANSFER_COLOR_ARGB,
    )
}

private fun formatCategoryDisplayLabel(
    type: TransactionType,
    category: Category?,
): String {
    val typeLabel = transactionTypeLabel(type)
    if (category == null) return typeLabel
    val archivedSuffix = if (category.archived) "（已停用）" else ""
    return "${category.name}$archivedSuffix · $typeLabel"
}

private fun Transaction.formatAccountSummary(accountsById: Map<Long, Account>): String {
    val source = accountId?.let(accountsById::get)
    val target = targetAccountId?.let(accountsById::get)
    val sourceLabel = source?.let { formatAccountName(it) }
    val targetLabel = target?.let { formatAccountName(it) }
    return if (type.requiresTargetAccount) {
        "${sourceLabel ?: "未选账户"} → ${targetLabel ?: "未选账户"}"
    } else {
        sourceLabel ?: "不关联账户"
    }
}

private fun formatAccountName(account: Account): String =
    if (account.archived) "${account.name}（已归档）" else account.name

private fun Transaction.formatStatsStatusLabel(): String = when {
    excludeFromStats -> "不计入收支统计（已排除）"
    type == TransactionType.TRANSFER -> "内部转账（不计入日常收支）"
    type == TransactionType.DEBT_REPAYMENT -> "信用还款（不计入日常收支）"
    type == TransactionType.BALANCE_ADJUSTMENT -> "余额校准（不计入日常收支）"
    type == TransactionType.REFUND -> "退款冲抵支出"
    else -> "计入收支统计"
}

private const val LEDGER_TRANSFER_COLOR_ARGB: Long = 0xFF3F6C94L
private const val LEDGER_REPAYMENT_COLOR_ARGB: Long = 0xFF1F6E5CL

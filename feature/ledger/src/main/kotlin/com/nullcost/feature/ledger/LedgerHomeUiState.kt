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
            transaction.type == TransactionType.TRANSFER -> "内部转账"
            transaction.type == TransactionType.DEBT_REPAYMENT -> "信用还款"
            transaction.type == TransactionType.BALANCE_ADJUSTMENT -> "余额校准"
            transaction.excludeFromStats -> "报销/不计收支"
            else -> ""
        }
}

/**
 * Concise reference to the original expense linked by a [TransactionType.REFUND] entry.
 */
data class OriginalExpenseRef(
    val id: Long,
    val title: String,
    val amount: Money,
    val dateLabel: String,
)

/**
 * Refund context asynchronously resolved for the currently inspected transaction detail dialog.
 */
data class InspectedTransactionRefundContext(
    val transactionId: Long,
    val refundedAmount: Money = Money.ZERO,
    val remainingRefundableAmount: Money = Money.ZERO,
    val netExpenseAmount: Money = Money.ZERO,
    val refundCount: Int = 0,
    val originalExpense: OriginalExpenseRef? = null,
) {
    val hasRefunds: Boolean
        get() = refundCount > 0 && refundedAmount.isPositive

    val isFullyRefunded: Boolean
        get() = remainingRefundableAmount.isZero
}

/**
 * Immutable UI state for the refund registration dialog launched from an expense's detail view.
 */
data class RefundDialogUiState(
    val originalExpense: Transaction,
    val originalTitle: String,
    val alreadyRefundedAmount: Money,
    val remainingRefundableAmount: Money,
    val amountInput: String,
    val selectedAccountId: Long?,
    val selectableAccounts: List<Account>,
    val selectedDateEpochDay: Long,
    val selectedHour: Int,
    val selectedMinute: Int,
    val todayEpochDay: Long,
    val excludeFromStats: Boolean,
    val note: String = "",
    val isSubmitting: Boolean = false,
    val errorMessage: String? = null,
) {
    val selectedAccount: Account?
        get() = selectableAccounts.firstOrNull { it.id == selectedAccountId }

    val dateDisplayLabel: String
        get() {
            val date = LocalDate.ofEpochDay(selectedDateEpochDay)
            return when (selectedDateEpochDay) {
                todayEpochDay -> "今天"
                todayEpochDay - 1L -> "昨天"
                else -> "%04d-%02d-%02d".format(date.year, date.monthValue, date.dayOfMonth)
            }
        }

    val timeDisplayLabel: String
        get() = "%02d:%02d".format(selectedHour, selectedMinute)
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
    val deletedTransactionCount: Int = 0,
    val dayGroups: List<LedgerDayGroup> = emptyList(),
    val inspectedTransaction: LedgerTransactionItem? = null,
    val inspectedRefundContext: InspectedTransactionRefundContext? = null,
    val isDeletingTransaction: Boolean = false,
    val refundDialog: RefundDialogUiState? = null,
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

internal data class LocalRefundDialogState(
    val originalExpense: Transaction,
    val alreadyRefundedAmount: Money,
    val remainingRefundableAmount: Money,
    val amountInput: String,
    val selectedAccountId: Long?,
    val selectedDateEpochDay: Long,
    val selectedHour: Int,
    val selectedMinute: Int,
    val hasCustomDateTime: Boolean = false,
    val excludeFromStats: Boolean = false,
    val note: String = "",
    val isSubmitting: Boolean = false,
    val errorMessage: String? = null,
)

internal data class LocalInspectedRefundState(
    val transactionId: Long,
    val refundedAmount: Money = Money.ZERO,
    val remainingRefundableAmount: Money = Money.ZERO,
    val netExpenseAmount: Money = Money.ZERO,
    val refundCount: Int = 0,
    val originalExpense: Transaction? = null,
)

internal data class LocalLedgerHomeState(
    val inspectedTransactionId: Long? = null,
    val inspectedRefundState: LocalInspectedRefundState? = null,
    val isDeletingTransaction: Boolean = false,
    val refundDialog: LocalRefundDialogState? = null,
    val statusMessage: String? = null,
)

internal data class LedgerHomeDataSnapshot(
    val selectedYearMonth: YearMonth,
    val transactions: List<Transaction>,
    val deletedTransactionCount: Int,
)

internal data class RefundSubmissionValidation(
    val refundDraft: RefundDraft? = null,
    val successMessage: String? = null,
    val errorMessage: String? = null,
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

internal suspend fun loadInspectedRefundState(
    repository: LedgerRepository,
    transaction: Transaction,
): LocalInspectedRefundState? = when (transaction.type) {
    TransactionType.EXPENSE -> {
        val refunds = repository.getRefundsForTransaction(transaction.id)
        val refundedCents = refunds.fold(0L) { acc, tx -> Math.addExact(acc, tx.amount.cents) }
        val remainingCents = (transaction.amount.cents - refundedCents).coerceAtLeast(0L)
        val refundedMoney = Money.ofCents(refundedCents)
        LocalInspectedRefundState(
            transactionId = transaction.id,
            refundedAmount = refundedMoney,
            remainingRefundableAmount = Money.ofCents(remainingCents),
            netExpenseAmount = transaction.amount - refundedMoney,
            refundCount = refunds.size,
        )
    }
    TransactionType.REFUND -> {
        val original = transaction.refundOfId?.let { repository.getTransactionById(it) }
        LocalInspectedRefundState(
            transactionId = transaction.id,
            originalExpense = original,
        )
    }
    else -> null
}

internal fun validateAndBuildRefundDraft(
    dialog: LocalRefundDialogState,
    originalTitle: String,
    nowMillis: Long,
    zoneId: ZoneId,
): RefundSubmissionValidation {
    val amount = AmountInputFormatter.parsePositiveAmount(dialog.amountInput)
        ?: return RefundSubmissionValidation(errorMessage = "请输入大于 0 的退款金额")
    if (amount > dialog.remainingRefundableAmount) {
        return RefundSubmissionValidation(errorMessage = "退款金额不能超过剩余可退金额")
    }

    val nowZoned = Instant.ofEpochMilli(nowMillis).atZone(zoneId)
    val effectiveEpochDay = if (dialog.hasCustomDateTime) {
        dialog.selectedDateEpochDay
    } else {
        nowZoned.toLocalDate().toEpochDay()
    }
    val occurredAt = if (dialog.hasCustomDateTime) {
        LocalDate.ofEpochDay(dialog.selectedDateEpochDay)
            .atTime(dialog.selectedHour, dialog.selectedMinute)
            .atZone(zoneId)
            .toInstant()
            .toEpochMilli()
    } else {
        nowMillis
    }

    val remainingAfter = dialog.remainingRefundableAmount - amount
    val formattedRefund = amount.formatYuan(currencySymbol = "¥", withGrouping = true)
    val excludedSuffix = if (dialog.excludeFromStats) "（不计入收支）" else ""
    val successMessage = if (remainingAfter.isZero) {
        "已登记全额退款：$originalTitle $formattedRefund$excludedSuffix"
    } else {
        val formattedRemain = remainingAfter.formatYuan(currencySymbol = "¥", withGrouping = true)
        "已登记退款：$originalTitle $formattedRefund（剩余可退 $formattedRemain）$excludedSuffix"
    }

    return RefundSubmissionValidation(
        refundDraft = RefundDraft(
            originalTransactionId = dialog.originalExpense.id,
            amount = amount,
            occurredAtEpochMillis = occurredAt,
            localDateEpochDay = effectiveEpochDay,
            accountId = dialog.selectedAccountId,
            note = dialog.note,
            excludeFromStats = dialog.excludeFromStats,
        ),
        successMessage = successMessage,
    )
}

internal fun buildLedgerHomeUiState(
    data: LedgerHomeDataSnapshot,
    catalog: LedgerCatalogSnapshot,
    currentYearMonth: YearMonth,
    todayEpochDay: Long,
    localState: LocalLedgerHomeState,
    zoneId: ZoneId,
): LedgerHomeUiState {
    val activeTransactions = data.transactions.filterNot { it.isDeleted }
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
    val refundContext = localState.inspectedRefundState
        ?.takeIf { it.transactionId == inspectedItem?.transaction?.id }
        ?.toUiContext(categoriesById = categoriesById)
    val refundDialogUi = localState.refundDialog?.toRefundDialogUiState(
        categoriesById = categoriesById,
        allAccounts = catalog.allAccounts,
        todayEpochDay = todayEpochDay,
    )

    return LedgerHomeUiState(
        selectedYearMonth = data.selectedYearMonth,
        currentYearMonth = currentYearMonth,
        todayEpochDay = todayEpochDay,
        monthlySummary = monthlySummary,
        totalTransactionCount = activeTransactions.size,
        deletedTransactionCount = data.deletedTransactionCount,
        dayGroups = dayGroups,
        inspectedTransaction = inspectedItem,
        inspectedRefundContext = refundContext,
        isDeletingTransaction = localState.isDeletingTransaction,
        refundDialog = refundDialogUi,
        statusMessage = localState.statusMessage,
    )
}

private fun LocalInspectedRefundState.toUiContext(
    categoriesById: Map<Long, Category>,
): InspectedTransactionRefundContext {
    val originalRef = originalExpense?.let { orig ->
        val date = LocalDate.ofEpochDay(orig.localDateEpochDay)
        val title = orig.categoryId?.let { categoriesById[it]?.name } ?: "支出"
        OriginalExpenseRef(
            id = orig.id,
            title = title,
            amount = orig.amount,
            dateLabel = "%04d-%02d-%02d".format(date.year, date.monthValue, date.dayOfMonth),
        )
    }
    return InspectedTransactionRefundContext(
        transactionId = transactionId,
        refundedAmount = refundedAmount,
        remainingRefundableAmount = remainingRefundableAmount,
        netExpenseAmount = netExpenseAmount,
        refundCount = refundCount,
        originalExpense = originalRef,
    )
}

private fun LocalRefundDialogState.toRefundDialogUiState(
    categoriesById: Map<Long, Category>,
    allAccounts: List<Account>,
    todayEpochDay: Long,
): RefundDialogUiState {
    val originalTitle = originalExpense.categoryId?.let { categoriesById[it]?.name } ?: "支出"
    val selectableAccounts = allAccounts.filter { account ->
        !account.archived || account.id == originalExpense.accountId
    }
    return RefundDialogUiState(
        originalExpense = originalExpense,
        originalTitle = originalTitle,
        alreadyRefundedAmount = alreadyRefundedAmount,
        remainingRefundableAmount = remainingRefundableAmount,
        amountInput = amountInput,
        selectedAccountId = selectedAccountId,
        selectableAccounts = selectableAccounts,
        selectedDateEpochDay = selectedDateEpochDay,
        selectedHour = selectedHour,
        selectedMinute = selectedMinute,
        todayEpochDay = todayEpochDay,
        excludeFromStats = excludeFromStats,
        note = note,
        isSubmitting = isSubmitting,
        errorMessage = errorMessage,
    )
}

internal fun Transaction.toLedgerTransactionItem(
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
    type == TransactionType.TRANSFER -> "内部转账（不计入日常收支）"
    type == TransactionType.DEBT_REPAYMENT -> "信用还款（不计入日常收支）"
    type == TransactionType.BALANCE_ADJUSTMENT -> "余额校准（不计入日常收支）"
    excludeFromStats -> "报销/不计入收支（已排除）"
    type == TransactionType.REFUND -> "退款冲抵支出"
    else -> "计入收支统计"
}

private const val LEDGER_TRANSFER_COLOR_ARGB: Long = 0xFF3F6C94L
private const val LEDGER_REPAYMENT_COLOR_ARGB: Long = 0xFF1F6E5CL

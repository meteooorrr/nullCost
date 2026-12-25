package com.nullcost.feature.ledger

import com.nullcost.core.model.Account
import com.nullcost.core.model.Category
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import com.nullcost.core.parser.ParsedChatTransaction
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Editable confirmation card draft created from a single offline-parsed chat transaction.
 */
data class ChatConfirmationDraftItem(
    val draftId: Long,
    val sourceCandidate: ParsedChatTransaction,
    val isSelected: Boolean = true,
    val entryType: QuickEntryType = QuickEntryType.EXPENSE,
    val amountInput: String = "",
    val categoryId: Long? = null,
    val accountId: Long? = null,
    val localDateEpochDay: Long = sourceCandidate.localDateEpochDay,
    val exactOccurredAtEpochMillis: Long? = null,
    val note: String = sourceCandidate.note,
    val excludeFromStats: Boolean = false,
    val excludeFromStatsReason: String? = null,
    val confidence: Int = sourceCandidate.confidence,
    val matchReason: String? = null,
    val isUserCorrectedMatch: Boolean = false,
    val matchedUserRuleId: Long? = null,
    val wasDetectedAsRefund: Boolean = false,
    val learnedFeedback: String? = null,
    val lastLearnedCategoryId: Long? = null,
    val ocrSourceBadge: String? = null,
    val ocrSourceDetail: String? = null,
) {
    val parsedAmount: Money?
        get() = AmountInputFormatter.parsePositiveAmount(amountInput)

    fun dateDisplayLabel(todayEpochDay: Long): String {
        val date = LocalDate.ofEpochDay(localDateEpochDay)
        return when (localDateEpochDay) {
            todayEpochDay -> "今天"
            todayEpochDay - 1L -> "昨天"
            todayEpochDay - 2L -> "前天"
            else -> "%04d-%02d-%02d".format(date.year, date.monthValue, date.dayOfMonth)
        }
    }
}

/**
 * Immutable conversational quick-entry and multi-item confirmation sheet UI state.
 */
data class ChatQuickEntryState(
    val input: String = "",
    val isParsing: Boolean = false,
    val inputError: String? = null,
    val isOcrRecognizing: Boolean = false,
    val ocrError: String? = null,
    val isConfirmationOpen: Boolean = false,
    val draftItems: List<ChatConfirmationDraftItem> = emptyList(),
    val unrecognizedSegments: List<String> = emptyList(),
    val learningBannerMessage: String? = null,
    val confirmationError: String? = null,
    val isConfirming: Boolean = false,
    val pendingReceiptUri: String? = null,
    val canArchiveReceipt: Boolean = false,
    val archiveReceiptOnConfirm: Boolean = false,
) {
    val selectedItems: List<ChatConfirmationDraftItem>
        get() = draftItems.filter { it.isSelected }

    val selectedCount: Int
        get() = selectedItems.size

    val selectedExpenseTotal: Money
        get() = selectedItems
            .filter { it.entryType == QuickEntryType.EXPENSE }
            .fold(Money.ZERO) { acc, item -> acc + (item.parsedAmount ?: Money.ZERO) }

    val selectedIncomeTotal: Money
        get() = selectedItems
            .filter { it.entryType == QuickEntryType.INCOME }
            .fold(Money.ZERO) { acc, item -> acc + (item.parsedAmount ?: Money.ZERO) }
}

internal data class ChatBatchValidationResult(
    val drafts: List<QuickTransactionDraft> = emptyList(),
    val matchedRuleIds: List<Long> = emptyList(),
    val successMessage: String? = null,
    val errorMessage: String? = null,
)

internal fun validateChatBatchForSubmission(
    selectedItems: List<ChatConfirmationDraftItem>,
    expenseCategories: List<Category>,
    incomeCategories: List<Category>,
    activeAccounts: List<Account>,
    nowMillis: Long,
    zoneId: ZoneId,
): ChatBatchValidationResult {
    if (selectedItems.isEmpty()) {
        return ChatBatchValidationResult(errorMessage = "请至少勾选一条待入账记录")
    }

    val context = ChatBatchValidationContext(
        expenseById = expenseCategories.associateBy { it.id },
        incomeById = incomeCategories.associateBy { it.id },
        accountById = activeAccounts.associateBy { it.id },
        nowMillis = nowMillis,
        zoneId = zoneId,
    )
    val drafts = mutableListOf<QuickTransactionDraft>()
    val matchedRuleIds = mutableListOf<Long>()
    val resolvedCategories = mutableListOf<Category>()

    selectedItems.forEachIndexed { index, item ->
        val validated = validateSingleChatDraft(item = item, position = index + 1, context = context)
        if (validated.errorMessage != null) {
            return ChatBatchValidationResult(errorMessage = validated.errorMessage)
        }
        drafts.add(requireNotNull(validated.draft))
        resolvedCategories.add(requireNotNull(validated.category))
        item.matchedUserRuleId?.let(matchedRuleIds::add)
    }

    val successMessage = buildBatchSuccessMessage(drafts = drafts, categories = resolvedCategories)
    return ChatBatchValidationResult(
        drafts = drafts,
        matchedRuleIds = matchedRuleIds,
        successMessage = successMessage,
    )
}

private data class ChatBatchValidationContext(
    val expenseById: Map<Long, Category>,
    val incomeById: Map<Long, Category>,
    val accountById: Map<Long, Account>,
    val nowMillis: Long,
    val zoneId: ZoneId,
) {
    private val nowZoned = Instant.ofEpochMilli(nowMillis).atZone(zoneId)
    val todayEpochDay: Long = nowZoned.toLocalDate().toEpochDay()
    val currentHour: Int = nowZoned.hour
    val currentMinute: Int = nowZoned.minute
}

private data class SingleChatValidationResult(
    val draft: QuickTransactionDraft? = null,
    val category: Category? = null,
    val errorMessage: String? = null,
)

private fun validateSingleChatDraft(
    item: ChatConfirmationDraftItem,
    position: Int,
    context: ChatBatchValidationContext,
): SingleChatValidationResult {
    val amount = AmountInputFormatter.parsePositiveAmount(item.amountInput)
        ?: return SingleChatValidationResult(errorMessage = "第 $position 条记录金额须大于 0")

    val categoryMap = if (item.entryType == QuickEntryType.INCOME) context.incomeById else context.expenseById
    val category = item.categoryId?.let(categoryMap::get)
        ?: return SingleChatValidationResult(errorMessage = "请为第 $position 条记录选择分类")

    val account = if (item.accountId != null) {
        context.accountById[item.accountId]
            ?: return SingleChatValidationResult(errorMessage = "第 $position 条记录关联账户不可用")
    } else {
        null
    }

    val occurredAt = when {
        item.exactOccurredAtEpochMillis != null -> item.exactOccurredAtEpochMillis
        item.localDateEpochDay == context.todayEpochDay -> context.nowMillis
        else -> LocalDate.ofEpochDay(item.localDateEpochDay)
            .atTime(context.currentHour, context.currentMinute)
            .atZone(context.zoneId)
            .toInstant()
            .toEpochMilli()
    }

    return SingleChatValidationResult(
        draft = QuickTransactionDraft(
            type = item.entryType.transactionType,
            amount = amount,
            occurredAtEpochMillis = occurredAt,
            localDateEpochDay = item.localDateEpochDay,
            categoryId = category.id,
            accountId = account?.id,
            targetAccountId = null,
            note = item.note,
            merchant = item.sourceCandidate.merchantHint.orEmpty(),
            tagIds = emptyList(),
            excludeFromStats = item.excludeFromStats,
        ),
        category = category,
    )
}

private fun buildBatchSuccessMessage(
    drafts: List<QuickTransactionDraft>,
    categories: List<Category>,
): String {
    if (drafts.size == 1) {
        val single = drafts.single()
        val category = categories.single()
        val typeLabel = if (single.type == TransactionType.INCOME) "收入" else "支出"
        val formatted = single.amount.formatYuan(currencySymbol = "¥", withGrouping = true)
        return "已记$typeLabel：${category.name} $formatted"
    }

    val expenseTotal = drafts
        .filter { it.type == TransactionType.EXPENSE }
        .fold(Money.ZERO) { acc, tx -> acc + tx.amount }
    val incomeTotal = drafts
        .filter { it.type == TransactionType.INCOME }
        .fold(Money.ZERO) { acc, tx -> acc + tx.amount }

    val summaryParts = buildList {
        if (expenseTotal.isPositive) {
            add("支出 ${expenseTotal.formatYuan(currencySymbol = "¥", withGrouping = true)}")
        }
        if (incomeTotal.isPositive) {
            add("收入 ${incomeTotal.formatYuan(currencySymbol = "¥", withGrouping = true)}")
        }
    }
    val detailSuffix = if (summaryParts.isNotEmpty()) "（${summaryParts.joinToString("，")}）" else ""
    return "已批量入账 ${drafts.size} 笔$detailSuffix"
}

internal fun expectedCategoryType(entryType: QuickEntryType): CategoryType =
    if (entryType == QuickEntryType.INCOME) CategoryType.INCOME else CategoryType.EXPENSE

package com.nullcost.feature.ledger

import com.nullcost.core.model.Account
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.Category
import com.nullcost.core.model.TransactionType
import com.nullcost.core.parser.CorrectedChatParseResult
import com.nullcost.core.parser.CorrectedChatTransaction
import com.nullcost.core.parser.CorrectedOcrReceiptParseResult
import java.time.ZoneId

/**
 * Pure helper mapping `:core:parser`'s offline [CorrectedChatParseResult] into editable
 * [ChatConfirmationDraftItem] cards with resolved category & account IDs.
 */
internal object ChatQuickEntryResolver {
    private val ACCOUNT_ALIAS_PAIRS: List<Pair<String, String>> = listOf(
        "招行" to "招商",
        "工行" to "工商",
        "建行" to "建设",
        "农行" to "农业",
        "中行" to "中国",
        "交行" to "交通",
        "邮储" to "邮政",
        "wx" to "微信",
        "zfb" to "支付宝",
    )

    fun resolveDraftItems(
        corrected: CorrectedChatParseResult,
        activeCategories: List<Category>,
        activeAccounts: List<Account>,
        nextDraftId: () -> Long,
    ): List<ChatConfirmationDraftItem> = corrected.items.map { item ->
        val candidate = item.transaction
        val wasRefund = candidate.type == TransactionType.REFUND
        val entryType = when (candidate.type) {
            TransactionType.INCOME,
            TransactionType.REFUND,
            -> QuickEntryType.INCOME
            else -> QuickEntryType.EXPENSE
        }

        val resolvedCategoryId = resolveCategoryId(
            entryType = entryType,
            corrected = item,
            activeCategories = activeCategories,
        )
        val resolvedAccountId = resolveAccountId(
            accountHint = candidate.accountHint,
            accountTypeHint = candidate.accountTypeHint,
            activeAccounts = activeAccounts,
        )
        val amountText = candidate.amount.formatYuan(currencySymbol = "", withGrouping = false)
        val categoryMatch = item.categoryMatch
        val matchApplied = resolvedCategoryId != null &&
            !wasRefund &&
            categoryMatch != null &&
            (
                categoryMatch.categoryId == resolvedCategoryId ||
                    (categoryMatch.categoryId == null && categoryMatch.categoryName != null)
                )
        val matchedUserRuleId = if (matchApplied && categoryMatch.isUserRule) {
            categoryMatch.matchedRule?.id?.takeIf { it > 0L }
        } else {
            null
        }

        ChatConfirmationDraftItem(
            draftId = nextDraftId(),
            sourceCandidate = candidate,
            isSelected = true,
            entryType = entryType,
            amountInput = amountText,
            categoryId = resolvedCategoryId,
            accountId = resolvedAccountId,
            localDateEpochDay = candidate.localDateEpochDay,
            note = candidate.note.ifBlank { candidate.merchantHint.orEmpty() },
            excludeFromStats = false,
            confidence = if (matchApplied) categoryMatch.confidence else candidate.confidence,
            matchReason = if (matchApplied) categoryMatch.reason else null,
            isUserCorrectedMatch = matchApplied && item.isUserCorrected,
            matchedUserRuleId = matchedUserRuleId,
            wasDetectedAsRefund = wasRefund,
        )
    }

    fun resolveOcrDraftItem(
        correctedOcr: CorrectedOcrReceiptParseResult,
        activeCategories: List<Category>,
        activeAccounts: List<Account>,
        zoneId: ZoneId,
        nextDraftId: () -> Long,
    ): ChatConfirmationDraftItem {
        val receipt = correctedOcr.receipt
        val item = correctedOcr.correctedTransaction
        val base = resolveDraftItems(
            corrected = CorrectedChatParseResult(
                items = listOf(item),
                unrecognizedSegments = emptyList(),
                rawInput = receipt.rawText,
            ),
            activeCategories = activeCategories,
            activeAccounts = activeAccounts,
            nextDraftId = nextDraftId,
        ).single()
        val exactEpochMillis = receipt.occurredAt?.atZone(zoneId)?.toInstant()?.toEpochMilli()
        return base.copy(
            exactOccurredAtEpochMillis = exactEpochMillis,
            excludeFromStats = receipt.excludeFromStats,
            excludeFromStatsReason = receipt.excludeFromStatsReason,
            ocrSourceBadge = buildOcrSourceBadge(receipt),
            ocrSourceDetail = buildOcrSourceDetail(receipt),
        )
    }

    fun resolveCategoryId(
        entryType: QuickEntryType,
        corrected: CorrectedChatTransaction,
        activeCategories: List<Category>,
    ): Long? {
        val targetType = expectedCategoryType(entryType)
        val eligible = activeCategories.filter { !it.archived && it.type == targetType }
        if (eligible.isEmpty()) return null

        val directId = corrected.resolvedCategoryId?.takeIf { id -> eligible.any { it.id == id } }
        val byNameId = corrected.resolvedCategoryName
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { hintName ->
                eligible.firstOrNull { it.name.trim() == hintName }
                    ?: eligible.firstOrNull {
                        it.name.trim().contains(hintName, ignoreCase = true) ||
                            hintName.contains(it.name.trim(), ignoreCase = true)
                    }
            }
            ?.id
        val refundFallbackId = if (
            corrected.transaction.type == TransactionType.REFUND && entryType == QuickEntryType.INCOME
        ) {
            eligible.firstOrNull { it.name.trim() == "退款" }?.id
                ?: eligible.firstOrNull { it.name.trim() == "其他收入" }?.id
        } else {
            null
        }
        return directId ?: byNameId ?: refundFallbackId
    }

    fun resolveAccountId(
        accountHint: String?,
        accountTypeHint: AccountType?,
        activeAccounts: List<Account>,
    ): Long? {
        val candidates = activeAccounts.filterNot { it.archived }
        if (candidates.isEmpty()) return null

        val normalizedHint = accountHint?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val hintMatch = if (normalizedHint != null) {
            findBestAccountByHint(
                normalizedHint = normalizedHint,
                accountTypeHint = accountTypeHint,
                candidates = candidates,
            )
        } else {
            null
        }
        if (hintMatch != null) return hintMatch.id

        if (accountTypeHint != null) {
            return candidates.firstOrNull { it.type == accountTypeHint }?.id
        }
        return null
    }

    fun buildLearnedPreferenceMessage(
        pattern: String,
        categoryName: String,
    ): String = "已记住偏好：下次遇到「$pattern」自动归类为「$categoryName」"

    private fun findBestAccountByHint(
        normalizedHint: String,
        accountTypeHint: AccountType?,
        candidates: List<Account>,
    ): Account? {
        val sameTypeCandidates = if (accountTypeHint != null) {
            candidates.filter { it.type == accountTypeHint }
        } else {
            emptyList()
        }
        val expandedHints = expandHintAliases(normalizedHint)

        return findExactOrSubstringMatch(expandedHints, sameTypeCandidates)
            ?: findExactOrSubstringMatch(expandedHints, candidates)
    }

    private fun findExactOrSubstringMatch(
        expandedHints: List<String>,
        pool: List<Account>,
    ): Account? {
        if (pool.isEmpty()) return null
        val exact = pool.firstOrNull { account ->
            val name = account.name.trim().lowercase()
            expandedHints.any { hint -> name == hint }
        }
        if (exact != null) return exact

        return pool.firstOrNull { account ->
            val name = account.name.trim().lowercase()
            expandedHints.any { hint ->
                name.contains(hint) || (name.length >= 2 && hint.contains(name))
            }
        }
    }

    private fun expandHintAliases(normalizedHint: String): List<String> {
        val variants = LinkedHashSet<String>()
        variants.add(normalizedHint)
        for ((shortAlias, fullAlias) in ACCOUNT_ALIAS_PAIRS) {
            if (normalizedHint.contains(shortAlias)) {
                variants.add(normalizedHint.replace(shortAlias, fullAlias))
                variants.add(fullAlias)
            }
            if (normalizedHint.contains(fullAlias)) {
                variants.add(normalizedHint.replace(fullAlias, shortAlias))
                variants.add(shortAlias)
            }
        }
        return variants.toList()
    }
}

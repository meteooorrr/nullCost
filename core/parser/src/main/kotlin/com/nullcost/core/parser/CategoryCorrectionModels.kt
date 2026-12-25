package com.nullcost.core.parser

import com.nullcost.core.model.CorrectionMatchType
import com.nullcost.core.model.CorrectionRule
import com.nullcost.core.model.TransactionType

/**
 * Origin tier of a category recommendation produced by [CategoryCorrectionEngine].
 * Ordered strictly by precedence: user merchant > user keyword > built-in rule > built-in default.
 */
enum class CategoryMatchSource {
    USER_MERCHANT,
    USER_KEYWORD,
    BUILT_IN_MERCHANT,
    BUILT_IN_KEYWORD,
    BUILT_IN_DEFAULT,
    ;

    val isUserRule: Boolean
        get() = this == USER_MERCHANT || this == USER_KEYWORD
}

/**
 * Input clues used to match a transaction against user correction rules and the default dictionary.
 */
data class CategoryCorrectionRequest(
    val merchant: String? = null,
    val note: String? = null,
    val rawText: String? = null,
    val transactionType: TransactionType? = null,
)

/**
 * Structured category match result for F-019 confirmation cards and hit-count updates.
 */
data class CategoryCorrectionMatch(
    val categoryId: Long?,
    val categoryName: String?,
    val matchedRule: CorrectionRule?,
    val source: CategoryMatchSource,
    val matchType: CorrectionMatchType,
    val matchedPattern: String,
    val confidence: Int,
    val reason: String,
) {
    val isUserRule: Boolean
        get() = source.isUserRule

    init {
        require(categoryId != null || !categoryName.isNullOrBlank()) {
            "CategoryCorrectionMatch must provide at least categoryId or categoryName"
        }
        require(matchedPattern.isNotBlank()) {
            "matchedPattern must not be blank"
        }
        require(confidence in 0..100) {
            "confidence must be in 0..100, got $confidence"
        }
    }
}

/**
 * Lifecycle action taken for a learned [CorrectionRule].
 */
enum class CorrectionLearnAction {
    /** Brand-new user rule generated for a previously unseen pattern. */
    CREATED,

    /** Existing user rule already pointed to the same category; hitCount incremented. */
    REINFORCED,

    /** Existing user rule pointed to a different category; immediately overwritten. */
    OVERRIDDEN,
}

/**
 * Single rule mutation produced by [CategoryCorrectionEngine.learn].
 */
data class LearnedRuleChange(
    val rule: CorrectionRule,
    val action: CorrectionLearnAction,
    val previousCategoryId: Long? = null,
)

/**
 * Input payload describing a user category correction event (e.g., from F-019 confirmation card or F-020 OCR).
 */
data class CorrectionLearningRequest(
    val targetCategoryId: Long,
    val targetTransactionType: TransactionType? = null,
    val merchant: String? = null,
    val note: String? = null,
    val rawText: String? = null,
    val explicitKeywords: List<String> = emptyList(),
    val nowEpochMillis: Long,
) {
    init {
        require(targetCategoryId > 0L) {
            "targetCategoryId must be positive, got $targetCategoryId"
        }
        require(nowEpochMillis >= 0L) {
            "nowEpochMillis must be non-negative, got $nowEpochMillis"
        }
    }
}

/**
 * Stateless output of user correction learning.
 *
 * - [rulesToUpsert] can be persisted directly via `:core:database`'s `CorrectionRuleDao.insertOrReplace(...)`.
 * - [mergedRules] reflects the full updated rule list so callers can re-match immediately in memory.
 */
data class CorrectionLearningResult(
    val changes: List<LearnedRuleChange>,
    val mergedRules: List<CorrectionRule>,
    val summaryMessage: String,
) {
    val rulesToUpsert: List<CorrectionRule>
        get() = changes.map { it.rule }

    val hasChanges: Boolean
        get() = changes.isNotEmpty()
}

/**
 * Chat transaction candidate enriched with [CategoryCorrectionMatch].
 */
data class CorrectedChatTransaction(
    val transaction: ParsedChatTransaction,
    val categoryMatch: CategoryCorrectionMatch?,
) {
    val resolvedCategoryId: Long?
        get() = categoryMatch?.categoryId

    val resolvedCategoryName: String?
        get() = if (categoryMatch != null) categoryMatch.categoryName else transaction.categoryHint

    val isUserCorrected: Boolean
        get() = categoryMatch?.isUserRule == true
}

/**
 * Structured output from parsing chat input and applying local correction rules in one step.
 */
data class CorrectedChatParseResult(
    val items: List<CorrectedChatTransaction>,
    val unrecognizedSegments: List<String>,
    val rawInput: String,
) {
    val hasItems: Boolean
        get() = items.isNotEmpty()
}

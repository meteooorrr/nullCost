package com.nullcost.core.model

import kotlinx.serialization.Serializable

/**
 * Matching strategy for local offline category correction rules.
 */
@Serializable
enum class CorrectionMatchType {
    /** Match against normalized merchant/counterparty name (higher specificity). */
    MERCHANT,

    /** Match against keyword found in note or description. */
    KEYWORD,
}

/**
 * Local offline categorization / user-correction dictionary rule.
 * User-defined rules take precedence over built-in defaults in `:core:parser`.
 */
@Serializable
data class CorrectionRule(
    val id: Long = 0L,
    val pattern: String,
    val matchType: CorrectionMatchType,
    val targetCategoryId: Long,
    val targetTransactionType: TransactionType? = null,
    val isUserDefined: Boolean = true,
    val hitCount: Int = 0,
    val createdAtEpochMillis: Long = 0L,
    val updatedAtEpochMillis: Long = createdAtEpochMillis,
) {
    init {
        require(pattern.isNotBlank()) { "Correction rule pattern must not be blank" }
        require(hitCount >= 0) { "Hit count must not be negative" }
    }
}

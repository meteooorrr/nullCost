package com.nullcost.core.parser

import com.nullcost.core.model.AccountType
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import java.time.LocalDate

/**
 * Structured output from offline natural-language chat bookkeeping parsing.
 * Designed for direct consumption by correction rules (F-018) and confirmation cards (F-019).
 */
data class ChatParseResult(
    val items: List<ParsedChatTransaction>,
    val unrecognizedSegments: List<String>,
    val rawInput: String,
) {
    val hasItems: Boolean
        get() = items.isNotEmpty()
}

/**
 * Single structured transaction candidate extracted from natural-language Chinese input.
 */
data class ParsedChatTransaction(
    val type: TransactionType,
    val amount: Money,
    val localDate: LocalDate,
    val accountHint: String? = null,
    val accountTypeHint: AccountType? = null,
    val categoryHint: String? = null,
    val merchantHint: String? = null,
    val note: String,
    val rawSegment: String,
    val confidence: Int,
) {
    val localDateEpochDay: Long
        get() = localDate.toEpochDay()

    init {
        require(
            type == TransactionType.EXPENSE ||
                type == TransactionType.INCOME ||
                type == TransactionType.REFUND,
        ) {
            "Chat parser only supports EXPENSE, INCOME, or REFUND, got $type"
        }
        require(amount.cents > 0L) {
            "Parsed chat transaction amount must be strictly positive, got ${amount.cents}"
        }
        require(confidence in 0..100) {
            "Confidence must be in 0..100, got $confidence"
        }
    }
}

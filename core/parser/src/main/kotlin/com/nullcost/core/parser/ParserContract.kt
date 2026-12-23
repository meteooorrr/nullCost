package com.nullcost.core.parser

import com.nullcost.core.model.Money

/**
 * Baseline parser contract expanded in M4/M5 (offline chat, OCR text, and bill import).
 */
data class ParsedAmountDraft(
    val amount: Money,
    val rawText: String,
)

object ParserHealthCheck {
    fun parseIntegerYuan(input: String): ParsedAmountDraft? {
        val trimmed = input.trim()
        val yuan = trimmed.toLongOrNull() ?: return null
        return ParsedAmountDraft(amount = Money(yuan * 100L), rawText = trimmed)
    }
}

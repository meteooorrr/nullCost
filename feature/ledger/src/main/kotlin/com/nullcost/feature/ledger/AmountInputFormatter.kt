package com.nullcost.feature.ledger

import com.nullcost.core.model.Money

/**
 * Pure string/integer helper for editing and validating yuan amount input strings
 * without ever converting through Float or Double.
 */
object AmountInputFormatter {
    const val MAX_INTEGER_DIGITS: Int = 9
    const val MAX_FRACTION_DIGITS: Int = 2

    fun appendDigit(current: String, digit: Char): String {
        if (!digit.isDigit()) return current
        val dotIndex = current.indexOf('.')
        return if (dotIndex == -1) {
            appendIntegerDigit(current, digit)
        } else {
            val fractionLength = current.length - dotIndex - 1
            if (fractionLength >= MAX_FRACTION_DIGITS) current else "$current$digit"
        }
    }

    fun appendDecimalPoint(current: String): String = when {
        current.contains('.') -> current
        current.isEmpty() -> "0."
        else -> "$current."
    }

    fun backspace(current: String): String = if (current.isEmpty()) "" else current.dropLast(1)

    /**
     * Sanitizes direct keyboard/paste input into a valid non-negative decimal string
     * with at most [MAX_INTEGER_DIGITS] integer digits and [MAX_FRACTION_DIGITS] fractional digits.
     */
    fun sanitizeDirectInput(raw: String): String {
        var result = ""
        for (ch in raw) {
            result = when {
                ch.isDigit() -> appendDigit(result, ch)
                ch == '.' -> appendDecimalPoint(result)
                else -> result
            }
        }
        return result
    }

    /**
     * Parses [input] into exact [Money] cents via [Money.parseYuan], tolerating a trailing decimal
     * point during active editing (e.g. `"12."` -> `1200` cents).
     */
    fun parseAmount(input: String): Money? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null
        val normalized = if (trimmed.endsWith('.')) trimmed.dropLast(1) else trimmed
        if (normalized.isEmpty()) return null
        return Money.parseYuan(normalized)
    }

    /** Returns exact [Money] cents only when [input] represents a strictly positive amount. */
    fun parsePositiveAmount(input: String): Money? = parseAmount(input)?.takeIf { it.isPositive }

    private fun appendIntegerDigit(current: String, digit: Char): String = when {
        current == "0" -> digit.toString()
        current.length >= MAX_INTEGER_DIGITS -> current
        else -> "$current$digit"
    }
}

fun QuickEntryViewModel.onAmountDigit(digit: Char) {
    updateDraft { state ->
        state.copy(
            amountInput = AmountInputFormatter.appendDigit(state.amountInput, digit),
            errorMessage = null,
        )
    }
}

fun QuickEntryViewModel.onAmountDecimalPoint() {
    updateDraft { state ->
        state.copy(
            amountInput = AmountInputFormatter.appendDecimalPoint(state.amountInput),
            errorMessage = null,
        )
    }
}

fun QuickEntryViewModel.onAmountBackspace() {
    updateDraft { state ->
        state.copy(
            amountInput = AmountInputFormatter.backspace(state.amountInput),
            errorMessage = null,
        )
    }
}

fun QuickEntryViewModel.onAmountClear() {
    updateDraft { it.copy(amountInput = "", errorMessage = null) }
}

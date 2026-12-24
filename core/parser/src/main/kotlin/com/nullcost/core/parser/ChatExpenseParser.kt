package com.nullcost.core.parser

import com.nullcost.core.model.AccountType
import java.time.LocalDate

/**
 * Pure-JVM 100% offline deterministic Chinese natural-language chat expense parser.
 *
 * Supports single-item and multi-item mixed colloquial inputs, exact integer-cent [com.nullcost.core.model.Money]
 * parsing, relative & explicit dates (with shared same-line date prefix propagation and per-item override),
 * direction detection, account clues, category hints, and merchant hints.
 */
class ChatExpenseParser {

    fun parse(
        input: String,
        referenceDate: LocalDate = LocalDate.now(),
    ): ChatParseResult {
        if (input.isBlank()) {
            return ChatParseResult(
                items = emptyList(),
                unrecognizedSegments = emptyList(),
                rawInput = input,
            )
        }

        val normalized = normalizeInput(input)
        val items = mutableListOf<ParsedChatTransaction>()
        val unrecognized = mutableListOf<String>()

        for (rawLine in normalized.split('\n')) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            parseLine(line, referenceDate, items, unrecognized)
        }

        return ChatParseResult(
            items = items,
            unrecognizedSegments = unrecognized,
            rawInput = input,
        )
    }

    private fun parseLine(
        line: String,
        referenceDate: LocalDate,
        items: MutableList<ParsedChatTransaction>,
        unrecognized: MutableList<String>,
    ) {
        var inheritedDate: LocalDate? = null
        for (clause in splitClauses(line)) {
            val trimmed = clause.trim()
            if (trimmed.isNotEmpty()) {
                inheritedDate = parseClause(trimmed, referenceDate, inheritedDate, items, unrecognized)
            }
        }
    }

    private fun parseClause(
        clause: String,
        referenceDate: LocalDate,
        initialInheritedDate: LocalDate?,
        items: MutableList<ParsedChatTransaction>,
        unrecognized: MutableList<String>,
    ): LocalDate? {
        val standaloneDate = tryParseStandaloneDateHeader(clause, referenceDate)
        if (standaloneDate != null) {
            return standaloneDate
        }
        var activeDate = initialInheritedDate
        for (segment in splitMultiItemClause(clause, referenceDate)) {
            val outcome = parseSegment(segment, referenceDate, activeDate)
            if (outcome.transaction != null) {
                items.add(outcome.transaction)
                if (outcome.explicitDate != null) {
                    activeDate = outcome.explicitDate
                }
            } else if (segment.isNotBlank()) {
                unrecognized.add(segment.trim())
            }
        }
        return activeDate
    }

    private fun tryParseStandaloneDateHeader(clause: String, referenceDate: LocalDate): LocalDate? {
        val dates = ChatDateParser.findDateMatches(clause, referenceDate)
        if (dates.size != 1 || dates[0].date == null) return null
        val remainder = removeRanges(clause, listOf(dates[0].range))
            .replace(Regex("""[:：,，\s]"""), "")
        return if (remainder.isEmpty()) dates[0].date else null
    }

    private fun splitMultiItemClause(clause: String, referenceDate: LocalDate): List<String> {
        val dates = ChatDateParser.findDateMatches(clause, referenceDate)
        val nonAmounts = ChatDateParser.findNonAmountSpans(clause, dates)
        val amounts = ChatAmountParser.findAmountCandidates(clause, nonAmounts)
        if (amounts.size <= 1) {
            return listOf(clause)
        }

        val cutPoints = mutableListOf(0)
        for (i in 0 until amounts.lastIndex) {
            val prevStart = cutPoints.last()
            val cut = chooseSplitPoint(
                clause = clause,
                prevSegmentStart = prevStart,
                currentAmount = amounts[i],
                nextAmount = amounts[i + 1],
                dates = dates,
                nonAmounts = nonAmounts,
            )
            cutPoints.add(cut)
        }
        cutPoints.add(clause.length)

        val result = mutableListOf<String>()
        for (i in 0 until cutPoints.lastIndex) {
            val rawSlice = clause.substring(cutPoints[i], cutPoints[i + 1]).trim()
            val cleaned = stripLeadingConjunction(rawSlice)
            if (cleaned.isNotEmpty()) {
                result.add(cleaned)
            }
        }
        return result
    }

    private fun chooseSplitPoint(
        clause: String,
        prevSegmentStart: Int,
        currentAmount: AmountCandidate,
        nextAmount: AmountCandidate,
        dates: List<DateMatch>,
        nonAmounts: List<NonAmountSpan>,
    ): Int {
        val beforeAmount = clause.substring(prevSegmentStart, currentAmount.range.first)
        val gapStart = currentAmount.range.last + 1
        val gapEnd = nextAmount.range.first
        if (gapStart >= gapEnd) return gapStart

        val hasBeforeDesc = hasDescriptiveContent(beforeAmount, dates, prevSegmentStart)
        val beforeHasAccount = ChatClassifier.detectAccount(beforeAmount) != null
        val gap = clause.substring(gapStart, gapEnd)

        return if (!hasBeforeDesc) {
            findAmountFirstSplitPoint(gap, gapStart, dates)
        } else {
            findDescFirstSplitPoint(gap, gapStart, beforeHasAccount, nonAmounts)
        }
    }

    private fun hasDescriptiveContent(
        slice: String,
        dates: List<DateMatch>,
        sliceOffset: Int,
    ): Boolean {
        val localDateRanges = dates
            .filter { it.range.first >= sliceOffset && it.range.last < sliceOffset + slice.length }
            .map { (it.range.first - sliceOffset)..(it.range.last - sliceOffset) }
        var stripped = removeRanges(slice, localDateRanges)
        val account = ChatClassifier.detectAccount(stripped)
        if (account != null) {
            stripped = removeRanges(stripped, listOf(account.stripRange))
        }
        return stripped.replace(Regex("""[\s:：\-+]+"""), "").isNotEmpty()
    }

    private fun findAmountFirstSplitPoint(
        gap: String,
        gapStart: Int,
        dates: List<DateMatch>,
    ): Int {
        val firstDateInGap = dates.firstOrNull { it.range.first >= gapStart && it.range.first < gapStart + gap.length }
        if (firstDateInGap != null) {
            return firstDateInGap.range.first
        }
        return gapStart + gap.length
    }

    private fun findDescFirstSplitPoint(
        gap: String,
        gapStart: Int,
        beforeHasAccount: Boolean,
        nonAmounts: List<NonAmountSpan>,
    ): Int {
        val tokens = tokenizeWithOffsets(gap, gapStart)
        if (tokens.isEmpty()) return gapStart

        var splitAt = gapStart
        var consumedAccount = beforeHasAccount
        for (token in tokens) {
            val isCardNumber = nonAmounts.any {
                it.kind == NonAmountKind.CARD_OR_ORDER_NUMBER &&
                    ChatDateParser.rangesOverlap(it.range, token.range)
            }
            if (isCardNumber) {
                splitAt = token.range.last + 1
            } else if (!consumedAccount && ChatClassifier.isPureAccountToken(token.text)) {
                splitAt = token.range.last + 1
                consumedAccount = true
            } else {
                break
            }
        }
        return splitAt
    }

    private data class SegmentParseOutcome(
        val transaction: ParsedChatTransaction?,
        val explicitDate: LocalDate?,
    )

    private fun parseSegment(
        rawSegment: String,
        referenceDate: LocalDate,
        inheritedDate: LocalDate?,
    ): SegmentParseOutcome {
        val trimmed = rawSegment.trim()
        val dates = ChatDateParser.findDateMatches(trimmed, referenceDate)
        val nonAmounts = ChatDateParser.findNonAmountSpans(trimmed, dates)
        val amounts = ChatAmountParser.findAmountCandidates(trimmed, nonAmounts)
        val amountCandidate = amounts.firstOrNull()
        if (amountCandidate == null || !amountCandidate.isValid) {
            return SegmentParseOutcome(transaction = null, explicitDate = null)
        }

        val amount = amountCandidate.amount ?: return SegmentParseOutcome(null, null)
        val validDateMatch = dates.firstOrNull { it.date != null }
        val hasInvalidDateLiteral = dates.any { it.isInvalidDateLiteral }
        val resolvedDate = validDateMatch?.date ?: inheritedDate ?: referenceDate

        val accountMatch = ChatClassifier.detectAccount(trimmed)
        val cardSpan = nonAmounts.firstOrNull { it.kind == NonAmountKind.CARD_OR_ORDER_NUMBER }
        val accountHint = accountMatch?.hint ?: cardSpan?.rawText
        val accountTypeHint = accountMatch?.type ?: cardSpan?.let { AccountType.BANK_CARD }

        val cleanNote = buildCleanNote(
            segment = trimmed,
            amountCandidate = amountCandidate,
            nonAmounts = nonAmounts,
            accountMatch = accountMatch,
        )
        val classificationText = if (cleanNote.isNotBlank()) cleanNote else trimmed
        val type = ChatClassifier.classifyType(classificationText)
        val categoryHint = ChatClassifier.classifyCategory(classificationText, type)
        val merchantHint = ChatClassifier.extractMerchantHint(cleanNote, trimmed)

        val confidence = computeConfidence(
            hasNote = cleanNote.isNotBlank(),
            hasCategory = categoryHint != null,
            hasAccount = accountHint != null,
            hasExplicitUnit = amountCandidate.hasExplicitUnit,
            hasInvalidDateLiteral = hasInvalidDateLiteral,
        )

        val transaction = ParsedChatTransaction(
            type = type,
            amount = amount,
            localDate = resolvedDate,
            accountHint = accountHint,
            accountTypeHint = accountTypeHint,
            categoryHint = categoryHint,
            merchantHint = merchantHint,
            note = cleanNote,
            rawSegment = trimmed,
            confidence = confidence,
        )
        return SegmentParseOutcome(
            transaction = transaction,
            explicitDate = validDateMatch?.date,
        )
    }

    private fun buildCleanNote(
        segment: String,
        amountCandidate: AmountCandidate,
        nonAmounts: List<NonAmountSpan>,
        accountMatch: AccountHintMatch?,
    ): String {
        val toRemove = mutableListOf(amountCandidate.range)
        for (span in nonAmounts) {
            if (span.kind == NonAmountKind.DATE ||
                span.kind == NonAmountKind.TIME ||
                span.kind == NonAmountKind.CARD_OR_ORDER_NUMBER
            ) {
                toRemove.add(span.range)
            }
        }
        if (accountMatch != null) {
            toRemove.add(accountMatch.stripRange)
        }
        val stripped = removeRanges(segment, toRemove)
        return stripped
            .replace(Regex("""^[\s,:：、\-+~]+|[\s,:：、\-+~]+$"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun computeConfidence(
        hasNote: Boolean,
        hasCategory: Boolean,
        hasAccount: Boolean,
        hasExplicitUnit: Boolean,
        hasInvalidDateLiteral: Boolean,
    ): Int {
        var score = 50
        if (hasNote) score += 15
        if (hasCategory) score += 15
        if (hasAccount) score += 10
        if (hasExplicitUnit) score += 5
        score += if (hasInvalidDateLiteral) -15 else 5
        return score.coerceIn(0, 100)
    }

    private fun normalizeInput(input: String): String {
        val unifiedNewlines = input.replace("\r\n", "\n").replace('\r', '\n')
        val sb = StringBuilder(unifiedNewlines.length)
        for (ch in unifiedNewlines) {
            sb.append(normalizeChar(ch))
        }
        return sb.toString()
    }

    private fun normalizeChar(ch: Char): Char = when {
        ch in '０'..'９' -> ('0'.code + (ch.code - '０'.code)).toChar()
        else -> FULL_WIDTH_MAP[ch] ?: ch
    }

    private companion object {
        val FULL_WIDTH_MAP: Map<Char, Char> = mapOf(
            '．' to '.',
            '：' to ':',
            '／' to '/',
            '－' to '-',
            '＋' to '+',
            '\u3000' to ' ',
            '\u00A0' to ' ',
            '\t' to ' ',
        )
    }

    private fun splitClauses(line: String): List<String> {
        val clauses = mutableListOf<String>()
        val current = StringBuilder()
        for (i in line.indices) {
            val ch = line[i]
            val isHardDelimiter = ch == '，' || ch == '；' || ch == ';' || ch == '、' || ch == '。'
            val isNonThousandsComma = ch == ',' && !isThousandsSeparator(line, i)
            if (isHardDelimiter || isNonThousandsComma) {
                clauses.add(current.toString())
                current.setLength(0)
            } else {
                current.append(ch)
            }
        }
        if (current.isNotEmpty()) {
            clauses.add(current.toString())
        }
        return clauses
    }

    private fun isThousandsSeparator(text: String, commaIndex: Int): Boolean {
        val hasLeadingDigit = commaIndex > 0 && text[commaIndex - 1].isDigit()
        val hasThreeFollowingDigits = commaIndex + 3 < text.length &&
            text[commaIndex + 1].isDigit() &&
            text[commaIndex + 2].isDigit() &&
            text[commaIndex + 3].isDigit()
        val fourthIsNotDigit = commaIndex + 4 >= text.length || !text[commaIndex + 4].isDigit()
        return hasLeadingDigit && hasThreeFollowingDigits && fourthIsNotDigit
    }

    private fun stripLeadingConjunction(segment: String): String {
        val prefixes = listOf("还有", "另外", "以及", "顺便", "加上", "和", "跟", "+")
        for (prefix in prefixes) {
            if (segment.startsWith(prefix) && segment.length > prefix.length) {
                return segment.substring(prefix.length).trim()
            }
        }
        return segment
    }

    private data class IndexedToken(
        val text: String,
        val range: IntRange,
    )

    private fun tokenizeWithOffsets(text: String, baseOffset: Int): List<IndexedToken> {
        val tokens = mutableListOf<IndexedToken>()
        var i = 0
        while (i < text.length) {
            while (i < text.length && text[i].isWhitespace()) i++
            if (i >= text.length) break
            val start = i
            while (i < text.length && !text[i].isWhitespace()) i++
            tokens.add(
                IndexedToken(
                    text = text.substring(start, i),
                    range = (baseOffset + start) until (baseOffset + i),
                ),
            )
        }
        return tokens
    }

    private fun removeRanges(text: String, ranges: List<IntRange>): String {
        if (ranges.isEmpty()) return text
        val removed = BooleanArray(text.length)
        for (range in ranges) {
            for (i in range) {
                if (i in removed.indices) removed[i] = true
            }
        }
        val sb = StringBuilder(text.length)
        for (i in text.indices) {
            if (!removed[i]) sb.append(text[i]) else sb.append(' ')
        }
        return sb.toString()
    }
}

package com.nullcost.core.parser

import com.nullcost.core.model.CorrectionMatchType
import java.time.LocalDate
import java.util.Locale

/**
 * Deterministic text & pattern normalizer for the offline correction dictionary.
 *
 * Handles full-width to half-width conversion, ASCII case folding, punctuation cleanup
 * (preserving hyphens embedded in alphanumeric brands like `7-11`), whitespace collapsing,
 * and dirty-pattern filtering (pure numbers, pure punctuation, dates, amounts, stopwords).
 */
object CorrectionPatternNormalizer {
    const val MIN_PATTERN_LENGTH: Int = 2
    const val MAX_PATTERN_LENGTH: Int = 64
    const val MAX_AUTO_KEYWORD_LENGTH: Int = 24

    private val KNOWN_NUMERIC_BRANDS: Set<String> = setOf("7-11", "711", "12306", "85度c", "7天")

    private val DASH_CHARS: Set<Char> = setOf('-', '—', '–', '−', '﹣', '‐')

    private val STOPWORDS: Set<String> = setOf(
        // Temporal / relative date fillers
        "今天", "今日", "当天", "昨天", "昨日", "昨晚", "昨早", "昨儿",
        "前天", "前日", "前晚", "大前天", "大前日", "明天", "明日",
        "早上", "上午", "中午", "下午", "傍晚", "晚上", "夜里", "凌晨",
        "本周", "这周", "上周", "本月", "上月", "今年", "去年",
        // Generic action / bookkeeping meta words
        "消费", "消费了", "支出", "收入", "花钱", "花了", "付款", "支付",
        "付了", "给了", "买了", "吃了", "喝了", "去了", "收到", "入账",
        "进账", "赚了", "转入", "转出", "转账", "还款", "退款", "其他",
        "其它", "备注", "账单", "订单", "商品", "买东西", "一共", "合计",
        "总计", "金额", "余额", "无备注",
    )

    private val LEADING_FILLERS: List<String> = listOf(
        "花了", "消费了", "消费", "支出", "买了", "吃了", "喝了", "去了", "付了", "给了",
        "收到", "入账", "赚了", "发了", "在", "去", "给", "买", "花",
    )

    private val LEADING_QUANTITY_REGEX = Regex(
        """^\d+(?:\.\d+)?\s*(?:个人|杯|斤|两|箱|份|个|瓶|碗|袋|件|盒|张|套|支|根|条|双|台|本|包|串|只|颗|粒|片|罐|桶|听|把)\s*""",
    )

    private val REFERENCE_DATE_FOR_FILTER: LocalDate = LocalDate.of(2026, 1, 1)

    /**
     * Normalizes raw merchant names, notes, or rule patterns into a canonical lowercase form.
     */
    fun normalize(raw: String): String {
        if (raw.isBlank()) return ""
        val halfWidth = toHalfWidthLowercase(raw)
        val sb = StringBuilder(halfWidth.length)
        var lastWasSpace = true
        for (i in halfWidth.indices) {
            val ch = halfWidth[i]
            val keep = isKeptChar(halfWidth, i, ch)
            if (keep) {
                sb.append(if (ch in DASH_CHARS) '-' else ch)
                lastWasSpace = false
            } else if (!lastWasSpace) {
                sb.append(' ')
                lastWasSpace = true
            }
        }
        return sb.toString().trim()
    }

    /**
     * Returns true when a normalized pattern is safe and meaningful for matching.
     * Filters out empty strings, overly short (<2) or overly long (>64) strings,
     * and pure numeric/punctuation literals (while allowing whitelisted brands like `7-11`).
     */
    fun isValidPattern(normalized: String): Boolean {
        val validLength = normalized.length in MIN_PATTERN_LENGTH..MAX_PATTERN_LENGTH
        val hasSubstance = if (!validLength) {
            false
        } else if (normalized in KNOWN_NUMERIC_BRANDS) {
            true
        } else {
            val nonSpace = normalized.filterNot(Char::isWhitespace)
            nonSpace.length >= MIN_PATTERN_LENGTH && nonSpace.any(Char::isLetter)
        }
        return hasSubstance
    }

    /**
     * Returns true when a normalized pattern is clean enough to be persisted as a learned rule.
     * In addition to [isValidPattern], rejects stopwords, pure account tokens, and pure
     * date/time/amount/card-number expressions.
     */
    fun isLearnablePattern(
        normalized: String,
        matchType: CorrectionMatchType,
    ): Boolean {
        if (!isValidPattern(normalized)) return false
        if (matchType == CorrectionMatchType.KEYWORD && normalized.length > MAX_AUTO_KEYWORD_LENGTH) {
            return false
        }
        if (normalized in KNOWN_NUMERIC_BRANDS) return true
        val blocked = normalized in STOPWORDS ||
            ChatClassifier.isPureAccountToken(normalized) ||
            isPureNonSemanticExpression(normalized)
        return !blocked
    }

    /**
     * Checks whether [normalizedText] contains [normalizedPattern] with ASCII word/digit
     * boundary protection so short ASCII tokens (e.g. `ktv`, `bus`, `7-11`) never falsely
     * match inside unrelated ASCII words or numbers.
     */
    fun containsPattern(normalizedText: String, normalizedPattern: String): Boolean {
        if (normalizedText.isEmpty() || normalizedPattern.isEmpty()) return false
        var searchFrom = 0
        while (searchFrom <= normalizedText.length - normalizedPattern.length) {
            val idx = normalizedText.indexOf(normalizedPattern, startIndex = searchFrom)
            if (idx < 0) return false
            if (hasCleanBoundary(normalizedText, normalizedPattern, idx)) {
                return true
            }
            searchFrom = idx + 1
        }
        return false
    }

    /**
     * Extracts up to 1 high-signal keyword from [note] (falling back to stripped [rawText])
     * when no valid merchant is available during user correction learning.
     */
    fun extractHighSignalKeywords(note: String?, rawText: String?): List<String> {
        val source = note?.takeIf { it.isNotBlank() } ?: rawText?.takeIf { it.isNotBlank() } ?: return emptyList()
        val directNormalized = normalize(source)
        val picked = if (directNormalized in KNOWN_NUMERIC_BRANDS) {
            directNormalized
        } else {
            val normalizedPhrase = normalize(stripMetadataAndFillers(source))
            if (isLearnablePattern(normalizedPhrase, CorrectionMatchType.KEYWORD)) {
                normalizedPhrase
            } else {
                normalizedPhrase
                    .split(' ')
                    .filter { isLearnablePattern(it, CorrectionMatchType.KEYWORD) }
                    .maxByOrNull { it.length }
                    ?: directNormalized.takeIf { isLearnablePattern(it, CorrectionMatchType.KEYWORD) }
            }
        }
        return listOfNotNull(picked)
    }

    private fun toHalfWidthLowercase(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when {
                ch == '℃' -> sb.append("度c")
                ch == '°' -> sb.append('度')
                ch in '\uFF01'..'\uFF5E' -> sb.append((ch.code - 0xFEE0).toChar())
                ch == '\u3000' || ch == '\u00A0' -> sb.append(' ')
                else -> sb.append(ch)
            }
        }
        return sb.toString().lowercase(Locale.ROOT)
    }

    private fun isKeptChar(text: String, index: Int, ch: Char): Boolean = when {
        ch.isLetterOrDigit() -> true
        ch in DASH_CHARS -> {
            val prevOk = index > 0 && (text[index - 1] in 'a'..'z' || text[index - 1] in '0'..'9')
            val nextOk = index + 1 < text.length && (text[index + 1] in 'a'..'z' || text[index + 1] in '0'..'9')
            prevOk && nextOk
        }
        else -> false
    }

    private fun hasCleanBoundary(text: String, pattern: String, startIndex: Int): Boolean {
        val endExclusive = startIndex + pattern.length
        val firstChar = pattern.first()
        val lastChar = pattern.last()

        val beforeOk = when {
            startIndex == 0 -> true
            firstChar in 'a'..'z' -> text[startIndex - 1] !in 'a'..'z'
            firstChar in '0'..'9' -> text[startIndex - 1] !in '0'..'9'
            else -> true
        }
        val afterOk = when {
            endExclusive == text.length -> true
            lastChar in 'a'..'z' -> text[endExclusive] !in 'a'..'z'
            lastChar in '0'..'9' -> text[endExclusive] !in '0'..'9'
            else -> true
        }
        return beforeOk && afterOk
    }

    private fun isPureNonSemanticExpression(normalized: String): Boolean {
        val tokens = normalized.split(' ').filter { it.isNotEmpty() }
        return tokens.isEmpty() || tokens.all(::isWholeTokenNonSemantic)
    }

    private fun isWholeTokenNonSemantic(token: String): Boolean {
        if (token in KNOWN_NUMERIC_BRANDS) return false
        val basicNonSemantic = token in STOPWORDS ||
            ChatClassifier.isPureAccountToken(token) ||
            !token.any(Char::isLetter)
        if (basicNonSemantic) return true

        val dates = ChatDateParser.findDateMatches(token, REFERENCE_DATE_FOR_FILTER)
        val nonAmounts = ChatDateParser.findNonAmountSpans(token, dates)
        val amounts = ChatAmountParser.findAmountCandidates(token, nonAmounts)
        val fullRange = 0..token.lastIndex

        val coveredByNonAmount = nonAmounts.any {
            it.kind != NonAmountKind.BRAND_LITERAL && it.range == fullRange
        }
        val coveredByAmount = amounts.any { it.range == fullRange }
        return coveredByNonAmount || coveredByAmount
    }

    private fun stripMetadataAndFillers(text: String): String {
        val dates = ChatDateParser.findDateMatches(text, REFERENCE_DATE_FOR_FILTER)
        val nonAmounts = ChatDateParser.findNonAmountSpans(text, dates)
        val amounts = ChatAmountParser.findAmountCandidates(text, nonAmounts)

        val toRemove = mutableListOf<IntRange>()
        for (span in nonAmounts) {
            if (span.kind != NonAmountKind.BRAND_LITERAL) {
                toRemove.add(span.range)
            }
        }
        for (amount in amounts) {
            toRemove.add(amount.range)
        }

        var working = removeRanges(text, toRemove)
        repeat(4) {
            val account = ChatClassifier.detectAccount(working)
            if (account != null) {
                working = removeRanges(working, listOf(account.stripRange)).trim()
            }
        }
        working = LEADING_QUANTITY_REGEX.replaceFirst(working.trim(), "").trim()
        for (filler in LEADING_FILLERS) {
            if (working.startsWith(filler) && working.length > filler.length) {
                val remainder = working.substring(filler.length).trim()
                if (remainder.length >= MIN_PATTERN_LENGTH) {
                    working = remainder
                    break
                }
            }
        }
        return working.trim()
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
            sb.append(if (removed[i]) ' ' else text[i])
        }
        return sb.toString()
    }
}

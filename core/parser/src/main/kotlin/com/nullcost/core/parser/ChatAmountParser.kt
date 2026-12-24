package com.nullcost.core.parser

import com.nullcost.core.model.Money

internal data class AmountCandidate(
    val range: IntRange,
    val amount: Money?,
    val rawText: String,
    val hasExplicitUnit: Boolean,
) {
    val isValid: Boolean
        get() = amount != null && amount.cents > 0L
}

internal object ChatAmountParser {
    private const val CENTS_PER_YUAN: Long = 100L
    private const val CENTS_PER_JIAO: Long = 10L

    private const val YUAN_UNIT = """(?:块钱?|元(?!旦|宵|素|件)|圆)"""
    private const val JIAO_UNIT = """[毛角](?![衣巾笔病豆肚发球度落色逐])钱?"""
    private const val FEN_UNIT = """分(?![钟享析期数类配散离辨])钱?"""

    private val COLLOQUIAL_YUAN_REGEX = Regex(
        """(?<![\d.,])(?:([+-])\s*)?(?:(?:[¥￥]|CNY|RMB)\s*)?(?:([+-])\s*)?""" +
            """(\d+(?:,\d{3})*)$YUAN_UNIT""" +
            """(?:(?:零?(\d)$FEN_UNIT)|(?:(\d)$JIAO_UNIT(?:(\d)(?:$FEN_UNIT)?)?)|(\d{2})(?!\d)|(\d)(?!\d))?""",
        RegexOption.IGNORE_CASE,
    )

    private val COLLOQUIAL_JIAO_REGEX = Regex(
        """(?<![\d.,])(?:([+-])\s*)?(\d+)$JIAO_UNIT(?:(\d)(?:$FEN_UNIT)?)?""",
    )

    private val COLLOQUIAL_FEN_REGEX = Regex(
        """(?<![\d.,])(?:([+-])\s*)?(\d+)$FEN_UNIT""",
    )

    private val DECIMAL_AMOUNT_REGEX = Regex(
        """(?<![\d.,])(?:([+-])\s*)?(?:([¥￥]|CNY|RMB)\s*)?(?:([+-])\s*)?""" +
            """(\d+(?:,\d{3})*(?:\.\d+)*)(?:\s*($YUAN_UNIT))?""",
        RegexOption.IGNORE_CASE,
    )

    fun findAmountCandidates(
        text: String,
        maskedSpans: List<NonAmountSpan>,
    ): List<AmountCandidate> {
        val maskedText = maskSpansWithPlaceholder(text, maskedSpans)
        val candidates = mutableListOf<AmountCandidate>()
        collectColloquialYuan(text, maskedText, candidates)
        collectColloquialJiao(text, maskedText, candidates)
        collectColloquialFen(text, maskedText, candidates)
        collectDecimalAmounts(text, maskedText, candidates)
        return candidates.sortedBy { it.range.first }
    }

    private fun maskSpansWithPlaceholder(text: String, maskedSpans: List<NonAmountSpan>): String {
        if (maskedSpans.isEmpty()) return text
        val chars = text.toCharArray()
        for (span in maskedSpans) {
            for (i in span.range) {
                if (i in chars.indices) chars[i] = '\u0000'
            }
        }
        return String(chars)
    }

    private fun collectColloquialYuan(
        originalText: String,
        maskedText: String,
        sink: MutableList<AmountCandidate>,
    ) {
        for (match in COLLOQUIAL_YUAN_REGEX.findAll(maskedText)) {
            if (isOverlappingExisting(match.range, sink)) continue
            val isNegative = match.groupValues[1] == "-" || match.groupValues[2] == "-"
            val hasBothSigns = match.groupValues[1].isNotEmpty() && match.groupValues[2].isNotEmpty()
            val amount = if (isNegative || hasBothSigns) {
                null
            } else {
                parseColloquialYuanParts(
                    yuanText = match.groupValues[3],
                    directFenText = match.groupValues[4],
                    jiaoText = match.groupValues[5],
                    jiaoFenText = match.groupValues[6],
                    twoDigitFenText = match.groupValues[7],
                    singleJiaoText = match.groupValues[8],
                )
            }
            sink.add(
                AmountCandidate(
                    range = match.range,
                    amount = amount,
                    rawText = originalText.substring(match.range),
                    hasExplicitUnit = true,
                ),
            )
        }
    }

    private fun collectColloquialJiao(
        originalText: String,
        maskedText: String,
        sink: MutableList<AmountCandidate>,
    ) {
        for (match in COLLOQUIAL_JIAO_REGEX.findAll(maskedText)) {
            if (isOverlappingExisting(match.range, sink)) continue
            val isNegative = match.groupValues[1] == "-"
            val amount = if (isNegative) {
                null
            } else {
                parseJiaoAndFen(match.groupValues[2], match.groupValues[3])
            }
            sink.add(
                AmountCandidate(
                    range = match.range,
                    amount = amount,
                    rawText = originalText.substring(match.range),
                    hasExplicitUnit = true,
                ),
            )
        }
    }

    private fun collectColloquialFen(
        originalText: String,
        maskedText: String,
        sink: MutableList<AmountCandidate>,
    ) {
        for (match in COLLOQUIAL_FEN_REGEX.findAll(maskedText)) {
            if (isOverlappingExisting(match.range, sink)) continue
            val isNegative = match.groupValues[1] == "-"
            val fen = if (isNegative) null else match.groupValues[2].toLongOrNull()
            val amount = fen?.takeIf { it > 0L }?.let(Money::ofCents)
            sink.add(
                AmountCandidate(
                    range = match.range,
                    amount = amount,
                    rawText = originalText.substring(match.range),
                    hasExplicitUnit = true,
                ),
            )
        }
    }

    private fun collectDecimalAmounts(
        originalText: String,
        maskedText: String,
        sink: MutableList<AmountCandidate>,
    ) {
        for (match in DECIMAL_AMOUNT_REGEX.findAll(maskedText)) {
            if (isOverlappingExisting(match.range, sink)) continue
            val signBefore = match.groupValues[1]
            val currencyPrefix = match.groupValues[2]
            val signAfter = match.groupValues[3]
            val numberBody = match.groupValues[4]
            val unitSuffix = match.groupValues[5]
            val isNegative = signBefore == "-" || signAfter == "-"
            val hasBothSigns = signBefore.isNotEmpty() && signAfter.isNotEmpty()
            val parsed = if (isNegative || hasBothSigns) {
                null
            } else {
                Money.parseYuan(numberBody)?.takeIf { it.cents > 0L }
            }
            val explicitUnit = currencyPrefix.isNotEmpty() ||
                unitSuffix.isNotEmpty() ||
                numberBody.contains('.')
            sink.add(
                AmountCandidate(
                    range = match.range,
                    amount = parsed,
                    rawText = originalText.substring(match.range),
                    hasExplicitUnit = explicitUnit,
                ),
            )
        }
    }

    private fun parseColloquialYuanParts(
        yuanText: String,
        directFenText: String,
        jiaoText: String,
        jiaoFenText: String,
        twoDigitFenText: String,
        singleJiaoText: String,
    ): Money? {
        val yuan = yuanText.replace(",", "").toLongOrNull()
        val extraCents = computeExtraCents(
            directFenText = directFenText,
            jiaoText = jiaoText,
            jiaoFenText = jiaoFenText,
            twoDigitFenText = twoDigitFenText,
            singleJiaoText = singleJiaoText,
        )
        return if (yuan == null || extraCents == null) {
            null
        } else {
            runCatching {
                val totalCents = Math.addExact(Math.multiplyExact(yuan, CENTS_PER_YUAN), extraCents)
                if (totalCents > 0L) Money.ofCents(totalCents) else null
            }.getOrNull()
        }
    }

    private fun computeExtraCents(
        directFenText: String,
        jiaoText: String,
        jiaoFenText: String,
        twoDigitFenText: String,
        singleJiaoText: String,
    ): Long? = when {
        directFenText.isNotEmpty() -> directFenText.toLongOrNull()
        twoDigitFenText.isNotEmpty() -> twoDigitFenText.toLongOrNull()
        singleJiaoText.isNotEmpty() -> singleJiaoText.toLongOrNull()?.times(CENTS_PER_JIAO)
        jiaoText.isNotEmpty() -> {
            val jiao = jiaoText.toLongOrNull()
            val fen = if (jiaoFenText.isNotEmpty()) jiaoFenText.toLongOrNull() else 0L
            if (jiao != null && fen != null) jiao * CENTS_PER_JIAO + fen else null
        }
        else -> 0L
    }

    private fun parseJiaoAndFen(jiaoText: String, fenText: String): Money? {
        val jiao = jiaoText.toLongOrNull()
        val fen = if (fenText.isNotEmpty()) fenText.toLongOrNull() else 0L
        return if (jiao == null || fen == null) {
            null
        } else {
            runCatching {
                val totalCents = Math.addExact(Math.multiplyExact(jiao, CENTS_PER_JIAO), fen)
                if (totalCents > 0L) Money.ofCents(totalCents) else null
            }.getOrNull()
        }
    }

    private fun isOverlappingExisting(
        range: IntRange,
        existing: List<AmountCandidate>,
    ): Boolean = existing.any { ChatDateParser.rangesOverlap(it.range, range) }
}

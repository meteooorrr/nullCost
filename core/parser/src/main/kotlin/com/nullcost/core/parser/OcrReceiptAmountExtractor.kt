package com.nullcost.core.parser

import com.nullcost.core.model.Money

internal data class ExtractedOcrAmount(
    val amount: Money,
    val explicitSign: Int,
    val lineIndex: Int,
    val hasStrongMoneySyntax: Boolean,
    val isFromLabeledMainField: Boolean,
)

/**
 * Pure-JVM integer-cent amount extractor for WeChat Pay / Alipay OCR screenshot lines.
 * Handles split currency-symbol lines, +/- signs, comma grouping, and OCR spacing noise while
 * ignoring order IDs, card last-4 digits, timestamps, discounts, and balance lines.
 */
internal object OcrReceiptAmountExtractor {
    private const val MAX_HERO_LINE_INDEX: Int = 12
    private const val MAX_UNLABELED_AMOUNT_CENTS: Long = 100_000_000L

    private val MAIN_AMOUNT_LABELS = listOf(
        "实付金额",
        "实付款",
        "实际支付",
        "实付",
        "支付金额",
        "付款金额",
        "交易金额",
        "退款金额",
        "收款金额",
        "转账金额",
        "应付金额",
    )

    private val NOISE_LINE_KEYWORDS = listOf(
        "交易单号",
        "商户单号",
        "商家订单号",
        "订单号",
        "流水号",
        "账单号",
        "转账单号",
        "退款单号",
        "条码",
        "支付时间",
        "付款时间",
        "创建时间",
        "账单时间",
        "交易时间",
        "退款时间",
        "收款时间",
        "到账时间",
        "支付方式",
        "付款方式",
        "收款方式",
        "退款方式",
        "退款去向",
        "退回至",
        "尾号",
        "优惠",
        "立减",
        "红包",
        "满减",
        "代金券",
        "抵扣",
        "折扣",
        "原价",
        "订单金额",
        "商品总价",
        "账户余额",
        "零钱余额",
        "余额",
        "可用额度",
        "剩余额度",
        "积分",
        "手续费",
        "服务费",
        "免密",
        "手机号",
        "客服电话",
    )

    private val CURRENCY_ONLY_REGEX = Regex("""^([+-])?\s*([¥￥]|RMB|CNY)\s*([+-])?$""", RegexOption.IGNORE_CASE)
    private val SIGN_ONLY_REGEX = Regex("""^[+-]$""")
    private val PURE_NUMBER_REGEX = Regex("""^([+-])?\s*(\d{1,3}(?:,\d{3})+|\d+)(?:\s*\.\s*(\d{1,2}))?$""")
    private val STANDALONE_AMOUNT_REGEX = Regex(
        """^([+-])?\s*([¥￥]|RMB|CNY)?\s*([+-])?\s*(\d{1,3}(?:,\d{3})+|\d+)(?:\s*\.\s*(\d{1,2}))?\s*元?$""",
        RegexOption.IGNORE_CASE,
    )
    private val INLINE_CURRENCY_AMOUNT_REGEX = Regex(
        """([+-])?\s*(?:[¥￥]|RMB|CNY)\s*([+-])?\s*(\d{1,3}(?:,\d{3})+|\d+)(?:\s*\.\s*(\d{1,2}))?""",
        RegexOption.IGNORE_CASE,
    )
    private val INLINE_DECIMAL_AMOUNT_REGEX = Regex(
        """(?<![\d.])([+-])?\s*(\d{1,3}(?:,\d{3})+|\d+)\.(\d{2})(?!\d)""",
    )
    private val DATE_OR_TIME_REGEX = Regex(
        """\d{4}[-/年]\d{1,2}[-/月]\d{1,2}|\b\d{1,2}:\d{2}(?::\d{2})?\b""",
    )
    private val LONG_DIGIT_ID_REGEX = Regex("""\d{8,}""")
    private val CARD_LAST_FOUR_REGEX = Regex("""[（(]\d{4}[)）]""")

    private data class AmountCandidate(
        val extracted: ExtractedOcrAmount,
        val score: Int,
    )

    fun extract(lines: List<String>): ExtractedOcrAmount? {
        if (lines.isEmpty()) return null
        val candidates = mutableListOf<AmountCandidate>()

        for (index in lines.indices) {
            val line = lines[index]
            findLabeledMainCandidate(lines, index)?.let(candidates::add)
            val blockedByNoise = isNoiseAmountLine(line) ||
                isPrecededByValuelessNoiseLabel(lines, index, CURRENCY_ONLY_REGEX, SIGN_ONLY_REGEX, MAIN_AMOUNT_LABELS)
            if (!blockedByNoise) {
                findSplitLineCandidate(lines, index)?.let(candidates::add)
                findStandaloneCandidate(line, index)?.let(candidates::add)
                findInlineCurrencyCandidate(line, index)?.let(candidates::add)
            }
        }

        return candidates
            .sortedWith(
                compareByDescending<AmountCandidate> { it.score }
                    .thenBy { it.extracted.lineIndex },
            )
            .firstOrNull()
            ?.extracted
    }

    fun isStandaloneAmountLike(line: String): Boolean {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return false
        if (CURRENCY_ONLY_REGEX.matches(trimmed) || SIGN_ONLY_REGEX.matches(trimmed)) return true
        val match = STANDALONE_AMOUNT_REGEX.matchEntire(trimmed) ?: return false
        val hasCurrency = match.groupValues[2].isNotEmpty() || trimmed.endsWith("元")
        val hasSign = match.groupValues[1].isNotEmpty() || match.groupValues[3].isNotEmpty()
        return hasCurrency || hasSign || match.groupValues[5].isNotEmpty()
    }

    private fun findLabeledMainCandidate(lines: List<String>, index: Int): AmountCandidate? {
        val line = lines[index]
        val matchedLabel = MAIN_AMOUNT_LABELS.firstOrNull { line.startsWith(it) } ?: return null
        val remainder = line.substring(matchedLabel.length).trimStart(' ', ':', '：')
        val direct = parseFirstAmountInFragment(remainder, index, isLabeledMain = true)
        if (direct != null) {
            return AmountCandidate(extracted = direct, score = 160)
        }
        val nextLine = lines.getOrNull(index + 1) ?: return null
        return parseFirstAmountInFragment(nextLine, index + 1, isLabeledMain = true)
            ?.let { AmountCandidate(extracted = it, score = 150) }
    }

    private fun findSplitLineCandidate(lines: List<String>, index: Int): AmountCandidate? {
        val line = lines[index]
        val nextLine = lines.getOrNull(index + 1) ?: return null
        val currencyMatch = CURRENCY_ONLY_REGEX.matchEntire(line)
        val signOnly = SIGN_ONLY_REGEX.matches(line)
        val numMatch = if (currencyMatch != null || signOnly) PURE_NUMBER_REGEX.matchEntire(nextLine) else null
        val fracPart = numMatch?.groupValues?.get(3).orEmpty()
        val parsed = if (numMatch != null && !(signOnly && fracPart.isEmpty())) {
            parsePositiveMoney(numMatch.groupValues[2], fracPart)
        } else {
            null
        }
        if (parsed == null) return null

        val signToken = resolveSplitSignToken(currencyMatch, signOnly, line, numMatch!!.groupValues[1])
        val topBonus = if (index <= MAX_HERO_LINE_INDEX) 20 else 0
        val decimalBonus = if (fracPart.length == 2) 12 else 0
        return AmountCandidate(
            extracted = ExtractedOcrAmount(
                amount = parsed,
                explicitSign = signFromToken(signToken),
                lineIndex = index,
                hasStrongMoneySyntax = true,
                isFromLabeledMainField = false,
            ),
            score = 92 + topBonus + decimalBonus,
        )
    }

    private fun findStandaloneCandidate(line: String, index: Int): AmountCandidate? {
        val isBlockedLine = DATE_OR_TIME_REGEX.containsMatchIn(line) || LONG_DIGIT_ID_REGEX.containsMatchIn(line)
        val match = if (isBlockedLine) null else STANDALONE_AMOUNT_REGEX.matchEntire(line)
        val parsed = match?.let { parseStandaloneMatch(line, it, index) } ?: return null
        return parsed
    }

    private fun parseStandaloneMatch(line: String, match: MatchResult, index: Int): AmountCandidate? {
        val sign1 = match.groupValues[1]
        val sign2 = match.groupValues[3]
        val hasCurrency = match.groupValues[2].isNotEmpty() || line.endsWith("元")
        val hasSign = sign1.isNotEmpty() || sign2.isNotEmpty()
        val fracPart = match.groupValues[5]
        val invalidSyntax = (sign1.isNotEmpty() && sign2.isNotEmpty()) ||
            (!hasCurrency && !hasSign && fracPart.length != 2)
        if (invalidSyntax) return null

        val parsed = parsePositiveMoney(match.groupValues[4], fracPart)
        if (parsed == null || (!hasCurrency && parsed.cents > MAX_UNLABELED_AMOUNT_CENTS)) return null

        val score = computeStandaloneScore(
            index = index,
            hasCurrency = hasCurrency,
            hasSign = hasSign,
            hasTwoDecimals = fracPart.length == 2,
            hasDecimal = fracPart.isNotEmpty(),
        )
        return AmountCandidate(
            extracted = ExtractedOcrAmount(
                amount = parsed,
                explicitSign = signFromToken(sign1.ifEmpty { sign2 }),
                lineIndex = index,
                hasStrongMoneySyntax = hasCurrency || hasSign,
                isFromLabeledMainField = false,
            ),
            score = score,
        )
    }

    private fun findInlineCurrencyCandidate(line: String, index: Int): AmountCandidate? {
        val blocked = DATE_OR_TIME_REGEX.containsMatchIn(line) || CARD_LAST_FOUR_REGEX.containsMatchIn(line)
        val match = if (blocked) null else INLINE_CURRENCY_AMOUNT_REGEX.find(line)
        if (match == null) return null

        val sign1 = match.groupValues[1]
        val sign2 = match.groupValues[2]
        if (sign1.isNotEmpty() && sign2.isNotEmpty()) return null

        val parsed = parsePositiveMoney(match.groupValues[3], match.groupValues[4]) ?: return null
        val topBonus = if (index <= MAX_HERO_LINE_INDEX) 12 else 0
        return AmountCandidate(
            extracted = ExtractedOcrAmount(
                amount = parsed,
                explicitSign = signFromToken(sign1.ifEmpty { sign2 }),
                lineIndex = index,
                hasStrongMoneySyntax = true,
                isFromLabeledMainField = false,
            ),
            score = 68 + topBonus,
        )
    }

    private fun parseFirstAmountInFragment(
        fragment: String,
        lineIndex: Int,
        isLabeledMain: Boolean,
    ): ExtractedOcrAmount? {
        val trimmed = fragment.trim()
        if (trimmed.isEmpty()) return null
        return parseCurrencyFragment(trimmed, lineIndex, isLabeledMain)
            ?: parseDecimalFragment(trimmed, lineIndex, isLabeledMain)
            ?: parsePureNumberFragment(trimmed, lineIndex, isLabeledMain)
    }

    private fun parseCurrencyFragment(
        trimmed: String,
        lineIndex: Int,
        isLabeledMain: Boolean,
    ): ExtractedOcrAmount? {
        val match = INLINE_CURRENCY_AMOUNT_REGEX.find(trimmed) ?: return null
        val parsed = parsePositiveMoney(match.groupValues[3], match.groupValues[4]) ?: return null
        val sign = match.groupValues[1].ifEmpty { match.groupValues[2] }
        return ExtractedOcrAmount(
            amount = parsed,
            explicitSign = signFromToken(sign),
            lineIndex = lineIndex,
            hasStrongMoneySyntax = true,
            isFromLabeledMainField = isLabeledMain,
        )
    }

    private fun parseDecimalFragment(
        trimmed: String,
        lineIndex: Int,
        isLabeledMain: Boolean,
    ): ExtractedOcrAmount? {
        val match = INLINE_DECIMAL_AMOUNT_REGEX.find(trimmed) ?: return null
        val parsed = parsePositiveMoney(match.groupValues[2], match.groupValues[3]) ?: return null
        return ExtractedOcrAmount(
            amount = parsed,
            explicitSign = signFromToken(match.groupValues[1]),
            lineIndex = lineIndex,
            hasStrongMoneySyntax = true,
            isFromLabeledMainField = isLabeledMain,
        )
    }

    private fun parsePureNumberFragment(
        trimmed: String,
        lineIndex: Int,
        isLabeledMain: Boolean,
    ): ExtractedOcrAmount? {
        val match = PURE_NUMBER_REGEX.matchEntire(trimmed) ?: return null
        val parsed = parsePositiveMoney(match.groupValues[2], match.groupValues[3]) ?: return null
        return ExtractedOcrAmount(
            amount = parsed,
            explicitSign = signFromToken(match.groupValues[1]),
            lineIndex = lineIndex,
            hasStrongMoneySyntax = true,
            isFromLabeledMainField = isLabeledMain,
        )
    }

    private fun resolveSplitSignToken(
        currencyMatch: MatchResult?,
        signOnly: Boolean,
        line: String,
        nextSign: String,
    ): String? = listOfNotNull(
        currencyMatch?.groupValues?.get(1)?.takeIf { it.isNotEmpty() },
        currencyMatch?.groupValues?.get(3)?.takeIf { it.isNotEmpty() },
        line.takeIf { signOnly },
        nextSign.takeIf { it.isNotEmpty() },
    ).firstOrNull()

    fun isNoiseAmountLine(line: String): Boolean {
        if (MAIN_AMOUNT_LABELS.any { line.startsWith(it) }) return false
        return NOISE_LINE_KEYWORDS.any { line.contains(it) } ||
            line.contains("%") ||
            line.contains("％")
    }
}

private val VALUELESS_NOISE_LABELS: Set<String> = setOf(
    "优惠金额",
    "立减优惠",
    "原价",
    "订单金额",
    "商品总价",
    "账户余额",
    "零钱余额",
    "可用额度",
    "剩余额度",
    "优惠",
    "立减",
    "红包",
    "满减",
    "代金券",
    "抵扣",
    "折扣",
    "余额",
    "积分",
    "手续费",
    "服务费",
)

private fun isPrecededByValuelessNoiseLabel(
    lines: List<String>,
    index: Int,
    currencyOnlyRegex: Regex,
    signOnlyRegex: Regex,
    mainAmountLabels: List<String>,
): Boolean {
    val prev = lines.getOrNull(index - 1) ?: return false
    if (isValuelessNoiseLabelLine(prev, mainAmountLabels)) return true
    val prevIsSplitPrefix = currencyOnlyRegex.matches(prev) || signOnlyRegex.matches(prev)
    val prevPrev = lines.getOrNull(index - 2)
    return prevIsSplitPrefix && prevPrev != null && isValuelessNoiseLabelLine(prevPrev, mainAmountLabels)
}

private fun isValuelessNoiseLabelLine(line: String, mainAmountLabels: List<String>): Boolean {
    val stripped = line.trim().trimEnd(':', '：').trim()
    if (stripped.isEmpty() || stripped.any(Char::isDigit)) return false
    if (mainAmountLabels.any { stripped.startsWith(it) }) return false
    return stripped in VALUELESS_NOISE_LABELS
}

private fun parsePositiveMoney(intPart: String, fracPart: String): Money? {
    val canonical = if (fracPart.isEmpty()) intPart else "$intPart.$fracPart"
    return Money.parseYuan(canonical)?.takeIf { it.isPositive }
}

private fun computeStandaloneScore(
    index: Int,
    hasCurrency: Boolean,
    hasSign: Boolean,
    hasTwoDecimals: Boolean,
    hasDecimal: Boolean,
): Int {
    var score = 50
    if (hasCurrency) score += 26
    if (hasSign) score += 24
    if (hasTwoDecimals) {
        score += 14
    } else if (hasDecimal) {
        score += 6
    }
    if (index <= 12) score += 16
    return score
}

private fun signFromToken(token: String?): Int = when (token) {
    "-" -> -1
    "+" -> 1
    else -> 0
}

package com.nullcost.core.parser

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle

/**
 * Pure-JVM structured field extractor for WeChat Pay / Alipay OCR screenshot lines:
 * line normalization, key-value extraction (same-line & two-line split), merchant/product,
 * timestamp parsing, and payment method lookup.
 */
internal object OcrReceiptFieldExtractor {
    private val KNOWN_LABELS: List<String> = listOf(
        "当前状态",
        "交易状态",
        "支付状态",
        "付款状态",
        "支付时间",
        "付款时间",
        "创建时间",
        "账单时间",
        "交易时间",
        "退款时间",
        "收款时间",
        "到账时间",
        "转账时间",
        "商户全称",
        "商户名称",
        "商户简称",
        "商家名称",
        "收款方全称",
        "收款方",
        "收款人",
        "交易对方",
        "交易对象",
        "对方账户",
        "付款方",
        "付款给",
        "商品说明",
        "商品名称",
        "消费说明",
        "转账说明",
        "商品",
        "支付方式",
        "付款方式",
        "收款方式",
        "退款方式",
        "退款去向",
        "退回至",
        "入账方式",
        "收单机构",
        "交易单号",
        "商户单号",
        "商家订单号",
        "订单号",
        "流水号",
        "账单分类",
        "分类",
        "标签和备注",
        "备注",
        "实付金额",
        "实付款",
        "支付金额",
        "付款金额",
        "交易金额",
        "退款金额",
        "收款金额",
        "转账金额",
        "优惠金额",
        "立减优惠",
        "账户余额",
    ).sortedByDescending { it.length }

    private val UI_CHROME_EXACT: Set<String> = setOf(
        "微信支付",
        "支付宝",
        "账单详情",
        "交易详情",
        "支付成功",
        "付款成功",
        "收款成功",
        "退款成功",
        "交易成功",
        "转账成功",
        "支付完成",
        "付款完成",
        "完成",
        "确定",
        "返回",
        "关闭",
        "更多",
        "更多服务",
        "账单服务",
        "全部账单",
        "常见问题",
        "对订单有疑惑",
        "对此订单有疑问",
        "查看往来记录",
        "定位到聊天位置",
        "电子凭证",
        "申请电子回单",
        "标签和备注",
        "商家服务",
        "立即评价",
        "去看看",
        "联系商家",
        "投诉",
        "账单",
        "详情",
    )

    private val LABEL_DELIMITERS: Set<Char> = setOf(' ', ':', '：', '\t')

    private val STATUS_BAR_NOISE_REGEX = Regex(
        """^(?:\d{1,2}:\d{2}|[45]G|LTE|Wi-?Fi|HD|\d{1,3}[%％]|中国移动|中国联通|中国电信|[<>×✕…•·]+)$""",
        RegexOption.IGNORE_CASE,
    )

    private val STANDALONE_PAYMENT_METHODS = listOf(
        "零钱通",
        "微信零钱",
        "零钱",
        "花呗",
        "余额宝",
        "账户余额",
        "支付宝余额",
        "信用卡",
        "储蓄卡",
        "借记卡",
        "贷记卡",
        "分付",
    )

    private val FULL_DATETIME_REGEX = Regex(
        """(\d{4}[-/年]\d{1,2}[-/月]\d{1,2}日?\s+\d{1,2}:\d{2}(?::\d{2})?)""",
    )
    private val MONTH_DAY_DATETIME_REGEX = Regex(
        """(?<!\d)(\d{1,2})[-/月](\d{1,2})日?\s+(\d{1,2}):(\d{2})(?::(\d{2}))?""",
    )

    fun normalizeLines(rawText: String): List<String> = rawText
        .replace('\u3000', ' ')
        .replace('\u00A0', ' ')
        .replace('－', '-')
        .replace('＋', '+')
        .replace('—', '-')
        .lines()
        .map { it.trim().replace(Regex("""\s+"""), " ") }
        .filter { it.isNotEmpty() && !STATUS_BAR_NOISE_REGEX.matches(it) }

    fun extractKeyValues(lines: List<String>): Map<String, String> {
        val fields = LinkedHashMap<String, String>()
        var index = 0
        while (index < lines.size) {
            index += recordKeyValueAt(lines, index, fields)
        }
        return fields
    }

    fun findLeadingLabel(line: String): String? = KNOWN_LABELS.firstOrNull { label ->
        line.startsWith(label) &&
            (line.length == label.length || line[label.length] in LABEL_DELIMITERS)
    }

    fun firstFieldValue(fields: Map<String, String>, vararg keys: String): String? =
        keys.firstNotNullOfOrNull { key -> fields[key]?.trim()?.takeIf { it.isNotEmpty() } }

    fun extractProductDescription(fields: Map<String, String>): String? =
        firstFieldValue(fields, "商品说明", "商品名称", "商品", "消费说明", "转账说明", "备注")
            ?.takeIf { it != "/" && it != "-" }

    fun extractMerchant(
        lines: List<String>,
        fields: Map<String, String>,
        amountLineIndex: Int,
        productDescription: String?,
    ): String? {
        val explicitShort = firstFieldValue(
            fields,
            "收款方",
            "商户名称",
            "商户简称",
            "商家名称",
            "交易对方",
            "交易对象",
            "收款人",
            "付款方",
            "付款给",
        )?.takeIf(::isUsableMerchant)

        val heroLine = if (explicitShort == null) findHeroMerchantLine(lines, amountLineIndex) else null
        val explicitFull = if (explicitShort == null && heroLine == null) {
            firstFieldValue(fields, "商户全称", "收款方全称", "对方账户")?.takeIf(::isUsableMerchant)
        } else {
            null
        }
        val candidate = explicitShort ?: heroLine ?: explicitFull ?: productDescription?.takeIf(::isUsableMerchant)
        return candidate?.let(::cleanMerchantPrefix)
    }

    fun extractDateTime(
        lines: List<String>,
        fields: Map<String, String>,
        referenceDate: LocalDate,
    ): LocalDateTime? {
        val timeFieldValue = firstFieldValue(
            fields,
            "支付时间",
            "付款时间",
            "创建时间",
            "账单时间",
            "交易时间",
            "退款时间",
            "收款时间",
            "到账时间",
            "转账时间",
        )
        val fromField = timeFieldValue?.let { parseDateTimeFragment(it, referenceDate) }
        return fromField ?: lines.firstNotNullOfOrNull { parseDateTimeFragment(it, referenceDate) }
    }

    fun extractPaymentMethod(
        lines: List<String>,
        fields: Map<String, String>,
    ): String? {
        val explicit = firstFieldValue(
            fields,
            "支付方式",
            "付款方式",
            "收款方式",
            "退款方式",
            "退款去向",
            "退回至",
            "入账方式",
        )
        return explicit ?: lines.firstOrNull { line ->
            line.length <= 24 &&
                !line.contains("¥") &&
                !line.contains("￥") &&
                !line.contains("账户余额") &&
                !line.contains("零钱余额") &&
                !line.contains("可用额度") &&
                findLeadingLabel(line) == null &&
                STANDALONE_PAYMENT_METHODS.any { line.contains(it) }
        }?.let(::stripPaymentMethodLabelPrefix)
    }

    private fun recordKeyValueAt(
        lines: List<String>,
        index: Int,
        fields: MutableMap<String, String>,
    ): Int {
        val line = lines[index]
        val label = findLeadingLabel(line) ?: return 1
        val remainder = line.substring(label.length).trimStart(' ', ':', '：')
        if (remainder.isNotEmpty()) {
            fields.putIfAbsent(label, remainder)
            return 1
        }
        val nextLine = lines.getOrNull(index + 1)
        val canPairNext = nextLine != null && findLeadingLabel(nextLine) == null && !isUiChrome(nextLine)
        return if (canPairNext) {
            fields.putIfAbsent(label, requireNotNull(nextLine))
            2
        } else {
            1
        }
    }

    private fun findHeroMerchantLine(lines: List<String>, amountLineIndex: Int): String? {
        val start = (amountLineIndex - 1).coerceAtMost(lines.lastIndex)
        val minIndex = (amountLineIndex - 4).coerceAtLeast(0)
        return (start downTo minIndex)
            .map { lines[it] }
            .firstOrNull(::isHeroMerchantCandidate)
    }

    private fun isHeroMerchantCandidate(line: String): Boolean {
        val hasTime = FULL_DATETIME_REGEX.containsMatchIn(line) || MONTH_DAY_DATETIME_REGEX.containsMatchIn(line)
        val hasMoneyNoise = line.contains('¥') ||
            line.contains('￥') ||
            OcrReceiptAmountExtractor.isNoiseAmountLine(line)
        return isUsableMerchant(line) &&
            findLeadingLabel(line) == null &&
            !OcrReceiptAmountExtractor.isStandaloneAmountLike(line) &&
            !hasTime &&
            !hasMoneyNoise
    }

    private fun isUsableMerchant(text: String): Boolean {
        val trimmed = text.trim()
        val isAllSymbolsOrDigits = trimmed.all { it.isDigit() || it in ".-+/:* " }
        return trimmed.length in 2..48 && !isUiChrome(trimmed) && !isAllSymbolsOrDigits
    }

    private fun isUiChrome(line: String): Boolean {
        val trimmed = line.trim()
        return trimmed in UI_CHROME_EXACT ||
            trimmed.startsWith("对订单有疑惑") ||
            trimmed.startsWith("对此订单有疑问") ||
            trimmed.startsWith("查看往来") ||
            trimmed.startsWith("客服")
    }

    private fun cleanMerchantPrefix(raw: String): String {
        var result = raw.trim()
        for (prefix in listOf("付款给 ", "付款给", "向商家付款 ", "向商家付款", "收款方：", "收款方:")) {
            if (result.startsWith(prefix)) {
                result = result.removePrefix(prefix).trim()
            }
        }
        return result
    }
}

private val OCR_FULL_DATETIME_REGEX = Regex(
    """(\d{4}[-/年]\d{1,2}[-/月]\d{1,2}日?\s+\d{1,2}:\d{2}(?::\d{2})?)""",
)
private val OCR_MONTH_DAY_DATETIME_REGEX = Regex(
    """(?<!\d)(\d{1,2})[-/月](\d{1,2})日?\s+(\d{1,2}):(\d{2})(?::(\d{2}))?""",
)
private val OCR_DATE_ONLY_REGEX = Regex("""(\d{4}[-/年]\d{1,2}[-/月]\d{1,2}日?)""")

private val OCR_FULL_DATETIME_FORMATTERS: List<DateTimeFormatter> = listOf(
    strictOcrFormatter("uuuu-MM-dd HH:mm:ss"),
    strictOcrFormatter("uuuu/MM/dd HH:mm:ss"),
    strictOcrFormatter("uuuu-M-d H:mm:ss"),
    strictOcrFormatter("uuuu/M/d H:mm:ss"),
    strictOcrFormatter("uuuu-MM-dd HH:mm"),
    strictOcrFormatter("uuuu/MM/dd HH:mm"),
    strictOcrFormatter("uuuu-M-d H:mm"),
    strictOcrFormatter("uuuu/M/d H:mm"),
)

private fun parseDateTimeFragment(fragment: String, referenceDate: LocalDate): LocalDateTime? {
    val normalized = normalizeChineseDateSeparators(fragment)
    return OCR_FULL_DATETIME_REGEX.find(normalized)?.let { parseFullDateTime(it.groupValues[1]) }
        ?: parseMonthDayDateTime(fragment, referenceDate)
        ?: OCR_DATE_ONLY_REGEX.find(normalized)?.let { BillValueParsers.parseDateTime(it.groupValues[1]) }
}

private const val YEAR_ROLLOVER_FUTURE_THRESHOLD_DAYS: Long = 30L

private fun parseMonthDayDateTime(fragment: String, referenceDate: LocalDate): LocalDateTime? {
    val match = OCR_MONTH_DAY_DATETIME_REGEX.find(fragment) ?: return null
    val parts = (1..4).map { idx -> match.groupValues[idx].toIntOrNull() }
    if (parts.any { it == null }) return null
    val month = requireNotNull(parts[0])
    val day = requireNotNull(parts[1])
    val hour = requireNotNull(parts[2])
    val minute = requireNotNull(parts[3])
    val second = match.groupValues[5].toIntOrNull() ?: 0
    val resolvedDate = resolveMonthDayWithYearRollover(month = month, day = day, referenceDate = referenceDate)
        ?: return null
    return runCatching {
        LocalDateTime.of(resolvedDate, LocalTime.of(hour, minute, second))
    }.getOrNull()
}

private fun resolveMonthDayWithYearRollover(
    month: Int,
    day: Int,
    referenceDate: LocalDate,
): LocalDate? {
    val currentYearDate = runCatching { LocalDate.of(referenceDate.year, month, day) }.getOrNull()
    return when {
        currentYearDate == null -> runCatching { LocalDate.of(referenceDate.year - 1, month, day) }.getOrNull()
        currentYearDate.isAfter(referenceDate.plusDays(YEAR_ROLLOVER_FUTURE_THRESHOLD_DAYS)) ->
            runCatching { LocalDate.of(referenceDate.year - 1, month, day) }.getOrNull() ?: currentYearDate
        else -> currentYearDate
    }
}

private fun parseFullDateTime(text: String): LocalDateTime? {
    val normalized = normalizeChineseDateSeparators(text)
    for (formatter in OCR_FULL_DATETIME_FORMATTERS) {
        try {
            return LocalDateTime.parse(normalized, formatter)
        } catch (_: DateTimeParseException) {
            // try next pattern
        }
    }
    return null
}

private fun normalizeChineseDateSeparators(text: String): String = text
    .replace('年', '-')
    .replace('月', '-')
    .replace("日", "")
    .replace(Regex("""\s+"""), " ")
    .trim()

private fun strictOcrFormatter(pattern: String): DateTimeFormatter =
    DateTimeFormatter.ofPattern(pattern).withResolverStyle(ResolverStyle.STRICT)

private val OCR_PAYMENT_METHOD_LABELS = listOf(
    "支付方式",
    "付款方式",
    "收款方式",
    "退款方式",
    "退款去向",
    "退回至",
    "入账方式",
)

private fun stripPaymentMethodLabelPrefix(raw: String): String {
    val matchedLabel = OCR_PAYMENT_METHOD_LABELS.firstOrNull { label -> raw.startsWith(label) }
        ?: return raw
    val stripped = raw.substring(matchedLabel.length).trimStart(' ', ':', '：', '\t')
    return stripped.ifEmpty { raw }
}

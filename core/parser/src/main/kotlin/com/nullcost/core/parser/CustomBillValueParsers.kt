package com.nullcost.core.parser

import com.nullcost.core.model.Money
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import java.time.temporal.ChronoField
import java.util.Locale

internal data class ParsedCustomDate(
    val dateTime: LocalDateTime,
    val hasExplicitTime: Boolean,
)

internal data class ParsedCustomAmount(
    val signedAmount: Money,
    val hasExplicitSign: Boolean,
)

/**
 * Pure-JVM date and exact integer-cent amount parsers for custom CSV/XLSX bill tables.
 * Uses exact `Long` cents via [Money] and [BillValueParsers] (zero `Float`/`Double`).
 */
internal object CustomBillValueParsers {
    private val EXCEL_SERIAL_WITH_FRACTION_REGEX = Regex("""^\d{1,6}\.(\d+)$""")
    private val MULTI_SPACE_REGEX = Regex("""\s+""")

    private val DATE_TIME_FORMATTERS: List<DateTimeFormatter> = listOf(
        strictFormatter("uuuu-MM-dd HH:mm:ss"),
        strictFormatter("uuuu-MM-dd HH:mm"),
        strictFormatter("uuuu/M/d H:m:s"),
        strictFormatter("uuuu/M/d H:m"),
        strictFormatter("uuuu-M-d H:m:s"),
        strictFormatter("uuuu-M-d H:m"),
        strictFormatter("uuuu.M.d H:m:s"),
        strictFormatter("uuuu.M.d H:m"),
        strictFormatter("uuuu年M月d日 H:m:s"),
        strictFormatter("uuuu年M月d日 H:m"),
        strictFormatter("uuuu年M月d日H:m:s"),
        strictFormatter("uuuu年M月d日H:m"),
        strictFormatter("uuuu-MM-dd'T'HH:mm:ss"),
        strictFormatter("uuuu-MM-dd'T'HH:mm"),
    )

    private val DATE_ONLY_FORMATTERS: List<DateTimeFormatter> = listOf(
        strictFormatter("uuuu-MM-dd"),
        strictFormatter("uuuu-M-d"),
        strictFormatter("uuuu/M/d"),
        strictFormatter("uuuu.M.d"),
        strictFormatter("uuuuMMdd"),
        strictFormatter("uuuu年M月d日"),
    )

    fun compileCustomDateFormatter(pattern: String): DateTimeFormatter? {
        val trimmed = pattern.trim()
        if (trimmed.isEmpty()) return null
        val strictPattern = rewriteYearForStrictStyle(trimmed)
        return runCatching {
            DateTimeFormatter.ofPattern(strictPattern, Locale.ROOT).withResolverStyle(ResolverStyle.STRICT)
        }.getOrNull()
    }

    fun parseFlexibleDateTime(
        raw: String,
        zoneId: ZoneId,
        customFormatter: DateTimeFormatter? = null,
        allowExcelSerial: Boolean = false,
        usesDate1904: Boolean = false,
    ): ParsedCustomDate? {
        val cleaned = toHalfWidth(BillValueParsers.cleanCellText(raw)).replace(MULTI_SPACE_REGEX, " ")
        if (cleaned.isEmpty() || cleaned == "/") return null

        if (customFormatter != null) {
            return parseWithCustomFormatter(cleaned, customFormatter)
        }
        return parseBuiltInDateTime(cleaned, zoneId)
            ?: parseBuiltInDateOnly(cleaned)
            ?: if (allowExcelSerial) parseExcelSerial(cleaned, usesDate1904) else null
    }

    fun parseFlexibleAmount(
        raw: String,
        allowXlsxNumericVariants: Boolean = false,
    ): ParsedCustomAmount? {
        val normalized = CustomAmountNormalizer.normalize(raw) ?: return null
        val parsed = BillValueParsers.parseSignedAmount(
            raw = normalized.canonicalText,
            allowScientificOrFloatNoise = allowXlsxNumericVariants,
        ) ?: return null
        if (parsed.cents == Long.MIN_VALUE) return null
        val finalMoney = if (normalized.accountingNegative && parsed.cents > 0L) -parsed else parsed
        return ParsedCustomAmount(
            signedAmount = finalMoney,
            hasExplicitSign = normalized.hasExplicitSign,
        )
    }

    internal fun toHalfWidth(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when {
                ch in '\uFF01'..'\uFF5E' -> sb.append((ch.code - 0xFEE0).toChar())
                ch == '\u3000' || ch == '\u00A0' -> sb.append(' ')
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun parseWithCustomFormatter(text: String, formatter: DateTimeFormatter): ParsedCustomDate? =
        try {
            val accessor = formatter.parse(text)
            val hasTime = accessor.isSupported(ChronoField.HOUR_OF_DAY) ||
                accessor.isSupported(ChronoField.HOUR_OF_AMPM) ||
                accessor.isSupported(ChronoField.CLOCK_HOUR_OF_DAY)
            val dateTime = if (hasTime) {
                LocalDateTime.from(accessor)
            } else {
                LocalDate.from(accessor).atStartOfDay()
            }
            ParsedCustomDate(dateTime = dateTime, hasExplicitTime = hasTime)
        } catch (_: RuntimeException) {
            null
        }

    private fun parseBuiltInDateTime(text: String, zoneId: ZoneId): ParsedCustomDate? {
        for (formatter in DATE_TIME_FORMATTERS) {
            try {
                return ParsedCustomDate(dateTime = LocalDateTime.parse(text, formatter), hasExplicitTime = true)
            } catch (_: DateTimeParseException) {
                // try next pattern
            }
        }
        return parseIsoWithFractionOrOffset(text, zoneId)
    }

    private fun parseIsoWithFractionOrOffset(text: String, zoneId: ZoneId): ParsedCustomDate? {
        if (!text.contains('T')) return null
        runCatching { OffsetDateTime.parse(text) }.getOrNull()?.let { odt ->
            return ParsedCustomDate(
                dateTime = odt.atZoneSameInstant(zoneId).toLocalDateTime(),
                hasExplicitTime = true,
            )
        }
        runCatching { Instant.parse(text) }.getOrNull()?.let { instant ->
            return ParsedCustomDate(
                dateTime = instant.atZone(zoneId).toLocalDateTime(),
                hasExplicitTime = true,
            )
        }
        return runCatching { LocalDateTime.parse(text, DateTimeFormatter.ISO_LOCAL_DATE_TIME) }.getOrNull()?.let {
            ParsedCustomDate(dateTime = it, hasExplicitTime = true)
        }
    }

    private fun parseBuiltInDateOnly(text: String): ParsedCustomDate? {
        for (formatter in DATE_ONLY_FORMATTERS) {
            try {
                return ParsedCustomDate(
                    dateTime = LocalDate.parse(text, formatter).atStartOfDay(),
                    hasExplicitTime = false,
                )
            } catch (_: DateTimeParseException) {
                // try next pattern
            }
        }
        return null
    }

    private fun parseExcelSerial(text: String, usesDate1904: Boolean): ParsedCustomDate? {
        val dateTime = BillValueParsers.parseExcelSerialDateTime(text, usesDate1904) ?: return null
        val fracMatch = EXCEL_SERIAL_WITH_FRACTION_REGEX.matchEntire(text)
        val hasFraction = fracMatch != null && fracMatch.groupValues[1].any { it != '0' }
        return ParsedCustomDate(dateTime = dateTime, hasExplicitTime = hasFraction)
    }

    private fun rewriteYearForStrictStyle(pattern: String): String {
        if (pattern.contains('G')) return pattern
        val sb = StringBuilder(pattern.length)
        var inQuotes = false
        for (ch in pattern) {
            if (ch == '\'') {
                inQuotes = !inQuotes
                sb.append(ch)
            } else if (!inQuotes && ch == 'y') {
                sb.append('u')
            } else {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun strictFormatter(pattern: String): DateTimeFormatter =
        DateTimeFormatter.ofPattern(pattern, Locale.ROOT).withResolverStyle(ResolverStyle.STRICT)
}

private data class NormalizedRawAmount(
    val canonicalText: String,
    val hasExplicitSign: Boolean,
    val accountingNegative: Boolean,
)

private object CustomAmountNormalizer {
    private val BLANK_AMOUNT_TOKENS: Set<String> = setOf("", "/", "-", "--")
    private val CURRENCY_PREFIXES: List<String> = listOf("¥", "￥", "$", "CNY", "RMB", "USD")

    private data class UnwrappedAmount(
        val text: String,
        val accountingNegative: Boolean,
    )

    private data class StrippedCurrencyAmount(
        val leadingSign: Char?,
        val body: String,
    )

    fun normalize(raw: String): NormalizedRawAmount? {
        val trimmed = CustomBillValueParsers.toHalfWidth(BillValueParsers.cleanCellText(raw))
        if (trimmed in BLANK_AMOUNT_TOKENS) return null

        val unwrapped = unwrapAccountingParens(trimmed)
        val withoutYuan = unwrapped.text.removeSuffix("元").trimEnd()
        val trailingSign = withoutYuan.lastOrNull()?.takeIf { it == '-' || it == '+' }
        val withoutTrailing = if (trailingSign != null) withoutYuan.dropLast(1).trimEnd() else withoutYuan
        val stripped = extractLeadingSignAndStripCurrency(withoutTrailing) ?: return null

        val signCount = (if (unwrapped.accountingNegative) 1 else 0) +
            (if (stripped.leadingSign != null) 1 else 0) +
            (if (trailingSign != null) 1 else 0)
        val effectiveSign = stripped.leadingSign ?: trailingSign
        return if (signCount > 1 || stripped.body.isEmpty()) {
            null
        } else {
            NormalizedRawAmount(
                canonicalText = if (effectiveSign != null) "$effectiveSign${stripped.body}" else stripped.body,
                hasExplicitSign = unwrapped.accountingNegative || effectiveSign != null,
                accountingNegative = unwrapped.accountingNegative,
            )
        }
    }

    private fun unwrapAccountingParens(text: String): UnwrappedAmount =
        if (text.startsWith('(') && text.endsWith(')') && text.length > 2) {
            UnwrappedAmount(text = text.substring(1, text.length - 1).trim(), accountingNegative = true)
        } else {
            UnwrappedAmount(text = text, accountingNegative = false)
        }

    private fun extractLeadingSignAndStripCurrency(input: String): StrippedCurrencyAmount? {
        val trimmed = input.trim()
        val preSign = trimmed.firstOrNull()?.takeIf { it == '-' || it == '+' }
        val afterPreSign = if (preSign != null) trimmed.substring(1).trimStart() else trimmed
        val matchedPrefix = CURRENCY_PREFIXES.firstOrNull { afterPreSign.startsWith(it, ignoreCase = true) }
        val afterCurrency = if (matchedPrefix != null) {
            afterPreSign.substring(matchedPrefix.length).trimStart()
        } else {
            afterPreSign
        }
        val postSign = afterCurrency.firstOrNull()?.takeIf { it == '-' || it == '+' }
        val body = if (postSign != null) afterCurrency.substring(1).trimStart() else afterCurrency
        return if (preSign != null && postSign != null) {
            null
        } else {
            StrippedCurrencyAmount(leadingSign = preSign ?: postSign, body = body)
        }
    }
}

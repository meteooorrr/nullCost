package com.nullcost.core.parser

import com.nullcost.core.model.Money
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle

/**
 * Pure-JVM exact value parsers for bill CSV/XLSX cells (exact `Long` cents without `Float`/`Double`,
 * strict calendar date-time parsing, and exact Excel serial date conversion).
 */
object BillValueParsers {
    private const val SECONDS_PER_DAY: Long = 86_400L
    private const val MAX_EXCEL_1900_SERIAL_DAY: Long = 76_700L
    private const val MAX_EXCEL_1904_SERIAL_DAY: Long = 75_240L
    private const val EXCEL_1900_PHANTOM_LEAP_DAY: Long = 60L
    private const val MAX_NUMERIC_STRING_LENGTH: Int = 40
    private const val MAX_SCIENTIFIC_EXPONENT: Int = 18
    private const val MIN_FLOAT_NOISE_FRACTION_DIGITS: Int = 10

    private val IEEE_NOISE_TOLERANCE_CENTS: BigDecimal = BigDecimal("0.0000001")
    private val SECONDS_PER_DAY_DECIMAL: BigDecimal = BigDecimal(SECONDS_PER_DAY)
    private val EXCEL_1900_BASE_BEFORE_BUG: LocalDate = LocalDate.of(1899, 12, 31)
    private val EXCEL_1900_BASE_AFTER_BUG: LocalDate = LocalDate.of(1899, 12, 30)
    private val EXCEL_1904_BASE: LocalDate = LocalDate.of(1904, 1, 1)

    private val SCIENTIFIC_REGEX = Regex("""^(\d+(?:\.\d+)?|\.\d+)[eE]([+-]?\d{1,4})$""")
    private val EXCEL_SERIAL_REGEX = Regex("""^\d{1,6}(?:\.\d+)?$""")
    private val THOUSANDS_GROUPED_INT_REGEX = Regex("""^\d{1,3}(?:,\d{3})+$""")

    private val DATE_TIME_FORMATTERS: List<DateTimeFormatter> = listOf(
        strictFormatter("uuuu-MM-dd HH:mm:ss"),
        strictFormatter("uuuu/MM/dd HH:mm:ss"),
        strictFormatter("uuuu-M-d H:mm:ss"),
        strictFormatter("uuuu/M/d H:mm:ss"),
        strictFormatter("uuuu-MM-dd HH:mm"),
        strictFormatter("uuuu/MM/dd HH:mm"),
        strictFormatter("uuuu-M-d H:mm"),
        strictFormatter("uuuu/M/d H:mm"),
        strictFormatter("uuuu-MM-dd'T'HH:mm:ss"),
    )

    private val DATE_ONLY_FORMATTERS: List<DateTimeFormatter> = listOf(
        strictFormatter("uuuu-MM-dd"),
        strictFormatter("uuuu/MM/dd"),
        strictFormatter("uuuu-M-d"),
        strictFormatter("uuuu/M/d"),
    )

    /**
     * Parses a monetary amount string (e.g. `"¥35.50"`, `"¥1,280.00"`, `"￥0.01"`, `"35.5"`, `"-¥12.00"`,
     * or XLSX numeric XML strings such as `"1E-2"` / `"19.900000000000002"`) into exact signed [Money] cents
     * without using `Float` or `Double`.
     */
    fun parseSignedAmount(
        raw: String,
        allowScientificOrFloatNoise: Boolean = false,
    ): Money? {
        val cleaned = normalizeAmountToken(raw) ?: return null
        val negative = cleaned.negative
        val body = cleaned.body
        if (body.length > MAX_NUMERIC_STRING_LENGTH) return null

        return if (body.contains('e', ignoreCase = true)) {
            if (!allowScientificOrFloatNoise) {
                null
            } else {
                parseScientificAmount(body, negative)
            }
        } else {
            parseDecimalAmount(body, negative, allowScientificOrFloatNoise)
        }
    }

    /**
     * Parses a bill timestamp string or (when [allowExcelSerial] is true) an Excel serial date number
     * into a [LocalDateTime] using strict calendar validation and exact decimal arithmetic.
     */
    fun parseDateTime(
        raw: String,
        allowExcelSerial: Boolean = false,
        usesDate1904: Boolean = false,
    ): LocalDateTime? {
        val cleaned = cleanCellText(raw)
        if (cleaned.isEmpty() || cleaned == "/") return null

        val normalizedSpace = cleaned.replace(Regex("""\s+"""), " ")
        return parseFormattedDateTime(normalizedSpace)
            ?: parseFormattedDateOnly(normalizedSpace)
            ?: if (allowExcelSerial) {
                parseExcelSerialDateTime(normalizedSpace, usesDate1904)
            } else {
                null
            }
    }

    /**
     * Converts an Excel serial date string (e.g. `"45795.521006944444"`) to [LocalDateTime]
     * using exact [BigDecimal] arithmetic (zero `Float`/`Double`) and accurately handling Excel's
     * 1900 leap-year bug (serial `60` = invalid `1900-02-29`).
     */
    fun parseExcelSerialDateTime(
        raw: String,
        usesDate1904: Boolean = false,
    ): LocalDateTime? {
        val trimmed = cleanCellText(raw)
        if (trimmed.length > MAX_NUMERIC_STRING_LENGTH || !EXCEL_SERIAL_REGEX.matches(trimmed)) {
            return null
        }
        val decimal = runCatching { BigDecimal(trimmed) }.getOrNull()
        val serialDays = decimal?.toBigInteger()?.toExactLongOrNull()
        val baseDate = serialDays?.let { resolveExcelSerialDate(it, usesDate1904) }
        val totalSeconds = if (decimal != null && baseDate != null) {
            runCatching {
                decimal.remainder(BigDecimal.ONE)
                    .multiply(SECONDS_PER_DAY_DECIMAL)
                    .setScale(0, RoundingMode.HALF_UP)
                    .longValueExact()
            }.getOrNull()
        } else {
            null
        }
        return if (baseDate == null || totalSeconds == null) {
            null
        } else if (totalSeconds >= SECONDS_PER_DAY) {
            LocalDateTime.of(baseDate.plusDays(1), LocalTime.MIDNIGHT)
        } else {
            LocalDateTime.of(baseDate, LocalTime.ofSecondOfDay(totalSeconds))
        }
    }

    internal fun cleanCellText(raw: String): String =
        raw.trim { it.isWhitespace() || it == '\uFEFF' || it == '\u00A0' }

    private data class NormalizedAmountToken(
        val negative: Boolean,
        val body: String,
    )

    private fun normalizeAmountToken(raw: String): NormalizedAmountToken? {
        var text = cleanCellText(raw)
        if (text.isEmpty()) return null

        var signFound = false
        var negative = false
        if (text.startsWith('-') || text.startsWith('+')) {
            negative = text.startsWith('-')
            signFound = true
            text = text.substring(1).trimStart()
        }

        text = stripCurrencyPrefix(text).trimStart()

        if (text.startsWith('-') || text.startsWith('+')) {
            if (signFound) return null
            negative = text.startsWith('-')
            text = text.substring(1).trimStart()
        }

        if (!hasValidCommaPlacement(text)) return null
        val withoutCommas = text.replace(",", "")
        return if (withoutCommas.isEmpty()) null else NormalizedAmountToken(negative = negative, body = withoutCommas)
    }

    private fun stripCurrencyPrefix(text: String): String = when {
        text.startsWith("¥") || text.startsWith("￥") -> text.substring(1)
        text.startsWith("CNY", ignoreCase = true) -> text.substring(3)
        text.startsWith("RMB", ignoreCase = true) -> text.substring(3)
        else -> text
    }

    private fun hasValidCommaPlacement(text: String): Boolean {
        if (text.isEmpty()) return false
        if (!text.contains(',')) return true
        val dotIndex = text.indexOf('.')
        val expIndex = text.indexOfFirst { it == 'e' || it == 'E' }
        val suffixStart = listOf(dotIndex, expIndex).filter { it >= 0 }.minOrNull()
        val integerPart = if (suffixStart != null) text.substring(0, suffixStart) else text
        val suffixHasComma = suffixStart != null && text.indexOf(',', suffixStart) != -1
        return !suffixHasComma && THOUSANDS_GROUPED_INT_REGEX.matches(integerPart)
    }

    private fun parseDecimalAmount(
        body: String,
        negative: Boolean,
        allowFloatNoise: Boolean,
    ): Money? {
        val dotIndex = body.indexOf('.')
        if (dotIndex == -1) {
            return Money.parseYuan(if (negative) "-$body" else body)
        }
        if (body.indexOf('.', dotIndex + 1) != -1) return null

        val intPart = body.substring(0, dotIndex).ifEmpty { "0" }
        val fracPart = body.substring(dotIndex + 1)
        if (fracPart.isEmpty() || !intPart.all(Char::isDigit) || !fracPart.all(Char::isDigit)) {
            return null
        }
        val trimmedFrac = fracPart.trimEnd('0')
        return if (trimmedFrac.length <= 2) {
            val canonical = if (trimmedFrac.isEmpty()) intPart else "$intPart.$trimmedFrac"
            Money.parseYuan(if (negative) "-$canonical" else canonical)
        } else if (allowFloatNoise && fracPart.length >= MIN_FLOAT_NOISE_FRACTION_DIGITS) {
            runCatching { BigDecimal("$intPart.$fracPart") }.getOrNull()?.let { decimal ->
                bigDecimalToMoney(decimal, negative, allowNoiseSnap = true)
            }
        } else {
            null
        }
    }

    private fun parseScientificAmount(body: String, negative: Boolean): Money? {
        val match = SCIENTIFIC_REGEX.matchEntire(body)
        val exponent = match?.groupValues?.get(2)?.toIntOrNull()
        val decimal = if (exponent != null && exponent in -MAX_SCIENTIFIC_EXPONENT..MAX_SCIENTIFIC_EXPONENT) {
            runCatching { BigDecimal(body) }.getOrNull()
        } else {
            null
        }
        return decimal?.let { bigDecimalToMoney(it, negative, allowNoiseSnap = true) }
    }

    private fun bigDecimalToMoney(
        unsignedYuan: BigDecimal,
        negative: Boolean,
        allowNoiseSnap: Boolean,
    ): Money? {
        val signedYuan = if (negative) unsignedYuan.negate() else unsignedYuan
        val scaledCents = signedYuan.movePointRight(2)
        val roundedCents = scaledCents.setScale(0, RoundingMode.HALF_UP)
        val diff = scaledCents.subtract(roundedCents).abs()
        val isExact = diff.compareTo(BigDecimal.ZERO) == 0
        val withinNoise = allowNoiseSnap && diff <= IEEE_NOISE_TOLERANCE_CENTS
        if (!isExact && !withinNoise) return null

        val cents = runCatching { roundedCents.longValueExact() }.getOrNull() ?: return null
        return Money.ofCents(cents)
    }

    private fun parseFormattedDateTime(text: String): LocalDateTime? {
        for (formatter in DATE_TIME_FORMATTERS) {
            try {
                return LocalDateTime.parse(text, formatter)
            } catch (_: DateTimeParseException) {
                // try next pattern
            }
        }
        return null
    }

    private fun parseFormattedDateOnly(text: String): LocalDateTime? {
        for (formatter in DATE_ONLY_FORMATTERS) {
            try {
                return LocalDate.parse(text, formatter).atStartOfDay()
            } catch (_: DateTimeParseException) {
                // try next pattern
            }
        }
        return null
    }

    private fun resolveExcelSerialDate(serialDays: Long, usesDate1904: Boolean): LocalDate? = if (usesDate1904) {
        if (serialDays in 0L..MAX_EXCEL_1904_SERIAL_DAY) {
            EXCEL_1904_BASE.plusDays(serialDays)
        } else {
            null
        }
    } else {
        when {
            serialDays !in 1L..MAX_EXCEL_1900_SERIAL_DAY -> null
            serialDays == EXCEL_1900_PHANTOM_LEAP_DAY -> null
            serialDays < EXCEL_1900_PHANTOM_LEAP_DAY -> EXCEL_1900_BASE_BEFORE_BUG.plusDays(serialDays)
            else -> EXCEL_1900_BASE_AFTER_BUG.plusDays(serialDays)
        }
    }

    private fun strictFormatter(pattern: String): DateTimeFormatter =
        DateTimeFormatter.ofPattern(pattern).withResolverStyle(ResolverStyle.STRICT)
}

private val BILL_BIG_LONG_MIN: BigInteger = BigInteger.valueOf(Long.MIN_VALUE)
private val BILL_BIG_LONG_MAX: BigInteger = BigInteger.valueOf(Long.MAX_VALUE)

private fun BigInteger.toExactLongOrNull(): Long? =
    if (this in BILL_BIG_LONG_MIN..BILL_BIG_LONG_MAX) toLong() else null

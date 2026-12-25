package com.nullcost.core.parser

import java.nio.charset.Charset

/**
 * Resource bounds protecting CSV parsing against pathological inputs.
 */
data class CsvLimits(
    val maxBytes: Int = DEFAULT_MAX_BYTES,
    val maxRows: Int = DEFAULT_MAX_ROWS,
    val maxColumns: Int = DEFAULT_MAX_COLUMNS,
) {
    init {
        require(maxBytes > 0) { "maxBytes must be positive" }
        require(maxRows > 0) { "maxRows must be positive" }
        require(maxColumns > 0) { "maxColumns must be positive" }
    }

    companion object {
        const val DEFAULT_MAX_BYTES: Int = 32 * 1024 * 1024
        const val DEFAULT_MAX_ROWS: Int = 200_000
        const val DEFAULT_MAX_COLUMNS: Int = 256
    }
}

/**
 * Pure-JVM RFC 4180 CSV reader with UTF-8 BOM handling, multiline quoted fields,
 * escaped double quotes (`""`), and 1-based physical line tracking.
 * Reusable across WeChat (F-021), Alipay (F-022), and custom CSV (F-023) parsers.
 */
object CsvTableReader {
    private const val UTF8_BOM: Char = '\uFEFF'

    fun read(
        bytes: ByteArray,
        charset: Charset = Charsets.UTF_8,
        limits: CsvLimits = CsvLimits(),
    ): BillTableReadOutcome {
        if (bytes.isEmpty()) {
            return BillTableReadOutcome.Failure(
                reason = BillReadFailureReason.EMPTY_INPUT,
                message = "CSV input is empty",
            )
        }
        if (bytes.size > limits.maxBytes) {
            return BillTableReadOutcome.Failure(
                reason = BillReadFailureReason.SECURITY_LIMIT_EXCEEDED,
                message = "CSV size ${bytes.size} exceeds limit ${limits.maxBytes}",
            )
        }
        val text = decodeBytes(bytes, charset)
        val normalized = stripBom(text)
        return if (normalized.isEmpty()) {
            BillTableReadOutcome.Failure(
                reason = BillReadFailureReason.EMPTY_INPUT,
                message = "CSV input is empty",
            )
        } else {
            parseCsvText(normalized, limits)
        }
    }

    /**
     * Reads raw CSV bytes while auto-detecting UTF-8 BOM / strict UTF-8 / GB18030 via [BillCharsetDetector]
     * (or using [explicitCharset] when supplied), enforcing [CsvLimits.maxBytes] prior to decoding.
     */
    fun readAutoDetect(
        bytes: ByteArray,
        explicitCharset: Charset? = null,
        limits: CsvLimits = CsvLimits(),
    ): BillTableReadOutcome {
        if (bytes.isEmpty()) {
            return BillTableReadOutcome.Failure(
                reason = BillReadFailureReason.EMPTY_INPUT,
                message = "CSV input is empty",
            )
        }
        if (bytes.size > limits.maxBytes) {
            return BillTableReadOutcome.Failure(
                reason = BillReadFailureReason.SECURITY_LIMIT_EXCEEDED,
                message = "CSV size ${bytes.size} exceeds limit ${limits.maxBytes}",
            )
        }
        val decoded = BillCharsetDetector.decode(bytes, explicitCharset)
        val normalized = stripBom(decoded.text)
        return if (normalized.isEmpty()) {
            BillTableReadOutcome.Failure(
                reason = BillReadFailureReason.EMPTY_INPUT,
                message = "CSV input is empty",
            )
        } else {
            parseCsvText(normalized, limits, detectedCharset = decoded.charsetName)
        }
    }

    fun read(
        text: String,
        limits: CsvLimits = CsvLimits(),
    ): BillTableReadOutcome {
        val normalized = stripBom(text)
        return when {
            normalized.isEmpty() -> BillTableReadOutcome.Failure(
                reason = BillReadFailureReason.EMPTY_INPUT,
                message = "CSV input is empty",
            )
            exceedsUtf8ByteLimit(normalized, limits.maxBytes) -> BillTableReadOutcome.Failure(
                reason = BillReadFailureReason.SECURITY_LIMIT_EXCEEDED,
                message = "CSV text UTF-8 byte size exceeds limit ${limits.maxBytes}",
            )
            else -> parseCsvText(normalized, limits)
        }
    }

    private fun exceedsUtf8ByteLimit(text: String, maxBytes: Int): Boolean {
        if (text.length > maxBytes) return true
        var bytes = 0
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            val charBytes = when {
                ch.code <= 0x7F -> 1
                ch.code <= 0x7FF -> 2
                Character.isHighSurrogate(ch) && i + 1 < text.length && Character.isLowSurrogate(text[i + 1]) -> {
                    i++
                    4
                }
                else -> 3
            }
            bytes += charBytes
            if (bytes > maxBytes) return true
            i++
        }
        return false
    }

    private fun decodeBytes(bytes: ByteArray, charset: Charset): String {
        val hasUtf8Bom = charset == Charsets.UTF_8 &&
            bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        return if (hasUtf8Bom) {
            String(bytes, 3, bytes.size - 3, charset)
        } else {
            String(bytes, charset)
        }
    }

    private fun stripBom(text: String): String =
        if (text.startsWith(UTF8_BOM)) text.substring(1) else text

    private fun parseCsvText(
        text: String,
        limits: CsvLimits,
        detectedCharset: String? = null,
    ): BillTableReadOutcome {
        val state = CsvParserState(text = text, limits = limits, detectedCharset = detectedCharset)
        return state.parseAll()
    }

    private class CsvParserState(
        private val text: String,
        private val limits: CsvLimits,
        private val detectedCharset: String?,
    ) {
        private val rows = mutableListOf<BillTableRow>()
        private var pos: Int = 0
        private var currentLine: Int = 1

        fun parseAll(): BillTableReadOutcome {
            while (pos < text.length) {
                if (rows.size >= limits.maxRows) {
                    return BillTableReadOutcome.Failure(
                        reason = BillReadFailureReason.SECURITY_LIMIT_EXCEEDED,
                        message = "CSV row count exceeds limit ${limits.maxRows}",
                    )
                }
                val rowOutcome = parseRow()
                if (rowOutcome != null) return rowOutcome
            }
            return BillTableReadOutcome.Success(
                BillTableReadResult(
                    format = BillImportFormat.CSV,
                    rows = rows,
                    detectedCharset = detectedCharset,
                ),
            )
        }

        private fun parseRow(): BillTableReadOutcome.Failure? {
            val rowStartLine = currentLine
            val cells = mutableListOf<String>()
            var rowFinished = false
            while (!rowFinished) {
                if (cells.size >= limits.maxColumns) {
                    return BillTableReadOutcome.Failure(
                        reason = BillReadFailureReason.SECURITY_LIMIT_EXCEEDED,
                        message = "CSV column count at line $rowStartLine exceeds limit ${limits.maxColumns}",
                    )
                }
                val cellFailure = readField(cells, rowStartLine)
                if (cellFailure != null) return cellFailure

                when {
                    pos >= text.length -> rowFinished = true
                    text[pos] == ',' -> pos++
                    text[pos] == '\r' || text[pos] == '\n' -> {
                        consumeLineBreak()
                        rowFinished = true
                    }
                }
            }
            rows.add(BillTableRow(rowNumber = rowStartLine, cells = cells))
            return null
        }

        private fun readField(
            cells: MutableList<String>,
            rowStartLine: Int,
        ): BillTableReadOutcome.Failure? {
            if (pos < text.length && text[pos] == '"') {
                return readQuotedField(cells, rowStartLine)
            }
            val start = pos
            while (pos < text.length) {
                val ch = text[pos]
                if (ch == ',' || ch == '\r' || ch == '\n') break
                pos++
            }
            cells.add(text.substring(start, pos))
            return null
        }

        private fun readQuotedField(
            cells: MutableList<String>,
            rowStartLine: Int,
        ): BillTableReadOutcome.Failure? {
            pos++ // skip opening quote
            val sb = StringBuilder()
            var closed = false
            while (pos < text.length) {
                val ch = text[pos]
                if (ch == '"') {
                    if (pos + 1 < text.length && text[pos + 1] == '"') {
                        sb.append('"')
                        pos += 2
                    } else {
                        pos++
                        closed = true
                        break
                    }
                } else if (ch == '\r' || ch == '\n') {
                    appendNewlineInQuotedField(sb)
                } else {
                    sb.append(ch)
                    pos++
                }
            }
            if (!closed) {
                return BillTableReadOutcome.Failure(
                    reason = BillReadFailureReason.MALFORMED_CSV,
                    message = "Unclosed quoted field starting at line $rowStartLine",
                )
            }
            consumeTrailingAfterClosingQuote(sb)
            cells.add(sb.toString())
            return null
        }

        private fun appendNewlineInQuotedField(sb: StringBuilder) {
            if (text[pos] == '\r' && pos + 1 < text.length && text[pos + 1] == '\n') {
                sb.append('\n')
                pos += 2
            } else {
                sb.append('\n')
                pos++
            }
            currentLine++
        }

        private fun consumeTrailingAfterClosingQuote(sb: StringBuilder) {
            while (pos < text.length) {
                val ch = text[pos]
                if (ch == ',' || ch == '\r' || ch == '\n') break
                // Preserve non-whitespace trailing chars if any quirky generator appended them after quotes.
                if (!ch.isWhitespace()) {
                    sb.append(ch)
                }
                pos++
            }
        }

        private fun consumeLineBreak() {
            if (text[pos] == '\r' && pos + 1 < text.length && text[pos + 1] == '\n') {
                pos += 2
            } else {
                pos++
            }
            currentLine++
        }
    }
}

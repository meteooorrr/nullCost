package com.nullcost.core.storage

import com.nullcost.core.model.TransactionType
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Pure RFC 4180 + UTF-8 BOM formatter for nullCost yearly plain-text ledger CSV exports
 * (`records/2024.csv`, `records/2025.csv`, ...).
 *
 * Design guarantees:
 * - Starts with UTF-8 BOM (`0xEF 0xBB 0xBF`) so Windows Excel opens Chinese characters cleanly.
 * - Uses CRLF (`\r\n`) row endings and strict RFC 4180 double-quote escaping.
 * - Formats all monetary amounts from exact integer `Long` cents via `Money.formatYuan()` (zero Float/Double).
 * - Groups multi-year records strictly by [CsvTransactionRecord.localDate] year in ascending year order.
 */
object YearlyCsvFormatter {
    const val MIME_TYPE_CSV: String = "text/csv"
    const val CRLF: String = "\r\n"
    const val TAG_SEPARATOR: String = ";"

    private const val BOM_BYTE_0: Byte = 0xEF.toByte()
    private const val BOM_BYTE_1: Byte = 0xBB.toByte()
    private const val BOM_BYTE_2: Byte = 0xBF.toByte()

    private val DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
    private val TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)
    private val FORMULA_TRIGGER_CHARS: CharArray = charArrayOf('=', '+', '-', '@', '\t', '\r')

    val HEADERS: List<String> = listOf(
        "日期",
        "时间",
        "类型",
        "金额(元)",
        "分类",
        "账户",
        "目标账户",
        "商户",
        "标签",
        "备注",
        "不计入收支",
        "退款原记录ID",
        "凭证路径",
        "记录ID",
    )

    fun utf8BomBytes(): ByteArray = byteArrayOf(BOM_BYTE_0, BOM_BYTE_1, BOM_BYTE_2)

    fun hasUtf8Bom(bytes: ByteArray): Boolean =
        bytes.size >= 3 &&
            bytes[0] == BOM_BYTE_0 &&
            bytes[1] == BOM_BYTE_1 &&
            bytes[2] == BOM_BYTE_2

    fun transactionTypeLabel(type: TransactionType): String = when (type) {
        TransactionType.EXPENSE -> "支出"
        TransactionType.INCOME -> "收入"
        TransactionType.REFUND -> "退款"
        TransactionType.TRANSFER -> "转账"
        TransactionType.DEBT_REPAYMENT -> "还款"
        TransactionType.BALANCE_ADJUSTMENT -> "余额校准"
    }

    /**
     * Filters (by deletion state and optional target years), groups by transaction occurrence year
     * in ascending year order, and deterministically sorts records within each year.
     */
    fun groupByYear(
        records: List<CsvTransactionRecord>,
        options: YearlyCsvExportOptions = YearlyCsvExportOptions(),
    ): Map<Int, List<CsvTransactionRecord>> {
        val filtered = records.filter { record ->
            (options.includeDeleted || !record.isDeleted) &&
                (options.targetYears == null || record.year in options.targetYears)
        }
        val grouped = filtered.groupBy { it.year }
        val result = LinkedHashMap<Int, List<CsvTransactionRecord>>(grouped.size)
        for (year in grouped.keys.sorted()) {
            val yearRecords = grouped.getValue(year)
            result[year] = sortRecords(yearRecords, options.sortOrder)
        }
        return result
    }

    /**
     * Formats [records] into RFC 4180 CSV text (without leading BOM bytes) using CRLF line endings.
     */
    fun formatToCsvText(
        records: List<CsvTransactionRecord>,
        options: YearlyCsvExportOptions = YearlyCsvExportOptions(),
    ): String {
        val sorted = sortRecords(records, options.sortOrder)
        val sb = StringBuilder((sorted.size + 1) * 96)
        appendRow(
            target = sb,
            fields = HEADERS,
            textColumnMask = null,
            neutralizeFormulaInjection = false,
        )
        for (record in sorted) {
            appendRow(
                target = sb,
                fields = buildRowFields(record, options),
                textColumnMask = TEXT_COLUMN_MASK,
                neutralizeFormulaInjection = options.neutralizeFormulaInjection,
            )
        }
        return sb.toString()
    }

    /**
     * Formats [records] into UTF-8 bytes prefixed with the standard UTF-8 BOM (`0xEF 0xBB 0xBF`).
     */
    fun formatToUtf8BomBytes(
        records: List<CsvTransactionRecord>,
        options: YearlyCsvExportOptions = YearlyCsvExportOptions(),
    ): ByteArray {
        val payload = formatToCsvText(records, options).toByteArray(StandardCharsets.UTF_8)
        val bom = utf8BomBytes()
        val combined = ByteArray(bom.size + payload.size)
        System.arraycopy(bom, 0, combined, 0, bom.size)
        System.arraycopy(payload, 0, combined, bom.size, payload.size)
        return combined
    }

    /**
     * Escapes a single CSV field according to RFC 4180.
     *
     * When [isTextField] and [neutralizeFormulaInjection] are both `true`, leading spreadsheet
     * formula trigger characters (`=`, `+`, `-`, `@`, `\t`, `\r`) are prefixed with `'`.
     */
    fun escapeField(
        value: String,
        isTextField: Boolean = true,
        neutralizeFormulaInjection: Boolean = true,
    ): String {
        val prepared = if (isTextField && neutralizeFormulaInjection && needsFormulaPrefix(value)) {
            "'$value"
        } else {
            value
        }
        val needsQuoting = prepared.any { ch -> ch == ',' || ch == '"' || ch == '\r' || ch == '\n' }
        return if (!needsQuoting) {
            prepared
        } else {
            buildString(prepared.length + 4) {
                append('"')
                for (ch in prepared) {
                    if (ch == '"') {
                        append("\"\"")
                    } else {
                        append(ch)
                    }
                }
                append('"')
            }
        }
    }

    /**
     * Parses RFC 4180 CSV bytes (stripping optional UTF-8 BOM) back into rows and fields.
     * Useful for round-trip verification and interoperability tests.
     */
    fun parseCsvBytes(bytes: ByteArray): List<List<String>> {
        val text = if (hasUtf8Bom(bytes)) {
            String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8)
        } else {
            String(bytes, StandardCharsets.UTF_8)
        }
        return parseCsvText(text)
    }

    /**
     * Parses RFC 4180 CSV text (supporting quoted commas, escaped quotes `""`, and embedded newlines)
     * into a list of field rows.
     */
    fun parseCsvText(csvText: String): List<List<String>> {
        if (csvText.isEmpty()) {
            return emptyList()
        }
        val state = CsvParserState()
        var index = 0
        while (index < csvText.length) {
            index = if (state.inQuotes) {
                state.consumeQuotedChar(csvText, index)
            } else {
                state.consumePlainChar(csvText, index)
            }
        }
        state.finishPendingRow()
        return state.rows
    }

    private class CsvParserState {
        val rows: MutableList<List<String>> = mutableListOf()
        private val currentRow: MutableList<String> = mutableListOf()
        private val field: StringBuilder = StringBuilder()
        var inQuotes: Boolean = false
            private set

        fun consumeQuotedChar(csvText: String, index: Int): Int {
            val ch = csvText[index]
            if (ch != '"') {
                field.append(ch)
                return index + 1
            }
            val nextIsQuote = index + 1 < csvText.length && csvText[index + 1] == '"'
            return if (nextIsQuote) {
                field.append('"')
                index + 2
            } else {
                inQuotes = false
                index + 1
            }
        }

        fun consumePlainChar(csvText: String, index: Int): Int {
            val ch = csvText[index]
            return when (ch) {
                '"' -> {
                    inQuotes = true
                    index + 1
                }
                ',' -> {
                    commitField()
                    index + 1
                }
                '\r' -> {
                    commitRow()
                    if (index + 1 < csvText.length && csvText[index + 1] == '\n') index + 2 else index + 1
                }
                '\n' -> {
                    commitRow()
                    index + 1
                }
                else -> {
                    field.append(ch)
                    index + 1
                }
            }
        }

        fun finishPendingRow() {
            if (field.isNotEmpty() || currentRow.isNotEmpty()) {
                commitRow()
            }
        }

        private fun commitField() {
            currentRow.add(field.toString())
            field.setLength(0)
        }

        private fun commitRow() {
            commitField()
            rows.add(currentRow.toList())
            currentRow.clear()
        }
    }

    private fun sortRecords(
        records: List<CsvTransactionRecord>,
        sortOrder: CsvRecordSortOrder,
    ): List<CsvTransactionRecord> = when (sortOrder) {
        CsvRecordSortOrder.CHRONOLOGICAL_ASC -> records.sortedWith(
            compareBy<CsvTransactionRecord>({ it.localDate }, { it.occurredAtEpochMillis }, { it.id }),
        )

        CsvRecordSortOrder.CHRONOLOGICAL_DESC -> records.sortedWith(
            compareByDescending<CsvTransactionRecord> { it.localDate }
                .thenByDescending { it.occurredAtEpochMillis }
                .thenByDescending { it.id },
        )
    }

    private fun buildRowFields(
        record: CsvTransactionRecord,
        options: YearlyCsvExportOptions,
    ): List<String> {
        val dateText = record.localDate.format(DATE_FORMATTER)
        val timeText = Instant.ofEpochMilli(record.occurredAtEpochMillis)
            .atZone(options.zoneId)
            .toLocalTime()
            .format(TIME_FORMATTER)
        val amountText = record.amount.formatYuan()
        val tagsText = record.tagNames.joinToString(TAG_SEPARATOR)
        val excludeText = if (record.excludeFromStats) "是" else "否"
        return listOf(
            dateText,
            timeText,
            transactionTypeLabel(record.type),
            amountText,
            record.categoryName,
            record.accountName,
            record.targetAccountName,
            record.merchant,
            tagsText,
            record.note,
            excludeText,
            record.refundOfId?.toString().orEmpty(),
            record.receiptRelativePath.orEmpty(),
            record.id.toString(),
        )
    }

    private fun appendRow(
        target: StringBuilder,
        fields: List<String>,
        textColumnMask: BooleanArray?,
        neutralizeFormulaInjection: Boolean,
    ) {
        for (i in fields.indices) {
            if (i > 0) {
                target.append(',')
            }
            val isText = textColumnMask?.get(i) ?: false
            target.append(
                escapeField(
                    value = fields[i],
                    isTextField = isText,
                    neutralizeFormulaInjection = neutralizeFormulaInjection,
                ),
            )
        }
        target.append(CRLF)
    }

    private fun needsFormulaPrefix(value: String): Boolean =
        value.isNotEmpty() && value[0] in FORMULA_TRIGGER_CHARS

    // Matches HEADERS indices: text columns (分类, 账户, 目标账户, 商户, 标签, 备注, 凭证路径) are true;
    // structured/numeric columns (日期, 时间, 类型, 金额(元), 不计入收支, 退款原记录ID, 记录ID) are false.
    private val TEXT_COLUMN_MASK: BooleanArray = booleanArrayOf(
        false,
        false,
        false,
        false,
        true,
        true,
        true,
        true,
        true,
        true,
        false,
        false,
        true,
        false,
    )
}

package com.nullcost.core.parser

import com.nullcost.core.model.AccountType
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import java.time.LocalDateTime

/**
 * Resolved semantic direction of a row parsed by [CustomBillParser].
 */
enum class CustomBillDirection {
    /** Expense (支出 / debit / out). */
    EXPENSE,

    /** Income (收入 / credit / in). */
    INCOME,

    /** Refund offsetting an expense (退款 / 退货 / refund). */
    REFUND,

    /** Neutral transfer, repayment, or non-counted flow (转账 / 还款 / 不计收支 / neutral). */
    NEUTRAL,
}

/**
 * Strategy controlling how [CustomBillParser] determines a row's direction.
 */
enum class CustomDirectionMode {
    /**
     * Automatic mode:
     * - Split expense/income columns resolve direction from the populated column (refined by
     *   [CustomColumnMapping.directionColumnIndex] if mapped for neutral/refund keywords).
     * - Otherwise, if [CustomColumnMapping.directionColumnIndex] is mapped, uses that column.
     * - Otherwise, falls back to [DEFAULT_DIRECTION].
     */
    AUTO,

    /** Strictly resolves direction from [CustomColumnMapping.directionColumnIndex]. */
    DIRECTION_COLUMN,

    /** Negative amounts map to [CustomBillDirection.EXPENSE]; positive amounts map to [CustomBillDirection.INCOME]. */
    SIGNED_AMOUNT,

    /**
     * Unsigned amounts use [CustomColumnMapping.defaultDirection]; explicit `-` / accounting `(x)` maps to
     * [CustomBillDirection.EXPENSE] and explicit `+` maps to [CustomBillDirection.INCOME].
     */
    DEFAULT_DIRECTION,
}

/**
 * File-level or configuration-level failure reasons returned by [CustomBillParser].
 */
enum class CustomBillFailureReason {
    EMPTY_INPUT,
    UNSUPPORTED_FORMAT,
    CORRUPT_ARCHIVE,
    SECURITY_LIMIT_EXCEEDED,
    UNSAFE_XML_CONTENT,
    MISSING_WORKSHEET,
    MALFORMED_XML,
    MALFORMED_CSV,
    INVALID_MAPPING,
    NO_DATA_ROWS,
}

internal fun BillReadFailureReason.toCustomFailureReason(): CustomBillFailureReason = when (this) {
    BillReadFailureReason.EMPTY_INPUT -> CustomBillFailureReason.EMPTY_INPUT
    BillReadFailureReason.UNSUPPORTED_FORMAT -> CustomBillFailureReason.UNSUPPORTED_FORMAT
    BillReadFailureReason.CORRUPT_ARCHIVE -> CustomBillFailureReason.CORRUPT_ARCHIVE
    BillReadFailureReason.SECURITY_LIMIT_EXCEEDED -> CustomBillFailureReason.SECURITY_LIMIT_EXCEEDED
    BillReadFailureReason.UNSAFE_XML_CONTENT -> CustomBillFailureReason.UNSAFE_XML_CONTENT
    BillReadFailureReason.MISSING_WORKSHEET -> CustomBillFailureReason.MISSING_WORKSHEET
    BillReadFailureReason.MALFORMED_XML -> CustomBillFailureReason.MALFORMED_XML
    BillReadFailureReason.MALFORMED_CSV -> CustomBillFailureReason.MALFORMED_CSV
}

/**
 * User-configurable column mapping for importing arbitrary CSV/XLSX financial tables.
 *
 * All row and column indices are 0-based against the logical rows returned by [CsvTableReader] /
 * [XlsxSheetReader] (row 0 = first row in the table).
 *
 * Required fields:
 * - [dateColumnIndex] AND EITHER [amountColumnIndex] OR split ([expenseAmountColumnIndex] + [incomeAmountColumnIndex]).
 */
data class CustomColumnMapping(
    val dateColumnIndex: Int,
    val amountColumnIndex: Int? = null,
    val expenseAmountColumnIndex: Int? = null,
    val incomeAmountColumnIndex: Int? = null,
    val headerRowIndex: Int = 0,
    val dataStartRowIndex: Int = headerRowIndex + 1,
    val sheetIndex: Int = 0,
    val directionColumnIndex: Int? = null,
    val directionMode: CustomDirectionMode = CustomDirectionMode.AUTO,
    val defaultDirection: CustomBillDirection = CustomBillDirection.EXPENSE,
    val categoryColumnIndex: Int? = null,
    val accountColumnIndex: Int? = null,
    val counterpartyColumnIndex: Int? = null,
    val noteColumnIndex: Int? = null,
    val tagColumnIndex: Int? = null,
    val customDatePattern: String? = null,
) {
    val usesSplitAmountColumns: Boolean
        get() = amountColumnIndex == null &&
            expenseAmountColumnIndex != null &&
            incomeAmountColumnIndex != null

    /**
     * Validates structural invariants and returns human-readable error descriptions (empty when valid).
     */
    fun validate(): List<String> {
        val issues = mutableListOf<String>()
        validateRowAndSheetBounds(issues)
        validateColumnIndices(issues)
        validateAmountAndDirectionConfig(issues)
        if (!customDatePattern.isNullOrBlank() &&
            CustomBillValueParsers.compileCustomDateFormatter(customDatePattern) == null
        ) {
            issues.add("自定义日期格式无效：$customDatePattern")
        }
        return issues
    }

    private fun validateRowAndSheetBounds(issues: MutableList<String>) {
        if (sheetIndex < 0) issues.add("工作表索引不能小于 0：$sheetIndex")
        if (headerRowIndex < 0) issues.add("表头行索引不能小于 0：$headerRowIndex")
        if (dataStartRowIndex < 0) issues.add("数据起始行索引不能小于 0：$dataStartRowIndex")
    }

    private fun validateColumnIndices(issues: MutableList<String>) {
        if (dateColumnIndex < 0) issues.add("日期列索引不能小于 0：$dateColumnIndex")
        val optionalCols = listOf(
            "金额列" to amountColumnIndex,
            "支出金额列" to expenseAmountColumnIndex,
            "收入金额列" to incomeAmountColumnIndex,
            "收支方向列" to directionColumnIndex,
            "分类列" to categoryColumnIndex,
            "账户列" to accountColumnIndex,
            "交易对方列" to counterpartyColumnIndex,
            "备注列" to noteColumnIndex,
            "标签列" to tagColumnIndex,
        )
        for ((label, index) in optionalCols) {
            if (index != null && index < 0) {
                issues.add("${label}索引不能小于 0：$index")
            }
        }
    }

    private fun validateAmountAndDirectionConfig(issues: MutableList<String>) {
        val hasSingle = amountColumnIndex != null
        val hasExpense = expenseAmountColumnIndex != null
        val hasIncome = incomeAmountColumnIndex != null
        when {
            hasSingle && (hasExpense || hasIncome) ->
                issues.add("不能同时配置单一金额列与拆分收支金额列")
            !hasSingle && !(hasExpense && hasIncome) ->
                issues.add("必须配置金额列，或同时配置支出金额列与收入金额列")
            hasExpense && hasIncome && expenseAmountColumnIndex == incomeAmountColumnIndex ->
                issues.add("支出金额列与收入金额列不能指向同一列")
        }
        if (directionMode == CustomDirectionMode.DIRECTION_COLUMN && directionColumnIndex == null) {
            issues.add("按方向列解析模式必须配置收支方向列")
        }
    }
}

/**
 * Structured preview of a CSV or XLSX file returned by [CustomBillParser.inspectTable]
 * for driving F-024's interactive column-mapping wizard.
 */
data class CustomBillTablePreview(
    val format: BillImportFormat,
    val detectedCharset: String? = null,
    val sheetIndex: Int = 0,
    val sheetName: String? = null,
    val sheetNames: List<String> = emptyList(),
    val suggestedHeaderRowIndex: Int = 0,
    val headers: List<String> = emptyList(),
    val sampleRows: List<BillTableRow> = emptyList(),
    val totalRowCount: Int = 0,
    val columnCount: Int = 0,
    val suggestedMapping: CustomColumnMapping? = null,
    val failureReason: CustomBillFailureReason? = null,
    val failureMessage: String? = null,
) {
    val isSuccess: Boolean
        get() = failureReason == null
}

/**
 * Single validated transaction entry parsed by [CustomBillParser].
 *
 * Accounting invariants:
 * - [amount] is always exact strictly-positive integer `Long` cents ([Money]).
 * - Neutral flows (`转账`, `还款`, `不计收支`, `内部转账`, `transfer`, `repayment`, `neutral`)
 *   always set [isNeutral] = true and [excludeFromStats] = true.
 * - Refund rows map to [TransactionType.REFUND] with [isRefund] = true and [excludeFromStats] = false.
 */
data class CustomBillEntry(
    val rowNumber: Int,
    val occurredAt: LocalDateTime,
    val occurredAtEpochMillis: Long,
    val localDateEpochDay: Long,
    val hasExplicitTime: Boolean,
    val transactionType: TransactionType,
    val direction: CustomBillDirection,
    val rawDirection: String = "",
    val amount: Money,
    val categoryName: String = "",
    val accountName: String = "",
    val accountTypeHint: AccountType? = null,
    val counterparty: String = "",
    val note: String = "",
    val tags: List<String> = emptyList(),
    val isNeutral: Boolean = false,
    val isRefund: Boolean = false,
    val excludeFromStats: Boolean = false,
) {
    init {
        require(rowNumber >= 1) { "Row number must be >= 1, got $rowNumber" }
        require(amount.cents > 0L) { "Parsed custom bill amount must be strictly positive, got ${amount.cents}" }
    }
}

/**
 * Complete result of parsing a custom CSV or XLSX table with a [CustomColumnMapping].
 */
data class CustomBillParseResult(
    val format: BillImportFormat,
    val entries: List<CustomBillEntry>,
    val malformedRows: List<BillRowError> = emptyList(),
    val skippedRowCount: Int = 0,
    val detectedCharset: String? = null,
    val sheetName: String? = null,
    val sheetNames: List<String> = emptyList(),
    val headerRowNumber: Int? = null,
    val failureReason: CustomBillFailureReason? = null,
    val failureMessage: String? = null,
) {
    val isSuccess: Boolean
        get() = failureReason == null

    val hasEntries: Boolean
        get() = entries.isNotEmpty()
}

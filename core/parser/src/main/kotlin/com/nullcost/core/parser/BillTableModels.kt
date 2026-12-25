package com.nullcost.core.parser

/**
 * Supported tabular file formats for historical bill imports.
 */
enum class BillImportFormat {
    CSV,
    XLSX,
}

/**
 * A single logical row extracted from a CSV or XLSX source with its 1-based physical row number.
 */
data class BillTableRow(
    val rowNumber: Int,
    val cells: List<String>,
) {
    init {
        require(rowNumber >= 1) { "Row number must be >= 1, got $rowNumber" }
    }
}

/**
 * Tabular rows read from a CSV or XLSX document.
 *
 * @property usesDate1904 true when an XLSX workbook uses Excel's legacy 1904 date system.
 * @property detectedCharset canonical charset name when auto-detected or explicitly decoded from CSV bytes.
 * @property sheetIndex 0-based worksheet index read from an XLSX workbook.
 * @property sheetNames ordered worksheet names declared in an XLSX workbook.
 */
data class BillTableReadResult(
    val format: BillImportFormat,
    val rows: List<BillTableRow>,
    val sheetName: String? = null,
    val usesDate1904: Boolean = false,
    val detectedCharset: String? = null,
    val sheetIndex: Int = 0,
    val sheetNames: List<String> = emptyList(),
)

/**
 * Failure categories when reading raw CSV or XLSX containers.
 */
enum class BillReadFailureReason {
    EMPTY_INPUT,
    UNSUPPORTED_FORMAT,
    CORRUPT_ARCHIVE,
    SECURITY_LIMIT_EXCEEDED,
    UNSAFE_XML_CONTENT,
    MISSING_WORKSHEET,
    MALFORMED_XML,
    MALFORMED_CSV,
}

/**
 * Structured outcome of reading a tabular bill file without exception-driven control flow.
 */
sealed interface BillTableReadOutcome {
    data class Success(val table: BillTableReadResult) : BillTableReadOutcome

    data class Failure(
        val reason: BillReadFailureReason,
        val message: String,
    ) : BillTableReadOutcome
}

/**
 * Structured row-level parse error collected while tolerating malformed individual rows.
 */
data class BillRowError(
    val rowNumber: Int,
    val rawRow: List<String>,
    val reason: String,
) {
    init {
        require(rowNumber >= 1) { "Row number must be >= 1, got $rowNumber" }
    }
}

/**
 * File-level failure reasons when parsing a bill document.
 */
enum class BillFailureReason {
    EMPTY_INPUT,
    UNSUPPORTED_FORMAT,
    CORRUPT_ARCHIVE,
    SECURITY_LIMIT_EXCEEDED,
    UNSAFE_XML_CONTENT,
    MISSING_WORKSHEET,
    MALFORMED_XML,
    MALFORMED_CSV,
    MISSING_HEADER,
}

internal fun BillReadFailureReason.toBillFailureReason(): BillFailureReason = when (this) {
    BillReadFailureReason.EMPTY_INPUT -> BillFailureReason.EMPTY_INPUT
    BillReadFailureReason.UNSUPPORTED_FORMAT -> BillFailureReason.UNSUPPORTED_FORMAT
    BillReadFailureReason.CORRUPT_ARCHIVE -> BillFailureReason.CORRUPT_ARCHIVE
    BillReadFailureReason.SECURITY_LIMIT_EXCEEDED -> BillFailureReason.SECURITY_LIMIT_EXCEEDED
    BillReadFailureReason.UNSAFE_XML_CONTENT -> BillFailureReason.UNSAFE_XML_CONTENT
    BillReadFailureReason.MISSING_WORKSHEET -> BillFailureReason.MISSING_WORKSHEET
    BillReadFailureReason.MALFORMED_XML -> BillFailureReason.MALFORMED_XML
    BillReadFailureReason.MALFORMED_CSV -> BillFailureReason.MALFORMED_CSV
}

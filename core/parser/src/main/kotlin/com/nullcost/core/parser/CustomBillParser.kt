package com.nullcost.core.parser

import java.nio.charset.Charset
import java.time.ZoneId

/**
 * Pure-JVM customizable CSV/XLSX bill inspection and column-mapping engine.
 *
 * Designed for F-024's interactive import wizard:
 * 1. Call [inspectTable] to auto-detect CSV/XLSX format, charset (`UTF-8 BOM` -> strict `UTF-8` -> `GB18030`),
 *    XLSX sheet names, suggested header row, sample rows, and an auto-suggested [CustomColumnMapping].
 * 2. Call [parse] with the user-confirmed [CustomColumnMapping] to obtain exact integer-cent [CustomBillEntry]
 *    records plus tolerant row-level [CustomBillParseResult.malformedRows] error reports.
 */
object CustomBillParser {
    val DEFAULT_ZONE_ID: ZoneId = ZoneId.of("Asia/Shanghai")
    const val DEFAULT_MAX_SAMPLE_ROWS: Int = 8

    fun inspectTable(
        bytes: ByteArray,
        fileName: String? = null,
        formatHint: BillImportFormat? = null,
        sheetIndex: Int = 0,
        headerRowIndexOverride: Int? = null,
        maxSampleRows: Int = DEFAULT_MAX_SAMPLE_ROWS,
        charset: Charset? = null,
        csvLimits: CsvLimits = CsvLimits(),
        xlsxLimits: XlsxLimits = XlsxLimits(),
    ): CustomBillTablePreview {
        val readResult = readRawTable(
            bytes = bytes,
            fileName = fileName,
            formatHint = formatHint,
            sheetIndex = sheetIndex,
            charset = charset,
            csvLimits = csvLimits,
            xlsxLimits = xlsxLimits,
        )
        return when (readResult) {
            is RawReadResult.Success -> inspectTable(
                table = readResult.table,
                headerRowIndexOverride = headerRowIndexOverride,
                maxSampleRows = maxSampleRows,
            )
            is RawReadResult.Failure -> CustomBillTablePreview(
                format = readResult.format,
                sheetIndex = sheetIndex,
                failureReason = readResult.reason,
                failureMessage = readResult.message,
            )
        }
    }

    fun inspectTable(
        table: BillTableReadResult,
        headerRowIndexOverride: Int? = null,
        maxSampleRows: Int = DEFAULT_MAX_SAMPLE_ROWS,
    ): CustomBillTablePreview {
        if (table.rows.isEmpty()) {
            return CustomBillTablePreview(
                format = table.format,
                detectedCharset = table.detectedCharset,
                sheetIndex = table.sheetIndex,
                sheetName = table.sheetName,
                sheetNames = table.sheetNames,
                failureReason = CustomBillFailureReason.EMPTY_INPUT,
                failureMessage = "表格不含任何数据行",
            )
        }
        val safeSampleCount = maxSampleRows.coerceAtLeast(0)
        val headerIndex = resolvePreviewHeaderIndex(table.rows, headerRowIndexOverride)
        val headerCells = table.rows[headerIndex].cells.map(BillValueParsers::cleanCellText)
        val sampleRows = collectSampleRows(table.rows, startIndex = headerIndex + 1, limit = safeSampleCount)
        val columnCount = maxOf(
            headerCells.size,
            sampleRows.maxOfOrNull { it.cells.size } ?: 0,
        )
        val paddedHeaders = if (headerCells.size >= columnCount) {
            headerCells
        } else {
            headerCells + List(columnCount - headerCells.size) { "" }
        }
        val suggestedMapping = CustomBillHeaderHeuristics.suggestMapping(
            rows = table.rows,
            headerRowIndex = headerIndex,
            sheetIndex = table.sheetIndex,
            allowXlsxNumericVariants = table.format == BillImportFormat.XLSX,
        )
        return CustomBillTablePreview(
            format = table.format,
            detectedCharset = table.detectedCharset,
            sheetIndex = table.sheetIndex,
            sheetName = table.sheetName,
            sheetNames = table.sheetNames,
            suggestedHeaderRowIndex = headerIndex,
            headers = paddedHeaders,
            sampleRows = sampleRows,
            totalRowCount = table.rows.size,
            columnCount = columnCount,
            suggestedMapping = suggestedMapping,
        )
    }

    fun parse(
        bytes: ByteArray,
        mapping: CustomColumnMapping,
        fileName: String? = null,
        formatHint: BillImportFormat? = null,
        charset: Charset? = null,
        zoneId: ZoneId = DEFAULT_ZONE_ID,
        csvLimits: CsvLimits = CsvLimits(),
        xlsxLimits: XlsxLimits = XlsxLimits(),
    ): CustomBillParseResult {
        val readResult = readRawTable(
            bytes = bytes,
            fileName = fileName,
            formatHint = formatHint,
            sheetIndex = mapping.sheetIndex,
            charset = charset,
            csvLimits = csvLimits,
            xlsxLimits = xlsxLimits,
        )
        return when (readResult) {
            is RawReadResult.Success -> parseTable(readResult.table, mapping, zoneId)
            is RawReadResult.Failure -> failureParseResult(
                format = readResult.format,
                reason = readResult.reason,
                message = readResult.message,
            )
        }
    }

    fun parseCsv(
        bytes: ByteArray,
        mapping: CustomColumnMapping,
        charset: Charset? = null,
        zoneId: ZoneId = DEFAULT_ZONE_ID,
        limits: CsvLimits = CsvLimits(),
    ): CustomBillParseResult = when (val outcome = CsvTableReader.readAutoDetect(bytes, charset, limits)) {
        is BillTableReadOutcome.Success -> parseTable(outcome.table, mapping, zoneId)
        is BillTableReadOutcome.Failure -> failureParseResult(
            format = BillImportFormat.CSV,
            reason = outcome.reason.toCustomFailureReason(),
            message = outcome.message,
        )
    }

    fun parseCsv(
        text: String,
        mapping: CustomColumnMapping,
        zoneId: ZoneId = DEFAULT_ZONE_ID,
        limits: CsvLimits = CsvLimits(),
    ): CustomBillParseResult = when (val outcome = CsvTableReader.read(text, limits)) {
        is BillTableReadOutcome.Success -> parseTable(outcome.table, mapping, zoneId)
        is BillTableReadOutcome.Failure -> failureParseResult(
            format = BillImportFormat.CSV,
            reason = outcome.reason.toCustomFailureReason(),
            message = outcome.message,
        )
    }

    fun parseXlsx(
        bytes: ByteArray,
        mapping: CustomColumnMapping,
        zoneId: ZoneId = DEFAULT_ZONE_ID,
        limits: XlsxLimits = XlsxLimits(),
    ): CustomBillParseResult = when (val outcome = XlsxSheetReader.readSheet(bytes, mapping.sheetIndex, limits)) {
        is BillTableReadOutcome.Success -> parseTable(outcome.table, mapping, zoneId)
        is BillTableReadOutcome.Failure -> failureParseResult(
            format = BillImportFormat.XLSX,
            reason = outcome.reason.toCustomFailureReason(),
            message = outcome.message,
        )
    }

    fun parseTable(
        table: BillTableReadResult,
        mapping: CustomColumnMapping,
        zoneId: ZoneId = DEFAULT_ZONE_ID,
    ): CustomBillParseResult {
        val validationErrors = mapping.validate()
        if (validationErrors.isNotEmpty()) {
            return failureParseResult(
                format = table.format,
                reason = CustomBillFailureReason.INVALID_MAPPING,
                message = validationErrors.joinToString("；"),
                table = table,
            )
        }
        if (table.rows.isEmpty()) {
            return failureParseResult(
                format = table.format,
                reason = CustomBillFailureReason.EMPTY_INPUT,
                message = "账单表格不含任何数据行",
                table = table,
            )
        }
        if (mapping.dataStartRowIndex >= table.rows.size) {
            return failureParseResult(
                format = table.format,
                reason = CustomBillFailureReason.NO_DATA_ROWS,
                message = "数据起始行索引 ${mapping.dataStartRowIndex} 超出总行数 ${table.rows.size}",
                table = table,
            )
        }

        val customFormatter = mapping.customDatePattern?.takeIf { it.isNotBlank() }
            ?.let(CustomBillValueParsers::compileCustomDateFormatter)
        val rowParser = CustomBillRowParser(
            mapping = mapping,
            zoneId = zoneId,
            customDateFormatter = customFormatter,
            allowXlsxNumericVariants = table.format == BillImportFormat.XLSX,
            usesDate1904 = table.usesDate1904,
        )
        return rowParser.parseAll(table)
    }

    private sealed interface RawReadResult {
        data class Success(val table: BillTableReadResult) : RawReadResult
        data class Failure(
            val format: BillImportFormat,
            val reason: CustomBillFailureReason,
            val message: String,
        ) : RawReadResult
    }

    private fun readRawTable(
        bytes: ByteArray,
        fileName: String?,
        formatHint: BillImportFormat?,
        sheetIndex: Int,
        charset: Charset?,
        csvLimits: CsvLimits,
        xlsxLimits: XlsxLimits,
    ): RawReadResult {
        val lowerName = fileName?.trim()?.lowercase().orEmpty()
        val preflightFailure = checkRawInputPreflight(bytes, lowerName, formatHint)
        if (preflightFailure != null) return preflightFailure

        val resolvedFormat = resolveFormat(bytes, lowerName, formatHint)
        val outcome = when (resolvedFormat) {
            BillImportFormat.XLSX -> XlsxSheetReader.readSheet(bytes, sheetIndex, xlsxLimits)
            BillImportFormat.CSV -> CsvTableReader.readAutoDetect(bytes, charset, csvLimits)
        }
        return when (outcome) {
            is BillTableReadOutcome.Success -> RawReadResult.Success(outcome.table)
            is BillTableReadOutcome.Failure -> RawReadResult.Failure(
                format = resolvedFormat,
                reason = outcome.reason.toCustomFailureReason(),
                message = outcome.message,
            )
        }
    }

    private fun checkRawInputPreflight(
        bytes: ByteArray,
        lowerName: String,
        formatHint: BillImportFormat?,
    ): RawReadResult.Failure? = when {
        bytes.isEmpty() -> RawReadResult.Failure(
            format = formatHint ?: if (lowerName.endsWith(".xlsx") || lowerName.endsWith(".xls")) {
                BillImportFormat.XLSX
            } else {
                BillImportFormat.CSV
            },
            reason = CustomBillFailureReason.EMPTY_INPUT,
            message = "账单文件内容为空",
        )
        formatHint == null && !XlsxSheetReader.isZipContainer(bytes) && lowerName.endsWith(".xls") ->
            RawReadResult.Failure(
                format = BillImportFormat.XLSX,
                reason = CustomBillFailureReason.UNSUPPORTED_FORMAT,
                message = "不支持旧版二进制 .xls 格式，请另存为 .xlsx 或 .csv 文件",
            )
        else -> null
    }

    private fun resolveFormat(
        bytes: ByteArray,
        lowerName: String,
        formatHint: BillImportFormat?,
    ): BillImportFormat = formatHint ?: when {
        XlsxSheetReader.isZipContainer(bytes) || lowerName.endsWith(".xlsx") -> BillImportFormat.XLSX
        else -> BillImportFormat.CSV
    }

    private fun resolvePreviewHeaderIndex(
        rows: List<BillTableRow>,
        override: Int?,
    ): Int = if (override != null && override in rows.indices) {
        override
    } else {
        CustomBillHeaderHeuristics.locateSuggestedHeaderRow(rows)
    }

    private fun collectSampleRows(
        rows: List<BillTableRow>,
        startIndex: Int,
        limit: Int,
    ): List<BillTableRow> {
        if (limit <= 0 || startIndex >= rows.size) return emptyList()
        val samples = mutableListOf<BillTableRow>()
        for (i in startIndex until rows.size) {
            if (samples.size >= limit) break
            val row = rows[i]
            if (!CustomBillDirectionClassifier.isBlankOrDecorativeRow(row.cells)) {
                samples.add(row)
            }
        }
        return samples
    }

    private fun failureParseResult(
        format: BillImportFormat,
        reason: CustomBillFailureReason,
        message: String,
        table: BillTableReadResult? = null,
    ): CustomBillParseResult = CustomBillParseResult(
        format = format,
        entries = emptyList(),
        detectedCharset = table?.detectedCharset,
        sheetName = table?.sheetName,
        sheetNames = table?.sheetNames.orEmpty(),
        failureReason = reason,
        failureMessage = message,
    )
}

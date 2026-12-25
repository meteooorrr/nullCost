package com.nullcost.core.parser

import com.nullcost.core.model.Money
import java.nio.charset.Charset
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Pure-JVM parser for official Alipay exported bills (`支付宝交易记录明细查询` / `电子客户回单`)
 * in CSV (GBK/GB18030, UTF-8, UTF-8 BOM) and XLSX formats.
 *
 * Key behavior:
 * - Auto-detects UTF-8 BOM, strict UTF-8, and GB18030 (superset of GBK) unless an explicit charset is given.
 * - Supports BOTH modern Alipay app exports (`交易时间`, `交易分类`, `商品说明`, `收/付款方式`, ...)
 *   and classic/legacy web exports (`交易号`, `交易创建时间`, `商品名称`, `金额（元）`, `成功退款（元）`, `资金状态`, ...).
 * - Trims Alipay's trailing whitespace/tabs across headers and data cells, skips preamble summary lines,
 *   and stops cleanly at trailing footer/summary lines without reporting them as malformed data rows.
 * - Routes closed/unpaid/failed/cancelled rows into [AlipayBillParseResult.skippedRows] while keeping
 *   [AlipayBillParseResult.entries] clean and strictly positive in exact integer `Long` cents ([Money]).
 */
object AlipayBillParser {
    val DEFAULT_ZONE_ID: ZoneId = ZoneId.of("Asia/Shanghai")

    /**
     * Auto-detects XLSX (via ZIP magic bytes or `.xlsx` extension) vs CSV (with charset auto-detection)
     * and parses the official Alipay bill.
     */
    fun parse(
        bytes: ByteArray,
        fileName: String? = null,
        charset: Charset? = null,
        zoneId: ZoneId = DEFAULT_ZONE_ID,
        csvLimits: CsvLimits = CsvLimits(),
        xlsxLimits: XlsxLimits = XlsxLimits(),
    ): AlipayBillParseResult {
        if (bytes.isEmpty()) {
            val lower = fileName?.trim()?.lowercase().orEmpty()
            val expectedFormat = if (lower.endsWith(".xlsx") || lower.endsWith(".xls")) {
                BillImportFormat.XLSX
            } else {
                BillImportFormat.CSV
            }
            return failureResult(expectedFormat, BillFailureReason.EMPTY_INPUT, "账单文件内容为空")
        }
        val lowerName = fileName?.trim()?.lowercase().orEmpty()
        return when {
            XlsxSheetReader.isZipContainer(bytes) -> parseXlsx(bytes, zoneId, xlsxLimits)
            lowerName.endsWith(".xlsx") -> parseXlsx(bytes, zoneId, xlsxLimits)
            lowerName.endsWith(".xls") -> failureResult(
                format = BillImportFormat.XLSX,
                reason = BillFailureReason.UNSUPPORTED_FORMAT,
                message = "不支持旧版二进制 .xls 格式，请导出 .xlsx 或 .csv 支付宝账单",
            )
            else -> parseCsv(bytes, charset, zoneId, csvLimits)
        }
    }

    fun parseCsv(
        bytes: ByteArray,
        charset: Charset? = null,
        zoneId: ZoneId = DEFAULT_ZONE_ID,
        limits: CsvLimits = CsvLimits(),
    ): AlipayBillParseResult = when (val outcome = CsvTableReader.readAutoDetect(bytes, charset, limits)) {
        is BillTableReadOutcome.Success -> parseTable(outcome.table, zoneId)
        is BillTableReadOutcome.Failure -> failureResult(
            format = BillImportFormat.CSV,
            reason = outcome.reason.toBillFailureReason(),
            message = outcome.message,
        )
    }

    fun parseCsv(
        text: String,
        zoneId: ZoneId = DEFAULT_ZONE_ID,
        limits: CsvLimits = CsvLimits(),
    ): AlipayBillParseResult = when (val outcome = CsvTableReader.read(text, limits)) {
        is BillTableReadOutcome.Success -> parseTable(outcome.table, zoneId)
        is BillTableReadOutcome.Failure -> failureResult(
            format = BillImportFormat.CSV,
            reason = outcome.reason.toBillFailureReason(),
            message = outcome.message,
        )
    }

    fun parseXlsx(
        bytes: ByteArray,
        zoneId: ZoneId = DEFAULT_ZONE_ID,
        limits: XlsxLimits = XlsxLimits(),
    ): AlipayBillParseResult = when (val outcome = XlsxSheetReader.readFirstSheet(bytes, limits)) {
        is BillTableReadOutcome.Success -> parseTable(outcome.table, zoneId)
        is BillTableReadOutcome.Failure -> failureResult(
            format = BillImportFormat.XLSX,
            reason = outcome.reason.toBillFailureReason(),
            message = outcome.message,
        )
    }

    fun parseTable(
        table: BillTableReadResult,
        zoneId: ZoneId = DEFAULT_ZONE_ID,
    ): AlipayBillParseResult {
        if (table.rows.isEmpty()) {
            return failureResult(table.format, BillFailureReason.EMPTY_INPUT, "账单表格不含任何数据行")
        }
        val headerMatch = AlipayHeaderMatcher.locateHeaderRow(table.rows)
            ?: return failureResult(
                format = table.format,
                reason = BillFailureReason.MISSING_HEADER,
                message = "未找到有效的支付宝账单表头（需包含交易时间/交易创建时间、收/支、金额等列）",
            )

        val rowParser = AlipayRowParser(
            columns = headerMatch.columns,
            zoneId = zoneId,
            allowXlsxNumericVariants = table.format == BillImportFormat.XLSX,
            usesDate1904 = table.usesDate1904,
        )
        val entries = mutableListOf<AlipayBillEntry>()
        val skippedRows = mutableListOf<AlipaySkippedRow>()
        val errors = mutableListOf<BillRowError>()
        val footerRows = mutableListOf<BillTableRow>()
        var inFooter = false

        for (index in (headerMatch.rowIndex + 1) until table.rows.size) {
            val row = table.rows[index]
            when {
                inFooter -> if (!AlipayBillMetadataParser.isBlankRow(row)) footerRows.add(row)
                AlipayBillMetadataParser.isBlankRow(row) -> Unit
                shouldEnterFooter(
                    row = row,
                    allRows = table.rows,
                    rowIndex = index,
                    hasSeenDataRows = entries.isNotEmpty() || skippedRows.isNotEmpty() || errors.isNotEmpty(),
                ) -> {
                    inFooter = true
                    footerRows.add(row)
                }
                AlipayBillMetadataParser.isSeparatorRow(row) -> Unit
                else -> rowParser.parseRow(row, entries, skippedRows, errors)
            }
        }

        val metadata = AlipayBillMetadataParser.extractMetadata(
            preambleRows = table.rows.subList(0, headerMatch.rowIndex),
            footerRows = footerRows,
            detectedCharset = table.detectedCharset,
        )
        return AlipayBillParseResult(
            format = table.format,
            entries = entries,
            skippedRows = skippedRows,
            errors = errors,
            metadata = metadata,
            schema = headerMatch.schema,
            headerRowNumber = headerMatch.rowNumber,
        )
    }

    private fun shouldEnterFooter(
        row: BillTableRow,
        allRows: List<BillTableRow>,
        rowIndex: Int,
        hasSeenDataRows: Boolean,
    ): Boolean = when {
        AlipayBillMetadataParser.isFooterStartRow(row) -> true
        !AlipayBillMetadataParser.isSeparatorRow(row) -> false
        hasSeenDataRows -> true
        else -> {
            val nextNonBlank = allRows.subList(rowIndex + 1, allRows.size)
                .firstOrNull { !AlipayBillMetadataParser.isBlankRow(it) }
            nextNonBlank != null && AlipayBillMetadataParser.isFooterStartRow(nextNonBlank)
        }
    }

    private fun failureResult(
        format: BillImportFormat,
        reason: BillFailureReason,
        message: String,
    ): AlipayBillParseResult = AlipayBillParseResult(
        format = format,
        entries = emptyList(),
        failureReason = reason,
        failureMessage = message,
    )
}

internal data class AlipayColumnMap(
    val timeIndex: Int,
    val secondaryTimeIndex: Int?,
    val tertiaryTimeIndex: Int?,
    val categoryIndex: Int?,
    val counterpartyIndex: Int?,
    val counterpartyAccountIndex: Int?,
    val productIndex: Int?,
    val directionIndex: Int,
    val amountIndex: Int,
    val paymentMethodIndex: Int?,
    val statusIndex: Int?,
    val transactionNoIndex: Int?,
    val merchantOrderNoIndex: Int?,
    val remarkIndex: Int?,
    val fundStatusIndex: Int?,
    val serviceFeeIndex: Int?,
    val refundAmountIndex: Int?,
)

internal data class AlipayHeaderMatch(
    val rowIndex: Int,
    val rowNumber: Int,
    val schema: AlipayBillSchema,
    val columns: AlipayColumnMap,
)

internal object AlipayHeaderMatcher {
    private val WHITESPACE_REGEX = Regex("""\s+""")
    private val MODERN_MARKER_HEADERS = listOf(
        "交易分类",
        "商品说明",
        "收/付款方式",
        "交易状态",
        "交易订单号",
        "商家订单号",
        "对方账号",
    )
    private val LEGACY_MARKER_HEADERS = listOf(
        "交易创建时间",
        "交易号",
        "商品名称",
        "资金状态",
        "成功退款(元)",
    )

    fun locateHeaderRow(rows: List<BillTableRow>): AlipayHeaderMatch? {
        for ((index, row) in rows.withIndex()) {
            val matched = matchHeaderRow(row.cells, index, row.rowNumber)
            if (matched != null) return matched
        }
        return null
    }

    private fun matchHeaderRow(
        cells: List<String>,
        rowIndex: Int,
        rowNumber: Int,
    ): AlipayHeaderMatch? {
        val indexByHeader = linkedMapOf<String, Int>()
        for ((idx, cell) in cells.withIndex()) {
            val normalized = BillValueParsers.cleanCellText(cell)
                .replace('（', '(')
                .replace('）', ')')
                .replace(WHITESPACE_REGEX, "")
            if (normalized.isNotEmpty() && normalized !in indexByHeader) {
                indexByHeader[normalized] = idx
            }
        }
        return matchLegacySchema(indexByHeader, rowIndex, rowNumber)
            ?: matchModernSchema(indexByHeader, rowIndex, rowNumber)
    }

    private fun matchModernSchema(
        indexByHeader: Map<String, Int>,
        rowIndex: Int,
        rowNumber: Int,
    ): AlipayHeaderMatch? {
        val timeIdx = indexByHeader["交易时间"]
        val directionIdx = firstColumn(indexByHeader, "收/支", "收支")
        val amountIdx = firstColumn(indexByHeader, "金额", "金额(元)")
        val hasAlipayColumn = MODERN_MARKER_HEADERS.any { it in indexByHeader }
        val isWeChatOnlyHeader = "交易单号" in indexByHeader && "当前状态" in indexByHeader
        val validHeader = timeIdx != null &&
            directionIdx != null &&
            amountIdx != null &&
            (hasAlipayColumn || ("交易对方" in indexByHeader && !isWeChatOnlyHeader))
        if (!validHeader) return null

        val columns = buildColumnMap(
            indexByHeader = indexByHeader,
            timeIndex = timeIdx!!,
            secondaryTimeIndex = null,
            tertiaryTimeIndex = null,
            directionIndex = directionIdx!!,
            amountIndex = amountIdx!!,
            preferLegacyAliases = false,
        )
        return AlipayHeaderMatch(
            rowIndex = rowIndex,
            rowNumber = rowNumber,
            schema = AlipayBillSchema.MODERN,
            columns = columns,
        )
    }

    private fun matchLegacySchema(
        indexByHeader: Map<String, Int>,
        rowIndex: Int,
        rowNumber: Int,
    ): AlipayHeaderMatch? {
        val primaryTimeIdx = firstColumn(indexByHeader, "交易创建时间", "付款时间")
        val directionIdx = firstColumn(indexByHeader, "收/支", "收支")
        val amountIdx = firstColumn(indexByHeader, "金额(元)", "金额")
        val hasLegacyMarker = LEGACY_MARKER_HEADERS.any { it in indexByHeader }
        val missingRequired = primaryTimeIdx == null || directionIdx == null || amountIdx == null
        if (missingRequired || !hasLegacyMarker) {
            return null
        }

        val paidTimeIdx = indexByHeader["付款时间"]?.takeIf { it != primaryTimeIdx }
        val columns = buildColumnMap(
            indexByHeader = indexByHeader,
            timeIndex = primaryTimeIdx,
            secondaryTimeIndex = paidTimeIdx,
            tertiaryTimeIndex = indexByHeader["最近修改时间"],
            directionIndex = directionIdx,
            amountIndex = amountIdx,
            preferLegacyAliases = true,
        )
        return AlipayHeaderMatch(
            rowIndex = rowIndex,
            rowNumber = rowNumber,
            schema = AlipayBillSchema.LEGACY,
            columns = columns,
        )
    }

    private fun buildColumnMap(
        indexByHeader: Map<String, Int>,
        timeIndex: Int,
        secondaryTimeIndex: Int?,
        tertiaryTimeIndex: Int?,
        directionIndex: Int,
        amountIndex: Int,
        preferLegacyAliases: Boolean,
    ): AlipayColumnMap = AlipayColumnMap(
        timeIndex = timeIndex,
        secondaryTimeIndex = secondaryTimeIndex,
        tertiaryTimeIndex = tertiaryTimeIndex,
        categoryIndex = if (preferLegacyAliases) {
            firstColumn(indexByHeader, "类型", "交易分类")
        } else {
            firstColumn(indexByHeader, "交易分类", "类型")
        },
        counterpartyIndex = indexByHeader["交易对方"],
        counterpartyAccountIndex = indexByHeader["对方账号"],
        productIndex = if (preferLegacyAliases) {
            firstColumn(indexByHeader, "商品名称", "商品说明")
        } else {
            firstColumn(indexByHeader, "商品说明", "商品名称")
        },
        directionIndex = directionIndex,
        amountIndex = amountIndex,
        paymentMethodIndex = firstColumn(indexByHeader, "收/付款方式", "付款方式", "支付方式"),
        statusIndex = indexByHeader["交易状态"],
        transactionNoIndex = if (preferLegacyAliases) {
            firstColumn(indexByHeader, "交易号", "交易订单号")
        } else {
            firstColumn(indexByHeader, "交易订单号", "交易号")
        },
        merchantOrderNoIndex = indexByHeader["商家订单号"],
        remarkIndex = indexByHeader["备注"],
        fundStatusIndex = indexByHeader["资金状态"],
        serviceFeeIndex = firstColumn(indexByHeader, "服务费(元)", "服务费"),
        refundAmountIndex = firstColumn(indexByHeader, "成功退款(元)", "成功退款"),
    )

    private fun firstColumn(indexByHeader: Map<String, Int>, vararg names: String): Int? =
        names.firstNotNullOfOrNull(indexByHeader::get)
}

internal class AlipayRowParser(
    private val columns: AlipayColumnMap,
    private val zoneId: ZoneId,
    private val allowXlsxNumericVariants: Boolean,
    private val usesDate1904: Boolean,
) {
    fun parseRow(
        row: BillTableRow,
        entries: MutableList<AlipayBillEntry>,
        skippedRows: MutableList<AlipaySkippedRow>,
        errors: MutableList<BillRowError>,
    ) {
        val status = cellAt(row.cells, columns.statusIndex)
        val fundStatus = cellAt(row.cells, columns.fundStatusIndex)
        val skipReason = AlipayBillClassifier.detectSkipReason(status, fundStatus)
        if (skipReason != null) {
            skippedRows.add(buildSkippedRow(row, skipReason, status, fundStatus))
            return
        }

        val parsed = parseActiveEntry(row, status, fundStatus)
        if (parsed.entry != null) {
            entries.add(parsed.entry)
        } else {
            errors.add(BillRowError(row.rowNumber, row.cells, parsed.error ?: "无法解析的账单行"))
        }
    }

    private data class ParsedRowOutcome(
        val entry: AlipayBillEntry? = null,
        val error: String? = null,
    )

    private fun parseActiveEntry(
        row: BillTableRow,
        status: String,
        fundStatus: String,
    ): ParsedRowOutcome {
        val rawTime = resolveRawTimestamp(row.cells)
        val occurredAt = parseTimestamp(rawTime)
        val rawDirection = cellAt(row.cells, columns.directionIndex)
        val direction = AlipayBillClassifier.parseDirection(rawDirection)
        val amountResult = direction?.let { resolveRowAmount(cellAt(row.cells, columns.amountIndex), it) }
        val feeResult = parseOptionalNonNegativeAmount(cellAt(row.cells, columns.serviceFeeIndex), "服务费")
        val refundResult = parseOptionalNonNegativeAmount(cellAt(row.cells, columns.refundAmountIndex), "成功退款")

        val validationError = when {
            occurredAt == null -> "无效的交易时间: '$rawTime'"
            direction == null -> "无法识别的收/支方向: '$rawDirection'"
            amountResult?.error != null -> amountResult.error
            feeResult.error != null -> feeResult.error
            refundResult.error != null -> refundResult.error
            else -> null
        }
        return if (validationError != null) {
            ParsedRowOutcome(error = validationError)
        } else {
            ParsedRowOutcome(
                entry = buildEntry(
                    row = row,
                    occurredAt = occurredAt!!,
                    direction = direction!!,
                    rawDirection = rawDirection,
                    amount = amountResult!!.amount!!,
                    status = status,
                    fundStatus = fundStatus,
                    serviceFee = feeResult.amount,
                    refundAmount = refundResult.amount,
                ),
            )
        }
    }

    @Suppress("LongParameterList")
    private fun buildEntry(
        row: BillTableRow,
        occurredAt: LocalDateTime,
        direction: AlipayBillDirection,
        rawDirection: String,
        amount: Money,
        status: String,
        fundStatus: String,
        serviceFee: Money?,
        refundAmount: Money?,
    ): AlipayBillEntry {
        val categoryName = cleanOptionalPlaceholder(cellAt(row.cells, columns.categoryIndex))
        val counterparty = cleanOptionalPlaceholder(cellAt(row.cells, columns.counterpartyIndex))
        val counterpartyAccount = cleanOptionalPlaceholder(cellAt(row.cells, columns.counterpartyAccountIndex))
        val product = cleanOptionalPlaceholder(cellAt(row.cells, columns.productIndex))
        val paymentMethod = cleanOptionalPlaceholder(cellAt(row.cells, columns.paymentMethodIndex))
        val transactionNo = cleanOptionalPlaceholder(cellAt(row.cells, columns.transactionNoIndex))
        val merchantOrderNo = cleanOptionalPlaceholder(cellAt(row.cells, columns.merchantOrderNoIndex))
        val remark = cleanOptionalPlaceholder(cellAt(row.cells, columns.remarkIndex))

        val classification = AlipayBillClassifier.classify(
            direction = direction,
            categoryName = categoryName,
            counterparty = counterparty,
            product = product,
            status = status,
        )

        return AlipayBillEntry(
            rowNumber = row.rowNumber,
            occurredAt = occurredAt,
            occurredAtEpochMillis = occurredAt.atZone(zoneId).toInstant().toEpochMilli(),
            localDateEpochDay = occurredAt.toLocalDate().toEpochDay(),
            transactionType = classification.transactionType,
            direction = classification.direction,
            rawDirection = rawDirection,
            amount = amount,
            categoryName = categoryName,
            counterparty = counterparty,
            counterpartyAccount = counterpartyAccount,
            product = product,
            paymentMethod = paymentMethod,
            accountTypeHint = AlipayBillClassifier.inferAccountType(paymentMethod),
            status = status,
            transactionNo = transactionNo,
            merchantOrderNo = merchantOrderNo,
            remark = remark,
            fundStatus = fundStatus,
            serviceFee = serviceFee,
            refundAmount = refundAmount,
            isNeutral = classification.isNeutral,
            isRefund = classification.isRefund,
            excludeFromStats = classification.excludeFromStats,
        )
    }

    private fun buildSkippedRow(
        row: BillTableRow,
        reason: AlipaySkipReason,
        status: String,
        fundStatus: String,
    ): AlipaySkippedRow {
        val rawTime = resolveRawTimestamp(row.cells)
        val parsedAmount = BillValueParsers.parseSignedAmount(
            raw = cellAt(row.cells, columns.amountIndex),
            allowScientificOrFloatNoise = allowXlsxNumericVariants,
        )?.takeIf { it.cents != Long.MIN_VALUE }?.abs()

        return AlipaySkippedRow(
            rowNumber = row.rowNumber,
            reason = reason,
            status = status,
            occurredAt = parseTimestamp(rawTime),
            amount = parsedAmount,
            counterparty = cleanOptionalPlaceholder(cellAt(row.cells, columns.counterpartyIndex)),
            product = cleanOptionalPlaceholder(cellAt(row.cells, columns.productIndex)),
            transactionNo = cleanOptionalPlaceholder(cellAt(row.cells, columns.transactionNoIndex)),
            rawDirection = cellAt(row.cells, columns.directionIndex),
            fundStatus = fundStatus,
        )
    }

    private data class ResolvedMoney(
        val amount: Money? = null,
        val error: String? = null,
    )

    private fun resolveRowAmount(
        rawAmount: String,
        direction: AlipayBillDirection,
    ): ResolvedMoney {
        val parsed = BillValueParsers.parseSignedAmount(rawAmount, allowXlsxNumericVariants)
        return when {
            parsed == null -> ResolvedMoney(error = "无效的金额格式: '$rawAmount'")
            parsed.cents == 0L -> ResolvedMoney(error = "交易金额必须大于 0: '$rawAmount'")
            parsed.cents == Long.MIN_VALUE -> ResolvedMoney(error = "金额超出支持范围: '$rawAmount'")
            parsed.cents < 0L && direction == AlipayBillDirection.INCOME -> ResolvedMoney(
                error = "收入交易金额不能为负数: '$rawAmount'",
            )
            else -> ResolvedMoney(amount = parsed.abs())
        }
    }

    private fun parseOptionalNonNegativeAmount(
        rawValue: String,
        fieldLabel: String,
    ): ResolvedMoney {
        val cleaned = cleanOptionalPlaceholder(rawValue)
        if (cleaned.isEmpty()) return ResolvedMoney(amount = null)
        val parsed = BillValueParsers.parseSignedAmount(cleaned, allowXlsxNumericVariants)
        return when {
            parsed == null -> ResolvedMoney(error = "无效的${fieldLabel}金额格式: '$rawValue'")
            parsed.cents < 0L -> ResolvedMoney(error = "${fieldLabel}金额不能为负数: '$rawValue'")
            parsed.cents == 0L -> ResolvedMoney(amount = null)
            else -> ResolvedMoney(amount = parsed)
        }
    }

    private fun resolveRawTimestamp(cells: List<String>): String {
        val primary = cellAt(cells, columns.timeIndex)
        if (primary.isNotEmpty() && primary != "/") return primary
        val secondary = cellAt(cells, columns.secondaryTimeIndex)
        if (secondary.isNotEmpty() && secondary != "/") return secondary
        return cellAt(cells, columns.tertiaryTimeIndex)
    }

    private fun parseTimestamp(rawTime: String): LocalDateTime? =
        BillValueParsers.parseDateTime(
            raw = rawTime,
            allowExcelSerial = allowXlsxNumericVariants,
            usesDate1904 = usesDate1904,
        )

    private fun cellAt(cells: List<String>, index: Int?): String =
        if (index != null && index in cells.indices) BillValueParsers.cleanCellText(cells[index]) else ""

    private fun cleanOptionalPlaceholder(value: String): String =
        if (value == "/" || value == "--") "" else value
}

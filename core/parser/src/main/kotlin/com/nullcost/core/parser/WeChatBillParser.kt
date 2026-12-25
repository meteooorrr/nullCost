package com.nullcost.core.parser

import com.nullcost.core.model.Money
import java.time.ZoneId

/**
 * Pure-JVM parser for official WeChat Pay exported bills (`微信支付账单明细`) in CSV and XLSX formats.
 *
 * Key behavior:
 * - Automatically strips UTF-8 BOM, skips preamble/summary rows, and locates the canonical header row.
 * - Parses currency amounts (`¥35.50`, `¥1,280.00`, `￥0.01`, `-¥12.00`, XLSX numeric cells) into exact
 *   [Money] (`Long` cents) without ever using `Float` or `Double`.
 * - Classifies `支出`, `收入`, `退款`, and `/` / `不计收支` / `中性交易` (e.g. `零钱提现`, `零钱充值`,
 *   `转入零钱通`, `信用卡还款`) deterministically.
 * - Tolerates individual malformed data rows by recording structured [BillRowError] entries while
 *   still returning all valid rows.
 * - Defaults timezone to [DEFAULT_ZONE_ID] (`Asia/Shanghai`) because WeChat bills export local Beijing
 *   timestamps without an offset; callers and tests may pass an explicit [ZoneId].
 */
object WeChatBillParser {
    val DEFAULT_ZONE_ID: ZoneId = ZoneId.of("Asia/Shanghai")

    private val SEPARATOR_ROW_REGEX = Regex("""^-{5,}.*$""")
    private val NICKNAME_REGEX = Regex("""微信昵称[：:]\s*\[?([^\]\r\n]+?)\]?$""")
    private val START_TIME_REGEX = Regex("""起始时间[：:]\s*\[?([^\]\r\n]+?)\]?(?:\s+终止时间|$)""")
    private val END_TIME_REGEX = Regex("""终止时间[：:]\s*\[?([^\]\r\n]+?)\]?$""")
    private val EXPORT_TYPE_REGEX = Regex("""导出类型[：:]\s*\[?([^\]\r\n]+?)\]?(?:\s+导出时间|$)""")
    private val EXPORT_TIME_REGEX = Regex("""导出时间[：:]\s*\[?([^\]\r\n]+?)\]?$""")
    private val TOTAL_COUNT_REGEX = Regex("""共\s*(\d+)\s*笔记录""")
    private val INCOME_SUMMARY_REGEX = Regex("""收入[：:]\s*(\d+)\s*笔\s*([+-]?[¥￥]?\d[\d,]*(?:\.\d+)?)\s*元?""")
    private val EXPENSE_SUMMARY_REGEX = Regex("""支出[：:]\s*(\d+)\s*笔\s*([+-]?[¥￥]?\d[\d,]*(?:\.\d+)?)\s*元?""")
    private val NEUTRAL_SUMMARY_REGEX = Regex("""中性交易[：:]\s*(\d+)\s*笔\s*([+-]?[¥￥]?\d[\d,]*(?:\.\d+)?)\s*元?""")

    /**
     * Auto-detects XLSX (via ZIP magic bytes or `.xlsx` extension) vs CSV and parses the WeChat Pay bill.
     */
    fun parse(
        bytes: ByteArray,
        fileName: String? = null,
        zoneId: ZoneId = DEFAULT_ZONE_ID,
        xlsxLimits: XlsxLimits = XlsxLimits(),
    ): WeChatBillParseResult {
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
                message = "不支持旧版二进制 .xls 格式，请导出 .xlsx 或 .csv 微信账单",
            )
            else -> parseCsv(bytes, zoneId)
        }
    }

    fun parseCsv(
        bytes: ByteArray,
        zoneId: ZoneId = DEFAULT_ZONE_ID,
        limits: CsvLimits = CsvLimits(),
    ): WeChatBillParseResult = when (val outcome = CsvTableReader.read(bytes, Charsets.UTF_8, limits)) {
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
    ): WeChatBillParseResult = when (val outcome = CsvTableReader.read(text, limits)) {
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
    ): WeChatBillParseResult = when (val outcome = XlsxSheetReader.readFirstSheet(bytes, limits)) {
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
    ): WeChatBillParseResult {
        if (table.rows.isEmpty()) {
            return failureResult(table.format, BillFailureReason.EMPTY_INPUT, "账单表格不含任何数据行")
        }
        val headerMatch = locateHeaderRow(table.rows)
            ?: return failureResult(
                format = table.format,
                reason = BillFailureReason.MISSING_HEADER,
                message = "未找到有效的微信支付账单表头（需包含交易时间、收/支、金额(元)等列）",
            )

        val metadata = extractMetadata(table.rows.subList(0, headerMatch.rowIndex))
        val entries = mutableListOf<WeChatBillEntry>()
        val errors = mutableListOf<BillRowError>()
        val allowXlsxNumericVariants = table.format == BillImportFormat.XLSX

        for (index in (headerMatch.rowIndex + 1) until table.rows.size) {
            val row = table.rows[index]
            if (isSkippableRow(row)) continue
            parseDataRow(
                row = row,
                columns = headerMatch.columns,
                zoneId = zoneId,
                allowXlsxNumericVariants = allowXlsxNumericVariants,
                usesDate1904 = table.usesDate1904,
                entries = entries,
                errors = errors,
            )
        }

        return WeChatBillParseResult(
            format = table.format,
            entries = entries,
            errors = errors,
            metadata = metadata,
            headerRowNumber = headerMatch.rowNumber,
        )
    }

    private data class ColumnMap(
        val timeIndex: Int,
        val tradeTypeIndex: Int?,
        val counterpartyIndex: Int?,
        val productIndex: Int?,
        val directionIndex: Int,
        val amountIndex: Int,
        val paymentMethodIndex: Int?,
        val statusIndex: Int?,
        val transactionNoIndex: Int?,
        val merchantOrderNoIndex: Int?,
        val remarkIndex: Int?,
    )

    private data class HeaderMatch(
        val rowIndex: Int,
        val rowNumber: Int,
        val columns: ColumnMap,
    )

    private fun locateHeaderRow(rows: List<BillTableRow>): HeaderMatch? {
        for ((index, row) in rows.withIndex()) {
            val columns = matchHeaderColumns(row.cells)
            if (columns != null) {
                return HeaderMatch(rowIndex = index, rowNumber = row.rowNumber, columns = columns)
            }
        }
        return null
    }

    private fun matchHeaderColumns(cells: List<String>): ColumnMap? {
        val indexByHeader = linkedMapOf<String, Int>()
        for ((idx, cell) in cells.withIndex()) {
            val normalized = BillValueParsers.cleanCellText(cell)
                .replace('（', '(')
                .replace('）', ')')
                .replace(Regex("""\s+"""), "")
            if (normalized.isNotEmpty() && normalized !in indexByHeader) {
                indexByHeader[normalized] = idx
            }
        }

        val timeIdx = indexByHeader["交易时间"]
        val directionIdx = indexByHeader["收/支"] ?: indexByHeader["收支"]
        val amountIdx = indexByHeader["金额(元)"] ?: indexByHeader["金额"]
        val tradeTypeIdx = indexByHeader["交易类型"]
        val counterpartyIdx = indexByHeader["交易对方"]
        val missingRequired = timeIdx == null || directionIdx == null || amountIdx == null
        if (missingRequired || (tradeTypeIdx == null && counterpartyIdx == null)) {
            return null
        }

        return ColumnMap(
            timeIndex = timeIdx!!,
            tradeTypeIndex = tradeTypeIdx,
            counterpartyIndex = counterpartyIdx,
            productIndex = indexByHeader["商品"] ?: indexByHeader["商品说明"],
            directionIndex = directionIdx!!,
            amountIndex = amountIdx!!,
            paymentMethodIndex = indexByHeader["支付方式"],
            statusIndex = indexByHeader["当前状态"] ?: indexByHeader["交易状态"],
            transactionNoIndex = indexByHeader["交易单号"],
            merchantOrderNoIndex = indexByHeader["商户单号"],
            remarkIndex = indexByHeader["备注"],
        )
    }

    private fun extractMetadata(preambleRows: List<BillTableRow>): WeChatBillMetadata {
        val rawLines = mutableListOf<String>()
        var nickname: String? = null
        var startTime: String? = null
        var endTime: String? = null
        var exportType: String? = null
        var exportTime: String? = null
        var totalCount: Int? = null
        var incomeCount: Int? = null
        var incomeAmount: Money? = null
        var expenseCount: Int? = null
        var expenseAmount: Money? = null
        var neutralCount: Int? = null
        var neutralAmount: Money? = null

        for (row in preambleRows) {
            val line = row.cells.map(BillValueParsers::cleanCellText).filter(String::isNotEmpty).joinToString(" ")
            if (line.isEmpty()) continue
            rawLines.add(line)

            NICKNAME_REGEX.find(line)?.let { nickname = it.groupValues[1].trim() }
            START_TIME_REGEX.find(line)?.let { startTime = it.groupValues[1].trim() }
            END_TIME_REGEX.find(line)?.let { endTime = it.groupValues[1].trim() }
            EXPORT_TYPE_REGEX.find(line)?.let { exportType = it.groupValues[1].trim() }
            EXPORT_TIME_REGEX.find(line)?.let { exportTime = it.groupValues[1].trim() }
            TOTAL_COUNT_REGEX.find(line)?.let { totalCount = it.groupValues[1].toIntOrNull() }
            INCOME_SUMMARY_REGEX.find(line)?.let { match ->
                incomeCount = match.groupValues[1].toIntOrNull()
                incomeAmount = BillValueParsers.parseSignedAmount(match.groupValues[2])
            }
            EXPENSE_SUMMARY_REGEX.find(line)?.let { match ->
                expenseCount = match.groupValues[1].toIntOrNull()
                expenseAmount = BillValueParsers.parseSignedAmount(match.groupValues[2])
            }
            NEUTRAL_SUMMARY_REGEX.find(line)?.let { match ->
                neutralCount = match.groupValues[1].toIntOrNull()
                neutralAmount = BillValueParsers.parseSignedAmount(match.groupValues[2])
            }
        }

        return WeChatBillMetadata(
            nickname = nickname,
            startTimeText = startTime,
            endTimeText = endTime,
            exportType = exportType,
            exportTimeText = exportTime,
            declaredRecordCount = totalCount,
            declaredIncomeCount = incomeCount,
            declaredIncomeAmount = incomeAmount,
            declaredExpenseCount = expenseCount,
            declaredExpenseAmount = expenseAmount,
            declaredNeutralCount = neutralCount,
            declaredNeutralAmount = neutralAmount,
            rawHeaderLines = rawLines,
        )
    }

    private fun parseDataRow(
        row: BillTableRow,
        columns: ColumnMap,
        zoneId: ZoneId,
        allowXlsxNumericVariants: Boolean,
        usesDate1904: Boolean,
        entries: MutableList<WeChatBillEntry>,
        errors: MutableList<BillRowError>,
    ) {
        val rawTime = cellAt(row.cells, columns.timeIndex)
        val occurredAt = BillValueParsers.parseDateTime(
            raw = rawTime,
            allowExcelSerial = allowXlsxNumericVariants,
            usesDate1904 = usesDate1904,
        )
        if (occurredAt == null) {
            errors.add(BillRowError(row.rowNumber, row.cells, "无效的交易时间: '$rawTime'"))
            return
        }

        val rawDirection = cellAt(row.cells, columns.directionIndex)
        val direction = WeChatBillClassifier.parseDirection(rawDirection)
        if (direction == null) {
            errors.add(BillRowError(row.rowNumber, row.cells, "无法识别的收/支方向: '$rawDirection'"))
            return
        }

        val rawAmount = cellAt(row.cells, columns.amountIndex)
        val resolvedAmount = resolveRowAmount(rawAmount, direction, allowXlsxNumericVariants)
        if (resolvedAmount.error != null) {
            errors.add(BillRowError(row.rowNumber, row.cells, resolvedAmount.error))
            return
        }

        val tradeType = cellAt(row.cells, columns.tradeTypeIndex)
        val counterparty = cellAt(row.cells, columns.counterpartyIndex)
        val product = cleanOptionalPlaceholder(cellAt(row.cells, columns.productIndex))
        val paymentMethod = cleanOptionalPlaceholder(cellAt(row.cells, columns.paymentMethodIndex))
        val status = cellAt(row.cells, columns.statusIndex)
        val transactionNo = cleanOptionalPlaceholder(cellAt(row.cells, columns.transactionNoIndex))
        val merchantOrderNo = cleanOptionalPlaceholder(cellAt(row.cells, columns.merchantOrderNoIndex))
        val remark = cleanOptionalPlaceholder(cellAt(row.cells, columns.remarkIndex))

        val classification = WeChatBillClassifier.classify(
            direction = direction,
            tradeType = tradeType,
            counterparty = counterparty,
            product = product,
            status = status,
        )

        entries.add(
            WeChatBillEntry(
                rowNumber = row.rowNumber,
                occurredAt = occurredAt,
                occurredAtEpochMillis = occurredAt.atZone(zoneId).toInstant().toEpochMilli(),
                localDateEpochDay = occurredAt.toLocalDate().toEpochDay(),
                transactionType = classification.transactionType,
                direction = classification.direction,
                rawDirection = rawDirection,
                amount = resolvedAmount.amount!!,
                tradeType = tradeType,
                counterparty = counterparty,
                product = product,
                paymentMethod = paymentMethod,
                accountTypeHint = WeChatBillClassifier.inferAccountType(paymentMethod),
                status = status,
                transactionNo = transactionNo,
                merchantOrderNo = merchantOrderNo,
                remark = remark,
                isNeutral = classification.isNeutral,
                isRefund = classification.isRefund,
                excludeFromStats = classification.excludeFromStats,
            ),
        )
    }

    private data class ResolvedRowAmount(
        val amount: Money? = null,
        val error: String? = null,
    )

    private fun resolveRowAmount(
        rawAmount: String,
        direction: WeChatBillDirection,
        allowXlsxNumericVariants: Boolean,
    ): ResolvedRowAmount {
        val parsed = BillValueParsers.parseSignedAmount(rawAmount, allowXlsxNumericVariants)
        return when {
            parsed == null -> ResolvedRowAmount(error = "无效的金额格式: '$rawAmount'")
            parsed.cents == 0L -> ResolvedRowAmount(error = "交易金额必须大于 0: '$rawAmount'")
            parsed.cents == Long.MIN_VALUE -> ResolvedRowAmount(error = "金额超出支持范围: '$rawAmount'")
            parsed.cents < 0L && direction == WeChatBillDirection.INCOME -> ResolvedRowAmount(
                error = "收入交易金额不能为负数: '$rawAmount'",
            )
            else -> ResolvedRowAmount(amount = parsed.abs())
        }
    }

    private fun isSkippableRow(row: BillTableRow): Boolean {
        val nonEmpty = row.cells.map(BillValueParsers::cleanCellText).filter(String::isNotEmpty)
        return nonEmpty.isEmpty() || (nonEmpty.size == 1 && SEPARATOR_ROW_REGEX.matches(nonEmpty[0]))
    }

    private fun cellAt(cells: List<String>, index: Int?): String =
        if (index != null && index in cells.indices) BillValueParsers.cleanCellText(cells[index]) else ""

    private fun cleanOptionalPlaceholder(value: String): String =
        if (value == "/" || value == "--") "" else value

    private fun failureResult(
        format: BillImportFormat,
        reason: BillFailureReason,
        message: String,
    ): WeChatBillParseResult = WeChatBillParseResult(
        format = format,
        entries = emptyList(),
        failureReason = reason,
        failureMessage = message,
    )
}

package com.nullcost.core.parser

import com.nullcost.core.model.Money
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal class CustomBillRowParser(
    private val mapping: CustomColumnMapping,
    private val zoneId: ZoneId,
    private val customDateFormatter: DateTimeFormatter?,
    private val allowXlsxNumericVariants: Boolean,
    private val usesDate1904: Boolean,
) {
    private data class AmountAndDirection(
        val positiveAmount: Money,
        val resolvedDirection: ResolvedCustomDirection,
        val rawDirection: String,
    )

    fun parseAll(table: BillTableReadResult): CustomBillParseResult {
        val entries = mutableListOf<CustomBillEntry>()
        val malformedRows = mutableListOf<BillRowError>()
        var skippedCount = 0

        for (i in mapping.dataStartRowIndex until table.rows.size) {
            val row = table.rows[i]
            if (CustomBillDirectionClassifier.isBlankOrDecorativeRow(row.cells)) {
                skippedCount++
            } else if (parseDataRowOrSkipFooter(row, entries, malformedRows)) {
                skippedCount++
            }
        }

        val headerRowNumber = table.rows.getOrNull(mapping.headerRowIndex)?.rowNumber
        return CustomBillParseResult(
            format = table.format,
            entries = entries,
            malformedRows = malformedRows,
            skippedRowCount = skippedCount,
            detectedCharset = table.detectedCharset,
            sheetName = table.sheetName,
            sheetNames = table.sheetNames,
            headerRowNumber = headerRowNumber,
        )
    }

    /**
     * Parses a data row; returns `true` only when the row is skipped cleanly as a summary footer
     * (i.e., its mapped date column is empty/unparseable AND the row matches summary-footer heuristics).
     */
    private fun parseDataRowOrSkipFooter(
        row: BillTableRow,
        entries: MutableList<CustomBillEntry>,
        malformedRows: MutableList<BillRowError>,
    ): Boolean {
        val rawDateCell = row.cells.getOrNull(mapping.dateColumnIndex)?.let(BillValueParsers::cleanCellText)
        val parsedDate = rawDateCell?.takeIf { it.isNotEmpty() }?.let { dateText ->
            CustomBillValueParsers.parseFlexibleDateTime(
                raw = dateText,
                zoneId = zoneId,
                customFormatter = customDateFormatter,
                allowExcelSerial = allowXlsxNumericVariants,
                usesDate1904 = usesDate1904,
            )
        }
        if (parsedDate == null) {
            if (CustomBillDirectionClassifier.isSummaryFooterRow(row.cells)) {
                return true
            }
            recordDateFailure(row, rawDateCell, malformedRows)
            return false
        }

        val amountAndDir = if (mapping.usesSplitAmountColumns) {
            parseSplitAmountAndDirection(row, malformedRows)
        } else {
            parseSingleAmountAndDirection(row, malformedRows)
        } ?: return false

        val occurredZoned = parsedDate.dateTime.atZone(zoneId)
        val accountName = readOptionalCell(row, mapping.accountColumnIndex)
        entries.add(
            CustomBillEntry(
                rowNumber = row.rowNumber,
                occurredAt = parsedDate.dateTime,
                occurredAtEpochMillis = occurredZoned.toInstant().toEpochMilli(),
                localDateEpochDay = parsedDate.dateTime.toLocalDate().toEpochDay(),
                hasExplicitTime = parsedDate.hasExplicitTime,
                transactionType = amountAndDir.resolvedDirection.transactionType,
                direction = amountAndDir.resolvedDirection.direction,
                rawDirection = amountAndDir.rawDirection,
                amount = amountAndDir.positiveAmount,
                categoryName = readOptionalCell(row, mapping.categoryColumnIndex),
                accountName = accountName,
                accountTypeHint = CustomBillDirectionClassifier.inferAccountType(accountName),
                counterparty = readOptionalCell(row, mapping.counterpartyColumnIndex),
                note = readOptionalCell(row, mapping.noteColumnIndex),
                tags = CustomBillDirectionClassifier.parseTags(readOptionalCell(row, mapping.tagColumnIndex)),
                isNeutral = amountAndDir.resolvedDirection.isNeutral,
                isRefund = amountAndDir.resolvedDirection.isRefund,
                excludeFromStats = amountAndDir.resolvedDirection.excludeFromStats,
            ),
        )
        return false
    }

    private fun recordDateFailure(
        row: BillTableRow,
        rawDateCell: String?,
        malformedRows: MutableList<BillRowError>,
    ) {
        val reason = if (rawDateCell == null) {
            "日期列索引越界（列 ${mapping.dateColumnIndex}，当前行仅 ${row.cells.size} 列）"
        } else {
            "无法解析日期时间：$rawDateCell"
        }
        malformedRows.add(BillRowError(row.rowNumber, row.cells, reason))
    }

    private fun parseSingleAmountAndDirection(
        row: BillTableRow,
        malformedRows: MutableList<BillRowError>,
    ): AmountAndDirection? {
        val amountCol = mapping.amountColumnIndex ?: return null
        val amountCell = readRequiredCell(row, amountCol, "金额列", malformedRows) ?: return null
        val parsedAmount = CustomBillValueParsers.parseFlexibleAmount(amountCell, allowXlsxNumericVariants)
        return when {
            parsedAmount == null -> {
                malformedRows.add(BillRowError(row.rowNumber, row.cells, "无法解析金额：$amountCell"))
                null
            }
            parsedAmount.signedAmount.isZero -> {
                malformedRows.add(BillRowError(row.rowNumber, row.cells, "金额不能为 0：$amountCell"))
                null
            }
            else -> resolveSingleAmountDirection(row, parsedAmount, malformedRows)
        }
    }

    private fun resolveSingleAmountDirection(
        row: BillTableRow,
        parsedAmount: ParsedCustomAmount,
        malformedRows: MutableList<BillRowError>,
    ): AmountAndDirection? = when (resolveEffectiveDirectionMode()) {
        CustomDirectionMode.DIRECTION_COLUMN ->
            resolveDirectionFromColumn(row, parsedAmount.signedAmount.abs(), malformedRows)
        CustomDirectionMode.SIGNED_AMOUNT -> {
            val dir = if (parsedAmount.signedAmount.isNegative) {
                CustomBillDirection.EXPENSE
            } else {
                CustomBillDirection.INCOME
            }
            AmountAndDirection(
                positiveAmount = parsedAmount.signedAmount.abs(),
                resolvedDirection = CustomBillDirectionClassifier.resolveFromDirection(dir),
                rawDirection = if (parsedAmount.signedAmount.isNegative) "-" else "+",
            )
        }
        CustomDirectionMode.DEFAULT_DIRECTION, CustomDirectionMode.AUTO -> {
            val dir = when {
                parsedAmount.signedAmount.isNegative -> CustomBillDirection.EXPENSE
                parsedAmount.hasExplicitSign && parsedAmount.signedAmount.isPositive -> CustomBillDirection.INCOME
                else -> mapping.defaultDirection
            }
            AmountAndDirection(
                positiveAmount = parsedAmount.signedAmount.abs(),
                resolvedDirection = CustomBillDirectionClassifier.resolveFromDirection(dir),
                rawDirection = "",
            )
        }
    }

    private fun parseSplitAmountAndDirection(
        row: BillTableRow,
        malformedRows: MutableList<BillRowError>,
    ): AmountAndDirection? {
        val expCol = mapping.expenseAmountColumnIndex
        val incCol = mapping.incomeAmountColumnIndex
        val maxNeeded = if (expCol != null && incCol != null) maxOf(expCol, incCol) else return null
        if (row.cells.size <= maxNeeded) {
            malformedRows.add(BillRowError(row.rowNumber, row.cells, "拆分收支金额列索引越界（需要列 $maxNeeded）"))
            return null
        }
        val expParsed = parseSplitCell(row.cells[expCol], row, "支出金额", malformedRows)
        val incParsed = if (expParsed != null) {
            parseSplitCell(row.cells[incCol], row, "收入金额", malformedRows)
        } else {
            null
        }
        return if (expParsed == null || incParsed == null) {
            null
        } else {
            resolveSplitAmounts(row, expParsed, incParsed, malformedRows)
        }
    }

    private fun resolveSplitAmounts(
        row: BillTableRow,
        expParsed: Money,
        incParsed: Money,
        malformedRows: MutableList<BillRowError>,
    ): AmountAndDirection? {
        val hasExp = expParsed.cents > 0L
        val hasInc = incParsed.cents > 0L
        return when {
            hasExp && hasInc -> {
                malformedRows.add(BillRowError(row.rowNumber, row.cells, "同一行同时存在非零支出金额与收入金额"))
                null
            }
            !hasExp && !hasInc -> {
                malformedRows.add(BillRowError(row.rowNumber, row.cells, "支出金额与收入金额均为空或 0"))
                null
            }
            hasExp -> refineSplitDirection(row, expParsed, CustomBillDirection.EXPENSE)
            else -> refineSplitDirection(row, incParsed, CustomBillDirection.INCOME)
        }
    }

    private fun parseSplitCell(
        rawCell: String,
        row: BillTableRow,
        label: String,
        malformedRows: MutableList<BillRowError>,
    ): Money? {
        val cleaned = BillValueParsers.cleanCellText(rawCell)
        if (cleaned in BLANK_SPLIT_CELL_TOKENS) {
            return Money.ZERO
        }
        val parsed = CustomBillValueParsers.parseFlexibleAmount(cleaned, allowXlsxNumericVariants)
        if (parsed == null) {
            malformedRows.add(BillRowError(row.rowNumber, row.cells, "无法解析$label：$cleaned"))
            return null
        }
        return parsed.signedAmount.abs()
    }

    private fun refineSplitDirection(
        row: BillTableRow,
        positiveAmount: Money,
        baseDirection: CustomBillDirection,
    ): AmountAndDirection {
        val rawDir = readOptionalCell(row, mapping.directionColumnIndex)
        val parsedOverride = rawDir.takeIf { it.isNotEmpty() }
            ?.let(CustomBillDirectionClassifier::parseDirectionKeyword)
        val resolved = if (parsedOverride != null && (parsedOverride.isRefund || parsedOverride.isNeutral)) {
            parsedOverride
        } else {
            CustomBillDirectionClassifier.resolveFromDirection(baseDirection)
        }
        return AmountAndDirection(
            positiveAmount = positiveAmount,
            resolvedDirection = resolved,
            rawDirection = rawDir,
        )
    }

    private fun resolveDirectionFromColumn(
        row: BillTableRow,
        positiveAmount: Money,
        malformedRows: MutableList<BillRowError>,
    ): AmountAndDirection? {
        val dirCol = mapping.directionColumnIndex ?: return null
        val rawDir = readRequiredCell(row, dirCol, "收支方向列", malformedRows) ?: return null
        val resolved = CustomBillDirectionClassifier.parseDirectionKeyword(rawDir)
        if (resolved == null) {
            malformedRows.add(BillRowError(row.rowNumber, row.cells, "无法识别收支方向：$rawDir"))
            return null
        }
        return AmountAndDirection(
            positiveAmount = positiveAmount,
            resolvedDirection = resolved,
            rawDirection = rawDir,
        )
    }

    private fun resolveEffectiveDirectionMode(): CustomDirectionMode = when (mapping.directionMode) {
        CustomDirectionMode.AUTO ->
            if (mapping.directionColumnIndex != null) {
                CustomDirectionMode.DIRECTION_COLUMN
            } else {
                CustomDirectionMode.DEFAULT_DIRECTION
            }
        else -> mapping.directionMode
    }

    private fun readRequiredCell(
        row: BillTableRow,
        columnIndex: Int,
        label: String,
        malformedRows: MutableList<BillRowError>,
    ): String? {
        if (columnIndex !in row.cells.indices) {
            malformedRows.add(
                BillRowError(row.rowNumber, row.cells, "${label}索引越界（列 $columnIndex，当前行仅 ${row.cells.size} 列）"),
            )
            return null
        }
        return BillValueParsers.cleanCellText(row.cells[columnIndex])
    }

    private fun readOptionalCell(row: BillTableRow, columnIndex: Int?): String {
        if (columnIndex == null || columnIndex !in row.cells.indices) return ""
        return BillValueParsers.cleanCellText(row.cells[columnIndex])
    }

    companion object {
        private val BLANK_SPLIT_CELL_TOKENS: Set<String> = setOf("", "/", "-", "--")
    }
}

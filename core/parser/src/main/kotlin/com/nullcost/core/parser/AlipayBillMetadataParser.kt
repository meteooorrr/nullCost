package com.nullcost.core.parser

import com.nullcost.core.model.Money

/**
 * Extracts preamble & footer metadata and identifies trailing footer/separator rows for Alipay bills.
 */
internal object AlipayBillMetadataParser {
    private val SEPARATOR_ROW_REGEX = Regex("""^-{5,}.*$""")
    private val ACCOUNT_NAME_REGEX = Regex("""(?:姓名|用户)[：:]\s*\[?([^\]\r\n]+?)\]?$""")
    private val ACCOUNT_ID_REGEX = Regex("""(?:支付宝账户|账户|账号)[：:]\s*\[?([^\]\r\n]+?)\]?$""")
    private val START_TIME_REGEX = Regex(
        """起始(?:时间|日期)[：:]\s*\[?([^\]\r\n]+?)\]?(?:\s+终止(?:时间|日期)|$)""",
    )
    private val END_TIME_REGEX = Regex("""终止(?:时间|日期)[：:]\s*\[?([^\]\r\n]+?)\]?$""")
    private val RANGE_TIME_REGEX = Regex(
        """交易时间[：:]\s*\[?(\d{4}[-/]\d{1,2}[-/]\d{1,2}[^\]~至]*?)\]?""" +
            """\s*(?:至|~)\s*\[?(\d{4}[-/]\d{1,2}[-/]\d{1,2}[^\]]*?)\]?$""",
    )
    private val EXPORT_TYPE_REGEX = Regex("""导出(?:交易)?类型[：:]\s*\[?([^\]\r\n]+?)\]?(?:\s+导出时间|$)""")
    private val EXPORT_TIME_REGEX = Regex("""导出时间[：:]\s*\[?([^\]\r\n]+?)\]?(?:\s+用户|$)""")
    private val TOTAL_COUNT_REGEX = Regex("""共\s*(\d+)\s*笔(?:记录|交易)""")
    private val INCOME_SUMMARY_REGEX = Regex(
        """(?:^|[\s，,])(?:已)?收入[：:]?\s*(\d+)\s*笔\s*([+-]?[¥￥]?\d[\d,]*(?:\.\d+)?)\s*元?""",
    )
    private val EXPENSE_SUMMARY_REGEX = Regex(
        """(?:^|[\s，,])(?:已)?支出[：:]?\s*(\d+)\s*笔\s*([+-]?[¥￥]?\d[\d,]*(?:\.\d+)?)\s*元?""",
    )
    private val NEUTRAL_SUMMARY_REGEX = Regex(
        """(?:^|[\s，,])(?:不计收支|中性交易|其他)[：:]?\s*(\d+)\s*笔\s*([+-]?[¥￥]?\d[\d,]*(?:\.\d+)?)\s*元?""",
    )

    private val FOOTER_START_REGEXES = listOf(
        Regex("""^共\s*\d+\s*笔(?:记录|交易).*$"""),
        Regex("""^(?:已|待)?(?:收入|支出|不计收支|中性交易)[：:].*$"""),
        Regex("""^导出时间[：:].*$"""),
        Regex("""^特别提示[：:]?.*$"""),
        Regex("""^温馨提示[：:]?.*$"""),
        Regex("""^注[：:].*$"""),
        Regex("""^用户[：:].*$"""),
        Regex("""^支付宝[（(]中国[）)].*$"""),
    )

    fun isBlankRow(row: BillTableRow): Boolean =
        row.cells.all { BillValueParsers.cleanCellText(it).isEmpty() }

    fun isSeparatorRow(row: BillTableRow): Boolean {
        val nonEmpty = nonEmptyCells(row)
        return nonEmpty.size == 1 && SEPARATOR_ROW_REGEX.matches(nonEmpty[0])
    }

    fun isFooterStartRow(row: BillTableRow): Boolean {
        val nonEmpty = nonEmptyCells(row)
        if (nonEmpty.isEmpty() || nonEmpty.size > 2) return false
        val joined = nonEmpty.joinToString(" ")
        return FOOTER_START_REGEXES.any { it.matches(joined) }
    }

    fun extractMetadata(
        preambleRows: List<BillTableRow>,
        footerRows: List<BillTableRow>,
        detectedCharset: String?,
    ): AlipayBillMetadata {
        val acc = MetadataAccumulator(detectedCharset = detectedCharset)
        for (row in preambleRows) {
            val line = joinRowText(row)
            if (line.isNotEmpty()) {
                acc.rawHeaderLines.add(line)
                acc.consumeLine(line)
            }
        }
        for (row in footerRows) {
            val line = joinRowText(row)
            if (line.isNotEmpty()) {
                acc.rawFooterLines.add(line)
                acc.consumeLine(line)
            }
        }
        return acc.toMetadata()
    }

    private fun nonEmptyCells(row: BillTableRow): List<String> =
        row.cells.map(BillValueParsers::cleanCellText).filter(String::isNotEmpty)

    private fun joinRowText(row: BillTableRow): String =
        nonEmptyCells(row).joinToString(" ")

    private class MetadataAccumulator(
        private val detectedCharset: String?,
    ) {
        val rawHeaderLines = mutableListOf<String>()
        val rawFooterLines = mutableListOf<String>()
        var accountName: String? = null
        var accountId: String? = null
        var startTimeText: String? = null
        var endTimeText: String? = null
        var exportType: String? = null
        var exportTimeText: String? = null
        var declaredRecordCount: Int? = null
        var declaredIncomeCount: Int? = null
        var declaredIncomeAmount: Money? = null
        var declaredExpenseCount: Int? = null
        var declaredExpenseAmount: Money? = null
        var declaredNeutralCount: Int? = null
        var declaredNeutralAmount: Money? = null

        fun consumeLine(line: String) {
            if (accountName == null) {
                ACCOUNT_NAME_REGEX.find(line)?.let { accountName = it.groupValues[1].trim() }
            }
            if (accountId == null) {
                ACCOUNT_ID_REGEX.find(line)?.let { accountId = it.groupValues[1].trim() }
            }
            consumeTimeAndExportFields(line)
            consumeSummaryCounts(line)
        }

        private fun consumeTimeAndExportFields(line: String) {
            if (startTimeText == null) {
                START_TIME_REGEX.find(line)?.let { startTimeText = it.groupValues[1].trim() }
            }
            if (endTimeText == null) {
                END_TIME_REGEX.find(line)?.let { endTimeText = it.groupValues[1].trim() }
            }
            if (startTimeText == null || endTimeText == null) {
                RANGE_TIME_REGEX.find(line)?.let { match ->
                    if (startTimeText == null) startTimeText = match.groupValues[1].trim()
                    if (endTimeText == null) endTimeText = match.groupValues[2].trim()
                }
            }
            if (exportType == null) {
                EXPORT_TYPE_REGEX.find(line)?.let { exportType = it.groupValues[1].trim() }
            }
            if (exportTimeText == null) {
                EXPORT_TIME_REGEX.find(line)?.let { exportTimeText = it.groupValues[1].trim() }
            }
        }

        private fun consumeSummaryCounts(line: String) {
            if (declaredRecordCount == null) {
                TOTAL_COUNT_REGEX.find(line)?.let { declaredRecordCount = it.groupValues[1].toIntOrNull() }
            }
            if (declaredIncomeCount == null) {
                INCOME_SUMMARY_REGEX.find(line)?.let { match ->
                    declaredIncomeCount = match.groupValues[1].toIntOrNull()
                    declaredIncomeAmount = BillValueParsers.parseSignedAmount(match.groupValues[2])
                }
            }
            if (declaredExpenseCount == null) {
                EXPENSE_SUMMARY_REGEX.find(line)?.let { match ->
                    declaredExpenseCount = match.groupValues[1].toIntOrNull()
                    declaredExpenseAmount = BillValueParsers.parseSignedAmount(match.groupValues[2])
                }
            }
            if (declaredNeutralCount == null) {
                NEUTRAL_SUMMARY_REGEX.find(line)?.let { match ->
                    declaredNeutralCount = match.groupValues[1].toIntOrNull()
                    declaredNeutralAmount = BillValueParsers.parseSignedAmount(match.groupValues[2])
                }
            }
        }

        fun toMetadata(): AlipayBillMetadata = AlipayBillMetadata(
            accountName = accountName,
            accountId = accountId,
            startTimeText = startTimeText,
            endTimeText = endTimeText,
            exportType = exportType,
            exportTimeText = exportTimeText,
            declaredRecordCount = declaredRecordCount,
            declaredIncomeCount = declaredIncomeCount,
            declaredIncomeAmount = declaredIncomeAmount,
            declaredExpenseCount = declaredExpenseCount,
            declaredExpenseAmount = declaredExpenseAmount,
            declaredNeutralCount = declaredNeutralCount,
            declaredNeutralAmount = declaredNeutralAmount,
            detectedCharset = detectedCharset,
            rawHeaderLines = rawHeaderLines,
            rawFooterLines = rawFooterLines,
        )
    }
}

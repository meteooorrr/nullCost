package com.nullcost.core.parser

import com.nullcost.core.model.AccountType
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomBillParserTest {
    private val shanghaiZone: ZoneId = ZoneId.of("Asia/Shanghai")

    @Test
    fun `inspectTable auto-detects utf8 bom csv skips preamble and suggests column mapping`() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        val csv = """
            个人财务导出明细（2026年5月）
            导出时间：2026-05-31 20:00:00
            -------------------------
            交易时间,收/支,金额(元),交易分类,账户,交易对方,备注,标签
            2026-05-01 09:15:30,支出,¥35.50,餐饮,微信零钱,星巴克,拿铁,工作;咖啡
            2026-05-02 18:00:00,收入,8000.00,工资,招商储蓄卡,XX科技,五月工资,固定收入
        """.trimIndent()
        val bytes = bom + csv.toByteArray(Charsets.UTF_8)

        val preview = CustomBillParser.inspectTable(bytes, fileName = "custom_may.csv")
        assertTrue(preview.isSuccess)
        assertEquals(BillImportFormat.CSV, preview.format)
        assertEquals("UTF-8", preview.detectedCharset)
        assertEquals(3, preview.suggestedHeaderRowIndex)
        assertEquals(6, preview.totalRowCount)
        assertEquals(8, preview.columnCount)
        assertEquals(2, preview.sampleRows.size)
        assertEquals("交易时间", preview.headers[0])

        val suggested = preview.suggestedMapping
        assertNotNull(suggested)
        suggested!!
        assertEquals(3, suggested.headerRowIndex)
        assertEquals(4, suggested.dataStartRowIndex)
        assertEquals(0, suggested.dateColumnIndex)
        assertEquals(1, suggested.directionColumnIndex)
        assertEquals(2, suggested.amountColumnIndex)
        assertEquals(3, suggested.categoryColumnIndex)
        assertEquals(4, suggested.accountColumnIndex)
        assertEquals(5, suggested.counterpartyColumnIndex)
        assertEquals(6, suggested.noteColumnIndex)
        assertEquals(7, suggested.tagColumnIndex)
        assertEquals(CustomDirectionMode.DIRECTION_COLUMN, suggested.directionMode)

        val parsed = CustomBillParser.parse(bytes, suggested, fileName = "custom_may.csv", zoneId = shanghaiZone)
        assertTrue(parsed.isSuccess)
        assertEquals(2, parsed.entries.size)
        assertTrue(parsed.malformedRows.isEmpty())

        val first = parsed.entries[0]
        assertEquals(Money.ofCents(3550L), first.amount)
        assertEquals(TransactionType.EXPENSE, first.transactionType)
        assertTrue(first.hasExplicitTime)
        assertEquals("餐饮", first.categoryName)
        assertEquals(AccountType.WECHAT, first.accountTypeHint)
        assertEquals("星巴克", first.counterparty)
        assertEquals("拿铁", first.note)
        assertEquals(listOf("工作", "咖啡"), first.tags)

        val second = parsed.entries[1]
        assertEquals(Money.ofCents(800_000L), second.amount)
        assertEquals(TransactionType.INCOME, second.transactionType)
        assertEquals(AccountType.BANK_CARD, second.accountTypeHint)
    }

    @Test
    fun `parse auto-detects GB18030 csv and resolves chinese and english direction keywords`() {
        val csv = """
            Date,Direction,Amount,Category,Account,Merchant,Note
            2026-05-01 08:30:00,expense,¥28.00,餐饮,Alipay,肯德基,早餐
            2026-05-01 10:00:00,debit,${'$'}12.50,交通,Visa Credit,Uber,Airport
            2026-05-02 12:00:00,收入,"CNY 1,200.50",兼职,银行卡,设计费,项目尾款
            2026-05-03 14:20:00,refund,RMB 28.00,餐饮,支付宝,肯德基,退款冲抵
            2026-05-04 15:00:00,还款,3000.00,还款,招行储蓄卡,招行信用卡,还本月账单
            2026-05-05 16:00:00,内部转账,500.00,转账,支付宝,余额宝,资金划转
            2026-05-06 17:00:00,neutral,200.00,其他,微信,零钱通,不计收支
        """.trimIndent()
        val gbBytes = csv.toByteArray(BillCharsetDetector.GB18030)

        val preview = CustomBillParser.inspectTable(gbBytes, fileName = "gbk_bill.csv")
        assertTrue(preview.isSuccess)
        assertEquals("GB18030", preview.detectedCharset)
        val mapping = preview.suggestedMapping!!

        val result = CustomBillParser.parse(gbBytes, mapping, fileName = "gbk_bill.csv", zoneId = shanghaiZone)
        assertTrue(result.isSuccess)
        assertEquals("GB18030", result.detectedCharset)
        assertEquals(7, result.entries.size)
        assertTrue(result.malformedRows.isEmpty())

        assertEquals(TransactionType.EXPENSE, result.entries[0].transactionType)
        assertEquals(Money.ofCents(2800L), result.entries[0].amount)
        assertFalse(result.entries[0].excludeFromStats)

        assertEquals(TransactionType.EXPENSE, result.entries[1].transactionType)
        assertEquals(Money.ofCents(1250L), result.entries[1].amount)
        assertEquals(AccountType.CREDIT_CARD, result.entries[1].accountTypeHint)

        assertEquals(TransactionType.INCOME, result.entries[2].transactionType)
        assertEquals(Money.ofCents(120_050L), result.entries[2].amount)

        assertEquals(TransactionType.REFUND, result.entries[3].transactionType)
        assertTrue(result.entries[3].isRefund)
        assertFalse(result.entries[3].excludeFromStats)

        assertEquals(TransactionType.DEBT_REPAYMENT, result.entries[4].transactionType)
        assertTrue(result.entries[4].isNeutral)
        assertTrue(result.entries[4].excludeFromStats)

        assertEquals(TransactionType.TRANSFER, result.entries[5].transactionType)
        assertTrue(result.entries[5].isNeutral)
        assertTrue(result.entries[5].excludeFromStats)

        assertEquals(TransactionType.TRANSFER, result.entries[6].transactionType)
        assertTrue(result.entries[6].isNeutral)
        assertTrue(result.entries[6].excludeFromStats)
    }

    @Test
    fun `signed amount mode handles accounting parentheses trailing signs and auto-suggestion`() {
        val csv = """
            日期,金额,商户,备注
            2026/5/1 9:5,-35.50,瑞幸咖啡,冰美式
            2026/5/2 10:00,(12.34),便利蜂,零食
            2026.5.3,"（￥1,234.56）",京东商城,键盘
            20260504,45.00-,滴滴出行,晚归打车
            2026年5月5日,+2500.00,公司财务,报销入账
            2026年5月6日 18:30,88.80,二手平台,卖书收入
        """.trimIndent()

        val preview = CustomBillParser.inspectTable(csv.toByteArray(Charsets.UTF_8))
        val suggested = preview.suggestedMapping!!
        assertEquals(CustomDirectionMode.SIGNED_AMOUNT, suggested.directionMode)

        val result = CustomBillParser.parseCsv(csv, suggested, zoneId = shanghaiZone)
        assertTrue(result.isSuccess)
        assertEquals(6, result.entries.size)
        assertTrue(result.malformedRows.isEmpty())

        assertEquals(TransactionType.EXPENSE, result.entries[0].transactionType)
        assertEquals(Money.ofCents(3550L), result.entries[0].amount)
        assertEquals(LocalDateTime.of(2026, 5, 1, 9, 5, 0), result.entries[0].occurredAt)
        assertTrue(result.entries[0].hasExplicitTime)

        assertEquals(TransactionType.EXPENSE, result.entries[1].transactionType)
        assertEquals(Money.ofCents(1234L), result.entries[1].amount)

        assertEquals(TransactionType.EXPENSE, result.entries[2].transactionType)
        assertEquals(Money.ofCents(123_456L), result.entries[2].amount)
        assertFalse(result.entries[2].hasExplicitTime)

        assertEquals(TransactionType.EXPENSE, result.entries[3].transactionType)
        assertEquals(Money.ofCents(4500L), result.entries[3].amount)
        assertEquals(LocalDateTime.of(2026, 5, 4, 0, 0, 0), result.entries[3].occurredAt)
        assertFalse(result.entries[3].hasExplicitTime)

        assertEquals(TransactionType.INCOME, result.entries[4].transactionType)
        assertEquals(Money.ofCents(250_000L), result.entries[4].amount)
        assertFalse(result.entries[4].hasExplicitTime)

        assertEquals(TransactionType.INCOME, result.entries[5].transactionType)
        assertEquals(Money.ofCents(8880L), result.entries[5].amount)
        assertEquals(LocalDateTime.of(2026, 5, 6, 18, 30, 0), result.entries[5].occurredAt)
        assertTrue(result.entries[5].hasExplicitTime)
    }

    @Test
    fun `split expense and income columns work with auto suggestion and optional direction refinement`() {
        val csv = """
            交易日期,支出金额,收入金额,类型,交易对方,摘要
            2026-05-01,68.00,,,美团外卖,午饭
            2026-05-02,0.00,1500.00,,房租补贴,公司发放
            2026-05-03,,68.00,退款,美团外卖,取消订单退款
            2026-05-04,500.00,/,转账,余额宝,内部划转
            2026-05-05,10.00,20.00,,异常行,双侧都有金额
            2026-05-06,0.00,0.00,,异常行,双侧均为零
            合计,578.00,1588.00,,,
        """.trimIndent()

        val preview = CustomBillParser.inspectTable(csv.toByteArray(Charsets.UTF_8))
        val suggested = preview.suggestedMapping!!
        assertTrue(suggested.usesSplitAmountColumns)
        assertNull(suggested.amountColumnIndex)
        assertEquals(1, suggested.expenseAmountColumnIndex)
        assertEquals(2, suggested.incomeAmountColumnIndex)
        assertEquals(3, suggested.directionColumnIndex)

        val result = CustomBillParser.parseCsv(csv, suggested, zoneId = shanghaiZone)
        assertTrue(result.isSuccess)
        assertEquals(4, result.entries.size)
        assertEquals(2, result.malformedRows.size)
        assertEquals(1, result.skippedRowCount) // summary footer row skipped cleanly

        assertEquals(TransactionType.EXPENSE, result.entries[0].transactionType)
        assertEquals(Money.ofCents(6800L), result.entries[0].amount)

        assertEquals(TransactionType.INCOME, result.entries[1].transactionType)
        assertEquals(Money.ofCents(150_000L), result.entries[1].amount)

        assertEquals(TransactionType.REFUND, result.entries[2].transactionType)
        assertTrue(result.entries[2].isRefund)

        assertEquals(TransactionType.TRANSFER, result.entries[3].transactionType)
        assertTrue(result.entries[3].excludeFromStats)

        assertEquals(6, result.malformedRows[0].rowNumber)
        assertEquals(7, result.malformedRows[1].rowNumber)
    }

    @Test
    fun `xlsx multi-sheet inspection and parsing support 1900 and 1904 serial dates and float noise`() {
        val multiSheetBytes = XlsxTestWorkbookBuilder.buildMultiSheetWorkbook(
            usesDate1904 = false,
            sheets = listOf(
                XlsxTestWorkbookBuilder.TestSheetSpec(
                    name = "说明页",
                    target = "worksheets/sheet1.xml",
                    rows = listOf(
                        XlsxTestWorkbookBuilder.TestRow(
                            rowNumber = 1,
                            cellsByColumn = mapOf("A" to XlsxTestWorkbookBuilder.TestCell.Shared("请查看第二页账单明细")),
                        ),
                    ),
                ),
                XlsxTestWorkbookBuilder.TestSheetSpec(
                    name = "2026年明细",
                    target = "worksheets/sheet2.xml",
                    rows = listOf(
                        XlsxTestWorkbookBuilder.TestRow(
                            rowNumber = 1,
                            cellsByColumn = mapOf(
                                "A" to XlsxTestWorkbookBuilder.TestCell.Shared("交易时间"),
                                "B" to XlsxTestWorkbookBuilder.TestCell.Shared("金额"),
                                "C" to XlsxTestWorkbookBuilder.TestCell.Shared("商户"),
                            ),
                        ),
                        XlsxTestWorkbookBuilder.TestRow(
                            rowNumber = 2,
                            cellsByColumn = mapOf(
                                "A" to XlsxTestWorkbookBuilder.TestCell.Numeric("45795.521006944444"),
                                "B" to XlsxTestWorkbookBuilder.TestCell.Numeric("19.900000000000002"),
                                "C" to XlsxTestWorkbookBuilder.TestCell.Inline("山姆会员店"),
                            ),
                        ),
                        XlsxTestWorkbookBuilder.TestRow(
                            rowNumber = 3,
                            cellsByColumn = mapOf(
                                "A" to XlsxTestWorkbookBuilder.TestCell.Numeric("45796"),
                                "B" to XlsxTestWorkbookBuilder.TestCell.Numeric("1E-2"),
                                "C" to XlsxTestWorkbookBuilder.TestCell.Inline("小额测试"),
                            ),
                        ),
                    ),
                ),
            ),
        )

        val previewSheet0 = CustomBillParser.inspectTable(multiSheetBytes, sheetIndex = 0)
        assertTrue(previewSheet0.isSuccess)
        assertEquals(BillImportFormat.XLSX, previewSheet0.format)
        assertEquals(listOf("说明页", "2026年明细"), previewSheet0.sheetNames)
        assertNull(previewSheet0.suggestedMapping)

        val previewSheet1 = CustomBillParser.inspectTable(multiSheetBytes, sheetIndex = 1)
        assertTrue(previewSheet1.isSuccess)
        assertEquals("2026年明细", previewSheet1.sheetName)
        assertEquals(1, previewSheet1.sheetIndex)
        val mapping = previewSheet1.suggestedMapping!!
        assertEquals(1, mapping.sheetIndex)

        val parsed = CustomBillParser.parse(multiSheetBytes, mapping, zoneId = shanghaiZone)
        assertTrue(parsed.isSuccess)
        assertEquals(2, parsed.entries.size)
        assertEquals(LocalDateTime.of(2025, 5, 18, 12, 30, 15), parsed.entries[0].occurredAt)
        assertTrue(parsed.entries[0].hasExplicitTime)
        assertEquals(Money.ofCents(1990L), parsed.entries[0].amount)
        assertEquals(TransactionType.EXPENSE, parsed.entries[0].transactionType)

        assertEquals(LocalDateTime.of(2025, 5, 19, 0, 0, 0), parsed.entries[1].occurredAt)
        assertFalse(parsed.entries[1].hasExplicitTime)
        assertEquals(Money.ofCents(1L), parsed.entries[1].amount)
    }

    @Test
    fun `xlsx parsing supports 1904 serial date epoch`() {
        val workbook1904 = XlsxTestWorkbookBuilder.buildWorkbook(
            sheetName = "MacExcel",
            usesDate1904 = true,
            rows = listOf(
                XlsxTestWorkbookBuilder.TestRow(
                    rowNumber = 1,
                    cellsByColumn = mapOf(
                        "A" to XlsxTestWorkbookBuilder.TestCell.Shared("日期"),
                        "B" to XlsxTestWorkbookBuilder.TestCell.Shared("金额"),
                    ),
                ),
                XlsxTestWorkbookBuilder.TestRow(
                    rowNumber = 2,
                    cellsByColumn = mapOf(
                        "A" to XlsxTestWorkbookBuilder.TestCell.Numeric("44333.333333333336"),
                        "B" to XlsxTestWorkbookBuilder.TestCell.Numeric("50.25"),
                    ),
                ),
            ),
        )
        val mapping1904 = CustomColumnMapping(dateColumnIndex = 0, amountColumnIndex = 1)
        val parsed1904 = CustomBillParser.parseXlsx(workbook1904, mapping1904, zoneId = shanghaiZone)
        assertTrue(parsed1904.isSuccess)
        assertEquals(1, parsed1904.entries.size)
        assertEquals(LocalDateTime.of(2025, 5, 18, 8, 0, 0), parsed1904.entries[0].occurredAt)
        assertEquals(Money.ofCents(5025L), parsed1904.entries[0].amount)
    }

    @Test
    fun `custom date pattern iso8601 dates malformed rows and invalid mapping are handled gracefully`() {
        val isoCsv = """
            Time,Dir,Amount,Note
            2026-05-01T14:20:30,支出,15.00,ISO local
            2026-05-01T06:20:30Z,支出,25.00,ISO UTC to Shanghai
            2025-02-29 10:00:00,支出,10.00,非法闰日
            2026-05-02 10:00:00,支出,not-a-number,非法金额
            2026-05-02 11:00:00,支出,0.00,零元金额
            2026-05-02 12:00:00,未知方向,18.00,无法识别方向
            2026-05-02 13:00:00
        """.trimIndent()
        val mapping = CustomColumnMapping(
            dateColumnIndex = 0,
            directionColumnIndex = 1,
            amountColumnIndex = 2,
            noteColumnIndex = 3,
        )
        val result = CustomBillParser.parseCsv(isoCsv, mapping, zoneId = shanghaiZone)
        assertTrue(result.isSuccess)
        assertEquals(2, result.entries.size)
        assertEquals(5, result.malformedRows.size)

        assertEquals(LocalDateTime.of(2026, 5, 1, 14, 20, 30), result.entries[0].occurredAt)
        assertEquals(LocalDateTime.of(2026, 5, 1, 14, 20, 30), result.entries[1].occurredAt)
        assertEquals(listOf(4, 5, 6, 7, 8), result.malformedRows.map { it.rowNumber })

        // Custom dd/MM/yyyy pattern (strict validation converts y -> u safely)
        val customDateCsv = "Date,Amount\n25/12/2026,99.90\n31/02/2026,10.00"
        val customMapping = CustomColumnMapping(
            dateColumnIndex = 0,
            amountColumnIndex = 1,
            customDatePattern = "dd/MM/yyyy",
        )
        val customRes = CustomBillParser.parseCsv(customDateCsv, customMapping, zoneId = shanghaiZone)
        assertTrue(customRes.isSuccess)
        assertEquals(1, customRes.entries.size)
        assertEquals(LocalDateTime.of(2026, 12, 25, 0, 0, 0), customRes.entries[0].occurredAt)
        assertFalse(customRes.entries[0].hasExplicitTime)
        assertEquals(1, customRes.malformedRows.size)

        // Invalid custom DateTimeFormatter pattern returns structured INVALID_MAPPING instead of throwing
        val badPatternMapping = CustomColumnMapping(
            dateColumnIndex = 0,
            amountColumnIndex = 1,
            customDatePattern = "invalid[pattern",
        )
        val badPatternRes = CustomBillParser.parseCsv(customDateCsv, badPatternMapping, zoneId = shanghaiZone)
        assertFalse(badPatternRes.isSuccess)
        assertEquals(CustomBillFailureReason.INVALID_MAPPING, badPatternRes.failureReason)

        // Legacy .xls binary extension rejected cleanly
        val xlsRes = CustomBillParser.inspectTable("fake".toByteArray(), fileName = "old.xls")
        assertFalse(xlsRes.isSuccess)
        assertEquals(CustomBillFailureReason.UNSUPPORTED_FORMAT, xlsRes.failureReason)
    }

    @Test
    fun `default direction mode mapping validation and security limits work deterministically`() {
        val csv = """
            Date,Amount,Note
            2026-05-01,100.00,无符号按默认方向
            2026-05-02,-20.00,显式负号归支出
            2026-05-03,+50.00,显式正号归收入
        """.trimIndent()
        val mapping = CustomColumnMapping(
            dateColumnIndex = 0,
            amountColumnIndex = 1,
            noteColumnIndex = 2,
            directionMode = CustomDirectionMode.DEFAULT_DIRECTION,
            defaultDirection = CustomBillDirection.INCOME,
        )
        val parsed = CustomBillParser.parseCsv(csv, mapping, zoneId = shanghaiZone)
        assertTrue(parsed.isSuccess)
        assertEquals(3, parsed.entries.size)
        assertEquals(TransactionType.INCOME, parsed.entries[0].transactionType)
        assertEquals(TransactionType.EXPENSE, parsed.entries[1].transactionType)
        assertEquals(TransactionType.INCOME, parsed.entries[2].transactionType)

        // Mapping structural validation catches bad configurations without throwing
        assertTrue(CustomColumnMapping(dateColumnIndex = 0).validate().isNotEmpty())
        assertTrue(
            CustomColumnMapping(
                dateColumnIndex = 0,
                amountColumnIndex = 1,
                expenseAmountColumnIndex = 2,
                incomeAmountColumnIndex = 3,
            ).validate().isNotEmpty(),
        )
        assertTrue(
            CustomColumnMapping(
                dateColumnIndex = 0,
                expenseAmountColumnIndex = 1,
                incomeAmountColumnIndex = 1,
            ).validate().isNotEmpty(),
        )
        assertTrue(
            CustomColumnMapping(
                dateColumnIndex = 0,
                amountColumnIndex = 1,
                directionMode = CustomDirectionMode.DIRECTION_COLUMN,
            ).validate().isNotEmpty(),
        )

        // Security bounds propagated from CsvTableReader and XlsxSheetReader
        val limitRes = CustomBillParser.parseCsv(csv, mapping, limits = CsvLimits(maxRows = 2))
        assertFalse(limitRes.isSuccess)
        assertEquals(CustomBillFailureReason.SECURITY_LIMIT_EXCEEDED, limitRes.failureReason)

        val xxeXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE foo [ <!ENTITY xxe SYSTEM "file:///etc/passwd"> ]>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData/></worksheet>
        """.trimIndent()
        val xxeZip = XlsxTestWorkbookBuilder.zipEntries(
            mapOf("xl/worksheets/sheet1.xml" to xxeXml.toByteArray(Charsets.UTF_8)),
        )
        val xxeRes = CustomBillParser.inspectTable(xxeZip, fileName = "evil.xlsx")
        assertFalse(xxeRes.isSuccess)
        assertEquals(CustomBillFailureReason.UNSAFE_XML_CONTENT, xxeRes.failureReason)
    }

    @Test
    fun `handles long min value cents post-currency signs double-signed rejection and non-date col0 prefixes`() {
        val csv = """
            商户,日期,金额
            星巴克,2026-05-01,¥+50.00
            统计局食堂,2026-05-02,18.00
            Total Fitness,2026-05-03,100.00
            极端溢出,2026-05-04,-92233720368547758.08
            双符号负,2026-05-05,(¥-35.50)
            双符号正,2026-05-06,(¥+35.50)
            合计,,168.00
        """.trimIndent()
        val mapping = CustomColumnMapping(
            dateColumnIndex = 1,
            amountColumnIndex = 2,
            counterpartyColumnIndex = 0,
            directionMode = CustomDirectionMode.DEFAULT_DIRECTION,
            defaultDirection = CustomBillDirection.EXPENSE,
        )

        val result = CustomBillParser.parseCsv(csv, mapping, zoneId = shanghaiZone)
        assertTrue(result.isSuccess)
        assertEquals(3, result.entries.size)
        assertEquals(3, result.malformedRows.size)
        assertEquals(1, result.skippedRowCount)

        // ¥+50.00 preserves explicit '+' sign and resolves as INCOME even with defaultDirection = EXPENSE
        assertEquals(TransactionType.INCOME, result.entries[0].transactionType)
        assertEquals(Money.ofCents(5000L), result.entries[0].amount)

        // Non-date column 0 starting with "统计" / "Total " is NOT falsely dropped as a summary footer
        assertEquals("统计局食堂", result.entries[1].counterparty)
        assertEquals(Money.ofCents(1800L), result.entries[1].amount)
        assertEquals("Total Fitness", result.entries[2].counterparty)
        assertEquals(Money.ofCents(10_000L), result.entries[2].amount)

        // Long.MIN_VALUE cents and double-signed amounts become malformed rows without throwing
        assertEquals(listOf(5, 6, 7), result.malformedRows.map { it.rowNumber })
    }

    @Test
    fun `header heuristics prefer exact split expense and income columns over partial cumulative amount`() {
        val csv = """
            交易日期,支出金额,收入金额,累计金额,备注
            2026-05-01,35.50,,35.50,午饭
            2026-05-02,,500.00,464.50,兼职
        """.trimIndent()

        val preview = CustomBillParser.inspectTable(csv.toByteArray(Charsets.UTF_8))
        assertTrue(preview.isSuccess)
        val suggested = preview.suggestedMapping!!
        assertTrue(suggested.usesSplitAmountColumns)
        assertNull(suggested.amountColumnIndex)
        assertEquals(1, suggested.expenseAmountColumnIndex)
        assertEquals(2, suggested.incomeAmountColumnIndex)

        val parsed = CustomBillParser.parseCsv(csv, suggested, zoneId = shanghaiZone)
        assertTrue(parsed.isSuccess)
        assertEquals(2, parsed.entries.size)
        assertEquals(TransactionType.EXPENSE, parsed.entries[0].transactionType)
        assertEquals(Money.ofCents(3550L), parsed.entries[0].amount)
        assertEquals(TransactionType.INCOME, parsed.entries[1].transactionType)
        assertEquals(Money.ofCents(50_000L), parsed.entries[1].amount)
    }
}

package com.nullcost.core.parser

import com.nullcost.core.model.AccountType
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import java.nio.charset.Charset
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlipayBillParserTest {
    private val testZone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val gbkCharset: Charset = Charset.forName("GBK")

    @Test
    fun `parses realistic anonymized modern alipay gbk csv with refunds closed rows neutrals and footer`() {
        val gbkBytes = AlipayBillTestFixtures.buildRealisticModernAlipayCsv().toByteArray(gbkCharset)
        val result = AlipayBillParser.parse(
            bytes = gbkBytes,
            fileName = "alipay_record_20250501_20250531.csv",
            zoneId = testZone,
        )

        assertTrue("Parse failed: ${result.failureReason} ${result.failureMessage}", result.isSuccess)
        assertEquals(BillImportFormat.CSV, result.format)
        assertEquals(AlipayBillSchema.MODERN, result.schema)
        assertEquals(14, result.headerRowNumber)
        assertTrue("Unexpected row errors: ${result.errors}", result.errors.isEmpty())

        assertEquals("GB18030", result.metadata.detectedCharset)
        assertEquals("测试用户B", result.metadata.accountName)
        assertEquals("138****8888", result.metadata.accountId)
        assertEquals("2025-05-01 00:00:00", result.metadata.startTimeText)
        assertEquals("2025-05-31 23:59:59", result.metadata.endTimeText)
        assertEquals("全部", result.metadata.exportType)
        assertEquals("2025-06-01 10:00:00", result.metadata.exportTimeText)
        assertEquals(13, result.metadata.declaredRecordCount)
        assertEquals(3, result.metadata.declaredIncomeCount)
        assertEquals(Money.ofCents(608_125L), result.metadata.declaredIncomeAmount)
        assertEquals(4, result.metadata.declaredExpenseCount)
        assertEquals(Money.ofCents(136_591L), result.metadata.declaredExpenseAmount)
        assertEquals(6, result.metadata.declaredNeutralCount)
        assertEquals(Money.ofCents(553_550L), result.metadata.declaredNeutralAmount)
        assertTrue("Expected trailing footer lines captured", result.metadata.rawFooterLines.size >= 3)

        // 10 active entries + 3 skipped (交易关闭, 等待付款, 还款失败)
        assertEquals(10, result.entries.size)
        assertEquals(3, result.skippedRows.size)

        assertModernExpenseAndRefundEntries(result.entries)
        assertModernIncomeAndNeutralEntries(result.entries)
        assertModernAlipaySkippedRows(result.skippedRows)
    }

    @Test
    fun `parses identical modern alipay csv in utf8 and utf8 bom producing identical entries`() {
        val csvText = AlipayBillTestFixtures.buildRealisticModernAlipayCsv()
        val gbkResult = AlipayBillParser.parseCsv(csvText.toByteArray(gbkCharset), zoneId = testZone)
        val utf8Result = AlipayBillParser.parseCsv(csvText.toByteArray(Charsets.UTF_8), zoneId = testZone)
        val bomBytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + csvText.toByteArray(Charsets.UTF_8)
        val bomResult = AlipayBillParser.parseCsv(bomBytes, zoneId = testZone)

        assertTrue(gbkResult.isSuccess)
        assertTrue(utf8Result.isSuccess)
        assertTrue(bomResult.isSuccess)

        assertEquals("GB18030", gbkResult.metadata.detectedCharset)
        assertEquals("UTF-8", utf8Result.metadata.detectedCharset)
        assertEquals("UTF-8", bomResult.metadata.detectedCharset)

        assertEquals(gbkResult.entries, utf8Result.entries)
        assertEquals(gbkResult.entries, bomResult.entries)
        assertEquals(gbkResult.skippedRows, utf8Result.skippedRows)
        assertEquals(gbkResult.skippedRows, bomResult.skippedRows)
    }

    @Test
    fun `parses realistic legacy alipay web gbk csv with trailing tabs footers partial refund and revoked funds`() {
        val gbkBytes = AlipayBillTestFixtures.buildRealisticLegacyAlipayCsv().toByteArray(gbkCharset)
        val result = AlipayBillParser.parse(gbkBytes, fileName = "alipay_record_202401.csv", zoneId = testZone)

        assertTrue("Legacy parse failed: ${result.failureReason} ${result.failureMessage}", result.isSuccess)
        assertEquals(BillImportFormat.CSV, result.format)
        assertEquals(AlipayBillSchema.LEGACY, result.schema)
        assertEquals(5, result.headerRowNumber)
        assertTrue("Unexpected legacy row errors: ${result.errors}", result.errors.isEmpty())

        // Metadata extracted from BOTH preamble and footer banners
        assertEquals("GB18030", result.metadata.detectedCharset)
        assertEquals("test***@example.com", result.metadata.accountId)
        assertEquals("李四", result.metadata.accountName)
        assertEquals("2024-01-01 00:00:00", result.metadata.startTimeText)
        assertEquals("2024-01-31 23:59:59", result.metadata.endTimeText)
        assertEquals("2024-02-01 09:00:00", result.metadata.exportTimeText)
        assertEquals(8, result.metadata.declaredRecordCount)
        assertEquals(1, result.metadata.declaredIncomeCount)
        assertEquals(Money.ofCents(80_000L), result.metadata.declaredIncomeAmount)
        assertEquals(2, result.metadata.declaredExpenseCount)
        assertEquals(Money.ofCents(39_900L), result.metadata.declaredExpenseAmount)

        // 6 active entries + 2 skipped (交易关闭 + 资金撤回)
        assertEquals(6, result.entries.size)
        assertEquals(2, result.skippedRows.size)

        // 1. Original expense with partial refund metadata (成功退款（元） = 50.00) without mutating original amount
        val partialRefunded = result.entries[0]
        assertEquals(TransactionType.EXPENSE, partialRefunded.transactionType)
        assertEquals(AlipayBillDirection.EXPENSE, partialRefunded.direction)
        assertEquals(Money.ofCents(19_900L), partialRefunded.amount)
        assertEquals(Money.ofCents(5_000L), partialRefunded.refundAmount)
        assertNull(partialRefunded.serviceFee)
        assertEquals("某电商旗舰店", partialRefunded.counterparty)
        assertEquals("冬季外套", partialRefunded.product)
        assertEquals("202401052200140001", partialRefunded.transactionNo)
        assertEquals("M202401050001", partialRefunded.merchantOrderNo)
        assertEquals("已支出", partialRefunded.fundStatus)
        assertFalse(partialRefunded.isRefund)
        assertFalse(partialRefunded.excludeFromStats)

        // 2. Expense with non-zero service fee (服务费（元） = 1.50)
        val withFee = result.entries[1]
        assertEquals(TransactionType.EXPENSE, withFee.transactionType)
        assertEquals(Money.ofCents(20_000L), withFee.amount)
        assertEquals(Money.ofCents(150L), withFee.serviceFee)
        assertNull(withFee.refundAmount)

        // 3. Regular income
        val income = result.entries[2]
        assertEquals(TransactionType.INCOME, income.transactionType)
        assertEquals(Money.ofCents(80_000L), income.amount)
        assertFalse(income.isRefund)
        assertFalse(income.excludeFromStats)

        // 4. Separate refund row (收/支 = 收入, 交易状态 = 退款成功)
        val refund = result.entries[3]
        assertEquals(TransactionType.REFUND, refund.transactionType)
        assertEquals(Money.ofCents(5_000L), refund.amount)
        assertTrue(refund.isRefund)
        assertFalse(refund.isNeutral)
        assertFalse(refund.excludeFromStats)

        // 5. Blank 收/支 Yu'e Bao internal transfer -> TRANSFER, neutral, excluded from stats
        val yeb = result.entries[4]
        assertEquals(TransactionType.TRANSFER, yeb.transactionType)
        assertEquals(AlipayBillDirection.NEUTRAL, yeb.direction)
        assertEquals(Money.ofCents(100_000L), yeb.amount)
        assertTrue(yeb.isNeutral)
        assertTrue(yeb.excludeFromStats)

        // 6. Blank 收/支 credit card repayment -> DEBT_REPAYMENT, neutral, excluded from stats
        val repay = result.entries[5]
        assertEquals(TransactionType.DEBT_REPAYMENT, repay.transactionType)
        assertEquals(Money.ofCents(150_000L), repay.amount)
        assertTrue(repay.isNeutral)
        assertTrue(repay.excludeFromStats)

        // Skipped rows: 交易关闭 and 资金撤回
        assertEquals(AlipaySkipReason.TRADE_CLOSED, result.skippedRows[0].reason)
        assertEquals(Money.ofCents(9_900L), result.skippedRows[0].amount)
        assertEquals(AlipaySkipReason.CANCELLED, result.skippedRows[1].reason)
        assertEquals("资金撤回", result.skippedRows[1].fundStatus)
    }

    @Test
    fun `parses realistic modern alipay xlsx with sharedStrings numeric cells sparse columns and serial dates`() {
        val csvBytes = AlipayBillTestFixtures.buildRealisticModernAlipayCsv().toByteArray(gbkCharset)
        val csvResult = AlipayBillParser.parseCsv(csvBytes, zoneId = testZone)
        val xlsxBytes = AlipayBillTestFixtures.buildMatchingModernAlipayXlsxBytes()
        val xlsxResult = AlipayBillParser.parse(xlsxBytes, fileName = "alipay_202505.xlsx", zoneId = testZone)

        assertTrue(csvResult.isSuccess)
        assertTrue("XLSX failed: ${xlsxResult.failureReason} ${xlsxResult.failureMessage}", xlsxResult.isSuccess)
        assertEquals(BillImportFormat.XLSX, xlsxResult.format)
        assertEquals(AlipayBillSchema.MODERN, xlsxResult.schema)
        assertEquals(14, xlsxResult.headerRowNumber)
        assertTrue("Unexpected XLSX row errors: ${xlsxResult.errors}", xlsxResult.errors.isEmpty())

        assertEquals(csvResult.metadata.accountName, xlsxResult.metadata.accountName)
        assertEquals(csvResult.metadata.accountId, xlsxResult.metadata.accountId)
        assertEquals(csvResult.metadata.declaredRecordCount, xlsxResult.metadata.declaredRecordCount)
        assertEquals(csvResult.entries, xlsxResult.entries)
        assertEquals(csvResult.skippedRows, xlsxResult.skippedRows)
    }

    @Test
    fun `auto detects xlsx via zip magic without filename and handles corrupt xlsx or unsupported xls`() {
        val xlsxBytes = AlipayBillTestFixtures.buildMatchingModernAlipayXlsxBytes()
        val autoResult = AlipayBillParser.parse(xlsxBytes, fileName = null, zoneId = testZone)
        assertTrue(autoResult.isSuccess)
        assertEquals(BillImportFormat.XLSX, autoResult.format)
        assertEquals(10, autoResult.entries.size)
        assertEquals(3, autoResult.skippedRows.size)

        val corruptXlsx = AlipayBillParser.parse("not-a-zip".toByteArray(), fileName = "alipay.xlsx")
        assertFalse(corruptXlsx.isSuccess)
        assertEquals(BillImportFormat.XLSX, corruptXlsx.format)
        assertEquals(BillFailureReason.CORRUPT_ARCHIVE, corruptXlsx.failureReason)

        val legacyXls = AlipayBillParser.parse(byteArrayOf(0xD0.toByte(), 0xCF.toByte()), fileName = "alipay.xls")
        assertFalse(legacyXls.isSuccess)
        assertEquals(BillFailureReason.UNSUPPORTED_FORMAT, legacyXls.failureReason)
    }

    @Test
    fun `tolerates malformed data rows while preserving valid entries and enforces strict positive money`() {
        val csv = """
            交易时间,交易分类,交易对方,对方账号,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号,商家订单号,备注
            2025/5/1 8:05,餐饮美食,早餐店,,豆浆油条,支出,¥12.50,余额宝,交易成功,A001,M001,
            2025-02-29 09:00:00,餐饮美食,无效日期,,商品,支出,10.00,花呗,交易成功,A002,M002,
            2025-05-01 10:00:00,餐饮美食,坏金额,,商品,支出,12.345,花呗,交易成功,A003,M003,
            2025-05-01 11:00:00,餐饮美食,零元单,,优惠券,支出,0.00,花呗,交易成功,A004,M004,
            2025-05-01 12:00:00,餐饮美食,负数支出,,手工调整,支出,-12.00,花呗,交易成功,A005,M005,
            2025-05-01 13:00:00,转账红包,负数收入,,异常,收入,-50.00,账户余额,交易成功,A006,M006,
            2025-05-01 14:00:00,餐饮美食,未知方向,,商品,未知,20.00,花呗,交易成功,A007,M007,
            2025-05-01 15:00:00,数码电器,大额订单,,工作站,支出,"¥99,999,999.99",招商银行信用卡(1234)&红包,交易成功,A008,M008,
            2025-05-01 16:00:00,日用百货,已取消订单,,零元取消,不计收支,0.00,花呗,已取消,A009,M009,
        """.trimIndent()

        val result = AlipayBillParser.parseCsv(csv, zoneId = testZone)
        assertTrue(result.isSuccess)
        assertEquals(1, result.headerRowNumber)
        assertEquals(3, result.entries.size)
        assertEquals(1, result.skippedRows.size)
        assertEquals(5, result.errors.size)

        assertEquals(LocalDateTime.of(2025, 5, 1, 8, 5, 0), result.entries[0].occurredAt)
        assertEquals(Money.ofCents(1250L), result.entries[0].amount)
        assertEquals(AccountType.ALIPAY, result.entries[0].accountTypeHint)

        assertEquals(Money.ofCents(1200L), result.entries[1].amount)
        assertEquals(TransactionType.EXPENSE, result.entries[1].transactionType)

        assertEquals(Money.ofCents(9_999_999_999L), result.entries[2].amount)
        assertEquals(AccountType.CREDIT_CARD, result.entries[2].accountTypeHint)

        assertEquals(AlipaySkipReason.CANCELLED, result.skippedRows[0].reason)
        assertEquals(Money.ZERO, result.skippedRows[0].amount)

        assertEquals(listOf(3, 4, 5, 7, 8), result.errors.map { it.rowNumber })
    }

    @Test
    fun `rejects empty input missing header wechat header corrupt zip zip bomb and xxe xlsx cleanly`() {
        val empty = AlipayBillParser.parse(ByteArray(0))
        assertFalse(empty.isSuccess)
        assertEquals(BillFailureReason.EMPTY_INPUT, empty.failureReason)

        val missingHeader = AlipayBillParser.parseCsv("foo,bar,baz\n1,2,3\n")
        assertFalse(missingHeader.isSuccess)
        assertEquals(BillFailureReason.MISSING_HEADER, missingHeader.failureReason)

        val weChatHeader = "交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注\n"
        val wrongBrand = AlipayBillParser.parseCsv(weChatHeader)
        assertFalse(wrongBrand.isSuccess)
        assertEquals(BillFailureReason.MISSING_HEADER, wrongBrand.failureReason)

        val corruptZip = AlipayBillParser.parseXlsx(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x00, 0x01))
        assertFalse(corruptZip.isSuccess)
        assertEquals(BillFailureReason.CORRUPT_ARCHIVE, corruptZip.failureReason)

        val xxeSheet = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE d [ <!ENTITY e SYSTEM "file:///etc/hosts"> ]>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData/></worksheet>
        """.trimIndent()
        val xxeXlsx = XlsxTestWorkbookBuilder.zipEntries(
            mapOf("xl/worksheets/sheet1.xml" to xxeSheet.toByteArray(Charsets.UTF_8)),
        )
        val xxeResult = AlipayBillParser.parseXlsx(xxeXlsx)
        assertFalse(xxeResult.isSuccess)
        assertEquals(BillFailureReason.UNSAFE_XML_CONTENT, xxeResult.failureReason)

        val bombXlsx = XlsxTestWorkbookBuilder.buildWorkbook(
            rows = listOf(
                XlsxTestWorkbookBuilder.TestRow(
                    rowNumber = 1,
                    cellsByColumn = mapOf("A" to XlsxTestWorkbookBuilder.TestCell.Inline("ok")),
                ),
            ),
            extraEntries = mapOf("xl/media/bomb.bin" to ByteArray(64 * 1024)),
        )
        val bombResult = AlipayBillParser.parseXlsx(bombXlsx, limits = XlsxLimits(maxEntryBytes = 4096L))
        assertFalse(bombResult.isSuccess)
        assertEquals(BillFailureReason.SECURITY_LIMIT_EXCEEDED, bombResult.failureReason)
    }

    @Test
    fun `handles zero-data-row alipay export with footer cleanly without false errors`() {
        val csv = """
            支付宝交易记录明细查询
            账号:[empty***@example.com]
            起始日期:[2025-04-01 00:00:00]    终止日期:[2025-04-30 23:59:59]
            ---------------------------------交易记录明细列表------------------------------------
            交易时间,交易分类,交易对方,对方账号,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号,商家订单号,备注
            ------------------------------------------------------------------------------------
            共0笔记录
            导出时间:[2025-05-01 08:00:00]
        """.trimIndent()

        val result = AlipayBillParser.parseCsv(csv.toByteArray(gbkCharset), zoneId = testZone)
        assertTrue(result.isSuccess)
        assertTrue(result.entries.isEmpty())
        assertTrue(result.skippedRows.isEmpty())
        assertTrue(result.errors.isEmpty())
        assertEquals(0, result.metadata.declaredRecordCount)
        assertEquals("2025-05-01 08:00:00", result.metadata.exportTimeText)
    }

    @Test
    fun `enters footer cleanly after separator even when all preceding data rows were malformed`() {
        val csv = """
            交易时间,交易分类,交易对方,对方账号,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号,商家订单号,备注
            2025-02-29 09:00:00,餐饮美食,无效日期商户,,商品,支出,12.50,花呗,交易成功,A201,M201,
            ------------------------------------------------------------------------------------
            这是一条自定义尾注说明，不应被误判为畸形数据行
            1. 仅供个人对账使用
        """.trimIndent()

        val result = AlipayBillParser.parseCsv(csv, zoneId = testZone)
        assertTrue(result.isSuccess)
        assertTrue(result.entries.isEmpty())
        assertTrue(result.skippedRows.isEmpty())
        assertEquals(1, result.errors.size)
        assertEquals(2, result.errors[0].rowNumber)
        assertEquals(3, result.metadata.rawFooterLines.size)
    }

    @Test
    fun `handles failed statuses neutral fund flows exact long cent math and explicit charset override`() {
        val csv = """
            交易时间,交易分类,交易对方,对方账号,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号,商家订单号,备注
            2025-05-10 10:00:00,餐饮美食,便利店,,零食A,支出,¥0.10,账户余额,交易成功,A101,M101,
            2025-05-10 10:01:00,餐饮美食,便利店,,零食B,支出,¥0.20,账户余额,交易成功,A102,M102,
            2025-05-10 10:02:00,餐饮美食,咖啡馆,,拿铁,支出,￥19.90,支付宝,交易成功,A103,M103,
            2025-05-10 11:00:00,信用借还,借呗,,借呗还款,不计收支,500.00,工商银行储蓄卡(1111),交易成功,A104,,
            2025-05-10 12:00:00,转账红包,充值,,账户充值,不计收支,300.00,招商银行储蓄卡(2222),交易成功,A105,,
            2025-05-10 13:00:00,转账红包,银行卡,,转账到银行卡,其他,400.00,账户余额,交易成功,A106,,
            2025-05-10 14:00:00,转账红包,账户互转,,账户互转,/,200.00,余额宝,交易成功,A107,,
            2025-05-10 15:00:00,餐饮美食,商户A,,付款失败单,支出,50.00,花呗,支付失败,A108,,
            2025-05-10 16:00:00,转账红包,银行卡,,充值失败单,不计收支,100.00,招商银行储蓄卡(2222),充值失败,A109,,
            2025-05-10 17:00:00,转账红包,好友,,转账失败单,支出,200.00,账户余额,转账失败,A110,,
        """.trimIndent()

        // GB18030 preserves both half-width ¥ (U+00A5) and full-width ￥ (U+FFE5)
        val gb18030Bytes = csv.toByteArray(BillCharsetDetector.GB18030)
        val result = AlipayBillParser.parse(gb18030Bytes, zoneId = testZone)
        assertTrue(result.isSuccess)
        assertEquals("GB18030", result.metadata.detectedCharset)
        assertTrue("Unexpected errors: ${result.errors}", result.errors.isEmpty())
        assertEquals(7, result.entries.size)
        assertEquals(3, result.skippedRows.size)

        // Explicit GBK charset override with GBK-encodable full-width ￥
        val gbkBytes = csv.replace('¥', '￥').toByteArray(gbkCharset)
        val explicitGbkResult = AlipayBillParser.parse(gbkBytes, charset = gbkCharset, zoneId = testZone)
        assertTrue(explicitGbkResult.isSuccess)
        assertEquals("GBK", explicitGbkResult.metadata.detectedCharset)
        assertEquals(result.entries, explicitGbkResult.entries)
        assertEquals(result.skippedRows, explicitGbkResult.skippedRows)

        val expenseTotal = result.entries
            .filter { it.transactionType == TransactionType.EXPENSE }
            .fold(Money.ZERO) { acc, item -> acc + item.amount }
        assertEquals(Money.ofCents(2020L), expenseTotal)
        assertEquals("20.20", expenseTotal.formatYuan())

        // Neutral flows: Jiebei repayment -> DEBT_REPAYMENT; top-up / transfer-to-bank / self-transfer -> TRANSFER
        assertEquals(TransactionType.DEBT_REPAYMENT, result.entries[3].transactionType)
        assertTrue(result.entries[3].isNeutral && result.entries[3].excludeFromStats)
        assertEquals(TransactionType.TRANSFER, result.entries[4].transactionType)
        assertEquals(TransactionType.TRANSFER, result.entries[5].transactionType)
        assertEquals(TransactionType.TRANSFER, result.entries[6].transactionType)
        assertTrue(result.entries.drop(3).all { it.isNeutral && it.excludeFromStats })

        assertEquals(
            listOf(AlipaySkipReason.FAILED, AlipaySkipReason.FAILED, AlipaySkipReason.FAILED),
            result.skippedRows.map { it.reason },
        )
    }

    private fun assertModernExpenseAndRefundEntries(entries: List<AlipayBillEntry>) {
        // 1. Standard expense via Huabei with quoted comma & trailing tabs
        val e0 = entries[0]
        assertEquals(15, e0.rowNumber)
        assertEquals(LocalDateTime.of(2025, 5, 18, 12, 30, 15), e0.occurredAt)
        assertEquals(
            LocalDateTime.of(2025, 5, 18, 12, 30, 15).atZone(testZone).toInstant().toEpochMilli(),
            e0.occurredAtEpochMillis,
        )
        assertEquals(TransactionType.EXPENSE, e0.transactionType)
        assertEquals(AlipayBillDirection.EXPENSE, e0.direction)
        assertEquals(Money.ofCents(128_050L), e0.amount)
        assertEquals("餐饮美食", e0.categoryName)
        assertEquals("某生鲜超市", e0.counterparty)
        assertEquals("merchant@alipay.com", e0.counterpartyAccount)
        assertEquals("牛排, 蔬菜套装", e0.product)
        assertEquals("花呗&红包", e0.paymentMethod)
        assertEquals(AccountType.HUABEI, e0.accountTypeHint)
        assertEquals("202505182200140001", e0.transactionNo)
        assertEquals("M202505180001", e0.merchantOrderNo)
        assertEquals("周末采买", e0.remark)
        assertFalse(e0.isNeutral)
        assertFalse(e0.isRefund)
        assertFalse(e0.excludeFromStats)

        // 2. Original expense later refunded
        val e1 = entries[1]
        assertEquals(TransactionType.EXPENSE, e1.transactionType)
        assertEquals(Money.ofCents(3_550L), e1.amount)
        assertEquals(AccountType.ALIPAY, e1.accountTypeHint)
        assertFalse(e1.isRefund)
        assertFalse(e1.excludeFromStats)

        // 3. Modern Alipay refund row (收/支 = 不计收支, 交易状态 = 退款成功) -> REFUND, offsets expense
        val e2 = entries[2]
        assertEquals(TransactionType.REFUND, e2.transactionType)
        assertEquals(AlipayBillDirection.NEUTRAL, e2.direction)
        assertEquals("不计收支", e2.rawDirection)
        assertEquals(Money.ofCents(3_550L), e2.amount)
        assertTrue(e2.isRefund)
        assertFalse(e2.isNeutral)
        assertFalse(e2.excludeFromStats)
        assertEquals(Money.ZERO, e1.amount - e2.amount)

        // 4. Income-direction refund row (收/支 = 收入, 交易状态 = 退款成功) -> REFUND
        val e3 = entries[3]
        assertEquals(TransactionType.REFUND, e3.transactionType)
        assertEquals(AlipayBillDirection.INCOME, e3.direction)
        assertEquals(Money.ofCents(8_000L), e3.amount)
        assertTrue(e3.isRefund)
        assertFalse(e3.excludeFromStats)
    }

    private fun assertModernIncomeAndNeutralEntries(entries: List<AlipayBillEntry>) {
        // 5. Standard income (工资/转账)
        val e4 = entries[4]
        assertEquals(TransactionType.INCOME, e4.transactionType)
        assertEquals(Money.ofCents(600_000L), e4.amount)
        assertEquals(AccountType.ALIPAY, e4.accountTypeHint)
        assertFalse(e4.isRefund)
        assertFalse(e4.excludeFromStats)

        // 6. Yu'e Bao daily earnings (收入) -> INCOME
        val e5 = entries[5]
        assertEquals(TransactionType.INCOME, e5.transactionType)
        assertEquals(Money.ofCents(125L), e5.amount)
        assertEquals(AccountType.ALIPAY, e5.accountTypeHint)
        assertFalse(e5.isNeutral)
        assertFalse(e5.excludeFromStats)

        // 7. Neutral Huabei repayment (不计收支) -> DEBT_REPAYMENT, excluded from stats
        val e6 = entries[6]
        assertEquals(TransactionType.DEBT_REPAYMENT, e6.transactionType)
        assertEquals(AlipayBillDirection.NEUTRAL, e6.direction)
        assertEquals(Money.ofCents(150_000L), e6.amount)
        assertEquals(AccountType.BANK_CARD, e6.accountTypeHint)
        assertTrue(e6.isNeutral)
        assertTrue(e6.excludeFromStats)

        // 8. Neutral Yu'e Bao transfer-in -> TRANSFER, excluded from stats
        val e7 = entries[7]
        assertEquals(TransactionType.TRANSFER, e7.transactionType)
        assertEquals(Money.ofCents(200_000L), e7.amount)
        assertEquals(AccountType.BANK_CARD, e7.accountTypeHint)
        assertTrue(e7.isNeutral)
        assertTrue(e7.excludeFromStats)

        // 9. Neutral withdrawal to bank card -> TRANSFER, excluded from stats
        val e8 = entries[8]
        assertEquals(TransactionType.TRANSFER, e8.transactionType)
        assertEquals(Money.ofCents(100_000L), e8.amount)
        assertEquals(AccountType.ALIPAY, e8.accountTypeHint)
        assertTrue(e8.isNeutral)
        assertTrue(e8.excludeFromStats)

        // 10. Small 1-cent expense via credit card with full-width ￥
        val e9 = entries[9]
        assertEquals(TransactionType.EXPENSE, e9.transactionType)
        assertEquals(Money.ofCents(1L), e9.amount)
        assertEquals(AccountType.CREDIT_CARD, e9.accountTypeHint)
        assertFalse(e9.excludeFromStats)
    }

    private fun assertModernAlipaySkippedRows(skipped: List<AlipaySkippedRow>) {
        assertEquals(AlipaySkipReason.TRADE_CLOSED, skipped[0].reason)
        assertEquals("交易关闭", skipped[0].status)
        assertEquals(Money.ofCents(4_990L), skipped[0].amount)
        assertEquals("某电商商户", skipped[0].counterparty)

        assertEquals(AlipaySkipReason.UNPAID, skipped[1].reason)
        assertEquals("等待付款", skipped[1].status)
        assertEquals(Money.ofCents(19_900L), skipped[1].amount)

        assertEquals(AlipaySkipReason.FAILED, skipped[2].reason)
        assertEquals("还款失败", skipped[2].status)
        assertEquals(Money.ofCents(100_000L), skipped[2].amount)
    }
}

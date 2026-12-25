package com.nullcost.core.parser

import com.nullcost.core.model.AccountType
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeChatBillParserTest {
    private val testZone: ZoneId = ZoneId.of("Asia/Shanghai")

    @Test
    fun `parses realistic anonymized wechat official csv with utf8 bom preamble tabs quotes refunds and neutrals`() {
        val csvBytes = buildRealisticWeChatCsvBytes()
        val result = WeChatBillParser.parse(csvBytes, fileName = "微信支付账单(20250501-20250531).csv", zoneId = testZone)

        assertTrue(result.isSuccess)
        assertEquals(BillImportFormat.CSV, result.format)
        assertEquals(17, result.headerRowNumber)
        assertTrue("Unexpected row errors: ${result.errors}", result.errors.isEmpty())
        assertEquals(12, result.entries.size)

        // Verify metadata extraction
        assertEquals("测试用户A", result.metadata.nickname)
        assertEquals("2025-05-01 00:00:00", result.metadata.startTimeText)
        assertEquals("2025-05-31 23:59:59", result.metadata.endTimeText)
        assertEquals("全部", result.metadata.exportType)
        assertEquals("2025-06-01 09:00:00", result.metadata.exportTimeText)
        assertEquals(12, result.metadata.declaredRecordCount)
        assertEquals(3, result.metadata.declaredIncomeCount)
        assertEquals(Money.ofCents(508_550L), result.metadata.declaredIncomeAmount)
        assertEquals(5, result.metadata.declaredExpenseCount)
        assertEquals(Money.ofCents(135_601L), result.metadata.declaredExpenseAmount)
        assertEquals(4, result.metadata.declaredNeutralCount)
        assertEquals(Money.ofCents(450_000L), result.metadata.declaredNeutralAmount)

        assertRealisticEntries(result.entries)
    }

    @Test
    fun `parses realistic wechat xlsx with sharedStrings sparse columns numeric cells and serial dates like csv`() {
        val csvResult = WeChatBillParser.parseCsv(buildRealisticWeChatCsvBytes(), zoneId = testZone)
        val xlsxBytes = buildMatchingWeChatXlsxBytes()
        val xlsxResult = WeChatBillParser.parse(xlsxBytes, fileName = "wechat_202505.xlsx", zoneId = testZone)

        assertTrue(csvResult.isSuccess)
        assertTrue("XLSX parse failed: ${xlsxResult.failureReason} ${xlsxResult.failureMessage}", xlsxResult.isSuccess)
        assertEquals(BillImportFormat.XLSX, xlsxResult.format)
        assertEquals(17, xlsxResult.headerRowNumber)
        assertTrue("Unexpected XLSX row errors: ${xlsxResult.errors}", xlsxResult.errors.isEmpty())

        assertEquals(csvResult.metadata.nickname, xlsxResult.metadata.nickname)
        assertEquals(csvResult.metadata.declaredRecordCount, xlsxResult.metadata.declaredRecordCount)
        assertEquals(csvResult.metadata.declaredExpenseAmount, xlsxResult.metadata.declaredExpenseAmount)
        assertEquals(csvResult.entries, xlsxResult.entries)
    }

    @Test
    fun `auto detects xlsx via zip magic even without fileName and flags corrupt xlsx or unsupported xls`() {
        val xlsxBytes = buildMatchingWeChatXlsxBytes()
        val autoResult = WeChatBillParser.parse(xlsxBytes, fileName = null, zoneId = testZone)
        assertTrue(autoResult.isSuccess)
        assertEquals(BillImportFormat.XLSX, autoResult.format)
        assertEquals(12, autoResult.entries.size)

        val corruptXlsx = WeChatBillParser.parse("not-zip-content".toByteArray(), fileName = "bill.xlsx")
        assertFalse(corruptXlsx.isSuccess)
        assertEquals(BillImportFormat.XLSX, corruptXlsx.format)
        assertEquals(BillFailureReason.CORRUPT_ARCHIVE, corruptXlsx.failureReason)

        val legacyXls = WeChatBillParser.parse(byteArrayOf(0xD0.toByte(), 0xCF.toByte()), fileName = "legacy.xls")
        assertFalse(legacyXls.isSuccess)
        assertEquals(BillFailureReason.UNSUPPORTED_FORMAT, legacyXls.failureReason)
    }

    @Test
    fun `tolerates malformed data rows while returning valid entries and handles negative and zero amounts`() {
        val csv = """
            微信支付账单明细
            交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注
            2025-05-01 08:15:00,商户消费,早餐店,豆浆油条,支出,¥12.50,零钱,支付成功,420001	,M001	,/
            2025-02-29 09:00:00,商户消费,无效日期商户,商品,支出,¥10.00,零钱,支付成功,420002,M002,/
            2025-05-01 10:00:00,商户消费,坏金额商户,商品,支出,¥12.345,零钱,支付成功,420003,M003,/
            2025-05-01 11:00:00,商户消费,零元订单,优惠券,支出,¥0.00,零钱,支付成功,420004,M004,/
            2025-05-01 12:00:00,商户消费,负数支出商户,手工调整,支出,-¥12.00,零钱,支付成功,420005,M005,/
            2025-05-01 13:00:00,转账,负数收入异常,异常,收入,-¥50.00,零钱,已存入零钱,420006,M006,/
            2025-05-01 14:00:00,商户消费,未知方向商户,商品,未知,¥20.00,零钱,支付成功,420007,M007,/
            2025-05-01 15:00:00,商户消费,超高精度大额,家电,支出,"¥99,999,999.99",招商银行信用卡(1234),支付成功,420008,M008,/
        """.trimIndent()

        val result = WeChatBillParser.parseCsv(csv, zoneId = testZone)
        assertTrue(result.isSuccess)
        assertEquals(2, result.headerRowNumber)
        assertEquals(3, result.entries.size)
        assertEquals(5, result.errors.size)

        // Valid entries
        assertEquals(3, result.entries[0].rowNumber)
        assertEquals(Money.ofCents(1250L), result.entries[0].amount)

        // Negative expense normalized to exact positive magnitude
        assertEquals(7, result.entries[1].rowNumber)
        assertEquals(TransactionType.EXPENSE, result.entries[1].transactionType)
        assertEquals(Money.ofCents(1200L), result.entries[1].amount)

        // Large exact Long-cent precision without Float/Double drift
        assertEquals(10, result.entries[2].rowNumber)
        assertEquals(Money.ofCents(9_999_999_999L), result.entries[2].amount)

        // Verify collected row error line numbers
        assertEquals(listOf(4, 5, 6, 8, 9), result.errors.map { it.rowNumber })
    }

    @Test
    fun `rejects empty file missing header corrupt zip and xxe xlsx cleanly`() {
        val empty = WeChatBillParser.parse(ByteArray(0))
        assertFalse(empty.isSuccess)
        assertEquals(BillFailureReason.EMPTY_INPUT, empty.failureReason)

        val missingHeader = WeChatBillParser.parseCsv("foo,bar,baz\n1,2,3\n")
        assertFalse(missingHeader.isSuccess)
        assertEquals(BillFailureReason.MISSING_HEADER, missingHeader.failureReason)

        val corruptZip = WeChatBillParser.parseXlsx(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x00, 0x01))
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
        val xxeResult = WeChatBillParser.parseXlsx(xxeXlsx)
        assertFalse(xxeResult.isSuccess)
        assertEquals(BillFailureReason.UNSAFE_XML_CONTENT, xxeResult.failureReason)
    }

    @Test
    fun `preserves exact long cent addition without float drift across typical decimal fractions`() {
        val csv = """
            交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注
            2025-05-10 10:00:00,商户消费,便利店,零食A,支出,¥0.10,零钱,支付成功,T1,M1,/
            2025-05-10 10:01:00,商户消费,便利店,零食B,支出,¥0.20,零钱,支付成功,T2,M2,/
            2025-05-10 10:02:00,商户消费,咖啡馆,拿铁,支出,￥19.90,零钱,支付成功,T3,M3,/
        """.trimIndent()

        val result = WeChatBillParser.parseCsv(csv, zoneId = testZone)
        assertTrue(result.isSuccess)
        val total = result.entries.fold(Money.ZERO) { acc, item -> acc + item.amount }
        assertEquals(Money.ofCents(2020L), total)
        assertEquals("20.20", total.formatYuan())
    }

    @Test
    fun `handles alternative date formats multiline quoted remarks status refunds and family card neutrals`() {
        val csv = """
            交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注
            2025/05/12 9:05:00,亲属卡,家人,/,/,¥300.00,亲属卡,支付成功,T101,/,"第一行备注
            第二行备注"
            2025-05-12 18:30,零钱通转出,零钱通,/,不计收支,¥500.00,零钱通,转出成功,T102,/,/
            2025-05-13 10:00:00,转账,好友小王,/,收入,¥88.00,零钱,朋友已退还,T103,/,/
        """.trimIndent()

        val result = WeChatBillParser.parseCsv(csv, zoneId = testZone)
        assertTrue(result.isSuccess)
        assertTrue(result.errors.isEmpty())
        assertEquals(3, result.entries.size)

        val familyCard = result.entries[0]
        assertEquals(LocalDateTime.of(2025, 5, 12, 9, 5, 0), familyCard.occurredAt)
        assertEquals(TransactionType.TRANSFER, familyCard.transactionType)
        assertEquals(AccountType.WECHAT, familyCard.accountTypeHint)
        assertTrue(familyCard.isNeutral)
        assertTrue(familyCard.excludeFromStats)
        assertEquals("第一行备注\n第二行备注", familyCard.remark)

        val lqtOut = result.entries[1]
        assertEquals(LocalDateTime.of(2025, 5, 12, 18, 30, 0), lqtOut.occurredAt)
        assertEquals(TransactionType.TRANSFER, lqtOut.transactionType)
        assertTrue(lqtOut.isNeutral)
        assertTrue(lqtOut.excludeFromStats)

        val returnedTransfer = result.entries[2]
        assertEquals(TransactionType.REFUND, returnedTransfer.transactionType)
        assertTrue(returnedTransfer.isRefund)
        assertFalse(returnedTransfer.isNeutral)
        assertFalse(returnedTransfer.excludeFromStats)
    }

    @Test
    fun `classifies 其他 neutral direction and neutral refund rows without distorting stats`() {
        val csv = """
            交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注
            2025-05-14 11:00:00,亲属卡交易,家人,代付,其他,¥120.00,亲属卡,支付成功,T201,/,/
            2025-05-14 12:00:00,零钱通退款,零钱通,/,/,¥50.00,零钱通,退款成功,T202,/,/
            2025-05-14 13:00:00,信用卡还款,招商银行信用卡,信用卡还款,其他,¥300.00,零钱,已退款,T203,/,/
        """.trimIndent()

        val result = WeChatBillParser.parseCsv(csv, zoneId = testZone)
        assertTrue(result.isSuccess)
        assertTrue("Unexpected errors: ${result.errors}", result.errors.isEmpty())
        assertEquals(3, result.entries.size)

        val otherNeutral = result.entries[0]
        assertEquals(WeChatBillDirection.NEUTRAL, otherNeutral.direction)
        assertEquals("其他", otherNeutral.rawDirection)
        assertEquals(TransactionType.TRANSFER, otherNeutral.transactionType)
        assertTrue(otherNeutral.isNeutral)
        assertTrue(otherNeutral.excludeFromStats)
        assertFalse(otherNeutral.isRefund)

        val neutralTradeRefund = result.entries[1]
        assertEquals(WeChatBillDirection.NEUTRAL, neutralTradeRefund.direction)
        assertEquals(TransactionType.TRANSFER, neutralTradeRefund.transactionType)
        assertTrue(neutralTradeRefund.isNeutral)
        assertTrue(neutralTradeRefund.excludeFromStats)
        assertTrue(neutralTradeRefund.isRefund)

        val neutralStatusRefund = result.entries[2]
        assertEquals(WeChatBillDirection.NEUTRAL, neutralStatusRefund.direction)
        assertEquals(TransactionType.DEBT_REPAYMENT, neutralStatusRefund.transactionType)
        assertTrue(neutralStatusRefund.isNeutral)
        assertTrue(neutralStatusRefund.excludeFromStats)
        assertTrue(neutralStatusRefund.isRefund)
    }

    private fun assertRealisticEntries(entries: List<WeChatBillEntry>) {
        assertExpenseAndRefundEntries(entries)
        assertIncomeAndNeutralEntries(entries)
    }

    private fun assertExpenseAndRefundEntries(entries: List<WeChatBillEntry>) {
        // 1. Standard expense with comma-formatted amount, quoted product comma, trailing tabs in IDs
        val e0 = entries[0]
        assertEquals(18, e0.rowNumber)
        assertEquals(LocalDateTime.of(2025, 5, 18, 12, 30, 15), e0.occurredAt)
        assertEquals(
            LocalDateTime.of(2025, 5, 18, 12, 30, 15).atZone(testZone).toInstant().toEpochMilli(),
            e0.occurredAtEpochMillis,
        )
        assertEquals(TransactionType.EXPENSE, e0.transactionType)
        assertEquals(WeChatBillDirection.EXPENSE, e0.direction)
        assertEquals(Money.ofCents(128_050L), e0.amount)
        assertEquals("某生鲜超市", e0.counterparty)
        assertEquals("牛排, 蔬菜套装", e0.product)
        assertEquals("招商银行信用卡(1234)", e0.paymentMethod)
        assertEquals(AccountType.CREDIT_CARD, e0.accountTypeHint)
        assertEquals("4200002156202505180001", e0.transactionNo)
        assertEquals("M202505180001", e0.merchantOrderNo)
        assertEquals("周末采买", e0.remark)
        assertFalse(e0.isNeutral)
        assertFalse(e0.isRefund)
        assertFalse(e0.excludeFromStats)

        // 2. Tiny 1-cent expense with full-width ￥ and "/" placeholders cleaned to ""
        val e1 = entries[1]
        assertEquals(TransactionType.EXPENSE, e1.transactionType)
        assertEquals(Money.ofCents(1L), e1.amount)
        assertEquals("", e1.product)
        assertEquals("零钱", e1.paymentMethod)
        assertEquals(AccountType.WECHAT, e1.accountTypeHint)
        assertEquals("", e1.merchantOrderNo)
        assertEquals("", e1.remark)

        // 3. Original expense that was later fully refunded (stays EXPENSE, not excluded, so REFUND offsets cleanly)
        val e2 = entries[2]
        assertEquals(TransactionType.EXPENSE, e2.transactionType)
        assertEquals(Money.ofCents(3550L), e2.amount)
        assertFalse(e2.isRefund)
        assertFalse(e2.excludeFromStats)

        // 4. Matching refund row (收入 + 商户消费-退款 -> REFUND, isRefund = true, not excluded)
        val e3 = entries[3]
        assertEquals(TransactionType.REFUND, e3.transactionType)
        assertEquals(WeChatBillDirection.INCOME, e3.direction)
        assertEquals(Money.ofCents(3550L), e3.amount)
        assertTrue(e3.isRefund)
        assertFalse(e3.isNeutral)
        assertFalse(e3.excludeFromStats)

        // Net expense across e2 + e3 cancels to exactly 0 cents
        assertEquals(Money.ZERO, e2.amount - e3.amount)

        // 5. Failed/closed expense -> excluded from daily stats
        val e4 = entries[4]
        assertEquals(TransactionType.EXPENSE, e4.transactionType)
        assertEquals(Money.ofCents(4000L), e4.amount)
        assertTrue(e4.excludeFromStats)
    }

    private fun assertIncomeAndNeutralEntries(entries: List<WeChatBillEntry>) {
        // 6. Regular income (微信红包)
        val e5 = entries[5]
        assertEquals(TransactionType.INCOME, e5.transactionType)
        assertEquals(WeChatBillDirection.INCOME, e5.direction)
        assertEquals(Money.ofCents(50_000L), e5.amount)
        assertFalse(e5.isRefund)
        assertFalse(e5.excludeFromStats)

        // 7. Regular income (转账)
        val e6 = entries[6]
        assertEquals(TransactionType.INCOME, e6.transactionType)
        assertEquals(Money.ofCents(455_000L), e6.amount)
        assertEquals("", e6.paymentMethod)
        assertNull(e6.accountTypeHint)

        // 8. Neutral "/" 零钱提现 -> TRANSFER, isNeutral = true, excludeFromStats = true
        val e7 = entries[7]
        assertEquals(TransactionType.TRANSFER, e7.transactionType)
        assertEquals(WeChatBillDirection.NEUTRAL, e7.direction)
        assertEquals("/", e7.rawDirection)
        assertEquals(Money.ofCents(100_000L), e7.amount)
        assertTrue(e7.isNeutral)
        assertTrue(e7.excludeFromStats)

        // 9. Neutral "/" 零钱充值 -> TRANSFER, bank card account hint
        val e8 = entries[8]
        assertEquals(TransactionType.TRANSFER, e8.transactionType)
        assertEquals(AccountType.BANK_CARD, e8.accountTypeHint)
        assertTrue(e8.isNeutral)
        assertTrue(e8.excludeFromStats)

        // 10. Neutral "不计收支" 信用卡还款 -> DEBT_REPAYMENT, isNeutral = true, excludeFromStats = true
        val e9 = entries[9]
        assertEquals(TransactionType.DEBT_REPAYMENT, e9.transactionType)
        assertEquals(WeChatBillDirection.NEUTRAL, e9.direction)
        assertEquals("不计收支", e9.rawDirection)
        assertEquals(Money.ofCents(200_000L), e9.amount)
        assertTrue(e9.isNeutral)
        assertTrue(e9.excludeFromStats)

        // 11. Neutral "/" 转入零钱通 -> TRANSFER, WECHAT account hint
        val e10 = entries[10]
        assertEquals(TransactionType.TRANSFER, e10.transactionType)
        assertEquals(AccountType.WECHAT, e10.accountTypeHint)
        assertTrue(e10.isNeutral)
        assertTrue(e10.excludeFromStats)

        // 12. Expense via 分付 -> OTHER_LIABILITY account hint
        val e11 = entries[11]
        assertEquals(TransactionType.EXPENSE, e11.transactionType)
        assertEquals(AccountType.OTHER_LIABILITY, e11.accountTypeHint)
        assertEquals(Money.ofCents(2000L), e11.amount)
        assertFalse(e11.excludeFromStats)
    }

    private fun buildRealisticWeChatCsvBytes(): ByteArray {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        val csv = listOf(
            "微信支付账单明细,,,,,,,,,",
            "微信昵称：[测试用户A],,,,,,,,,",
            "起始时间：[2025-05-01 00:00:00] 终止时间：[2025-05-31 23:59:59],,,,,,,,,",
            "导出类型：[全部],,,,,,,,,",
            "导出时间：[2025-06-01 09:00:00],,,,,,,,,",
            ",,,,,,,,,",
            "共12笔记录,,,,,,,,,",
            "收入：3笔 5085.50元,,,,,,,,,",
            "支出：5笔 1356.01元,,,,,,,,,",
            "中性交易：4笔 4500.00元,,,,,,,,,",
            "注：,,,,,,,,,",
            "1.充值/提现/理财通购买/零钱通存取/信用卡还款等交易，将计入中性交易,,,,,,,,,",
            "2.本明细仅展示当前账单中的交易，不包括已删除的记录,,,,,,,,,",
            "3.本明细仅供个人对账使用,,,,,,,,,",
            ",,,,,,,,,",
            "----------------------微信支付账单明细列表--------------------,,,,,,,,,",
            "交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注",
            "2025-05-18 12:30:15,商户消费,某生鲜超市,\"牛排, 蔬菜套装\",支出,\"¥1,280.50\"," +
                "招商银行信用卡(1234),支付成功,4200002156202505180001\t,M202505180001\t,周末采买",
            "2025-05-18 14:00:00,扫二维码付款,自动售货机,/,支出,￥0.01,零钱,支付成功,4200002156202505180002\t,/,/",
            "2025-05-19 09:10:00,商户消费,某外卖平台,早餐套餐,支出,¥35.50,零钱,已全额退款,4200002156202505190003\t,M202505190003\t,/",
            "2025-05-19 09:45:00,商户消费-退款,某外卖平台,早餐套餐,收入,¥35.50,零钱,已全额退款,4200002156202505190004\t,M202505190003\t,/",
            "2025-05-20 11:00:00,商户消费,某电商商户,未付款订单,支出,¥40.00,零钱,交易关闭,4200002156202505200005\t,M202505200005\t,/",
            "2025-05-21 18:20:00,微信红包,好友小明,/,收入,¥500.00,零钱,已存入零钱,1000039501202505210006\t,/,生日红包",
            "2025-05-22 10:00:00,转账,同事小红,/,收入,\"¥4,550.00\",/,已收钱,1000039501202505220007\t,/,/",
            "2025-05-23 15:30:00,零钱提现,工商银行(5678),/,/,¥1000.00,零钱,提现已到账,1000039501202505230008\t,/,/",
            "2025-05-24 08:00:00,零钱充值,零钱充值,/,/,¥500.00,工商银行储蓄卡(5678),已存入零钱,1000039501202505240009\t,/,/",
            "2025-05-25 16:00:00,信用卡还款,招商银行信用卡,信用卡还款,不计收支,\"¥2,000.00\",零钱,已还款,1000039501202505250010\t,/,/",
            "2025-05-26 20:00:00,转入零钱通,零钱通,/,/,¥1000.00,零钱通,转入成功,1000039501202505260011\t,/,/",
            "2025-05-27 08:30:00,商户消费,地铁出行,乘车码,支出,¥20.00,分付,支付成功,4200002156202505270012\t,M202505270012\t,通勤",
        ).joinToString("\r\n") + "\r\n"
        return bom + csv.toByteArray(Charsets.UTF_8)
    }

    private fun buildXlsxPreambleRows(): List<XlsxTestWorkbookBuilder.TestRow> = listOf(
        1 to "微信支付账单明细",
        2 to "微信昵称：[测试用户A]",
        3 to "起始时间：[2025-05-01 00:00:00] 终止时间：[2025-05-31 23:59:59]",
        4 to "导出类型：[全部]",
        5 to "导出时间：[2025-06-01 09:00:00]",
        7 to "共12笔记录",
        8 to "收入：3笔 5085.50元",
        9 to "支出：5笔 1356.01元",
        10 to "中性交易：4笔 4500.00元",
        11 to "注：",
        12 to "1.充值/提现/理财通购买/零钱通存取/信用卡还款等交易，将计入中性交易",
        13 to "2.本明细仅展示当前账单中的交易，不包括已删除的记录",
        14 to "3.本明细仅供个人对账使用",
        16 to "----------------------微信支付账单明细列表--------------------",
    ).map { (rowNum, text) ->
        XlsxTestWorkbookBuilder.TestRow(
            rowNumber = rowNum,
            cellsByColumn = mapOf("A" to XlsxTestWorkbookBuilder.TestCell.Shared(text)),
        )
    }

    private fun buildXlsxHeaderRow(): XlsxTestWorkbookBuilder.TestRow = XlsxTestWorkbookBuilder.TestRow(
        rowNumber = 17,
        cellsByColumn = linkedMapOf(
            "A" to XlsxTestWorkbookBuilder.TestCell.RichShared(listOf("交易", "时间")),
            "B" to XlsxTestWorkbookBuilder.TestCell.Shared("交易类型"),
            "C" to XlsxTestWorkbookBuilder.TestCell.Shared("交易对方"),
            "D" to XlsxTestWorkbookBuilder.TestCell.Shared("商品"),
            "E" to XlsxTestWorkbookBuilder.TestCell.Shared("收/支"),
            "F" to XlsxTestWorkbookBuilder.TestCell.Shared("金额(元)"),
            "G" to XlsxTestWorkbookBuilder.TestCell.Shared("支付方式"),
            "H" to XlsxTestWorkbookBuilder.TestCell.Shared("当前状态"),
            "I" to XlsxTestWorkbookBuilder.TestCell.Shared("交易单号"),
            "J" to XlsxTestWorkbookBuilder.TestCell.Shared("商户单号"),
            "K" to XlsxTestWorkbookBuilder.TestCell.Shared("备注"),
        ),
    )

    private fun buildXlsxSpecialDataRows(): List<XlsxTestWorkbookBuilder.TestRow> = listOf(
        // Row 18 uses Excel serial date (45795.521006944444 = 2025-05-18 12:30:15) + numeric amount 1280.5
        XlsxTestWorkbookBuilder.TestRow(
            rowNumber = 18,
            cellsByColumn = linkedMapOf(
                "A" to XlsxTestWorkbookBuilder.TestCell.Numeric("45795.521006944444"),
                "B" to XlsxTestWorkbookBuilder.TestCell.Shared("商户消费"),
                "C" to XlsxTestWorkbookBuilder.TestCell.RichShared(listOf("某生鲜", "超市")),
                "D" to XlsxTestWorkbookBuilder.TestCell.Inline("牛排, 蔬菜套装"),
                "E" to XlsxTestWorkbookBuilder.TestCell.Shared("支出"),
                "F" to XlsxTestWorkbookBuilder.TestCell.Numeric("1280.5"),
                "G" to XlsxTestWorkbookBuilder.TestCell.Shared("招商银行信用卡(1234)"),
                "H" to XlsxTestWorkbookBuilder.TestCell.Shared("支付成功"),
                "I" to XlsxTestWorkbookBuilder.TestCell.Shared("4200002156202505180001\t"),
                "J" to XlsxTestWorkbookBuilder.TestCell.Shared("M202505180001\t"),
                "K" to XlsxTestWorkbookBuilder.TestCell.Inline("周末采买"),
            ),
        ),
        // Row 19 omits sparse empty cells D, J, K and uses scientific 1E-2 for ¥0.01
        XlsxTestWorkbookBuilder.TestRow(
            rowNumber = 19,
            cellsByColumn = linkedMapOf(
                "A" to XlsxTestWorkbookBuilder.TestCell.Shared("2025-05-18 14:00:00"),
                "B" to XlsxTestWorkbookBuilder.TestCell.Shared("扫二维码付款"),
                "C" to XlsxTestWorkbookBuilder.TestCell.Shared("自动售货机"),
                "E" to XlsxTestWorkbookBuilder.TestCell.Shared("支出"),
                "F" to XlsxTestWorkbookBuilder.TestCell.Numeric("1E-2"),
                "G" to XlsxTestWorkbookBuilder.TestCell.Shared("零钱"),
                "H" to XlsxTestWorkbookBuilder.TestCell.Shared("支付成功"),
                "I" to XlsxTestWorkbookBuilder.TestCell.Shared("4200002156202505180002"),
            ),
        ),
    )

    private fun buildMatchingWeChatXlsxBytes(): ByteArray {
        val standardRows = listOf(
            xlsxDataRow(
                20, "2025-05-19 09:10:00", "商户消费", "某外卖平台", "早餐套餐", "支出", "¥35.50",
                "零钱", "已全额退款", "4200002156202505190003", "M202505190003", "/",
            ),
            xlsxDataRow(
                21, "2025-05-19 09:45:00", "商户消费-退款", "某外卖平台", "早餐套餐", "收入", "35.5",
                "零钱", "已全额退款", "4200002156202505190004", "M202505190003", "/", numericAmount = true,
            ),
            xlsxDataRow(
                22, "2025-05-20 11:00:00", "商户消费", "某电商商户", "未付款订单", "支出", "¥40.00",
                "零钱", "交易关闭", "4200002156202505200005", "M202505200005", "/",
            ),
            xlsxDataRow(
                23, "2025-05-21 18:20:00", "微信红包", "好友小明", "/", "收入", "500",
                "零钱", "已存入零钱", "1000039501202505210006", "/", "生日红包", numericAmount = true,
            ),
            xlsxDataRow(
                24, "2025-05-22 10:00:00", "转账", "同事小红", "/", "收入", "¥4,550.00",
                "/", "已收钱", "1000039501202505220007", "/", "/",
            ),
            xlsxDataRow(
                25, "2025-05-23 15:30:00", "零钱提现", "工商银行(5678)", "/", "/", "¥1000.00",
                "零钱", "提现已到账", "1000039501202505230008", "/", "/",
            ),
            xlsxDataRow(
                26, "2025-05-24 08:00:00", "零钱充值", "零钱充值", "/", "/", "500.00",
                "工商银行储蓄卡(5678)", "已存入零钱", "1000039501202505240009", "/", "/", numericAmount = true,
            ),
            xlsxDataRow(
                27, "2025-05-25 16:00:00", "信用卡还款", "招商银行信用卡", "信用卡还款", "不计收支", "¥2,000.00",
                "零钱", "已还款", "1000039501202505250010", "/", "/",
            ),
            xlsxDataRow(
                28, "2025-05-26 20:00:00", "转入零钱通", "零钱通", "/", "/", "1000",
                "零钱通", "转入成功", "1000039501202505260011", "/", "/", numericAmount = true,
            ),
            xlsxDataRow(
                29, "2025-05-27 08:30:00", "商户消费", "地铁出行", "乘车码", "支出", "¥20.00",
                "分付", "支付成功", "4200002156202505270012", "M202505270012", "通勤",
            ),
        )
        val rows = buildXlsxPreambleRows() + buildXlsxHeaderRow() + buildXlsxSpecialDataRows() + standardRows
        return XlsxTestWorkbookBuilder.buildWorkbook(rows = rows)
    }

    @Suppress("LongParameterList")
    private fun xlsxDataRow(
        rowNumber: Int,
        time: String,
        tradeType: String,
        counterparty: String,
        product: String,
        direction: String,
        amount: String,
        paymentMethod: String,
        status: String,
        transactionNo: String,
        merchantOrderNo: String,
        remark: String,
        numericAmount: Boolean = false,
    ): XlsxTestWorkbookBuilder.TestRow = XlsxTestWorkbookBuilder.TestRow(
        rowNumber = rowNumber,
        cellsByColumn = linkedMapOf(
            "A" to XlsxTestWorkbookBuilder.TestCell.Shared(time),
            "B" to XlsxTestWorkbookBuilder.TestCell.Shared(tradeType),
            "C" to XlsxTestWorkbookBuilder.TestCell.Shared(counterparty),
            "D" to XlsxTestWorkbookBuilder.TestCell.Shared(product),
            "E" to XlsxTestWorkbookBuilder.TestCell.Shared(direction),
            "F" to if (numericAmount) {
                XlsxTestWorkbookBuilder.TestCell.Numeric(amount)
            } else {
                XlsxTestWorkbookBuilder.TestCell.Shared(amount)
            },
            "G" to XlsxTestWorkbookBuilder.TestCell.Shared(paymentMethod),
            "H" to XlsxTestWorkbookBuilder.TestCell.Shared(status),
            "I" to XlsxTestWorkbookBuilder.TestCell.Shared(transactionNo),
            "J" to XlsxTestWorkbookBuilder.TestCell.Shared(merchantOrderNo),
            "K" to XlsxTestWorkbookBuilder.TestCell.Shared(remark),
        ),
    )
}

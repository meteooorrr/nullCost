package com.nullcost.core.storage

import com.nullcost.core.model.Account
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.Category
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.Money
import com.nullcost.core.model.Tag
import com.nullcost.core.model.Transaction
import com.nullcost.core.model.TransactionType
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YearlyCsvFormatterTest {
    private val shanghaiZone: ZoneId = ZoneId.of("Asia/Shanghai")

    @Test
    fun formatToUtf8BomBytesStartsWithStandardBomAndUsesCrlfLineEndings() {
        val record = sampleRecord(
            id = 101L,
            date = LocalDate.of(2026, 5, 1),
            hour = 12,
            minute = 30,
            second = 45,
            type = TransactionType.EXPENSE,
            amount = Money.ofCents(3550L),
            categoryName = "餐饮美食",
            accountName = "微信零钱",
            merchant = "老乡鸡",
            tagNames = listOf("午餐", "工作日"),
            note = "鸡汤+青菜",
        )

        val bytes = YearlyCsvFormatter.formatToUtf8BomBytes(
            records = listOf(record),
            options = YearlyCsvExportOptions(zoneId = shanghaiZone),
        )

        assertTrue(YearlyCsvFormatter.hasUtf8Bom(bytes))
        assertArrayEquals(
            byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()),
            bytes.copyOfRange(0, 3),
        )

        val csvBody = String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        assertTrue(csvBody.endsWith(YearlyCsvFormatter.CRLF))
        // Every LF must be preceded by CR (strict CRLF)
        for (i in csvBody.indices) {
            if (csvBody[i] == '\n') {
                assertTrue("Expected CR before LF at index $i", i > 0 && csvBody[i - 1] == '\r')
            }
        }

        val parsed = YearlyCsvFormatter.parseCsvBytes(bytes)
        assertEquals(2, parsed.size)
        assertEquals(YearlyCsvFormatter.HEADERS, parsed[0])
        assertEquals(
            listOf(
                "2026-05-01",
                "12:30:45",
                "支出",
                "35.50",
                "餐饮美食",
                "微信零钱",
                "",
                "老乡鸡",
                "午餐;工作日",
                "鸡汤+青菜",
                "否",
                "",
                "",
                "101",
            ),
            parsed[1],
        )
    }

    @Test
    fun escapeFieldHandlesRfc4180SpecialCharactersAndRoundTripsLosslessly() {
        val trickyMerchant = """张记"招牌",牛肉面"""
        val trickyNote = "第一行, 带逗号\n第二行 \"带双引号\"\r\n第三行：中文 & English"
        val record = sampleRecord(
            id = 202L,
            date = LocalDate.of(2025, 8, 15),
            amount = Money.ofCents(12890L),
            merchant = trickyMerchant,
            note = trickyNote,
            tagNames = listOf("聚餐,周末", """"VIP"优惠"""),
        )

        val bytes = YearlyCsvFormatter.formatToUtf8BomBytes(
            records = listOf(record),
            options = YearlyCsvExportOptions(zoneId = shanghaiZone),
        )
        val rawText = String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        assertTrue(rawText.contains(""""张记""招牌"",牛肉面""""))

        val parsed = YearlyCsvFormatter.parseCsvBytes(bytes)
        assertEquals(2, parsed.size)
        val row = parsed[1]
        assertEquals(YearlyCsvFormatter.HEADERS.size, row.size)
        assertEquals(trickyMerchant, row[7])
        assertEquals("""聚餐,周末;"VIP"优惠""", row[8])
        assertEquals(trickyNote, row[9])
    }

    @Test
    fun formulaInjectionDefenseProtectsTextFieldsWithoutCorruptingNegativeMoney() {
        val adjustment = sampleRecord(
            id = 303L,
            date = LocalDate.of(2026, 3, 20),
            type = TransactionType.BALANCE_ADJUSTMENT,
            amount = Money.ofCents(-1205L),
            merchant = "=HYPERLINK(\"http://evil\",\"click\")",
            note = "+CMD|' /C calc'!A0",
            categoryName = "@SUM(A1:A2)",
            accountName = "-招行储蓄卡",
            excludeFromStats = true,
        )

        // Default: neutralizeFormulaInjection = true
        val defendedBytes = YearlyCsvFormatter.formatToUtf8BomBytes(
            records = listOf(adjustment),
            options = YearlyCsvExportOptions(zoneId = shanghaiZone, neutralizeFormulaInjection = true),
        )
        val defendedRow = YearlyCsvFormatter.parseCsvBytes(defendedBytes)[1]
        assertEquals("余额校准", defendedRow[2])
        // Negative money MUST remain exact numeric string "-12.05"
        assertEquals("-12.05", defendedRow[3])
        assertEquals("'@SUM(A1:A2)", defendedRow[4])
        assertEquals("'-招行储蓄卡", defendedRow[5])
        assertEquals("'=HYPERLINK(\"http://evil\",\"click\")", defendedRow[7])
        assertEquals("'+CMD|' /C calc'!A0", defendedRow[9])
        assertEquals("是", defendedRow[10])

        // Explicit opt-out: raw lossless preservation
        val rawBytes = YearlyCsvFormatter.formatToUtf8BomBytes(
            records = listOf(adjustment),
            options = YearlyCsvExportOptions(zoneId = shanghaiZone, neutralizeFormulaInjection = false),
        )
        val rawRow = YearlyCsvFormatter.parseCsvBytes(rawBytes)[1]
        assertEquals("-12.05", rawRow[3])
        assertEquals("@SUM(A1:A2)", rawRow[4])
        assertEquals("-招行储蓄卡", rawRow[5])
        assertEquals("=HYPERLINK(\"http://evil\",\"click\")", rawRow[7])
        assertEquals("+CMD|' /C calc'!A0", rawRow[9])
    }

    @Test
    fun exactIntegerMoneyFormattingHandlesZeroNegativeAndExtremeLongValues() {
        val records = listOf(
            sampleRecord(id = 1L, date = LocalDate.of(2026, 1, 1), amount = Money.ZERO),
            sampleRecord(id = 2L, date = LocalDate.of(2026, 1, 2), amount = Money.ofCents(5L)),
            sampleRecord(
                id = 3L,
                date = LocalDate.of(2026, 1, 3),
                type = TransactionType.BALANCE_ADJUSTMENT,
                amount = Money.ofCents(-99L),
            ),
            sampleRecord(
                id = 4L,
                date = LocalDate.of(2026, 1, 4),
                type = TransactionType.INCOME,
                amount = Money.ofCents(Long.MAX_VALUE),
            ),
            sampleRecord(
                id = 5L,
                date = LocalDate.of(2026, 1, 5),
                type = TransactionType.BALANCE_ADJUSTMENT,
                amount = Money.ofCents(Long.MIN_VALUE),
            ),
        )

        val rows = YearlyCsvFormatter.parseCsvBytes(
            YearlyCsvFormatter.formatToUtf8BomBytes(
                records = records,
                options = YearlyCsvExportOptions(zoneId = ZoneOffset.UTC),
            ),
        )

        assertEquals(6, rows.size)
        assertEquals("0.00", rows[1][3])
        assertEquals("0.05", rows[2][3])
        assertEquals("-0.99", rows[3][3])
        assertEquals("92233720368547758.07", rows[4][3])
        assertEquals("-92233720368547758.08", rows[5][3])
    }

    @Test
    fun fromTransactionMapsModelsAndAllTransactionTypeLabelsAccurately() {
        val references = CsvReferenceNames.fromModels(
            categories = listOf(
                Category(id = 10L, name = "购物消费", type = CategoryType.EXPENSE, iconKey = "bag", colorArgb = 0L),
            ),
            accounts = listOf(
                Account(id = 20L, name = "招商银行", type = AccountType.BANK_CARD),
                Account(id = 21L, name = "招行信用卡", type = AccountType.CREDIT_CARD),
            ),
            tags = listOf(
                Tag(id = 30L, name = "可报销"),
                Tag(id = 31L, name = "出差"),
            ),
        )
        val refundTx = Transaction(
            id = 500L,
            type = TransactionType.REFUND,
            amount = Money.ofCents(4200L),
            occurredAtEpochMillis = LocalDateTime.of(2026, 6, 10, 9, 5, 0)
                .atZone(shanghaiZone)
                .toInstant()
                .toEpochMilli(),
            localDateEpochDay = LocalDate.of(2026, 6, 10).toEpochDay(),
            categoryId = 10L,
            accountId = 20L,
            targetAccountId = 21L,
            note = "退货退款",
            merchant = "京东自营",
            tagIds = listOf(30L, 999L, 31L, 30L),
            excludeFromStats = false,
            refundOfId = 499L,
            receiptRelativePath = "receipts/2026/06/jd_refund.jpg",
        )

        val record = CsvTransactionRecord.fromTransaction(refundTx, references)
        assertEquals(LocalDate.of(2026, 6, 10), record.localDate)
        assertEquals("购物消费", record.categoryName)
        assertEquals("招商银行", record.accountName)
        assertEquals("招行信用卡", record.targetAccountName)
        assertEquals(listOf("可报销", "出差"), record.tagNames)
        assertEquals(499L, record.refundOfId)
        assertEquals("receipts/2026/06/jd_refund.jpg", record.receiptRelativePath)
        assertFalse(record.isDeleted)

        assertEquals("支出", YearlyCsvFormatter.transactionTypeLabel(TransactionType.EXPENSE))
        assertEquals("收入", YearlyCsvFormatter.transactionTypeLabel(TransactionType.INCOME))
        assertEquals("退款", YearlyCsvFormatter.transactionTypeLabel(TransactionType.REFUND))
        assertEquals("转账", YearlyCsvFormatter.transactionTypeLabel(TransactionType.TRANSFER))
        assertEquals("还款", YearlyCsvFormatter.transactionTypeLabel(TransactionType.DEBT_REPAYMENT))
        assertEquals("余额校准", YearlyCsvFormatter.transactionTypeLabel(TransactionType.BALANCE_ADJUSTMENT))
    }

    @Test
    fun groupByYearSortsYearsAscendingExcludesDeletedByDefaultAndUsesLocalDate() {
        // Record occurs 2025-12-31 23:30 UTC (which would be 2026-01-01 07:30 Asia/Shanghai),
        // but localDate is explicitly 2025-12-31, so it MUST group into 2025.
        val crossTimezoneMillis = LocalDateTime.of(2025, 12, 31, 23, 30, 0)
            .toInstant(ZoneOffset.UTC)
            .toEpochMilli()

        val records = listOf(
            sampleRecord(id = 4L, date = LocalDate.of(2026, 2, 10), amount = Money.ofYuan(100)),
            sampleRecord(id = 1L, date = LocalDate.of(2022, 11, 11), amount = Money.ofYuan(50)),
            sampleRecord(
                id = 2L,
                date = LocalDate.of(2025, 12, 31),
                occurredAtEpochMillis = crossTimezoneMillis,
                amount = Money.ofYuan(88),
            ),
            sampleRecord(id = 3L, date = LocalDate.of(2024, 5, 20), amount = Money.ofYuan(20), isDeleted = true),
            sampleRecord(id = 5L, date = LocalDate.of(2026, 2, 10), amount = Money.ofYuan(30)),
            sampleRecord(id = 6L, date = LocalDate.of(2026, 1, 5), amount = Money.ofYuan(15)),
        )

        val defaultGrouped = YearlyCsvFormatter.groupByYear(
            records = records,
            options = YearlyCsvExportOptions(zoneId = shanghaiZone),
        )
        assertEquals(listOf(2022, 2025, 2026), defaultGrouped.keys.toList())
        assertEquals(listOf(6L, 4L, 5L), defaultGrouped.getValue(2026).map { it.id })

        val descWithDeleted = YearlyCsvFormatter.groupByYear(
            records = records,
            options = YearlyCsvExportOptions(
                includeDeleted = true,
                sortOrder = CsvRecordSortOrder.CHRONOLOGICAL_DESC,
            ),
        )
        assertEquals(listOf(2022, 2024, 2025, 2026), descWithDeleted.keys.toList())
        assertEquals(listOf(5L, 4L, 6L), descWithDeleted.getValue(2026).map { it.id })

        val targeted = YearlyCsvFormatter.groupByYear(
            records = records,
            options = YearlyCsvExportOptions(targetYears = setOf(2025, 2026)),
        )
        assertEquals(listOf(2025, 2026), targeted.keys.toList())
    }

    private fun sampleRecord(
        id: Long,
        date: LocalDate,
        hour: Int = 10,
        minute: Int = 0,
        second: Int = 0,
        occurredAtEpochMillis: Long? = null,
        type: TransactionType = TransactionType.EXPENSE,
        amount: Money = Money.ofYuan(10),
        categoryName: String = "餐饮",
        accountName: String = "微信",
        targetAccountName: String = "",
        merchant: String = "",
        tagNames: List<String> = emptyList(),
        note: String = "",
        excludeFromStats: Boolean = false,
        refundOfId: Long? = null,
        receiptRelativePath: String? = null,
        isDeleted: Boolean = false,
    ): CsvTransactionRecord = CsvTransactionRecord(
        id = id,
        localDate = date,
        occurredAtEpochMillis = occurredAtEpochMillis ?: LocalDateTime.of(
            date.year,
            date.monthValue,
            date.dayOfMonth,
            hour,
            minute,
            second,
        ).atZone(shanghaiZone).toInstant().toEpochMilli(),
        type = type,
        amount = amount,
        categoryName = categoryName,
        accountName = accountName,
        targetAccountName = targetAccountName,
        merchant = merchant,
        tagNames = tagNames,
        note = note,
        excludeFromStats = excludeFromStats,
        refundOfId = refundOfId,
        receiptRelativePath = receiptRelativePath,
        isDeleted = isDeleted,
    )
}

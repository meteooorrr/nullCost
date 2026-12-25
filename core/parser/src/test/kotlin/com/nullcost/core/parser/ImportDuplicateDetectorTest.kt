package com.nullcost.core.parser

import com.nullcost.core.model.Money
import com.nullcost.core.model.Transaction
import com.nullcost.core.model.TransactionType
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportDuplicateDetectorTest {
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun epochMillis(dt: LocalDateTime): Long = dt.atZone(zone).toInstant().toEpochMilli()

    private fun existing(
        id: Long,
        dt: LocalDateTime,
        cents: Long,
        type: TransactionType = TransactionType.EXPENSE,
        merchant: String = "",
        note: String = "",
        hasExplicitTime: Boolean = true,
    ): ExistingLedgerRecord = ExistingLedgerRecord(
        transactionId = id,
        occurredAtEpochMillis = epochMillis(dt),
        localDateEpochDay = dt.toLocalDate().toEpochDay(),
        hasExplicitTime = hasExplicitTime,
        amount = Money.ofCents(cents),
        type = type,
        merchant = merchant,
        note = note,
    )

    private fun candidate(
        sourceIndex: Int,
        dt: LocalDateTime,
        cents: Long,
        type: TransactionType = TransactionType.EXPENSE,
        counterparty: String = "",
        note: String = "",
        hasExplicitTime: Boolean = true,
    ): ImportCandidateRecord = ImportCandidateRecord(
        sourceIndex = sourceIndex,
        occurredAtEpochMillis = epochMillis(dt),
        localDateEpochDay = dt.toLocalDate().toEpochDay(),
        hasExplicitTime = hasExplicitTime,
        amount = Money.ofCents(cents),
        type = type,
        counterparty = counterparty,
        note = note,
    )

    @Test
    fun `detects exact duplicates and fuzzy merchant or payment-prefix duplicates`() {
        val baseTime = LocalDateTime.of(2026, 5, 10, 9, 30, 0)
        val existingRecords = listOf(
            existing(
                id = 101L,
                dt = baseTime,
                cents = 3550L,
                merchant = "星巴克",
                note = "拿铁",
            ),
            existing(
                id = 102L,
                dt = LocalDateTime.of(2026, 5, 10, 12, 15, 0),
                cents = 4200L,
                merchant = "",
                note = "星巴克拿铁",
            ),
        )

        val candidates = listOf(
            // Exact match (with payment noise prefix & full-width punctuation)
            candidate(
                sourceIndex = 0,
                dt = baseTime.plusSeconds(45),
                cents = 3550L,
                counterparty = "微信支付-星巴克（国贸店）",
                note = "拿铁",
            ),
            // Fuzzy merchant/note cross-field match 3 hours later on same day
            candidate(
                sourceIndex = 1,
                dt = LocalDateTime.of(2026, 5, 10, 15, 0, 0),
                cents = 4200L,
                counterparty = "星巴克(国贸店)",
                note = "大杯拿铁",
            ),
        )

        val report = ImportDuplicateDetector.detectDuplicates(candidates, existingRecords)
        assertEquals(2, report.assessments.size)

        val a0 = report.assessments[0]
        assertEquals(DuplicateStatus.EXACT_DUPLICATE, a0.status)
        assertTrue(a0.defaultSkip)
        assertTrue(a0.confidence >= 90)
        assertEquals(listOf(101L), a0.matchedExistingTransactionIds)
        assertTrue(DuplicateOrigin.EXISTING_LEDGER in a0.origins)
        assertTrue(a0.reasons.isNotEmpty())

        val a1 = report.assessments[1]
        assertTrue(a1.status == DuplicateStatus.LIKELY_DUPLICATE || a1.status == DuplicateStatus.EXACT_DUPLICATE)
        assertTrue(a1.defaultSkip)
        assertEquals(listOf(102L), a1.matchedExistingTransactionIds)
    }

    @Test
    fun `detects blank-note timestamp duplicates and date-only csv duplicates`() {
        val existingRecords = listOf(
            existing(
                id = 201L,
                dt = LocalDateTime.of(2026, 5, 11, 8, 20, 0),
                cents = 1500L,
                merchant = "",
                note = "",
            ),
            existing(
                id = 202L,
                dt = LocalDateTime.of(2026, 5, 12, 19, 45, 0),
                cents = 8800L,
                merchant = "盒马鲜生",
                note = "买菜",
            ),
            existing(
                id = 203L,
                dt = LocalDateTime.of(2026, 5, 15, 22, 10, 0),
                cents = 12800L,
                merchant = "海底捞火锅",
                note = "聚餐",
            ),
        )

        val candidates = listOf(
            // Exact timestamp with blank notes -> LIKELY_DUPLICATE
            candidate(
                sourceIndex = 0,
                dt = LocalDateTime.of(2026, 5, 11, 8, 20, 0),
                cents = 1500L,
                counterparty = "",
                note = "",
            ),
            // Date-only CSV matching same day + same merchant -> EXACT_DUPLICATE
            candidate(
                sourceIndex = 1,
                dt = LocalDate.of(2026, 5, 12).atStartOfDay(),
                cents = 8800L,
                counterparty = "盒马鲜生(望京店)",
                note = "",
                hasExplicitTime = false,
            ),
            // Date-only CSV matching +1 day settlement delay + matching merchant -> LIKELY_DUPLICATE
            candidate(
                sourceIndex = 2,
                dt = LocalDate.of(2026, 5, 16).atStartOfDay(),
                cents = 12800L,
                counterparty = "海底捞",
                note = "火锅",
                hasExplicitTime = false,
            ),
            // Date-only CSV same day but unrelated merchant -> UNIQUE
            candidate(
                sourceIndex = 3,
                dt = LocalDate.of(2026, 5, 12).atStartOfDay(),
                cents = 8800L,
                counterparty = "中国石化加油站",
                note = "92号汽油",
                hasExplicitTime = false,
            ),
        )

        val report = ImportDuplicateDetector.detectDuplicates(candidates, existingRecords)
        assertEquals(DuplicateStatus.LIKELY_DUPLICATE, report.assessments[0].status)
        assertTrue(report.assessments[0].defaultSkip)
        assertEquals(listOf(201L), report.assessments[0].matchedExistingTransactionIds)

        assertEquals(DuplicateStatus.EXACT_DUPLICATE, report.assessments[1].status)
        assertTrue(report.assessments[1].defaultSkip)
        assertEquals(listOf(202L), report.assessments[1].matchedExistingTransactionIds)

        assertEquals(DuplicateStatus.LIKELY_DUPLICATE, report.assessments[2].status)
        assertTrue(report.assessments[2].defaultSkip)
        assertEquals(listOf(203L), report.assessments[2].matchedExistingTransactionIds)

        assertEquals(DuplicateStatus.UNIQUE, report.assessments[3].status)
        assertFalse(report.assessments[3].defaultSkip)
    }

    @Test
    fun `detects intra-batch duplicates and cross-midnight settlement tolerance`() {
        val existingRecords = listOf(
            existing(
                id = 301L,
                dt = LocalDateTime.of(2026, 5, 1, 23, 55, 0),
                cents = 6600L,
                merchant = "美团外卖",
                note = "夜宵烧烤",
            ),
        )

        val candidates = listOf(
            // Cross-midnight (10 minutes later on next day) matches existing 301L
            candidate(
                sourceIndex = 0,
                dt = LocalDateTime.of(2026, 5, 2, 0, 5, 0),
                cents = 6600L,
                counterparty = "美团外卖",
                note = "烧烤",
            ),
            // First copy of a new transaction -> UNIQUE
            candidate(
                sourceIndex = 1,
                dt = LocalDateTime.of(2026, 5, 3, 12, 0, 0),
                cents = 2900L,
                counterparty = "麦当劳",
                note = "汉堡套餐",
            ),
            // Duplicate copy inside the same file -> INTRA_BATCH duplicate
            candidate(
                sourceIndex = 2,
                dt = LocalDateTime.of(2026, 5, 3, 12, 0, 30),
                cents = 2900L,
                counterparty = "麦当劳",
                note = "汉堡套餐",
            ),
        )

        val report = ImportDuplicateDetector.detectDuplicates(candidates, existingRecords)
        assertEquals(1, report.intraBatchDuplicateCount)

        val crossMidnight = report.assessments[0]
        assertTrue(crossMidnight.status != DuplicateStatus.UNIQUE)
        assertTrue(crossMidnight.defaultSkip)
        assertEquals(listOf(301L), crossMidnight.matchedExistingTransactionIds)

        val firstCopy = report.assessments[1]
        assertEquals(DuplicateStatus.UNIQUE, firstCopy.status)
        assertFalse(firstCopy.defaultSkip)

        val secondCopy = report.assessments[2]
        assertEquals(DuplicateStatus.EXACT_DUPLICATE, secondCopy.status)
        assertTrue(secondCopy.defaultSkip)
        assertEquals(setOf(DuplicateOrigin.INTRA_BATCH), secondCopy.origins)
        assertEquals(listOf(1), secondCopy.matchedBatchIndices)
        assertTrue(secondCopy.matchedExistingTransactionIds.isEmpty())
    }

    @Test
    fun `rejects non-duplicate near-misses including different amount direction date window or unrelated merchant`() {
        val base = LocalDateTime.of(2026, 5, 10, 9, 0, 0)
        val existingRecords = listOf(
            existing(
                id = 401L,
                dt = base,
                cents = 3500L,
                type = TransactionType.EXPENSE,
                merchant = "星巴克",
                note = "拿铁",
            ),
        )

        val candidates = listOf(
            // 1 cent different amount -> UNIQUE
            candidate(0, base, cents = 3501L, counterparty = "星巴克", note = "拿铁"),
            // Different direction (INCOME vs EXPENSE) -> UNIQUE
            candidate(1, base, cents = 3500L, type = TransactionType.INCOME, counterparty = "星巴克", note = "拿铁"),
            // Out-of-window date (3 days later) -> UNIQUE
            candidate(2, base.plusDays(3), cents = 3500L, counterparty = "星巴克", note = "拿铁"),
            // Unrelated merchant on same day with large time gap (9 hours later) -> UNIQUE
            candidate(3, base.plusHours(9), cents = 3500L, counterparty = "滴滴出行", note = "下班打车"),
        )

        val report = ImportDuplicateDetector.detectDuplicates(candidates, existingRecords)
        assertEquals(4, report.uniqueCount)
        assertEquals(0, report.exactDuplicateCount)
        assertEquals(0, report.likelyDuplicateCount)
        report.assessments.forEach { assessment ->
            assertEquals(DuplicateStatus.UNIQUE, assessment.status)
            assertFalse(assessment.defaultSkip)
        }
    }

    @Test
    fun `transaction convenience overload ignores soft-deleted records and supports refund-income cross match`() {
        val dt = LocalDateTime.of(2026, 5, 20, 14, 0, 0)
        val millis = epochMillis(dt)
        val day = dt.toLocalDate().toEpochDay()

        val transactions = listOf(
            Transaction(
                id = 501L,
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(5000L),
                occurredAtEpochMillis = millis,
                localDateEpochDay = day,
                merchant = "优衣库",
                note = "T恤",
                // soft-deleted -> must be ignored
                deletedAtEpochMillis = millis + 10_000L,
            ),
            Transaction(
                id = 502L,
                type = TransactionType.INCOME,
                amount = Money.ofCents(5000L),
                occurredAtEpochMillis = millis,
                localDateEpochDay = day,
                merchant = "优衣库",
                note = "退货退款",
            ),
        )

        val candidates = listOf(
            candidate(0, dt, cents = 5000L, type = TransactionType.EXPENSE, counterparty = "优衣库", note = "T恤"),
            candidate(1, dt, cents = 5000L, type = TransactionType.REFUND, counterparty = "优衣库", note = "退货退款"),
        )

        val defaultReport = ImportDuplicateDetector.detectDuplicatesWithTransactions(candidates, transactions)
        assertEquals(DuplicateStatus.UNIQUE, defaultReport.assessments[0].status)
        assertEquals(DuplicateStatus.UNIQUE, defaultReport.assessments[1].status)

        val crossMatchReport = ImportDuplicateDetector.detectDuplicatesWithTransactions(
            candidates = candidates,
            existingTransactions = transactions,
            config = DuplicateDetectionConfig(allowRefundIncomeCrossMatch = true),
        )
        assertEquals(DuplicateStatus.UNIQUE, crossMatchReport.assessments[0].status)
        assertEquals(DuplicateStatus.EXACT_DUPLICATE, crossMatchReport.assessments[1].status)
        assertEquals(listOf(502L), crossMatchReport.assessments[1].matchedExistingTransactionIds)
    }

    @Test
    fun `bucketed detection handles thousands of existing records accurately with custom parser integration`() {
        val baseDate = LocalDate.of(2025, 1, 1)
        val existingRecords = (1..5_000).map { i ->
            val dt = baseDate.plusDays((i % 365).toLong()).atTime(10, i % 60)
            existing(
                id = i.toLong(),
                dt = dt,
                cents = (1000 + i).toLong(),
                merchant = "历史商户$i",
                note = "商品$i",
            )
        }

        val csv = """
            日期,收支,金额,商户,备注
            2025-02-20 10:50:00,支出,10.50,历史商户50,商品50
            2025-06-01 12:00:00,支出,999.99,全新商户,未导入记录
        """.trimIndent()
        val parsed = CustomBillParser.parseCsv(
            text = csv,
            mapping = CustomColumnMapping(
                dateColumnIndex = 0,
                directionColumnIndex = 1,
                amountColumnIndex = 2,
                counterpartyColumnIndex = 3,
                noteColumnIndex = 4,
            ),
            zoneId = zone,
        )
        assertTrue(parsed.isSuccess)
        val candidates = parsed.entries.mapIndexed { idx, entry ->
            ImportCandidateRecord.fromCustomEntry(idx, entry)
        }

        val report = ImportDuplicateDetector.detectDuplicates(candidates, existingRecords)
        assertEquals(1, report.exactDuplicateCount)
        assertEquals(1, report.uniqueCount)
        assertEquals(listOf(50L), report.assessments[0].matchedExistingTransactionIds)
        assertEquals(DuplicateStatus.UNIQUE, report.assessments[1].status)
    }

    @Test
    fun `candidate matching both existing ledger and earlier batch row reports dual origins`() {
        val dt = LocalDateTime.of(2026, 5, 18, 12, 30, 0)
        val existingRecords = listOf(
            existing(
                id = 900L,
                dt = dt,
                cents = 4800L,
                merchant = "喜茶",
                note = "多肉葡萄",
            ),
        )
        val weChatEntry = WeChatBillEntry(
            rowNumber = 18,
            occurredAt = dt,
            occurredAtEpochMillis = epochMillis(dt),
            localDateEpochDay = dt.toLocalDate().toEpochDay(),
            transactionType = TransactionType.EXPENSE,
            direction = WeChatBillDirection.EXPENSE,
            rawDirection = "支出",
            amount = Money.ofCents(4800L),
            tradeType = "商户消费",
            counterparty = "喜茶",
            product = "多肉葡萄",
        )
        val alipayEntry = AlipayBillEntry(
            rowNumber = 25,
            occurredAt = dt.plusSeconds(20),
            occurredAtEpochMillis = epochMillis(dt.plusSeconds(20)),
            localDateEpochDay = dt.toLocalDate().toEpochDay(),
            transactionType = TransactionType.EXPENSE,
            direction = AlipayBillDirection.EXPENSE,
            rawDirection = "支出",
            amount = Money.ofCents(4800L),
            categoryName = "餐饮美食",
            counterparty = "喜茶(三里屯店)",
            product = "多肉葡萄",
        )
        val candidates = listOf(
            ImportCandidateRecord.fromWeChatEntry(0, weChatEntry),
            ImportCandidateRecord.fromAlipayEntry(1, alipayEntry),
        )

        val report = ImportDuplicateDetector.detectDuplicates(candidates, existingRecords)
        assertEquals(2, report.exactDuplicateCount)
        assertEquals(1, report.intraBatchDuplicateCount)

        val second = report.assessments[1]
        assertEquals(DuplicateStatus.EXACT_DUPLICATE, second.status)
        assertEquals(setOf(DuplicateOrigin.EXISTING_LEDGER, DuplicateOrigin.INTRA_BATCH), second.origins)
        assertEquals(listOf(900L), second.matchedExistingTransactionIds)
        assertEquals(listOf(0), second.matchedBatchIndices)
        assertTrue(second.reasons.any { it.contains("同时命中已有账本记录与同批次重复行") })
    }

    @Test
    fun `handles very long notes without int overflow and clamps evidence confidence`() {
        val dt = LocalDateTime.of(2026, 5, 22, 11, 0, 0)
        // 120,000+ chars so 2 * bigramOverlap * 10_000 exceeds Int.MAX_VALUE if computed in 32-bit Int
        val longBase = "星巴克咖啡拿铁".repeat(20_000)
        val existingRecords = listOf(
            existing(
                id = 950L,
                dt = dt,
                cents = 3600L,
                merchant = "星巴克",
                note = longBase,
            ),
            existing(
                id = 951L,
                dt = dt.plusHours(1),
                cents = 1200L,
                merchant = "",
                note = "",
            ),
        )
        val candidates = listOf(
            candidate(
                sourceIndex = 0,
                dt = dt.plusMinutes(2),
                cents = 3600L,
                counterparty = "星巴克",
                note = longBase + "冰美式",
            ),
            candidate(
                sourceIndex = 1,
                dt = dt.plusHours(1),
                cents = 1200L,
                counterparty = "",
                note = "",
            ),
        )

        val report = ImportDuplicateDetector.detectDuplicates(candidates, existingRecords)
        val longMatch = report.assessments[0]
        assertEquals(DuplicateStatus.EXACT_DUPLICATE, longMatch.status)
        assertEquals(listOf(950L), longMatch.matchedExistingTransactionIds)
        assertTrue(longMatch.bestMatch!!.summarySimilarityBps in 9_900..10_000)
        assertTrue(longMatch.bestMatch!!.confidence in 0..100)

        val emptyMatch = report.assessments[1]
        assertEquals(DuplicateStatus.LIKELY_DUPLICATE, emptyMatch.status)
        assertEquals(listOf(951L), emptyMatch.matchedExistingTransactionIds)
        assertTrue(emptyMatch.bestMatch!!.confidence in 0..100)
    }
}

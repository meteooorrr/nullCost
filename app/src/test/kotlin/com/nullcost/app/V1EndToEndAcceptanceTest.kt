package com.nullcost.app

import android.content.Context
import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.Category
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.LedgerCalculator
import com.nullcost.core.model.LoanDirection
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import com.nullcost.core.parser.CategoryMatchSource
import com.nullcost.core.parser.ChatExpenseParser
import com.nullcost.core.parser.CorrectionLearningRequest
import com.nullcost.core.parser.CorrectionRuleLearner
import com.nullcost.core.parser.CustomColumnMapping
import com.nullcost.core.parser.OcrReceiptPageType
import com.nullcost.core.parser.OcrReceiptParser
import com.nullcost.core.parser.OcrReceiptPlatform
import com.nullcost.core.parser.parseWithCorrections
import com.nullcost.core.storage.CsvReferenceNames
import com.nullcost.core.storage.CsvTransactionRecord
import com.nullcost.core.storage.YearlyCsvExportOptions
import com.nullcost.core.storage.YearlyCsvFormatter
import com.nullcost.feature.assets.AccountCreateDraft
import com.nullcost.feature.assets.BalanceCalibrationDraft
import com.nullcost.feature.assets.LoanCreateDraft
import com.nullcost.feature.assets.LoanRepaymentDraft
import com.nullcost.feature.assets.SavingsPlanCreateDraft
import com.nullcost.feature.ledger.LedgerHomeViewModel
import com.nullcost.feature.ledger.QuickTransactionDraft
import com.nullcost.feature.ledger.RefundDraft
import com.nullcost.feature.ledger.getCorrectionRules
import com.nullcost.feature.ledger.recordTransactionsBatch
import com.nullcost.feature.ledger.upsertCorrectionRules
import com.nullcost.feature.settings.InMemoryPrivacyLockStore
import com.nullcost.feature.settings.MigrationBackupInspectResult
import com.nullcost.feature.settings.PinHashEngine
import com.nullcost.feature.settings.PrivacyLockController
import com.nullcost.feature.stats.StatsCategoryDirection
import com.nullcost.feature.stats.StatsComparisonCalculator
import com.nullcost.feature.stats.StatsComparisonChangeKind
import com.nullcost.feature.stats.StatsDailyDistributionMetric
import com.nullcost.feature.stats.StatsMonthlyDailyDistributionCalculator
import com.nullcost.feature.stats.StatsPeriodEngine
import com.nullcost.feature.stats.StatsReportPngRenderer
import com.nullcost.feature.stats.StatsReportRenderRequest
import com.nullcost.feature.stats.StatsTrendChartCalculator
import com.nullcost.feature.stats.StatsTrendSeriesMode
import java.io.File
import java.nio.charset.Charset
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class V1EndToEndAcceptanceTest {
    private val gbkCharset: Charset = Charset.forName("GBK")

    @Test
    fun seedingAccountsCalibrationSavingsPlanAndLoansComputeExactNetWorth() =
        withInMemoryContainer { db, container ->
            assertTrue(container.categoryTagRepository.ensureDefaultCategoriesSeeded())
            assertFalse(container.categoryTagRepository.ensureDefaultCategoriesSeeded())
            assertTrue(container.categoryTagRepository.addTag("出差").getOrThrow() > 0L)

            val bankId = container.assetsRepository.createAccount(
                AccountCreateDraft("招商储蓄卡", AccountType.BANK_CARD, Money.ofYuan(20_000L)),
            )
            val cardId = container.assetsRepository.createAccount(
                AccountCreateDraft(
                    name = "招行信用卡",
                    type = AccountType.CREDIT_CARD,
                    initialBalance = Money.ofYuan(1_500L),
                    creditLimit = Money.ofYuan(30_000L),
                    billingDay = 5,
                    dueDay = 25,
                ),
            )
            assertEquals(Money.ofYuan(28_500L), container.assetsRepository.getAccountById(cardId)!!.availableCredit)

            val cal = container.assetsRepository.calibrateAccountBalance(
                BalanceCalibrationDraft(bankId, Money.ofYuan(22_000L), note = "初始对账校准"),
            )
            val calTx = container.ledgerRepository.getTransactionById(cal.transactionId)!!
            assertEquals(TransactionType.BALANCE_ADJUSTMENT, calTx.type)
            assertEquals(Money.ofYuan(2_000L), calTx.amount)
            assertTrue(calTx.excludeFromStats)
            val calSummary = db.transactionSummaryDao()
                .getPeriodSummary(cal.localDateEpochDay, cal.localDateEpochDay)
            assertEquals(0L, calSummary.totalIncomeCents)
            assertEquals(0L, calSummary.totalExpenseCents)
            assertEquals(Money.ofYuan(22_000L), container.assetsRepository.getAccountById(bankId)!!.balance)

            val today = LocalDate.of(2026, 6, 1)
            val planId = container.savingsPlanRepository.createPlan(
                SavingsPlanCreateDraft(
                    name = "应急储备金",
                    targetAmount = Money.ofYuan(30_000L),
                    targetDateEpochDay = today.plusMonths(4).toEpochDay(),
                    linkedAccountIds = listOf(bankId),
                ),
            )
            val plan = container.savingsPlanRepository.observeActivePlans().first().single { it.id == planId }
            val progress = LedgerCalculator.calculateSavingsProgress(
                plan = plan,
                accounts = container.assetsRepository.observeAllAccounts().first(),
                todayEpochDay = today.toEpochDay(),
            )
            assertEquals(Money.ofYuan(22_000L), progress.currentSaved)
            assertEquals(Money.ofYuan(8_000L), progress.remainingAmount)
            assertEquals(Money.ofYuan(2_000L), progress.requiredMonthlySavings)

            V1AcceptanceFixtures.verifyLoanLifecycle(container, bankId, today)
        }

    @Test
    fun manualQuickEntryTransferRefundReimbursementDailySummaryAndRecycleBin() =
        withInMemoryContainer { db, container ->
            val date = LocalDate.of(2026, 6, 10)
            val day = date.toEpochDay()
            val baseMs = V1AcceptanceFixtures.epochMillis(date, 10, 0)
            val ids = V1AcceptanceFixtures.seedManualLedgerScenario(container, day, baseMs)

            // Bank: 10000 - 120 - 50 + 5000 - 600 - 1000 - 300 + 30 = 12960
            // Alipay wallet (transfer target): 1000 + 600 = 1600; Credit card: 2000 - 1000 = 1000
            assertEquals(Money.ofYuan(12_960L), container.assetsRepository.getAccountById(ids.bankId)!!.balance)
            assertEquals(Money.ofYuan(1_600L), container.assetsRepository.getAccountById(ids.walletId)!!.balance)
            assertEquals(Money.ofYuan(1_000L), container.assetsRepository.getAccountById(ids.cardId)!!.balance)
            V1AcceptanceFixtures.verifyDailySummaryAcrossAllLayers(db, container, day, baseMs)

            // Soft-delete stats-included expense (¥50) -> reduces daily expense stats AND rolls back balance
            container.ledgerRepository.softDeleteTransaction(ids.snackExpenseId)
            assertEquals(Money.ofYuan(13_010L), container.assetsRepository.getAccountById(ids.bankId)!!.balance)
            assertEquals(9_000L, db.transactionSummaryDao().getPeriodSummary(day, day).totalExpenseCents)
            assertEquals(
                listOf(ids.snackExpenseId),
                container.ledgerRepository.observeDeletedTransactions().first().map { it.id },
            )

            // Restore stats-included expense -> restores exact balance AND daily expense stats
            container.ledgerRepository.restoreTransaction(ids.snackExpenseId)
            assertEquals(Money.ofYuan(12_960L), container.assetsRepository.getAccountById(ids.bankId)!!.balance)
            assertEquals(14_000L, db.transactionSummaryDao().getPeriodSummary(day, day).totalExpenseCents)
            assertTrue(container.ledgerRepository.observeDeletedTransactions().first().isEmpty())

            // Soft-delete & restore excluded reimbursement -> balance rolls back/restores, stats unchanged
            container.ledgerRepository.softDeleteTransaction(ids.reimbursementId)
            assertEquals(Money.ofYuan(13_260L), container.assetsRepository.getAccountById(ids.bankId)!!.balance)
            assertEquals(14_000L, db.transactionSummaryDao().getPeriodSummary(day, day).totalExpenseCents)
            container.ledgerRepository.restoreTransaction(ids.reimbursementId)
            assertEquals(Money.ofYuan(12_960L), container.assetsRepository.getAccountById(ids.bankId)!!.balance)
            assertEquals(14_000L, db.transactionSummaryDao().getPeriodSummary(day, day).totalExpenseCents)
        }

    @Test
    fun offlineChatQuickEntryAutoCorrectionLearningAndOcrReceiptParse() =
        withInMemoryContainer { _, container ->
            container.categoryTagRepository.ensureDefaultCategoriesSeeded()
            val categories = container.ledgerRepository.observeAllCategories().first()
            val refDate = LocalDate.of(2026, 6, 15)
            val chatParser = ChatExpenseParser()

            val parsed = chatParser.parseWithCorrections(
                input = "昨天星巴克买咖啡38.5元，打车22元",
                referenceDate = refDate,
                rules = container.ledgerRepository.getCorrectionRules(),
                availableCategories = categories,
            )
            assertEquals(2, parsed.items.size)
            val coffee = parsed.items[0]
            val taxi = parsed.items[1]
            assertEquals(Money.ofCents(3_850L), coffee.transaction.amount)
            assertEquals(Money.ofCents(2_200L), taxi.transaction.amount)
            assertEquals(refDate.minusDays(1), coffee.transaction.localDate)
            val defaultCoffeeMatch = coffee.categoryMatch
            assertNotNull(defaultCoffeeMatch)
            assertEquals(CategoryMatchSource.BUILT_IN_DEFAULT, defaultCoffeeMatch!!.source)

            val overrideCat = categories.first {
                it.type == CategoryType.EXPENSE && it.id != defaultCoffeeMatch.categoryId
            }
            val baseMs = V1AcceptanceFixtures.epochMillis(refDate.minusDays(1), 9, 30)
            val coffeeDraft = QuickTransactionDraft(
                type = coffee.transaction.type,
                amount = coffee.transaction.amount,
                occurredAtEpochMillis = baseMs,
                localDateEpochDay = coffee.transaction.localDate.toEpochDay(),
                categoryId = overrideCat.id,
                merchant = coffee.transaction.merchantHint.orEmpty(),
                note = coffee.transaction.note,
            )
            val taxiDraft = QuickTransactionDraft(
                type = taxi.transaction.type,
                amount = taxi.transaction.amount,
                occurredAtEpochMillis = baseMs + 60_000L,
                localDateEpochDay = taxi.transaction.localDate.toEpochDay(),
                categoryId = taxi.categoryMatch?.categoryId,
                merchant = taxi.transaction.merchantHint.orEmpty(),
                note = taxi.transaction.note,
            )
            assertEquals(2, container.ledgerRepository.recordTransactionsBatch(listOf(coffeeDraft, taxiDraft)).size)

            val learned = CorrectionRuleLearner().learnFromCandidate(
                existingRules = container.ledgerRepository.getCorrectionRules(),
                candidate = coffee.transaction,
                targetCategoryId = overrideCat.id,
                nowEpochMillis = baseMs,
                explicitKeywords = listOf("星巴克"),
            )
            container.ledgerRepository.upsertCorrectionRules(learned.rulesToUpsert)

            val reparsed = chatParser.parseWithCorrections(
                input = "星巴克 42元",
                referenceDate = refDate,
                rules = container.ledgerRepository.getCorrectionRules(),
                availableCategories = categories,
            )
            val match = requireNotNull(reparsed.items.single().categoryMatch)
            assertEquals(overrideCat.id, match.categoryId)
            assertTrue(
                match.source == CategoryMatchSource.USER_MERCHANT ||
                    match.source == CategoryMatchSource.USER_KEYWORD,
            )

            val ocr = requireNotNull(
                OcrReceiptParser().parse(
                    rawText = "星巴克咖啡\n-38.50\n当前状态  支付成功\n支付时间  2026-06-14 09:15:30\n" +
                        "商品  拿铁咖啡\n支付方式  招商银行信用卡(1234)",
                    referenceDate = refDate,
                ),
            )
            assertEquals(OcrReceiptPlatform.WECHAT_PAY, ocr.platform)
            assertEquals(OcrReceiptPageType.BILL_DETAIL, ocr.pageType)
            assertEquals(TransactionType.EXPENSE, ocr.transactionType)
            assertEquals(Money.ofCents(3_850L), ocr.amount)
            assertEquals("星巴克咖啡", ocr.merchant)
            assertEquals(LocalDate.of(2026, 6, 14), ocr.localDate)
            assertEquals(AccountType.CREDIT_CARD, ocr.accountTypeHint)
        }

    @Test
    fun historicalBillImportWeChatAlipayGbkCustomCsvDedupeAndBatchUndo() =
        withInMemoryContainer { _, container ->
            container.categoryTagRepository.ensureDefaultCategoriesSeeded()
            val bankId = container.assetsRepository.createAccount(
                AccountCreateDraft("招行借记卡", AccountType.BANK_CARD, Money.ofYuan(10_000L)),
            )

            val weChatBytes = V1AcceptanceFixtures.sampleWeChatCsv().toByteArray(Charsets.UTF_8)
            val weChatPreview = container.billImportRepository
                .prepareWeChatPreview(weChatBytes, "wx_202505.csv").getOrThrow()
            val weChatCommit = container.billImportRepository.commitImport(weChatPreview).getOrThrow()
            assertEquals(2, weChatCommit.importedCount)

            val alipayBytes = V1AcceptanceFixtures.sampleAlipayGbkCsv().toByteArray(gbkCharset)
            val alipayPreview = container.billImportRepository
                .prepareAlipayPreview(alipayBytes, "alipay_202506.csv").getOrThrow()
            assertEquals(2, container.billImportRepository.commitImport(alipayPreview).getOrThrow().importedCount)

            val customBytes = V1AcceptanceFixtures.sampleCustomCsv().toByteArray(Charsets.UTF_8)
            val table = container.billImportRepository
                .inspectCustomTable(customBytes, "custom_2024.csv").getOrThrow()
            val mapping = table.suggestedMapping ?: CustomColumnMapping(
                dateColumnIndex = 0,
                directionColumnIndex = 1,
                amountColumnIndex = 2,
                categoryColumnIndex = 3,
                noteColumnIndex = 4,
            )
            val customPreview = container.billImportRepository
                .prepareCustomPreview(customBytes, "custom_2024.csv", mapping).getOrThrow()
            assertEquals(2, container.billImportRepository.commitImport(customPreview).getOrThrow().importedCount)

            assertEquals(Money.ofYuan(10_000L), container.assetsRepository.getAccountById(bankId)!!.balance)
            val active = container.ledgerRepository
                .observeTransactionsByDateRange(Long.MIN_VALUE, Long.MAX_VALUE).first()
            assertEquals(6, active.size)
            assertTrue(active.all { it.accountId == null && it.targetAccountId == null })

            val dupPreview = container.billImportRepository
                .prepareWeChatPreview(weChatBytes, "wx_202505.csv").getOrThrow()
            assertEquals(0, dupPreview.selectedImportCount)
            assertEquals(2, dupPreview.skippedDuplicateCount)
            assertTrue(dupPreview.rows.all { it.duplicateAssessment.defaultSkip && it.skipImport })

            val revert = container.billImportRepository.revertImportBatch(weChatCommit.batchId).getOrThrow()
            assertEquals(2, revert.softDeletedCount)
            val remaining = container.ledgerRepository
                .observeTransactionsByDateRange(Long.MIN_VALUE, Long.MAX_VALUE).first()
            assertEquals(4, remaining.size)
            assertEquals(2, container.ledgerRepository.observeDeletedTransactions().first().size)
            assertEquals(Money.ofYuan(10_000L), container.assetsRepository.getAccountById(bankId)!!.balance)
        }

    @Test
    fun multiPeriodStatsHistoricalBrowsingComparisonAndHdPngReportRendering() =
        withInMemoryContainer { _, container ->
            container.categoryTagRepository.ensureDefaultCategoriesSeeded()
            val expenseCats = container.ledgerRepository.observeActiveCategories(CategoryType.EXPENSE).first()
            val incomeCat = container.ledgerRepository.observeActiveCategories(CategoryType.INCOME).first().first()
            V1AcceptanceFixtures.seedMultiPeriodStatsFixture(container, expenseCats, incomeCat)

            val may2026 = StatsPeriodEngine.monthOf(year = 2026, month = 5)
            val weekMay2026 = StatsPeriodEngine.weekOf(LocalDate.of(2026, 5, 12))
            val year2026 = StatsPeriodEngine.yearOf(year = 2026)
            val year2025 = StatsPeriodEngine.yearOf(year = 2025)

            val bundle = container.statsRepository.observePeriodBundle(may2026).first()
            assertEquals(Money.ofYuan(8_000L), bundle.snapshot.summary.totalIncome)
            assertEquals(Money.ofYuan(250L), bundle.snapshot.summary.totalExpense)
            assertEquals(Money.ofYuan(7_750L), bundle.snapshot.summary.netBalance)
            assertEquals(LocalDate.of(2025, 5, 10), bundle.activeDateBounds.minDate)
            assertEquals(LocalDate.of(2026, 5, 18), bundle.activeDateBounds.maxDate)

            val cmpSnap = container.statsRepository.observePeriodComparison(may2026).first()
            val comparison = StatsComparisonCalculator.calculate(may2026, bundle.snapshot.summary, cmpSnap)
            val seq = requireNotNull(comparison.sequential)
            assertEquals(Money.ofYuan(-250L), seq.expense.delta)
            assertEquals(StatsComparisonChangeKind.DECREASED, seq.expense.changeKind)
            assertEquals(500L, seq.expense.magnitudeTenthsPercent)
            val yoy = requireNotNull(comparison.yearOverYear)
            assertEquals(Money.ofYuan(-150L), yoy.expense.delta)
            assertEquals(StatsComparisonChangeKind.DECREASED, yoy.expense.changeKind)
            assertEquals(375L, yoy.expense.magnitudeTenthsPercent)

            val weekSnap = container.statsRepository.observePeriodSnapshot(weekMay2026).first()
            assertEquals(7, weekSnap.buckets.size)
            assertEquals(Money.ofYuan(150L), weekSnap.summary.totalExpense)
            assertEquals(
                Money.ofYuan(750L),
                container.statsRepository.observePeriodSnapshot(year2026).first().summary.totalExpense,
            )
            assertEquals(
                Money.ofYuan(400L),
                container.statsRepository.observePeriodSnapshot(year2025).first().summary.totalExpense,
            )

            val breakdown = container.statsRepository
                .observeCategoryBreakdown(may2026, StatsCategoryDirection.EXPENSE).first()
            assertEquals(2, breakdown.items.size)
            assertEquals(Money.ofYuan(250L), breakdown.netTotal)

            val trend = StatsTrendChartCalculator.buildChartData(
                may2026,
                bundle.snapshot.buckets,
                StatsTrendSeriesMode.BOTH,
            )
            val dist = StatsMonthlyDailyDistributionCalculator.build(
                period = may2026,
                buckets = bundle.snapshot.buckets,
                metric = StatsDailyDistributionMetric.EXPENSE,
                today = LocalDate.of(2026, 5, 20),
            )
            val baseReq = StatsReportRenderRequest(
                period = may2026,
                summary = bundle.snapshot.summary,
                comparison = comparison,
                trendChart = trend,
                categoryBreakdown = breakdown,
                monthlyDailyDistribution = dist,
                hideAmounts = false,
                generatedAt = LocalDateTime.of(2026, 5, 20, 12, 0),
            )
            val renderer = StatsReportPngRenderer()
            val unmasked = renderer.render(baseReq)
            val masked = renderer.render(baseReq.copy(hideAmounts = true))
            V1AcceptanceFixtures.assertValidPng(unmasked.pngBytes)
            V1AcceptanceFixtures.assertValidPng(masked.pngBytes)
            assertEquals("stats_2026_05.png", unmasked.spec.fileName)
            assertEquals(StatsReportPngRenderer.DEFAULT_REPORT_WIDTH_PX, unmasked.widthPx)
            assertTrue(unmasked.heightPx >= 720 && masked.heightPx >= 720)
            assertFalse(unmasked.hideAmounts)
            assertTrue(masked.hideAmounts)
        }

    @Test
    fun yearlyUtf8BomCsvExportMigrationBackupVerifiedFullRestoreAndPrivacyLock() =
        withInMemoryContainer { db, container ->
            V1AcceptanceFixtures.seedFullBackupGraph(container)

            // 1. Yearly UTF-8 BOM CSV export grouping + round-trip parse
            val snap = container.migrationBackupRepository.captureCurrentSnapshot()
            val refs = CsvReferenceNames.fromModels(snap.categories, snap.accounts, snap.tags)
            val csvOpts = YearlyCsvExportOptions(zoneId = V1AcceptanceFixtures.SHANGHAI_ZONE)
            val grouped = YearlyCsvFormatter.groupByYear(
                snap.transactions.map { CsvTransactionRecord.fromTransaction(it, refs) },
                csvOpts,
            )
            assertEquals(listOf(2025, 2026), grouped.keys.toList())
            assertTrue(grouped.values.flatten().none { it.isDeleted })
            val csv2026 = YearlyCsvFormatter.formatToUtf8BomBytes(grouped.getValue(2026), csvOpts)
            assertTrue(YearlyCsvFormatter.hasUtf8Bom(csv2026))
            val parsedCsv = YearlyCsvFormatter.parseCsvBytes(csv2026)
            assertEquals(YearlyCsvFormatter.HEADERS, parsedCsv.first())
            assertEquals(grouped.getValue(2026).size + 1, parsedCsv.size)

            // 2. Full migration backup -> SHA-256 verify -> mutate live DB -> verified full restore
            val beforeEntities = db.backupRestoreDao().readAllForBackup()
            val prepared = container.migrationBackupRepository.prepareManualSaveBackup(
                timestamp = LocalDateTime.of(2026, 6, 20, 14, 30, 0),
            )
            val inspected = container.migrationBackupRepository.inspectBackup(prepared.encoded.zipBytes)
            assertTrue(inspected is MigrationBackupInspectResult.Verified)
            val preview = (inspected as MigrationBackupInspectResult.Verified).preview
            assertEquals(beforeEntities.transactions.size, preview.recordCounts.transactions)
            assertEquals(beforeEntities.accounts.size, preview.recordCounts.accounts)
            assertEquals(beforeEntities.loans.size, preview.recordCounts.loans)
            assertEquals(beforeEntities.savingsPlans.size, preview.recordCounts.savingsPlans)
            assertEquals(beforeEntities.correctionRules.size, preview.recordCounts.correctionRules)

            val dummyAccountId = container.assetsRepository.createAccount(
                AccountCreateDraft("临时账户", AccountType.CASH, Money.ofYuan(99L)),
            )
            val dummyCatId = container.ledgerRepository.observeActiveCategories(CategoryType.EXPENSE).first().first().id
            container.categoryTagRepository.addTag("临时标签").getOrThrow()
            container.ledgerRepository.recordTransaction(
                QuickTransactionDraft(
                    type = TransactionType.EXPENSE,
                    amount = Money.ofYuan(10L),
                    occurredAtEpochMillis = 1_781_913_600_000L,
                    localDateEpochDay = LocalDate.of(2026, 6, 20).toEpochDay(),
                    categoryId = dummyCatId,
                    accountId = dummyAccountId,
                    note = "恢复前临时数据",
                ),
            )

            val restoreResult = container.migrationBackupRepository.restoreMigrationBackup(
                zipBytes = prepared.encoded.zipBytes,
                timestamp = LocalDateTime.of(2026, 6, 20, 14, 35, 0),
            )
            assertTrue("Restore failed: ${restoreResult.errorMessage}", restoreResult.succeeded)
            val safety = requireNotNull(restoreResult.safetySnapshot)
            assertTrue(safety.created)
            val safetyFile = File(requireNotNull(safety.localFilePath))
            assertTrue(safetyFile.exists())
            val safetyInspect = container.migrationBackupRepository.inspectBackup(safetyFile.readBytes())
            assertTrue(safetyInspect is MigrationBackupInspectResult.Verified)
            assertEquals(
                beforeEntities.transactions.size + 1,
                (safetyInspect as MigrationBackupInspectResult.Verified).preview.recordCounts.transactions,
            )
            assertEquals(beforeEntities, db.backupRestoreDao().readAllForBackup())

            // 3. Privacy lock lifecycle
            V1AcceptanceFixtures.verifyPrivacyLockLifecycle()
        }

    private fun withInMemoryContainer(
        block: suspend (NullCostDatabase, AppContainer) -> Unit,
    ) = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        try {
            val container = AppContainer(
                appContext = context,
                databaseOverride = db,
                privacyLockStoreOverride = InMemoryPrivacyLockStore(),
            )
            block(db, container)
        } finally {
            db.close()
        }
    }
}

private data class ManualLedgerScenarioIds(
    val bankId: Long,
    val walletId: Long,
    val cardId: Long,
    val snackExpenseId: Long,
    val reimbursementId: Long,
)

private object V1AcceptanceFixtures {
    val SHANGHAI_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

    private val PNG_MAGIC_HEADER: ByteArray = byteArrayOf(
        0x89.toByte(),
        0x50,
        0x4E,
        0x47,
        0x0D,
        0x0A,
        0x1A,
        0x0A,
    )

    fun epochMillis(date: LocalDate, hour: Int, minute: Int): Long =
        date.atTime(hour, minute).atZone(SHANGHAI_ZONE).toInstant().toEpochMilli()

    suspend fun seedManualLedgerScenario(
        container: AppContainer,
        day: Long,
        baseMs: Long,
    ): ManualLedgerScenarioIds {
        container.categoryTagRepository.ensureDefaultCategoriesSeeded()
        val tagId = container.categoryTagRepository.addTag("聚餐").getOrThrow()
        val expCat = container.ledgerRepository.observeActiveCategories(CategoryType.EXPENSE).first().first()
        val incCat = container.ledgerRepository.observeActiveCategories(CategoryType.INCOME).first().first()
        val bankId = container.assetsRepository.createAccount(
            AccountCreateDraft("储蓄卡", AccountType.BANK_CARD, Money.ofYuan(10_000L)),
        )
        val walletId = container.assetsRepository.createAccount(
            AccountCreateDraft("支付宝余额", AccountType.ALIPAY, Money.ofYuan(1_000L)),
        )
        val cardId = container.assetsRepository.createAccount(
            AccountCreateDraft("信用卡", AccountType.CREDIT_CARD, Money.ofYuan(2_000L)),
        )
        suspend fun record(
            type: TransactionType,
            yuan: Long,
            offsetMs: Long,
            note: String,
            categoryId: Long? = null,
            targetId: Long? = null,
            tags: List<Long> = emptyList(),
            exclude: Boolean = false,
        ): Long = container.ledgerRepository.recordTransaction(
            QuickTransactionDraft(
                type = type,
                amount = Money.ofYuan(yuan),
                occurredAtEpochMillis = baseMs + offsetMs,
                localDateEpochDay = day,
                categoryId = categoryId,
                accountId = bankId,
                targetAccountId = targetId,
                note = note,
                tagIds = tags,
                excludeFromStats = exclude,
            ),
        )

        val expenseId = record(TransactionType.EXPENSE, 120L, 0L, "团队午餐", expCat.id, tags = listOf(tagId))
        val snackId = record(TransactionType.EXPENSE, 50L, 500L, "下午茶", expCat.id)
        record(TransactionType.INCOME, 5_000L, 1_000L, "项目回款", incCat.id)
        record(TransactionType.TRANSFER, 600L, 1_500L, "银行卡转支付宝", targetId = walletId)
        record(TransactionType.DEBT_REPAYMENT, 1_000L, 2_000L, "信用卡还款", targetId = cardId)
        val reimbId = record(TransactionType.EXPENSE, 300L, 3_000L, "公司差旅报销", expCat.id, exclude = true)
        container.ledgerRepository.recordRefund(
            RefundDraft(expenseId, Money.ofYuan(30L), baseMs + 4_000L, day, accountId = bankId, note = "退差价"),
        )
        return ManualLedgerScenarioIds(bankId, walletId, cardId, snackId, reimbId)
    }

    suspend fun verifyLoanLifecycle(
        container: AppContainer,
        bankId: Long,
        today: LocalDate,
    ) {
        val lendId = container.loanRepository.createLoan(
            LoanCreateDraft(
                direction = LoanDirection.LEND,
                counterparty = "同事小李",
                principal = Money.ofYuan(2_000L),
                occurredDateEpochDay = today.toEpochDay(),
                accountId = bankId,
            ),
        )
        assertEquals(Money.ofYuan(20_000L), container.assetsRepository.getAccountById(bankId)!!.balance)
        val midNetWorth = LedgerCalculator.calculateNetWorth(
            accounts = container.assetsRepository.observeAllAccounts().first(),
            loans = container.assetsRepository.observeActiveLoans().first(),
        )
        assertEquals(Money.ofYuan(22_000L), midNetWorth.totalAssets)
        assertEquals(Money.ofYuan(1_500L), midNetWorth.totalLiabilities)
        assertEquals(Money.ofYuan(20_500L), midNetWorth.netWorth)

        container.loanRepository.recordRepayment(
            LoanRepaymentDraft(
                loanId = lendId,
                amount = Money.ofYuan(500L),
                repaidDateEpochDay = today.plusDays(2).toEpochDay(),
                accountId = bankId,
            ),
        )
        val settled = container.loanRepository.recordRepayment(
            LoanRepaymentDraft(
                loanId = lendId,
                settleInFull = true,
                repaidDateEpochDay = today.plusDays(5).toEpochDay(),
                accountId = bankId,
            ),
        )
        assertTrue(settled.settled)
        assertEquals(Money.ofYuan(22_000L), container.assetsRepository.getAccountById(bankId)!!.balance)
        val finalNetWorth = LedgerCalculator.calculateNetWorth(
            accounts = container.assetsRepository.observeAllAccounts().first(),
            loans = container.assetsRepository.observeActiveLoans().first(),
        )
        assertEquals(Money.ofYuan(20_500L), finalNetWorth.netWorth)
    }

    suspend fun verifyDailySummaryAcrossAllLayers(
        db: NullCostDatabase,
        container: AppContainer,
        day: Long,
        clockMs: Long,
    ) {
        val dayTxs = container.ledgerRepository.observeTransactionsByDateRange(day, day).first()
        assertEquals(7, dayTxs.size)
        val calcSummary = LedgerCalculator.summarizePeriod(dayTxs)
        assertEquals(Money.ofYuan(5_000L), calcSummary.totalIncome)
        assertEquals(Money.ofYuan(140L), calcSummary.totalExpense)
        assertEquals(Money.ofYuan(4_860L), calcSummary.netBalance)
        assertEquals(4, calcSummary.transactionCount)

        val sqlSummary = db.transactionSummaryDao().getPeriodSummary(day, day)
        assertEquals(500_000L, sqlSummary.totalIncomeCents)
        assertEquals(14_000L, sqlSummary.totalExpenseCents)
        assertEquals(4, sqlSummary.transactionCount)

        val viewModelStore = ViewModelStore()
        try {
            val factory = LedgerHomeViewModel.factory(
                repository = container.ledgerRepository,
                clock = { clockMs },
                zoneId = SHANGHAI_ZONE,
            )
            val homeVm = ViewModelProvider(viewModelStore, factory)[LedgerHomeViewModel::class.java]
            val group = withTimeout(5_000L) {
                while (homeVm.uiState.value.dayGroups.none { it.summary.localDateEpochDay == day }) {
                    shadowOf(Looper.getMainLooper()).idle()
                    delay(10L)
                }
                homeVm.uiState.value.dayGroups.single { it.summary.localDateEpochDay == day }
            }
            assertEquals(Money.ofYuan(5_000L), group.summary.totalIncome)
            assertEquals(Money.ofYuan(140L), group.summary.totalExpense)
            assertEquals(7, group.items.size)
        } finally {
            viewModelStore.clear()
        }
    }

    suspend fun seedMultiPeriodStatsFixture(
        container: AppContainer,
        expenseCats: List<Category>,
        incomeCat: Category,
    ) {
        suspend fun addTx(type: TransactionType, yuan: Long, date: LocalDate, categoryId: Long): Long =
            container.ledgerRepository.recordTransaction(
                QuickTransactionDraft(
                    type = type,
                    amount = Money.ofYuan(yuan),
                    occurredAtEpochMillis = epochMillis(date, 12, 0),
                    localDateEpochDay = date.toEpochDay(),
                    categoryId = categoryId,
                ),
            )

        addTx(TransactionType.EXPENSE, 400L, LocalDate.of(2025, 5, 10), expenseCats[0].id)
        addTx(TransactionType.EXPENSE, 500L, LocalDate.of(2026, 4, 15), expenseCats[0].id)
        val may12 = LocalDate.of(2026, 5, 12)
        val mayExpenseId = addTx(TransactionType.EXPENSE, 200L, may12, expenseCats[0].id)
        container.ledgerRepository.recordRefund(
            RefundDraft(
                originalTransactionId = mayExpenseId,
                amount = Money.ofYuan(50L),
                occurredAtEpochMillis = epochMillis(may12, 15, 0),
                localDateEpochDay = may12.toEpochDay(),
                note = "部分退款",
            ),
        )
        addTx(TransactionType.EXPENSE, 100L, LocalDate.of(2026, 5, 18), expenseCats[1].id)
        addTx(TransactionType.INCOME, 8_000L, LocalDate.of(2026, 5, 15), incomeCat.id)
    }

    suspend fun seedFullBackupGraph(container: AppContainer) {
        container.categoryTagRepository.ensureDefaultCategoriesSeeded()
        val tagId = container.categoryTagRepository.addTag("年度备份标签").getOrThrow()
        val expCat = container.ledgerRepository.observeActiveCategories(CategoryType.EXPENSE).first().first()
        val bankId = container.assetsRepository.createAccount(
            AccountCreateDraft("备份储蓄卡", AccountType.BANK_CARD, Money.ofYuan(5_000L)),
        )
        container.savingsPlanRepository.createPlan(
            SavingsPlanCreateDraft(
                name = "年度储蓄目标",
                targetAmount = Money.ofYuan(10_000L),
                targetDateEpochDay = LocalDate.of(2026, 12, 31).toEpochDay(),
                linkedAccountIds = listOf(bankId),
            ),
        )
        val loanId = container.loanRepository.createLoan(
            LoanCreateDraft(
                LoanDirection.LEND,
                "朋友小王",
                Money.ofYuan(1_000L),
                LocalDate.of(2026, 2, 1).toEpochDay(),
                accountId = bankId,
            ),
        )
        container.loanRepository.recordRepayment(
            LoanRepaymentDraft(
                loanId = loanId,
                amount = Money.ofYuan(400L),
                repaidDateEpochDay = LocalDate.of(2026, 3, 1).toEpochDay(),
                accountId = bankId,
            ),
        )
        suspend fun recordExpense(date: LocalDate, yuan: Long, note: String, tags: List<Long> = emptyList()): Long =
            container.ledgerRepository.recordTransaction(
                QuickTransactionDraft(
                    type = TransactionType.EXPENSE,
                    amount = Money.ofYuan(yuan),
                    occurredAtEpochMillis = epochMillis(date, 10, 0),
                    localDateEpochDay = date.toEpochDay(),
                    categoryId = expCat.id,
                    accountId = bankId,
                    tagIds = tags,
                    note = note,
                ),
            )
        recordExpense(LocalDate.of(2025, 11, 11), 88L, "双十一消费", listOf(tagId))
        val deletedId = recordExpense(LocalDate.of(2026, 1, 5), 66L, "回收站保留流水")
        container.ledgerRepository.softDeleteTransaction(deletedId)
        recordExpense(LocalDate.of(2026, 6, 1), 120L, "2026常规消费", listOf(tagId))

        val wxPreview = container.billImportRepository
            .prepareWeChatPreview(sampleWeChatCsv().toByteArray(Charsets.UTF_8), "wx_backup.csv").getOrThrow()
        container.billImportRepository.commitImport(wxPreview).getOrThrow()
        val learned = CorrectionRuleLearner().learn(
            existingRules = emptyList(),
            request = CorrectionLearningRequest(
                targetCategoryId = expCat.id,
                targetTransactionType = TransactionType.EXPENSE,
                merchant = "测试商户",
                note = "测试商户",
                rawText = "测试商户 50元",
                nowEpochMillis = 1_780_000_000_000L,
            ),
        )
        container.ledgerRepository.upsertCorrectionRules(learned.rulesToUpsert)
    }

    suspend fun verifyPrivacyLockLifecycle() {
        val store = InMemoryPrivacyLockStore()
        val fastEngine = PinHashEngine(iterations = PinHashEngine.MIN_ITERATIONS)
        val lock = PrivacyLockController(store, fastEngine, cryptoDispatcher = Dispatchers.Unconfined)
        assertTrue(lock.enableLock("246810", "246810").succeeded)
        assertTrue(lock.setFlagSecureEnabled(true).succeeded)

        val coldRestart = PrivacyLockController(store, fastEngine, cryptoDispatcher = Dispatchers.Unconfined)
        assertTrue(coldRestart.state.value.isLockEnabled)
        assertTrue(coldRestart.state.value.isLocked)
        assertTrue(coldRestart.state.value.flagSecureEnabled)

        assertFalse(coldRestart.unlockWithPin("000000").succeeded)
        assertTrue(coldRestart.state.value.isLocked)
        assertEquals(1, coldRestart.state.value.failedAttempts)

        assertTrue(coldRestart.unlockWithPin("246810").succeeded)
        assertFalse(coldRestart.state.value.isLocked)
        assertEquals(0, coldRestart.state.value.failedAttempts)

        assertTrue(coldRestart.disableLock("246810").succeeded)
        assertFalse(coldRestart.state.value.isLockEnabled)
    }

    fun assertValidPng(bytes: ByteArray) {
        assertTrue("PNG payload must not be empty", bytes.size > PNG_MAGIC_HEADER.size)
        assertArrayEquals(PNG_MAGIC_HEADER, bytes.copyOfRange(0, PNG_MAGIC_HEADER.size))
    }

    fun sampleWeChatCsv(): String = """
        交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注
        2025-05-10 08:30:00,商户消费,瑞幸咖啡,生椰拿铁,支出,¥18.50,招行借记卡,支付成功,wx901,m901,/
        2025-05-11 12:00:00,微信红包,好友,生日红包,收入,¥100.00,零钱,已存入零钱,wx902,m902,/
    """.trimIndent()

    fun sampleAlipayGbkCsv(): String = listOf(
        "------------------------------------------------------------------------------------",
        "支付宝（中国）网络技术有限公司  电子客户回单",
        "------------------------支付宝（中国）网络技术有限公司  电子客户回单------------------------",
        "交易时间,交易分类,交易对方,对方账号,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号,商家订单号,备注,",
        "2025-06-05 12:30:00 ,餐饮美食 ,生鲜超市 ,shop@alipay.com ,蔬菜水果 ,支出 ,45.00 ,余额宝 ," +
            "交易成功 ,ali101\t,ma101\t,/ ,",
        "2025-06-06 09:00:00 ,转账红包 ,科技公司 ,hr@alipay.com ,补贴 ,收入 ,200.00 ,账户余额 ," +
            "交易成功 ,ali102\t,/ ,/ ,",
        "2025-06-06 11:00:00 ,日用百货 ,某店铺 ,m@alipay.com ,未付款 ,不计收支 ,99.00 ,花呗 ," +
            "交易关闭 ,ali103\t,/ ,/ ,",
    ).joinToString("\r\n") + "\r\n"

    fun sampleCustomCsv(): String = """
        日期,收支,金额,分类,备注
        2024-11-01,支出,68.00,餐饮,历史聚餐
        2024-11-15,收入,500.00,兼职,历史稿费
    """.trimIndent()
}

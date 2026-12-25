package com.nullcost.feature.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.database.entity.AccountEntity
import com.nullcost.core.database.entity.TransactionEntity
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.ImportSource
import com.nullcost.core.model.TransactionType
import com.nullcost.core.parser.DuplicateOrigin
import com.nullcost.core.parser.DuplicateStatus
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BillImportRepositoryTest {
    private lateinit var database: NullCostDatabase
    private lateinit var categoryTagRepository: CategoryTagRepository
    private lateinit var repository: BillImportRepository
    private var fakeNowMillis: Long = 1_780_000_000_000L

    @Before
    fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        categoryTagRepository = CategoryTagRepository(
            categoryDao = database.categoryDao(),
            tagDao = database.tagDao(),
            clock = { fakeNowMillis },
        )
        categoryTagRepository.ensureDefaultCategoriesSeeded()
        repository = BillImportRepository(
            database = database,
            clock = { fakeNowMillis },
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun weChatImportNeverAltersAccountBalancesAndPreservesNeutralAndRefundFlags() = runBlocking {
        val bankAccountId = database.accountDao().insert(
            AccountEntity(
                name = "招商银行储蓄卡",
                type = AccountType.BANK_CARD,
                balanceCents = 1_000_000L,
            ),
        )
        val wechatAccountId = database.accountDao().insert(
            AccountEntity(
                name = "微信零钱",
                type = AccountType.WECHAT,
                balanceCents = 250_000L,
            ),
        )

        val preview = repository.prepareWeChatPreview(
            bytes = BillImportTestFixtures.SAMPLE_WECHAT_CSV.toByteArray(Charsets.UTF_8),
            fileName = "wechat_202605.csv",
        ).getOrThrow()

        assertEquals(ImportSource.WECHAT, preview.source)
        assertEquals(5, preview.totalParsedCount)
        assertEquals(5, preview.selectedImportCount)

        val commit = repository.commitImport(preview).getOrThrow()
        assertEquals(5, commit.importedCount)
        assertEquals(0, commit.skippedDuplicateCount)
        assertTrue(commit.batchId > 0L)

        // CRITICAL INVARIANT: accountId & targetAccountId are ALWAYS null; account balances NEVER change.
        val allTx = database.transactionDao().getAllForBackup()
        assertEquals(5, allTx.size)
        assertTrue(allTx.all { it.accountId == null && it.targetAccountId == null })
        assertTrue(allTx.all { it.importBatchId == commit.batchId })
        assertEquals(1_000_000L, database.accountDao().getById(bankAccountId)!!.balanceCents)
        assertEquals(250_000L, database.accountDao().getById(wechatAccountId)!!.balanceCents)

        // Neutral transfer keeps excludeFromStats = true and categoryId = null
        val transferTx = allTx.single { it.type == TransactionType.TRANSFER }
        assertTrue(transferTx.excludeFromStats)
        assertNull(transferTx.categoryId)

        // Refund row keeps type = REFUND, excludeFromStats = false
        val refundTx = allTx.single { it.type == TransactionType.REFUND }
        assertFalse(refundTx.excludeFromStats)

        // Payment method preserved as readable context in note
        val mealTx = allTx.single { it.merchant == "美团外卖" }
        assertTrue(mealTx.note.contains("招商银行储蓄卡"))

        // Re-importing the exact same WeChat bill flags all rows as duplicates with defaultSkip = true
        val reimportPreview = repository.prepareWeChatPreview(
            bytes = BillImportTestFixtures.SAMPLE_WECHAT_CSV.toByteArray(Charsets.UTF_8),
            fileName = "wechat_202605.csv",
        ).getOrThrow()
        assertEquals(0, reimportPreview.selectedImportCount)
        assertEquals(5, reimportPreview.skippedDuplicateCount)
        assertTrue(reimportPreview.rows.all { it.skipImport && it.duplicateAssessment.defaultSkip })
    }

    @Test
    fun alipayGbkImportHandlesSkippedClosedRowsAndUnknownCategoryResolutions() = runBlocking {
        val categories = database.categoryDao().getAll()
        val foodCat = categories.single { it.name == "餐饮" && it.type == CategoryType.EXPENSE }
        // Archive a custom category to verify CreateNew restores archived same-name category cleanly
        val archivedId = categoryTagRepository.addCategory(
            name = "宠物美容",
            type = CategoryType.EXPENSE,
            iconKey = "pet",
            colorArgb = CategoryColorPalette.defaultExpenseColorArgb,
        ).getOrThrow()
        categoryTagRepository.setCategoryArchived(archivedId, archived = true).getOrThrow()

        val preview = repository.prepareAlipayPreview(
            bytes = BillImportTestFixtures.gbkBytes(BillImportTestFixtures.SAMPLE_ALIPAY_MODERN_CSV),
            fileName = "alipay_gbk.csv",
        ).getOrThrow()

        assertEquals(ImportSource.ALIPAY, preview.source)
        assertEquals(4, preview.totalParsedCount)
        assertEquals(1, preview.skippedNonSettledCount)
        assertEquals("GB18030", preview.detectedCharset)

        // "餐饮美食" suggests "餐饮"; "宠物美容" is unknown (archived) so user chooses CreateNew; "理财收益" exact-matched
        val foodGroup = preview.unknownCategories.single { it.sourceCategoryName == "餐饮美食" }
        assertEquals(CategoryResolutionAction.MapToExisting(foodCat.id), foodGroup.resolution)

        val petGroup = preview.unknownCategories.single { it.sourceCategoryName == "宠物美容" }
        assertEquals(2, petGroup.affectedRowCount)

        val updatedPreview = preview.copy(
            unknownCategories = preview.unknownCategories.map { group ->
                when (group.sourceCategoryName) {
                    "宠物美容" -> group.copy(
                        resolution = CategoryResolutionAction.CreateNew(
                            name = "宠物美容",
                            type = CategoryType.EXPENSE,
                            iconKey = "pet",
                            colorArgb = CategoryColorPalette.defaultExpenseColorArgb,
                        ),
                    )
                    "餐饮美食" -> group.copy(resolution = CategoryResolutionAction.LeaveUncategorized)
                    else -> group
                }
            },
        )

        val commit = repository.commitImport(updatedPreview).getOrThrow()
        assertEquals(4, commit.importedCount)

        // Archived "宠物美容" was restored and assigned to both pet rows
        val restoredPetCat = database.categoryDao().getById(archivedId)!!
        assertFalse(restoredPetCat.archived)
        val allTx = database.transactionDao().getAllForBackup()
        val petTxs = allTx.filter { it.merchant == "萌宠之家" }
        assertEquals(2, petTxs.size)
        assertTrue(petTxs.all { it.categoryId == archivedId })

        // "餐饮美食" set to LeaveUncategorized -> categoryId is null
        val mcdTx = allTx.single { it.merchant == "麦当劳" }
        assertNull(mcdTx.categoryId)
    }

    @Test
    fun customCsvImportDetectsIntraBatchDuplicatesCreatesBrandNewCategoryAndLinksActiveTags() = runBlocking {
        val travelTagId = categoryTagRepository.addTag("旅行").getOrThrow()
        val reimburseTagId = categoryTagRepository.addTag("报销").getOrThrow()
        val archivedTagId = categoryTagRepository.addTag("差旅").getOrThrow()
        categoryTagRepository.setTagArchived(archivedTagId, archived = true).getOrThrow()

        val bytes = BillImportTestFixtures.SAMPLE_CUSTOM_CSV.toByteArray(Charsets.UTF_8)
        val tablePreview = repository.inspectCustomTable(bytes, "custom_may.csv").getOrThrow()
        val mapping = requireNotNull(tablePreview.suggestedMapping)

        val preview = repository.prepareCustomPreview(bytes, "custom_may.csv", mapping).getOrThrow()
        assertEquals(ImportSource.CUSTOM_CSV, preview.source)
        assertEquals(4, preview.totalParsedCount)
        // Row 1 is an intra-batch duplicate of Row 0 -> defaultSkip = true
        assertEquals(1, preview.intraBatchDuplicateCount)
        assertEquals(3, preview.selectedImportCount)
        assertEquals(1, preview.skippedDuplicateCount)
        val dupRow = preview.rows[1]
        assertTrue(dupRow.skipImport)
        assertTrue(DuplicateOrigin.INTRA_BATCH in dupRow.duplicateAssessment.origins)
        assertEquals(DuplicateStatus.EXACT_DUPLICATE, dupRow.duplicateAssessment.status)

        // Create brand-new expense category "露营装备" and income category "稿费收入"
        val updatedPreview = preview.copy(
            unknownCategories = preview.unknownCategories.map { group ->
                group.copy(
                    resolution = CategoryResolutionAction.CreateNew(
                        name = group.sourceCategoryName,
                        type = group.targetCategoryType,
                        iconKey = group.suggestedIconKey,
                        colorArgb = group.suggestedColorArgb,
                    ),
                )
            },
        )

        val commit = repository.commitImport(updatedPreview).getOrThrow()
        assertEquals(3, commit.importedCount)
        assertEquals(1, commit.skippedDuplicateCount)
        assertTrue("露营装备" in commit.createdCategoryNames)
        assertTrue("稿费收入" in commit.createdCategoryNames)

        val campingCat = database.categoryDao().getAll().single { it.name == "露营装备" }
        val allTx = database.transactionDao().getAllForBackup()
        val campingTx = allTx.single { it.merchant == "户外店" }
        assertEquals(campingCat.id, campingTx.categoryId)
        assertEquals(listOf(travelTagId), database.tagDao().getTagIdsForTransaction(campingTx.id))

        // Active tag "报销" linked, archived tag "差旅" skipped
        val lunchTx = allTx.single { it.merchant == "沙县小吃" }
        assertEquals(listOf(reimburseTagId), database.tagDao().getTagIdsForTransaction(lunchTx.id))
    }

    @Test
    fun revertImportBatchSoftDeletesOnlyTargetBatchPreservesManualRowsAndRejectsDoubleRevert() = runBlocking {
        val bankId = database.accountDao().insert(
            AccountEntity(
                name = "工资卡",
                type = AccountType.BANK_CARD,
                balanceCents = 500_000L,
            ),
        )
        val manualEpochMillis = LocalDateTime.of(2026, 5, 10, 20, 0)
            .atZone(ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli()
        val manualTxId = database.transactionDao().insert(
            TransactionEntity(
                type = TransactionType.EXPENSE,
                amountCents = 9_900L,
                occurredAtEpochMillis = manualEpochMillis,
                localDateEpochDay = LocalDate.of(2026, 5, 10).toEpochDay(),
                accountId = bankId,
                merchant = "手动消费",
                note = "手工记录",
            ),
        )

        val preview1 = repository.prepareWeChatPreview(
            bytes = BillImportTestFixtures.SAMPLE_WECHAT_CSV.toByteArray(Charsets.UTF_8),
            fileName = "batch_1.csv",
        ).getOrThrow()
        val commit1 = repository.commitImport(preview1).getOrThrow()

        fakeNowMillis += 60_000L
        val preview2 = repository.prepareAlipayPreview(
            bytes = BillImportTestFixtures.gbkBytes(BillImportTestFixtures.SAMPLE_ALIPAY_MODERN_CSV),
            fileName = "batch_2.csv",
        ).getOrThrow()
        val commit2 = repository.commitImport(preview2).getOrThrow()

        // Revert only batch 1
        fakeNowMillis += 60_000L
        val revertResult = repository.revertImportBatch(commit1.batchId).getOrThrow()
        assertEquals(commit1.batchId, revertResult.batchId)
        assertEquals(5, revertResult.softDeletedCount)

        // Batch 1 is marked reverted; Batch 2 remains active
        val batches = repository.observeImportBatches().first()
        val batch1 = batches.single { it.id == commit1.batchId }
        val batch2 = batches.single { it.id == commit2.batchId }
        assertTrue(batch1.isReverted)
        assertNotNull(batch1.revertedAtEpochMillis)
        assertFalse(batch2.isReverted)

        // Batch 1 rows are in recycle bin (soft-deleted, never hard-deleted)
        val deleted = database.transactionDao().observeDeleted().first()
        assertEquals(5, deleted.size)
        assertTrue(deleted.all { it.importBatchId == commit1.batchId })

        // Manual transaction and Batch 2 transactions remain untouched
        val activeAfterRevert = database.transactionDao().getAllForBackup().filter { it.deletedAtEpochMillis == null }
        assertEquals(1 + 4, activeAfterRevert.size)
        assertTrue(activeAfterRevert.any { it.id == manualTxId })
        assertEquals(4, activeAfterRevert.count { it.importBatchId == commit2.batchId })

        // Account balance STILL untouched
        assertEquals(500_000L, database.accountDao().getById(bankId)!!.balanceCents)

        // Double-revert fails cleanly
        val doubleRevert = repository.revertImportBatch(commit1.batchId)
        assertTrue(doubleRevert.isFailure)
    }

    @Test
    fun weChatRefundTradeTypeDoesNotCreateUnknownCategoryAndBatchRevertRollsBackManuallyLinkedAccount() = runBlocking {
        val bankId = database.accountDao().insert(
            AccountEntity(
                name = "招商储蓄卡",
                type = AccountType.BANK_CARD,
                balanceCents = 1_000_000L,
            ),
        )
        val untouchedId = database.accountDao().insert(
            AccountEntity(
                name = "微信零钱",
                type = AccountType.WECHAT,
                balanceCents = 50_000L,
            ),
        )

        val preview = repository.prepareWeChatPreview(
            bytes = BillImportTestFixtures.SAMPLE_WECHAT_CSV.toByteArray(Charsets.UTF_8),
            fileName = "wechat_refund_check.csv",
        ).getOrThrow()

        // W-1: "商户消费-退款" MUST NOT create a bogus unknown category group
        assertTrue(preview.unknownCategories.isEmpty())
        val refundRow = preview.rows.single { it.type == TransactionType.REFUND }
        assertNull(refundRow.unknownCategoryKey)

        val commit = repository.commitImport(preview).getOrThrow()
        assertEquals(1_000_000L, database.accountDao().getById(bankId)!!.balanceCents)

        // Simulate user editing one imported expense row (¥18.50) in Ledger to bind bankId (-1850 cents)
        val coffeeEntity = database.transactionDao().getAllForBackup()
            .single { it.merchant == "瑞幸咖啡" && it.type == TransactionType.EXPENSE }
        database.transactionDao().update(coffeeEntity.copy(accountId = bankId))
        database.accountDao().adjustBalance(
            id = bankId,
            deltaCents = -coffeeEntity.amountCents,
            updatedAtEpochMillis = fakeNowMillis,
        )
        assertEquals(998_150L, database.accountDao().getById(bankId)!!.balanceCents)

        // Batch revert rolls back the manually-linked row's balance delta while leaving untouchedId unchanged
        val revert = repository.revertImportBatch(commit.batchId).getOrThrow()
        assertEquals(5, revert.softDeletedCount)
        assertEquals(1_000_000L, database.accountDao().getById(bankId)!!.balanceCents)
        assertEquals(50_000L, database.accountDao().getById(untouchedId)!!.balanceCents)
    }

    @Test
    fun revertImportBatchRejectsBatchWithActiveManualRefundWithoutPartialSoftDeletes() = runBlocking {
        val preview = repository.prepareWeChatPreview(
            bytes = BillImportTestFixtures.SAMPLE_WECHAT_CSV.toByteArray(Charsets.UTF_8),
            fileName = "wechat_with_manual_refund.csv",
        ).getOrThrow()
        val commit = repository.commitImport(preview).getOrThrow()

        val importedExpense = database.transactionDao().getAllForBackup()
            .single { it.merchant == "美团外卖" && it.type == TransactionType.EXPENSE }

        // Attach an active manual refund (importBatchId = null) referencing the imported expense
        database.transactionDao().insert(
            TransactionEntity(
                type = TransactionType.REFUND,
                amountCents = 1_000L,
                occurredAtEpochMillis = importedExpense.occurredAtEpochMillis + 3_600_000L,
                localDateEpochDay = importedExpense.localDateEpochDay,
                refundOfId = importedExpense.id,
                importBatchId = null,
                note = "手动补录部分退款",
            ),
        )

        val revertResult = repository.revertImportBatch(commit.batchId)
        assertTrue(revertResult.isFailure)
        assertTrue(revertResult.exceptionOrNull()?.message.orEmpty().contains("手动退款"))

        // Zero partial soft-deletes and batch remains active
        val batch = database.importBatchDao().getById(commit.batchId)!!
        assertNull(batch.revertedAtEpochMillis)
        val activeInBatch = database.transactionDao().getActiveByImportBatch(commit.batchId)
        assertEquals(5, activeInBatch.size)
    }
}

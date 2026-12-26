package com.nullcost.feature.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.database.entity.TransactionEntity
import com.nullcost.core.database.entity.TransactionTagCrossRef
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.TransactionType
import com.nullcost.core.ui.components.CategoryIconCatalog
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CategoryTagRepositoryTest {
    private lateinit var database: NullCostDatabase
    private lateinit var repository: CategoryTagRepository
    private var fakeNow: Long = 1_700_000_000_000L

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        repository = CategoryTagRepository(
            categoryDao = database.categoryDao(),
            tagDao = database.tagDao(),
            clock = { fakeNow },
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun builtInSeedsUseValidIconCatalogKeys() {
        assertTrue(DefaultCategorySeeds.expenseSeeds.isNotEmpty())
        assertTrue(DefaultCategorySeeds.incomeSeeds.isNotEmpty())
        DefaultCategorySeeds.allSeeds.forEach { seed ->
            assertTrue(
                "Unknown iconKey ${seed.iconKey} for seed ${seed.name}",
                CategoryIconCatalog.containsKey(seed.iconKey),
            )
        }
    }

    @Test
    fun seedIsIdempotentAndDoesNotOverwriteUserEditsOrArchives() = runTest {
        assertTrue(repository.ensureDefaultCategoriesSeeded())
        val initialExpense = repository.observeCategories(CategoryType.EXPENSE).first()
        val initialIncome = repository.observeCategories(CategoryType.INCOME).first()
        assertEquals(DefaultCategorySeeds.expenseSeeds.size, initialExpense.size)
        assertEquals(DefaultCategorySeeds.incomeSeeds.size, initialIncome.size)

        // Rename one category and archive another, then re-run seed check.
        val firstCategory = initialExpense.first()
        val secondCategory = initialExpense[1]
        assertTrue(
            repository.updateCategory(
                id = firstCategory.id,
                name = "日常三餐",
                iconKey = "coffee",
                colorArgb = CategoryColorPalette.colors[2],
            ).isSuccess,
        )
        assertTrue(repository.setCategoryArchived(secondCategory.id, archived = true).isSuccess)

        // Second invocation must be a no-op and preserve user edits + archived state.
        assertFalse(repository.ensureDefaultCategoriesSeeded())
        val afterSecondSeed = repository.observeCategories(CategoryType.EXPENSE).first()
        assertEquals(DefaultCategorySeeds.expenseSeeds.size, afterSecondSeed.size)
        val edited = afterSecondSeed.first { it.id == firstCategory.id }
        assertEquals("日常三餐", edited.name)
        assertEquals("coffee", edited.iconKey)
        assertEquals(CategoryColorPalette.colors[2], edited.colorArgb)
        assertTrue(afterSecondSeed.first { it.id == secondCategory.id }.archived)
    }

    @Test
    fun categoryCrudValidationReorderingAndRestorePersist() = runTest {
        repository.ensureDefaultCategoriesSeeded()

        // Blank and duplicate validations fail cleanly.
        assertTrue(
            repository.addCategory("   ", CategoryType.EXPENSE, "food", CategoryColorPalette.colors[0]).isFailure,
        )
        assertTrue(
            repository.addCategory("餐饮", CategoryType.EXPENSE, "food", CategoryColorPalette.colors[0]).isFailure,
        )

        // Same name is allowed under different CategoryType.
        val newExpenseId = repository.addCategory(
            name = "宠物开销",
            type = CategoryType.EXPENSE,
            iconKey = "pet",
            colorArgb = CategoryColorPalette.colors[5],
        ).getOrThrow()

        val activeExpense = repository.observeActiveCategories(CategoryType.EXPENSE).first()
        val added = activeExpense.last()
        assertEquals(newExpenseId, added.id)
        assertEquals("宠物开销", added.name)
        assertEquals("pet", added.iconKey)
        assertFalse(added.isBuiltIn)

        // Edit name/icon/color and verify duplicate rejection on edit.
        assertTrue(
            repository.updateCategory(
                id = newExpenseId,
                name = "餐饮",
                iconKey = "pet",
                colorArgb = CategoryColorPalette.colors[5],
            ).isFailure,
        )
        assertTrue(
            repository.updateCategory(
                id = newExpenseId,
                name = "毛孩子",
                iconKey = "fitness",
                colorArgb = CategoryColorPalette.colors[7],
            ).isSuccess,
        )
        val updated = database.categoryDao().getById(newExpenseId)!!
        assertEquals("毛孩子", updated.name)
        assertEquals("fitness", updated.iconKey)
        assertEquals(CategoryColorPalette.colors[7], updated.colorArgb)

        // Move first item down, and verify boundary no-op for moving top item up.
        val beforeMove = repository.observeActiveCategories(CategoryType.EXPENSE).first()
        val firstId = beforeMove[0].id
        val secondId = beforeMove[1].id
        assertEquals(false, repository.moveCategory(CategoryType.EXPENSE, firstId, MoveDirection.UP).getOrThrow())
        assertEquals(true, repository.moveCategory(CategoryType.EXPENSE, firstId, MoveDirection.DOWN).getOrThrow())

        val afterMove = repository.observeActiveCategories(CategoryType.EXPENSE).first()
        assertEquals(secondId, afterMove[0].id)
        assertEquals(firstId, afterMove[1].id)

        // Explicit reorderCategories persists exact order.
        val reversedIds = afterMove.map { it.id }.reversed()
        assertTrue(repository.reorderCategories(CategoryType.EXPENSE, reversedIds).isSuccess)
        assertEquals(reversedIds, repository.observeActiveCategories(CategoryType.EXPENSE).first().map { it.id })

        // Archive and restore.
        assertTrue(repository.setCategoryArchived(newExpenseId, archived = true).isSuccess)
        assertFalse(repository.observeActiveCategories(CategoryType.EXPENSE).first().any { it.id == newExpenseId })
        assertTrue(
            repository.observeCategories(CategoryType.EXPENSE).first().any { it.id == newExpenseId && it.archived },
        )

        assertTrue(repository.setCategoryArchived(newExpenseId, archived = false).isSuccess)
        assertTrue(repository.observeActiveCategories(CategoryType.EXPENSE).first().any { it.id == newExpenseId })
    }

    @Test
    fun archivingCategoryDoesNotAffectHistoricalStatistics() = runTest {
        repository.ensureDefaultCategoriesSeeded()
        val foodCategory = repository.observeActiveCategories(CategoryType.EXPENSE).first().first { it.name == "餐饮" }

        val epochDay = LocalDate.of(2026, 12, 24).toEpochDay()
        val txId = database.transactionDao().insert(
            TransactionEntity(
                type = TransactionType.EXPENSE,
                amountCents = 4_850L,
                occurredAtEpochMillis = fakeNow,
                localDateEpochDay = epochDay,
                categoryId = foodCategory.id,
                note = "午饭",
                createdAtEpochMillis = fakeNow,
                updatedAtEpochMillis = fakeNow,
            ),
        )

        val summaryDao = database.transactionSummaryDao()
        val periodBefore = summaryDao.getPeriodSummary(epochDay, epochDay)
        val dailyBefore = summaryDao.getDailySummaries(epochDay, epochDay)
        val categoryBefore = summaryDao.observeCategoryExpenseSummaries(epochDay, epochDay).first()

        // Archive the category used by the historical transaction.
        assertTrue(repository.setCategoryArchived(foodCategory.id, archived = true).isSuccess)

        val periodAfter = summaryDao.getPeriodSummary(epochDay, epochDay)
        val dailyAfter = summaryDao.getDailySummaries(epochDay, epochDay)
        val categoryAfter = summaryDao.observeCategoryExpenseSummaries(epochDay, epochDay).first()

        assertEquals(periodBefore, periodAfter)
        assertEquals(4_850L, periodAfter.totalExpenseCents)
        assertEquals(dailyBefore, dailyAfter)
        assertEquals(categoryBefore, categoryAfter)
        assertEquals(foodCategory.id, categoryAfter.single().categoryId)

        // Transaction row and archived category metadata both remain intact.
        assertEquals(foodCategory.id, database.transactionDao().getById(txId)?.categoryId)
        val archivedRow = database.categoryDao().getById(foodCategory.id)
        assertNotNull(archivedRow)
        assertTrue(archivedRow!!.archived)
    }

    @Test
    fun tagCrudValidationReorderingArchiveAndRestorePersist() = runTest {
        assertTrue(repository.addTag("  ").isFailure)

        val workId = repository.addTag("出差报销", CategoryColorPalette.colors[5]).getOrThrow()
        val travelId = repository.addTag("旅行", CategoryColorPalette.colors[8]).getOrThrow()
        val dinnerId = repository.addTag("聚餐", CategoryColorPalette.colors[0]).getOrThrow()

        // Duplicate name rejected (trimmed & case-insensitive).
        assertTrue(repository.addTag(" 旅行 ").isFailure)

        // Edit tag.
        assertTrue(repository.updateTag(travelId, "家庭旅行", CategoryColorPalette.colors[9]).isSuccess)
        val edited = repository.observeAllTags().first().first { it.id == travelId }
        assertEquals("家庭旅行", edited.name)
        assertEquals(CategoryColorPalette.colors[9], edited.colorArgb)

        // Move tag up & boundary checks.
        assertEquals(false, repository.moveTag(workId, MoveDirection.UP).getOrThrow())
        assertEquals(true, repository.moveTag(dinnerId, MoveDirection.UP).getOrThrow())
        assertEquals(listOf(workId, dinnerId, travelId), repository.observeActiveTags().first().map { it.id })

        // Reorder tags explicitly.
        assertTrue(repository.reorderTags(listOf(travelId, workId, dinnerId)).isSuccess)
        assertEquals(listOf(travelId, workId, dinnerId), repository.observeActiveTags().first().map { it.id })

        // Archive & restore tag.
        assertTrue(repository.setTagArchived(workId, archived = true).isSuccess)
        assertEquals(listOf(travelId, dinnerId), repository.observeActiveTags().first().map { it.id })
        assertTrue(repository.observeAllTags().first().first { it.id == workId }.archived)

        assertTrue(repository.setTagArchived(workId, archived = false).isSuccess)
        assertEquals(listOf(travelId, dinnerId, workId), repository.observeActiveTags().first().map { it.id })
    }

    @Test
    fun deleteArchivedTagPermanentlyRequiresArchivedDetachesLinksAndAllowsNameReuse() = runTest {
        val tagId = repository.addTag("临时报销", CategoryColorPalette.colors[2]).getOrThrow()
        val txId = database.transactionDao().insert(
            TransactionEntity(
                type = TransactionType.EXPENSE,
                amountCents = 8_800L,
                occurredAtEpochMillis = fakeNow,
                localDateEpochDay = LocalDate.of(2026, 12, 24).toEpochDay(),
                note = "高铁票",
            ),
        )
        database.tagDao().insertTransactionTags(
            listOf(TransactionTagCrossRef(transactionId = txId, tagId = tagId)),
        )
        assertEquals(1, repository.countTransactionsForTag(tagId))

        // Active tag cannot be permanently deleted and keeps its links intact.
        assertTrue(repository.deleteArchivedTagPermanently(tagId).isFailure)
        assertEquals(1, repository.countTransactionsForTag(tagId))

        // Archive and permanently delete: tag & cross-refs removed, transaction untouched.
        assertTrue(repository.setTagArchived(tagId, archived = true).isSuccess)
        assertTrue(repository.deleteArchivedTagPermanently(tagId).isSuccess)
        assertEquals(0, repository.countTransactionsForTag(tagId))
        assertTrue(repository.observeAllTags().first().none { it.id == tagId })
        assertNotNull(database.transactionDao().getById(txId))

        // Tag name can now be recreated cleanly.
        assertTrue(repository.addTag("临时报销", CategoryColorPalette.colors[3]).isSuccess)
    }
}

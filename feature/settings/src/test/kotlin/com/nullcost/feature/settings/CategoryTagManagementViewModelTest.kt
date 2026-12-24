package com.nullcost.feature.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.model.CategoryType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class CategoryTagManagementViewModelTest {
    private val mainDispatcher = UnconfinedTestDispatcher()
    private lateinit var database: NullCostDatabase
    private lateinit var repository: CategoryTagRepository
    private lateinit var viewModel: CategoryTagManagementViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        repository = CategoryTagRepository(
            categoryDao = database.categoryDao(),
            tagDao = database.tagDao(),
        )
        viewModel = CategoryTagManagementViewModel(repository = repository)
    }

    @After
    fun tearDown() {
        database.close()
        Dispatchers.resetMain()
    }

    private suspend fun awaitState(
        predicate: (CategoryTagUiState) -> Boolean,
    ): CategoryTagUiState = withTimeout(5_000L) {
        viewModel.uiState.first(predicate)
    }

    @Test
    fun initSeedsDefaultCategoriesAndSupportsTypeSwitching() = runBlocking {
        val seeded = awaitState {
            it.isInitialized &&
                it.expenseCategories.size == DefaultCategorySeeds.expenseSeeds.size &&
                it.incomeCategories.size == DefaultCategorySeeds.incomeSeeds.size
        }
        assertEquals(CategoryType.EXPENSE, seeded.selectedCategoryType)
        assertEquals(DefaultCategorySeeds.expenseSeeds.size, seeded.activeCategories.size)

        viewModel.selectCategoryType(CategoryType.INCOME)
        val incomeState = awaitState { it.selectedCategoryType == CategoryType.INCOME }
        assertEquals(DefaultCategorySeeds.incomeSeeds.size, incomeState.activeCategories.size)
        assertTrue(incomeState.activeCategories.any { it.name == "工资" })
    }

    @Test
    fun categoryEditorValidatesCreatesUpdatesReordersArchivesAndRestores() = runBlocking {
        awaitState { it.isInitialized && it.activeCategories.isNotEmpty() }

        // Blank name surfaces inline error without closing dialog.
        viewModel.openCategoryEditor(existing = null)
        viewModel.updateCategoryEditor(name = "   ")
        viewModel.saveCategoryEditor()
        val blankError = awaitState { it.categoryEditor?.errorMessage != null }
        assertEquals("分类名称不能为空", blankError.categoryEditor?.errorMessage)

        // Valid name saves and closes editor.
        viewModel.updateCategoryEditor(
            name = "数码配件",
            iconKey = "digital",
            colorArgb = CategoryColorPalette.colors[4],
        )
        viewModel.saveCategoryEditor()
        val afterAdd = awaitState { state ->
            state.categoryEditor == null && state.activeCategories.any { it.name == "数码配件" }
        }
        val added = afterAdd.activeCategories.first { it.name == "数码配件" }
        assertEquals("digital", added.iconKey)
        assertEquals(CategoryColorPalette.colors[4], added.colorArgb)

        // Edit existing category.
        viewModel.openCategoryEditor(existing = added)
        viewModel.updateCategoryEditor(name = "电子数码", iconKey = "travel")
        viewModel.saveCategoryEditor()
        val afterEdit = awaitState { state ->
            state.categoryEditor == null && state.activeCategories.any { it.id == added.id && it.name == "电子数码" }
        }
        assertEquals("travel", afterEdit.activeCategories.first { it.id == added.id }.iconKey)

        // Reorder first two categories.
        val firstId = afterEdit.activeCategories[0].id
        val secondId = afterEdit.activeCategories[1].id
        viewModel.moveCategory(firstId, MoveDirection.DOWN)
        val afterMove = awaitState { state ->
            state.activeCategories.size >= 2 && state.activeCategories[0].id == secondId
        }
        assertEquals(firstId, afterMove.activeCategories[1].id)

        // Archive with confirmation then restore.
        val target = afterMove.activeCategories.first { it.id == added.id }
        viewModel.requestArchiveCategory(target)
        assertNotNull(awaitState { it.pendingArchiveCategory?.id == target.id }.pendingArchiveCategory)

        viewModel.confirmArchiveCategory()
        val afterArchive = awaitState { state ->
            state.pendingArchiveCategory == null && state.archivedCategories.any { it.id == target.id }
        }
        assertTrue(afterArchive.activeCategories.none { it.id == target.id })

        viewModel.restoreCategory(target.id)
        val afterRestore = awaitState { state ->
            state.activeCategories.any { it.id == target.id }
        }
        assertTrue(afterRestore.archivedCategories.none { it.id == target.id })
    }

    @Test
    fun tagFlowHandlesValidationCreateEditReorderArchiveAndRestore() = runBlocking {
        awaitState { it.isInitialized }

        viewModel.openTagEditor(existing = null)
        viewModel.updateTagEditor(name = "")
        viewModel.saveTagEditor()
        assertEquals("标签名称不能为空", awaitState { it.tagEditor?.errorMessage != null }.tagEditor?.errorMessage)

        viewModel.updateTagEditor(name = "报销", colorArgb = CategoryColorPalette.colors[6])
        viewModel.saveTagEditor()
        val afterFirst = awaitState { state ->
            state.tagEditor == null && state.activeTags.any { it.name == "报销" }
        }
        val firstTag = afterFirst.activeTags.single()

        viewModel.openTagEditor(existing = null)
        viewModel.updateTagEditor(name = "旅行", colorArgb = CategoryColorPalette.colors[1])
        viewModel.saveTagEditor()
        val afterSecond = awaitState { state ->
            state.tagEditor == null && state.activeTags.size == 2
        }
        val secondTag = afterSecond.activeTags.last()

        // Move second tag up.
        viewModel.moveTag(secondTag.id, MoveDirection.UP)
        val afterMove = awaitState { it.activeTags.firstOrNull()?.id == secondTag.id }
        assertEquals(listOf(secondTag.id, firstTag.id), afterMove.activeTags.map { it.id })

        // Edit first tag.
        viewModel.openTagEditor(existing = firstTag)
        viewModel.updateTagEditor(name = "公司报销")
        viewModel.saveTagEditor()
        awaitState { state -> state.tagEditor == null && state.activeTags.any { it.name == "公司报销" } }

        // Archive & restore.
        val editedTag = viewModel.uiState.value.activeTags.first { it.id == firstTag.id }
        viewModel.requestArchiveTag(editedTag)
        viewModel.confirmArchiveTag()
        val afterArchive = awaitState { state ->
            state.pendingArchiveTag == null && state.archivedTags.any { it.id == firstTag.id }
        }
        assertNull(afterArchive.pendingArchiveTag)
        assertTrue(afterArchive.activeTags.none { it.id == firstTag.id })

        viewModel.restoreTag(firstTag.id)
        val afterRestore = awaitState { state -> state.activeTags.any { it.id == firstTag.id } }
        assertTrue(afterRestore.archivedTags.isEmpty())
    }
}

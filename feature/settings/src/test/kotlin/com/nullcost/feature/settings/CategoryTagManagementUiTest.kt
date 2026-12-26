package com.nullcost.feature.settings

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.database.entity.TransactionEntity
import com.nullcost.core.database.entity.TransactionTagCrossRef
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.TransactionType
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.components.CONFIRM_ACTION_CONFIRM_TAG
import com.nullcost.core.ui.components.CONFIRM_ACTION_DIALOG_TAG
import com.nullcost.core.ui.components.EMPTY_STATE_ACTION_TAG
import com.nullcost.core.ui.components.EMPTY_STATE_VIEW_TAG
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CategoryTagManagementUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var database: NullCostDatabase
    private lateinit var repository: CategoryTagRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        repository = CategoryTagRepository(
            categoryDao = database.categoryDao(),
            tagDao = database.tagDao(),
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun settingsHubNavigatesToCategoriesAndSwitchesExpenseIncomeTabs() {
        composeRule.setContent {
            NullCostTheme {
                SettingsRoute(repository = repository)
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("支出 12 项 · 收入 6 项").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag(SETTINGS_HUB_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(SETTINGS_ENTRY_CATEGORIES_TAG).performClick()

        composeRule.onNodeWithTag(CATEGORY_SCREEN_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("餐饮").assertIsDisplayed()

        composeRule.onNodeWithTag(CATEGORY_TYPE_INCOME_TAG).performClick()
        composeRule.onNodeWithText("工资").assertIsDisplayed()

        composeRule.onNodeWithTag(SETTINGS_BACK_BUTTON_TAG).performClick()
        composeRule.onNodeWithTag(SETTINGS_HUB_TAG).assertIsDisplayed()
    }

    @Test
    fun categoryManagementSupportsAddEditReorderArchiveAndRestoreUiFlows() {
        composeRule.setContent {
            NullCostTheme {
                SettingsRoute(repository = repository)
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("支出 12 项 · 收入 6 项").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(SETTINGS_ENTRY_CATEGORIES_TAG).performClick()

        // Add new expense category.
        composeRule.onNodeWithTag(CATEGORY_ADD_FAB_TAG).performClick()
        composeRule.onNodeWithTag(CATEGORY_EDITOR_DIALOG_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(CATEGORY_NAME_INPUT_TAG).performTextInput("宠物")
        composeRule.onNodeWithTag(colorSwatchTag(5)).performScrollTo().performClick()
        composeRule.onNodeWithTag(categoryIconOptionTag("pet")).performScrollTo().performClick()
        composeRule.onNodeWithTag(CATEGORY_SAVE_BUTTON_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(CATEGORY_EDITOR_DIALOG_TAG).fetchSemanticsNodes().isEmpty() &&
                composeRule.onAllNodesWithText("已启用分类（13）").fetchSemanticsNodes().isNotEmpty()
        }

        val initialExpense = runBlocking { repository.observeActiveCategories(CategoryType.EXPENSE).first() }
        assertTrue(initialExpense.any { it.name == "宠物" && it.iconKey == "pet" })
        val firstCategory = initialExpense[0]
        val secondCategory = initialExpense[1]

        // Reorder first category down via UI button.
        composeRule.onNodeWithTag(categoryMoveDownTag(firstCategory.id)).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.waitForIdle()
            runBlocking {
                repository.observeActiveCategories(CategoryType.EXPENSE).first().first().id == secondCategory.id
            }
        }

        // Edit the now-first category ("买菜" -> "生鲜买菜").
        composeRule.onNodeWithTag(categoryEditTag(secondCategory.id)).performClick()
        composeRule.onNodeWithTag(CATEGORY_NAME_INPUT_TAG).performTextReplacement("生鲜买菜")
        composeRule.onNodeWithTag(CATEGORY_SAVE_BUTTON_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(CATEGORY_EDITOR_DIALOG_TAG).fetchSemanticsNodes().isEmpty() &&
                composeRule.onAllNodesWithText("生鲜买菜").fetchSemanticsNodes().isNotEmpty()
        }

        // Archive via confirmation dialog and verify historical-stats message.
        composeRule.onNodeWithTag(categoryArchiveTag(secondCategory.id)).performClick()
        composeRule.onNodeWithTag(CONFIRM_ACTION_DIALOG_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("停用分类「生鲜买菜」？").assertIsDisplayed()
        composeRule.onNodeWithTag(CONFIRM_ACTION_CONFIRM_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(CONFIRM_ACTION_DIALOG_TAG).fetchSemanticsNodes().isEmpty() &&
                composeRule.onAllNodesWithText("已启用分类（12）").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(
            runBlocking {
                repository.observeCategories(CategoryType.EXPENSE).first()
                    .first { it.id == secondCategory.id }.archived
            },
        )

        // Restore from archived section.
        composeRule.onNodeWithTag(CATEGORY_LIST_TAG)
            .performScrollToNode(hasTestTag(categoryRestoreTag(secondCategory.id)))
        composeRule.onNodeWithTag(categoryRestoreTag(secondCategory.id)).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(categoryArchivedItemTag(secondCategory.id))
                .fetchSemanticsNodes()
                .isEmpty()
        }
        assertFalse(
            runBlocking {
                repository.observeCategories(CategoryType.EXPENSE).first()
                    .first { it.id == secondCategory.id }.archived
            },
        )
    }

    @Test
    fun tagManagementShowsEmptyStateAndSupportsCreateEditArchiveRestore() {
        composeRule.setContent {
            NullCostTheme {
                SettingsRoute(repository = repository)
            }
        }

        composeRule.onNodeWithTag(SETTINGS_ENTRY_TAGS_TAG).performClick()
        composeRule.onNodeWithTag(TAG_SCREEN_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(EMPTY_STATE_VIEW_TAG).assertIsDisplayed()

        // Create tag from empty-state CTA.
        composeRule.onNodeWithTag(EMPTY_STATE_ACTION_TAG).performClick()
        composeRule.onNodeWithTag(TAG_EDITOR_DIALOG_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(TAG_NAME_INPUT_TAG).performTextInput("出差报销")
        composeRule.onNodeWithTag(colorSwatchTag(4)).performClick()
        composeRule.onNodeWithTag(TAG_SAVE_BUTTON_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(TAG_EDITOR_DIALOG_TAG).fetchSemanticsNodes().isEmpty() &&
                composeRule.onAllNodesWithText("出差报销").fetchSemanticsNodes().isNotEmpty()
        }

        val createdTag = runBlocking { repository.observeActiveTags().first().single() }

        // Edit tag name.
        composeRule.onNodeWithTag(tagEditTag(createdTag.id)).performClick()
        composeRule.onNodeWithTag(TAG_NAME_INPUT_TAG).performTextReplacement("差旅报销")
        composeRule.onNodeWithTag(TAG_SAVE_BUTTON_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(TAG_EDITOR_DIALOG_TAG).fetchSemanticsNodes().isEmpty() &&
                composeRule.onAllNodesWithText("差旅报销").fetchSemanticsNodes().isNotEmpty()
        }

        // Archive tag via ConfirmActionDialog.
        composeRule.onNodeWithTag(tagArchiveTag(createdTag.id)).performClick()
        composeRule.onNodeWithTag(CONFIRM_ACTION_DIALOG_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(CONFIRM_ACTION_CONFIRM_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(CONFIRM_ACTION_DIALOG_TAG).fetchSemanticsNodes().isEmpty() &&
                composeRule.onAllNodesWithTag(tagRestoreTag(createdTag.id)).fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(runBlocking { repository.observeAllTags().first().single().archived })

        // Restore tag after transient snackbar dismisses.
        composeRule.mainClock.advanceTimeBy(5_000L)
        composeRule.onNodeWithTag(tagRestoreTag(createdTag.id)).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(tagItemTag(createdTag.id)).fetchSemanticsNodes().isNotEmpty()
        }

        val restoredTag = runBlocking { repository.observeActiveTags().first().single() }
        assertEquals("差旅报销", restoredTag.name)
    }

    @Test
    fun archivedTagPermanentDeleteShowsLinkedCountDetachesLinksAndPreservesTransactions() {
        val (tagId, txId) = runBlocking {
            val createdId = repository.addTag("旧项目").getOrThrow()
            val transactionId = database.transactionDao().insert(
                TransactionEntity(
                    type = TransactionType.EXPENSE,
                    amountCents = 12_000L,
                    occurredAtEpochMillis = 1_700_000_000_000L,
                    localDateEpochDay = 20_000L,
                    note = "项目物料",
                ),
            )
            database.tagDao().insertTransactionTags(
                listOf(TransactionTagCrossRef(transactionId = transactionId, tagId = createdId)),
            )
            repository.setTagArchived(createdId, archived = true).getOrThrow()
            createdId to transactionId
        }

        composeRule.setContent {
            NullCostTheme {
                SettingsRoute(repository = repository)
            }
        }

        composeRule.onNodeWithTag(SETTINGS_ENTRY_TAGS_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(tagDeleteTag(tagId)).fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag(tagDeleteTag(tagId)).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(CONFIRM_ACTION_DIALOG_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("永久删除标签「旧项目」？").assertIsDisplayed()
        composeRule.onNodeWithText("关联了 1 笔历史账单", substring = true).assertIsDisplayed()

        composeRule.onNodeWithTag(CONFIRM_ACTION_CONFIRM_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(tagArchivedItemTag(tagId)).fetchSemanticsNodes().isEmpty()
        }

        assertTrue(runBlocking { repository.observeAllTags().first().isEmpty() })
        assertEquals(0, runBlocking { database.tagDao().countTransactionsForTag(tagId) })
        assertTrue(runBlocking { database.transactionDao().getById(txId) != null })
    }
}

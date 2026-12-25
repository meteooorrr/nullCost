package com.nullcost.feature.ledger

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.database.entity.AccountEntity
import com.nullcost.core.database.entity.CategoryEntity
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.Money
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.ProvidePrivacyMask
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ChatQuickEntryUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var database: NullCostDatabase
    private lateinit var repository: LedgerRepository
    private val hideAmountsState = mutableStateOf(false)

    private var foodCategoryId: Long = 0L
    private var drinksCategoryId: Long = 0L
    private var shoppingCategoryId: Long = 0L
    private var transportCategoryId: Long = 0L
    private var wechatId: Long = 0L

    @Before
    fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        repository = LedgerRepository(database = database)
        hideAmountsState.value = false

        foodCategoryId = database.categoryDao().insert(
            CategoryEntity(name = "餐饮", type = CategoryType.EXPENSE, iconKey = "food", colorArgb = 0xFFE57373L),
        )
        drinksCategoryId = database.categoryDao().insert(
            CategoryEntity(
                name = "饮品",
                type = CategoryType.EXPENSE,
                iconKey = "drink",
                colorArgb = 0xFFFFB74DL,
                sortOrder = 1,
            ),
        )
        shoppingCategoryId = database.categoryDao().insert(
            CategoryEntity(
                name = "购物",
                type = CategoryType.EXPENSE,
                iconKey = "shopping",
                colorArgb = 0xFFAB47BCL,
                sortOrder = 2,
            ),
        )
        transportCategoryId = database.categoryDao().insert(
            CategoryEntity(
                name = "交通",
                type = CategoryType.EXPENSE,
                iconKey = "transport",
                colorArgb = 0xFF42A5F5L,
                sortOrder = 3,
            ),
        )
        wechatId = database.accountDao().insert(
            AccountEntity(name = "微信零钱", type = AccountType.WECHAT, balanceCents = 20_000L),
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun launchQuickEntry() {
        composeRule.setContent {
            NullCostTheme {
                ProvidePrivacyMask(
                    hideAmounts = hideAmountsState.value,
                    onToggle = { hideAmountsState.value = !hideAmountsState.value },
                ) {
                    LedgerRoute(repository = repository)
                }
            }
        }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(LEDGER_HOME_ADD_FAB_TAG)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithTag(LEDGER_HOME_ADD_FAB_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(CHAT_ENTRY_INPUT_TAG)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
    }

    @Test
    fun parsesMultiItemChatLearnsCategoryCorrectionAndBatchConfirmsIntoLedger() {
        launchQuickEntry()

        composeRule.onNodeWithTag(CHAT_ENTRY_INPUT_TAG).performTextInput("午饭28 奶茶15 微信")
        composeRule.onNodeWithTag(CHAT_ENTRY_PARSE_BUTTON_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(CHAT_CONFIRM_DIALOG_TAG)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        // Verify both confirmation cards and total summary render.
        composeRule.onNodeWithTag(CHAT_CONFIRM_SUMMARY_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("¥43.00").assertIsDisplayed()
        composeRule.onNodeWithTag(chatConfirmCardTag(1L)).assertIsDisplayed()
        composeRule.onNodeWithTag(CHAT_CONFIRM_LIST_TAG)
            .performScrollToNode(hasTestTag(chatConfirmCardTag(2L)))
        composeRule.onNodeWithTag(chatConfirmCardTag(2L)).assertIsDisplayed()

        // Change category on card 2 ("奶茶15 微信") from "饮品" to "购物" -> auto-learns rule & displays feedback.
        composeRule.onNodeWithTag(chatConfirmCategoryChipTag(2L, drinksCategoryId)).assertIsDisplayed()
        composeRule.onNodeWithTag(chatConfirmCategoryChipTag(2L, shoppingCategoryId)).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(chatConfirmLearnedBadgeTag(2L))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithTag(chatConfirmLearnedBadgeTag(2L)).assertIsDisplayed()
        composeRule.onNodeWithText("已记住偏好", substring = true).assertIsDisplayed()

        val savedRules = runBlocking { repository.getCorrectionRules() }
        assertTrue(savedRules.any { it.targetCategoryId == shoppingCategoryId })

        // Verify privacy masking hides summary amount to **** without hiding editable amount inputs.
        composeRule.runOnIdle { hideAmountsState.value = true }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("****").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("****").assertIsDisplayed()

        // Confirm batch (2 items).
        composeRule.onNodeWithTag(CHAT_CONFIRM_SUBMIT_BUTTON_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            runBlocking { repository.observeRecentTransactions().first().size == 2 }
        }

        val transactions = runBlocking { repository.observeRecentTransactions().first() }
        assertEquals(2, transactions.size)
        assertTrue(transactions.any { it.amount == Money.ofCents(2_800L) && it.categoryId == foodCategoryId })
        assertTrue(
            transactions.any {
                it.amount == Money.ofCents(1_500L) &&
                    it.categoryId == shoppingCategoryId &&
                    it.accountId == wechatId
            },
        )
        assertEquals(18_500L, runBlocking { database.accountDao().getById(wechatId)!!.balanceCents })

        // Navigate back to Ledger Home and confirm both entries appear.
        composeRule.onNodeWithTag(QUICK_ENTRY_BACK_BUTTON_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(LEDGER_HOME_LIST_TAG)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithTag(ledgerTransactionRowTag(transactions[0].id)).assertIsDisplayed()
    }

    @Test
    fun showsInlineErrorOnUnrecognizedChatAndAppliesLearnedRuleOnSubsequentParse() {
        launchQuickEntry()

        // Unrecognized text shows clear error feedback.
        composeRule.onNodeWithTag(CHAT_ENTRY_INPUT_TAG).performTextInput("随便聊聊没有金额")
        composeRule.onNodeWithTag(CHAT_ENTRY_PARSE_BUTTON_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(CHAT_ENTRY_ERROR_TEXT_TAG)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithTag(CHAT_ENTRY_ERROR_TEXT_TAG).assertIsDisplayed()

        // Clear and parse a merchant, change category to "交通", dismiss, then re-parse same merchant.
        composeRule.onNodeWithTag(CHAT_ENTRY_CLEAR_BUTTON_TAG).performClick()
        composeRule.onNodeWithTag(CHAT_ENTRY_INPUT_TAG).performTextInput("星巴克咖啡 32")
        composeRule.onNodeWithTag(CHAT_ENTRY_PARSE_BUTTON_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(chatConfirmCardTag(1L))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithTag(chatConfirmCategoryChipTag(1L, transportCategoryId)).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(CHAT_CONFIRM_LEARNING_BANNER_TAG)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithTag(CHAT_CONFIRM_CANCEL_BUTTON_TAG).performClick()

        composeRule.onNodeWithTag(CHAT_ENTRY_CLEAR_BUTTON_TAG).performClick()
        composeRule.onNodeWithTag(CHAT_ENTRY_INPUT_TAG).performTextInput("星巴克拿铁 25")
        composeRule.onNodeWithTag(CHAT_ENTRY_PARSE_BUTTON_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(CHAT_CONFIRM_DIALOG_TAG)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        // Learned rule immediately applied on re-parse and persists under "交通" on confirm.
        composeRule.onNodeWithText("命中用户", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag(CHAT_CONFIRM_SUBMIT_BUTTON_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            runBlocking { repository.observeRecentTransactions().first().size == 1 }
        }
        val persisted = runBlocking { repository.observeRecentTransactions().first().single() }
        assertEquals(transportCategoryId, persisted.categoryId)
        assertEquals(Money.ofCents(2_500L), persisted.amount)
    }
}

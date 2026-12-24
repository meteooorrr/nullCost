package com.nullcost.feature.ledger

import android.content.Context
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
import com.nullcost.core.database.entity.TagEntity
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.PRIVACY_EYE_TOGGLE_TAG
import com.nullcost.core.ui.ProvidePrivacyMask
import com.nullcost.core.ui.rememberPrivacyMaskController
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
class QuickEntryScreenUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var database: NullCostDatabase
    private lateinit var repository: LedgerRepository

    private var foodCategoryId: Long = 0L
    private var transportCategoryId: Long = 0L
    private var salaryCategoryId: Long = 0L
    private var familyTagId: Long = 0L
    private var bankId: Long = 0L
    private var creditCardId: Long = 0L

    @Before
    fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        repository = LedgerRepository(database = database)

        foodCategoryId = database.categoryDao().insert(
            CategoryEntity(name = "餐饮", type = CategoryType.EXPENSE, iconKey = "food", colorArgb = 0xFFE57373L),
        )
        transportCategoryId = database.categoryDao().insert(
            CategoryEntity(
                name = "交通",
                type = CategoryType.EXPENSE,
                iconKey = "transport",
                colorArgb = 0xFF42A5F5L,
                sortOrder = 1,
            ),
        )
        salaryCategoryId = database.categoryDao().insert(
            CategoryEntity(name = "工资", type = CategoryType.INCOME, iconKey = "salary", colorArgb = 0xFF2E7D32L),
        )
        familyTagId = database.tagDao().insert(TagEntity(name = "家庭", sortOrder = 0))
        bankId = database.accountDao().insert(
            AccountEntity(name = "招商银行", type = AccountType.BANK_CARD, balanceCents = 50_000L),
        )
        creditCardId = database.accountDao().insert(
            AccountEntity(
                name = "招行信用卡",
                type = AccountType.CREDIT_CARD,
                balanceCents = 30_000L,
                isLiability = true,
            ),
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun launchQuickEntryFromLedgerHome() {
        composeRule.setContent {
            NullCostTheme {
                val privacyController = rememberPrivacyMaskController()
                ProvidePrivacyMask(controller = privacyController) {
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
    }

    @Test
    fun rendersAllFourTypesAndLogsUnlinkedExpenseViaTapCategoryToSave() {
        launchQuickEntryFromLedgerHome()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(quickEntryCategoryTag(foodCategoryId))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        // All 4 quick-entry types and category grid items render.
        QuickEntryType.entries.forEach { type ->
            composeRule.onNodeWithTag(quickEntryTypeTabTag(type)).assertIsDisplayed()
        }
        composeRule.onNodeWithTag(quickEntryCategoryTag(foodCategoryId)).assertIsDisplayed()
        composeRule.onNodeWithTag(quickEntryCategoryTag(transportCategoryId)).assertIsDisplayed()

        // Enter amount then tap category to save immediately ("点选即记").
        composeRule.onNodeWithTag(QUICK_ENTRY_AMOUNT_INPUT_TAG).performTextInput("32.5")
        composeRule.onNodeWithTag(quickEntryCategoryTag(foodCategoryId)).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            runBlocking { repository.observeRecentTransactions().first().size == 1 }
        }

        val saved = runBlocking { repository.observeRecentTransactions().first().single() }
        assertEquals(TransactionType.EXPENSE, saved.type)
        assertEquals(Money.ofCents(3_250L), saved.amount)
        assertEquals(null, saved.accountId)
        assertEquals(50_000L, runBlocking { database.accountDao().getById(bankId)!!.balanceCents })
    }

    @Test
    fun logsLinkedExpenseWithNoteTagsAccountAndSupportsPrivacyMask() {
        launchQuickEntryFromLedgerHome()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(quickEntryCategoryTag(foodCategoryId))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        // Select category first (amount empty -> selects without saving).
        composeRule.onNodeWithTag(quickEntryCategoryTag(foodCategoryId)).performClick()
        composeRule.onNodeWithTag(QUICK_ENTRY_AMOUNT_INPUT_TAG).performTextInput("100")

        // Pick linked asset account via Account Picker dialog.
        composeRule.onNodeWithTag(QUICK_ENTRY_LIST_TAG)
            .performScrollToNode(hasTestTag(QUICK_ENTRY_ACCOUNT_CHIP_TAG))
        composeRule.onNodeWithTag(QUICK_ENTRY_ACCOUNT_CHIP_TAG).performClick()
        composeRule.onNodeWithTag(QUICK_ENTRY_ACCOUNT_DIALOG_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(quickEntryAccountOptionTag(bankId)).performClick()

        // Toggle optional tag and enter note.
        composeRule.onNodeWithTag(quickEntryTagChipTag(familyTagId)).performClick()
        composeRule.onNodeWithTag(QUICK_ENTRY_LIST_TAG)
            .performScrollToNode(hasTestTag(QUICK_ENTRY_NOTE_INPUT_TAG))
        composeRule.onNodeWithTag(QUICK_ENTRY_NOTE_INPUT_TAG).performTextInput("周末聚餐")

        // Submit via primary button.
        composeRule.onNodeWithTag(QUICK_ENTRY_LIST_TAG)
            .performScrollToNode(hasTestTag(QUICK_ENTRY_SUBMIT_BUTTON_TAG))
        composeRule.onNodeWithTag(QUICK_ENTRY_SUBMIT_BUTTON_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            runBlocking { repository.observeRecentTransactions().first().size == 1 }
        }

        val saved = runBlocking { repository.observeRecentTransactions().first().single() }
        assertEquals(Money.ofCents(10_000L), saved.amount)
        assertEquals(bankId, saved.accountId)
        assertEquals("周末聚餐", saved.note)
        assertEquals(listOf(familyTagId), saved.tagIds)
        assertEquals(40_000L, runBlocking { database.accountDao().getById(bankId)!!.balanceCents })

        // Verify recent transaction displays amount and masks to **** when eye button toggled.
        composeRule.onNodeWithTag(QUICK_ENTRY_LIST_TAG)
            .performScrollToNode(hasTestTag(quickEntryRecentItemTag(saved.id)))
        composeRule.onNodeWithText("-¥100.00").assertIsDisplayed()

        composeRule.onNodeWithTag(PRIVACY_EYE_TOGGLE_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("****").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("****").assertIsDisplayed()
    }

    @Test
    fun switchesToDebtRepaymentAndUpdatesSourceAssetAndCreditCardBalances() {
        launchQuickEntryFromLedgerHome()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(quickEntryTypeTabTag(QuickEntryType.DEBT_REPAYMENT))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        composeRule.onNodeWithTag(quickEntryTypeTabTag(QuickEntryType.DEBT_REPAYMENT)).performClick()
        composeRule.onNodeWithTag(QUICK_ENTRY_SOURCE_ACCOUNT_CARD_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(QUICK_ENTRY_TARGET_ACCOUNT_CARD_TAG).assertIsDisplayed()

        composeRule.onNodeWithTag(QUICK_ENTRY_AMOUNT_INPUT_TAG).performTextInput("200")

        // Pick source bank account.
        composeRule.onNodeWithTag(QUICK_ENTRY_SOURCE_ACCOUNT_CARD_TAG).performClick()
        composeRule.onNodeWithTag(quickEntryAccountOptionTag(bankId)).performClick()

        // Pick target credit card account (highlighted as liability target).
        composeRule.onNodeWithTag(QUICK_ENTRY_TARGET_ACCOUNT_CARD_TAG).performClick()
        composeRule.onNodeWithText("推荐待还").assertIsDisplayed()
        composeRule.onNodeWithTag(quickEntryAccountOptionTag(creditCardId)).performClick()

        // Submit repayment.
        composeRule.onNodeWithTag(QUICK_ENTRY_LIST_TAG)
            .performScrollToNode(hasTestTag(QUICK_ENTRY_SUBMIT_BUTTON_TAG))
        composeRule.onNodeWithTag(QUICK_ENTRY_SUBMIT_BUTTON_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            runBlocking { repository.observeRecentTransactions().first().size == 1 }
        }

        assertEquals(30_000L, runBlocking { database.accountDao().getById(bankId)!!.balanceCents })
        assertEquals(10_000L, runBlocking { database.accountDao().getById(creditCardId)!!.balanceCents })

        val summary = runBlocking {
            database.transactionSummaryDao().getPeriodSummary(Long.MIN_VALUE, Long.MAX_VALUE)
        }
        assertEquals(0L, summary.totalIncomeCents)
        assertEquals(0L, summary.totalExpenseCents)
        assertEquals(0, summary.transactionCount)
    }

    @Test
    fun excludeFromStatsChipSavesReimbursementResetsChipAndDoesNotInflateHomeSummary() {
        launchQuickEntryFromLedgerHome()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(quickEntryCategoryTag(foodCategoryId))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        // Scroll to metadata chips, enable "报销/不计收支", then enter amount & tap category to save
        composeRule.onNodeWithTag(QUICK_ENTRY_LIST_TAG)
            .performScrollToNode(hasTestTag(QUICK_ENTRY_EXCLUDE_STATS_CHIP_TAG))
        composeRule.onNodeWithTag(QUICK_ENTRY_EXCLUDE_STATS_CHIP_TAG).performClick()

        composeRule.onNodeWithTag(QUICK_ENTRY_LIST_TAG)
            .performScrollToNode(hasTestTag(QUICK_ENTRY_AMOUNT_INPUT_TAG))
        composeRule.onNodeWithTag(QUICK_ENTRY_AMOUNT_INPUT_TAG).performTextInput("188")
        composeRule.onNodeWithTag(QUICK_ENTRY_LIST_TAG)
            .performScrollToNode(hasTestTag(quickEntryCategoryTag(foodCategoryId)))
        composeRule.onNodeWithTag(quickEntryCategoryTag(foodCategoryId)).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            runBlocking { repository.observeRecentTransactions().first().size == 1 }
        }

        val saved = runBlocking { repository.observeRecentTransactions().first().single() }
        assertTrue(saved.excludeFromStats)
        assertEquals(Money.ofCents(18_800L), saved.amount)

        // Return to Home: monthly summary stays ¥0.00 and excluded badge is visible
        composeRule.onNodeWithTag(QUICK_ENTRY_BACK_BUTTON_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(LEDGER_MONTHLY_EXPENSE_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(LEDGER_MONTHLY_EXPENSE_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("报销/不计收支").assertIsDisplayed()
        val summary = runBlocking {
            database.transactionSummaryDao().getPeriodSummary(Long.MIN_VALUE, Long.MAX_VALUE)
        }
        assertEquals(0L, summary.totalExpenseCents)
    }
}

package com.nullcost.feature.ledger

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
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
import com.nullcost.core.ui.components.DAILY_SUMMARY_EXPENSE_TAG
import com.nullcost.core.ui.components.DAILY_SUMMARY_INCOME_TAG
import com.nullcost.core.ui.components.DAILY_SUMMARY_NET_TAG
import com.nullcost.core.ui.components.EMPTY_STATE_VIEW_TAG
import com.nullcost.core.ui.rememberPrivacyMaskController
import java.time.LocalDate
import java.time.ZoneId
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
class LedgerHomeScreenUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val fixedZone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val dec24: LocalDate = LocalDate.of(2026, 12, 24)
    private val dec23: LocalDate = LocalDate.of(2026, 12, 23)
    private val nov15: LocalDate = LocalDate.of(2026, 11, 15)
    private val fixedNowMillis: Long = dec24.atTime(11, 30).atZone(fixedZone).toInstant().toEpochMilli()

    private lateinit var database: NullCostDatabase
    private lateinit var repository: LedgerRepository

    private var foodCategoryId: Long = 0L
    private var salaryCategoryId: Long = 0L
    private var workTagId: Long = 0L
    private var bankId: Long = 0L
    private var wechatId: Long = 0L

    @Before
    fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        repository = LedgerRepository(database = database, clock = { fixedNowMillis })

        foodCategoryId = database.categoryDao().insert(
            CategoryEntity(name = "餐饮", type = CategoryType.EXPENSE, iconKey = "food", colorArgb = 0xFFE57373L),
        )
        salaryCategoryId = database.categoryDao().insert(
            CategoryEntity(name = "工资", type = CategoryType.INCOME, iconKey = "salary", colorArgb = 0xFF2E7D32L),
        )
        workTagId = database.tagDao().insert(TagEntity(name = "工作日", sortOrder = 0))
        bankId = database.accountDao().insert(
            AccountEntity(name = "招商银行", type = AccountType.BANK_CARD, balanceCents = 100_000L),
        )
        wechatId = database.accountDao().insert(
            AccountEntity(name = "微信零钱", type = AccountType.WECHAT, balanceCents = 20_000L),
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun mountLedgerRoute() {
        composeRule.setContent {
            NullCostTheme {
                val privacyController = rememberPrivacyMaskController()
                ProvidePrivacyMask(controller = privacyController) {
                    LedgerRoute(
                        repository = repository,
                        clock = { fixedNowMillis },
                        zoneId = fixedZone,
                    )
                }
            }
        }
    }

    private fun epochMillisOf(date: LocalDate, hour: Int, minute: Int): Long =
        date.atTime(hour, minute).atZone(fixedZone).toInstant().toEpochMilli()

    @Test
    fun rendersDailyGroupedSummariesAndExcludesTransferFromDailyTotals() {
        runBlocking {
            // Dec 24: expense 35.50 + income 100.00 -> net +64.50
            repository.recordTransaction(
                QuickTransactionDraft(
                    type = TransactionType.EXPENSE,
                    amount = Money.ofCents(3_550L),
                    occurredAtEpochMillis = epochMillisOf(dec24, 9, 0),
                    localDateEpochDay = dec24.toEpochDay(),
                    categoryId = foodCategoryId,
                    accountId = bankId,
                    note = "早餐",
                ),
            )
            repository.recordTransaction(
                QuickTransactionDraft(
                    type = TransactionType.INCOME,
                    amount = Money.ofCents(10_000L),
                    occurredAtEpochMillis = epochMillisOf(dec24, 12, 0),
                    localDateEpochDay = dec24.toEpochDay(),
                    categoryId = salaryCategoryId,
                    accountId = bankId,
                    note = "绩效",
                ),
            )
            // Dec 23: transfer 200.00 ONLY -> day summary 0 / 0 / 0 while transfer row stays visible
            repository.recordTransaction(
                QuickTransactionDraft(
                    type = TransactionType.TRANSFER,
                    amount = Money.ofCents(20_000L),
                    occurredAtEpochMillis = epochMillisOf(dec23, 18, 0),
                    localDateEpochDay = dec23.toEpochDay(),
                    accountId = bankId,
                    targetAccountId = wechatId,
                    note = "转入零钱",
                ),
            )
        }

        mountLedgerRoute()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(ledgerDayHeaderTag(dec24.toEpochDay()))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        // Monthly summary banner
        composeRule.onNodeWithTag(LEDGER_MONTHLY_EXPENSE_TAG).assertTextEquals("¥35.50")
        composeRule.onNodeWithTag(LEDGER_MONTHLY_INCOME_TAG).assertTextEquals("¥100.00")
        composeRule.onNodeWithTag(LEDGER_MONTHLY_NET_TAG).assertTextEquals("+¥64.50")

        // Dec 24 DailySummaryBar exact values
        composeRule.onNode(
            hasAnyAncestor(hasTestTag(ledgerDayHeaderTag(dec24.toEpochDay()))) and
                hasTestTag(DAILY_SUMMARY_EXPENSE_TAG),
        ).assertTextEquals("¥35.50")
        composeRule.onNode(
            hasAnyAncestor(hasTestTag(ledgerDayHeaderTag(dec24.toEpochDay()))) and
                hasTestTag(DAILY_SUMMARY_INCOME_TAG),
        ).assertTextEquals("¥100.00")
        composeRule.onNode(
            hasAnyAncestor(hasTestTag(ledgerDayHeaderTag(dec24.toEpochDay()))) and
                hasTestTag(DAILY_SUMMARY_NET_TAG),
        ).assertTextEquals("+¥64.50")

        // Dec 23 transfer-only day header shows ¥0.00 across expense/income/net
        composeRule.onNodeWithTag(LEDGER_HOME_LIST_TAG)
            .performScrollToNode(hasTestTag(ledgerDayHeaderTag(dec23.toEpochDay())))
        composeRule.onNode(
            hasAnyAncestor(hasTestTag(ledgerDayHeaderTag(dec23.toEpochDay()))) and
                hasTestTag(DAILY_SUMMARY_EXPENSE_TAG),
        ).assertTextEquals("¥0.00")
        composeRule.onNode(
            hasAnyAncestor(hasTestTag(ledgerDayHeaderTag(dec23.toEpochDay()))) and
                hasTestTag(DAILY_SUMMARY_INCOME_TAG),
        ).assertTextEquals("¥0.00")
        composeRule.onNode(
            hasAnyAncestor(hasTestTag(ledgerDayHeaderTag(dec23.toEpochDay()))) and
                hasTestTag(DAILY_SUMMARY_NET_TAG),
        ).assertTextEquals("¥0.00")
    }

    @Test
    fun switchesMonthsViaArrowsAndYearMonthPickerWithEmptyStateAndReturnToCurrent() {
        val novTxId = runBlocking {
            repository.recordTransaction(
                QuickTransactionDraft(
                    type = TransactionType.EXPENSE,
                    amount = Money.ofCents(8_800L),
                    occurredAtEpochMillis = epochMillisOf(nov15, 19, 30),
                    localDateEpochDay = nov15.toEpochDay(),
                    categoryId = foodCategoryId,
                    note = "十一月聚餐",
                ),
            )
        }

        mountLedgerRoute()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(EMPTY_STATE_VIEW_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("2026年12月").assertIsDisplayed()
        composeRule.onNodeWithText("本月收入").assertIsDisplayed()
        composeRule.onNodeWithText("本月结余").assertIsDisplayed()
        composeRule.onNodeWithTag(EMPTY_STATE_VIEW_TAG).assertIsDisplayed()

        // Previous month arrow -> 2026年11月 showing novTxId and non-current-month labels
        composeRule.onNodeWithTag(LEDGER_MONTH_PREV_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(ledgerTransactionRowTag(novTxId))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithText("2026年11月").assertIsDisplayed()
        composeRule.onNodeWithText("当月收入").assertIsDisplayed()
        composeRule.onNodeWithText("当月结余").assertIsDisplayed()
        composeRule.onNodeWithTag(LEDGER_MONTHLY_EXPENSE_TAG).assertTextEquals("¥88.00")

        // Open Year/Month Picker dialog, step year back to 2025 and select March (empty)
        composeRule.onNodeWithTag(LEDGER_MONTH_LABEL_TAG).performClick()
        composeRule.onNodeWithTag(LEDGER_MONTH_PICKER_DIALOG_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(LEDGER_MONTH_PICKER_PREV_YEAR_TAG).performClick()
        composeRule.onNodeWithTag(LEDGER_MONTH_PICKER_YEAR_TEXT_TAG).assertTextEquals("2025年")
        composeRule.onNodeWithTag(ledgerMonthPickerOptionTag(3)).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("2025年3月").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(EMPTY_STATE_VIEW_TAG).assertIsDisplayed()

        // Reopen picker and click "回到本月" -> 2026年12月
        composeRule.onNodeWithTag(LEDGER_MONTH_LABEL_TAG).performClick()
        composeRule.onNodeWithTag(LEDGER_MONTH_PICKER_TODAY_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("2026年12月").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun inspectsTransactionDetailAndEditsEntryUpdatingHomeListSummaryAndBalance() {
        val txId = runBlocking {
            repository.recordTransaction(
                QuickTransactionDraft(
                    type = TransactionType.EXPENSE,
                    amount = Money.ofCents(4_000L),
                    occurredAtEpochMillis = epochMillisOf(dec24, 10, 0),
                    localDateEpochDay = dec24.toEpochDay(),
                    categoryId = foodCategoryId,
                    accountId = bankId,
                    note = "原午饭",
                    tagIds = listOf(workTagId),
                ),
            )
        }
        assertEquals(96_000L, runBlocking { database.accountDao().getById(bankId)!!.balanceCents })

        mountLedgerRoute()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(ledgerTransactionRowTag(txId))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        // Tap transaction row -> detail dialog opens
        composeRule.onNodeWithTag(ledgerTransactionRowTag(txId)).performClick()
        composeRule.onNodeWithTag(LEDGER_TRANSACTION_DETAIL_DIALOG_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(LEDGER_DETAIL_AMOUNT_TAG).assertTextEquals("-¥40.00")
        composeRule.onNodeWithText("原午饭").assertIsDisplayed()
        composeRule.onNodeWithText("#工作日").assertIsDisplayed()

        // Tap Edit -> TransactionEditScreen opens
        composeRule.onNodeWithTag(LEDGER_DETAIL_EDIT_BUTTON_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(EDIT_TX_AMOUNT_INPUT_TAG).fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag(EDIT_TX_AMOUNT_INPUT_TAG).performTextReplacement("65.50")
        composeRule.onNodeWithTag(EDIT_TX_LIST_TAG)
            .performScrollToNode(hasTestTag(EDIT_TX_NOTE_INPUT_TAG))
        composeRule.onNodeWithTag(EDIT_TX_NOTE_INPUT_TAG).performTextReplacement("改后聚餐")
        composeRule.onNodeWithTag(EDIT_TX_LIST_TAG)
            .performScrollToNode(hasTestTag(EDIT_TX_SAVE_BUTTON_TAG))
        composeRule.onNodeWithTag(EDIT_TX_SAVE_BUTTON_TAG).performClick()

        // Automatically returns to home screen with updated amount, daily summary, and bank balance
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(LEDGER_HOME_SCREEN_TAG).fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithText("-¥65.50").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag(LEDGER_MONTHLY_EXPENSE_TAG).assertTextEquals("¥65.50")
        composeRule.onNode(
            hasAnyAncestor(hasTestTag(ledgerDayHeaderTag(dec24.toEpochDay()))) and
                hasTestTag(DAILY_SUMMARY_EXPENSE_TAG),
        ).assertTextEquals("¥65.50")
        assertEquals(93_450L, runBlocking { database.accountDao().getById(bankId)!!.balanceCents })
    }

    @Test
    fun privacyEyeToggleMasksAllHomeAndDetailAmountsAndRestoresWhenToggledBack() {
        val txId = runBlocking {
            repository.recordTransaction(
                QuickTransactionDraft(
                    type = TransactionType.EXPENSE,
                    amount = Money.ofCents(5_200L),
                    occurredAtEpochMillis = epochMillisOf(dec24, 11, 0),
                    localDateEpochDay = dec24.toEpochDay(),
                    categoryId = foodCategoryId,
                    accountId = bankId,
                ),
            )
        }

        mountLedgerRoute()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(ledgerTransactionAmountTag(txId), useUnmergedTree = true)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        // Initially visible
        composeRule.onNodeWithTag(LEDGER_MONTHLY_EXPENSE_TAG).assertTextEquals("¥52.00")
        composeRule.onNodeWithTag(ledgerTransactionAmountTag(txId), useUnmergedTree = true)
            .assertTextEquals("-¥52.00")

        // Toggle privacy eye ON -> every monetary node masks to ****
        composeRule.onNodeWithTag(PRIVACY_EYE_TOGGLE_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("****", useUnmergedTree = true).fetchSemanticsNodes().size >= 7
        }
        composeRule.onNodeWithTag(LEDGER_MONTHLY_EXPENSE_TAG).assertTextEquals("****")
        composeRule.onNodeWithTag(LEDGER_MONTHLY_INCOME_TAG).assertTextEquals("****")
        composeRule.onNodeWithTag(LEDGER_MONTHLY_NET_TAG).assertTextEquals("****")
        composeRule.onNode(
            hasAnyAncestor(hasTestTag(ledgerDayHeaderTag(dec24.toEpochDay()))) and
                hasTestTag(DAILY_SUMMARY_EXPENSE_TAG),
        ).assertTextEquals("****")
        composeRule.onNodeWithTag(ledgerTransactionAmountTag(txId), useUnmergedTree = true)
            .assertTextEquals("****")

        // Detail dialog also masks amount when privacy mode is active
        composeRule.onNodeWithTag(ledgerTransactionRowTag(txId)).performClick()
        composeRule.onNodeWithTag(LEDGER_DETAIL_AMOUNT_TAG).assertTextEquals("****")
        composeRule.onNodeWithTag(LEDGER_DETAIL_CLOSE_BUTTON_TAG).performClick()

        // Toggle privacy eye OFF -> exact values restored
        composeRule.onNodeWithTag(PRIVACY_EYE_TOGGLE_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("****", useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag(LEDGER_MONTHLY_EXPENSE_TAG).assertTextEquals("¥52.00")
        composeRule.onNodeWithTag(ledgerTransactionAmountTag(txId), useUnmergedTree = true)
            .assertTextEquals("-¥52.00")
    }

    @Test
    fun navigatesFromHomeFabToQuickEntryLogsEntryAndReturnsToUpdatedHome() {
        mountLedgerRoute()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(LEDGER_HOME_ADD_FAB_TAG).fetchSemanticsNodes().isNotEmpty()
        }

        // Open QuickEntryScreen from FAB
        composeRule.onNodeWithTag(LEDGER_HOME_ADD_FAB_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(quickEntryCategoryTag(foodCategoryId))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        // Log 28.00 via tap-category-to-save
        composeRule.onNodeWithTag(QUICK_ENTRY_AMOUNT_INPUT_TAG).performTextInput("28")
        composeRule.onNodeWithTag(quickEntryCategoryTag(foodCategoryId)).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            runBlocking { repository.observeRecentTransactions().first().size == 1 }
        }

        // Navigate back to Home and verify daily & monthly summaries updated
        composeRule.onNodeWithTag(QUICK_ENTRY_BACK_BUTTON_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(LEDGER_HOME_SCREEN_TAG).fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithText("-¥28.00").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(LEDGER_MONTHLY_EXPENSE_TAG).assertTextEquals("¥28.00")
        composeRule.onNode(
            hasAnyAncestor(hasTestTag(ledgerDayHeaderTag(dec24.toEpochDay()))) and
                hasTestTag(DAILY_SUMMARY_EXPENSE_TAG),
        ).assertTextEquals("¥28.00")
    }

    @Test
    fun privacyModeMasksEditScreenAmountAndSaveSnackbarWithoutPlaintextLeak() {
        val txId = runBlocking {
            repository.recordTransaction(
                QuickTransactionDraft(
                    type = TransactionType.EXPENSE,
                    amount = Money.ofCents(5_200L),
                    occurredAtEpochMillis = epochMillisOf(dec24, 11, 0),
                    localDateEpochDay = dec24.toEpochDay(),
                    categoryId = foodCategoryId,
                    accountId = bankId,
                    note = "原午饭",
                ),
            )
        }

        mountLedgerRoute()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(ledgerTransactionRowTag(txId))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        // Enable privacy mode on Home, open detail -> Edit screen
        composeRule.onNodeWithTag(PRIVACY_EYE_TOGGLE_TAG).performClick()
        composeRule.onNodeWithTag(ledgerTransactionRowTag(txId)).performClick()
        composeRule.onNodeWithTag(LEDGER_DETAIL_AMOUNT_TAG).assertTextEquals("****")
        composeRule.onNodeWithTag(LEDGER_DETAIL_EDIT_BUTTON_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(EDIT_TX_AMOUNT_MASKED_TAG).fetchSemanticsNodes().isNotEmpty()
        }

        // Edit screen masks amount as **** and never exposes plaintext amount
        composeRule.onNodeWithTag(EDIT_TX_AMOUNT_MASKED_TAG).assertTextEquals("****")
        assertTrue(composeRule.onAllNodesWithTag(EDIT_TX_AMOUNT_INPUT_TAG).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("52.00", substring = true).fetchSemanticsNodes().isEmpty())

        // Save note change under privacy mode -> Snackbar must mask amount and never leak ¥52.00
        composeRule.onNodeWithTag(EDIT_TX_LIST_TAG)
            .performScrollToNode(hasTestTag(EDIT_TX_NOTE_INPUT_TAG))
        composeRule.onNodeWithTag(EDIT_TX_NOTE_INPUT_TAG).performTextReplacement("隐私修改备注")
        composeRule.onNodeWithTag(EDIT_TX_LIST_TAG)
            .performScrollToNode(hasTestTag(EDIT_TX_SAVE_BUTTON_TAG))
        composeRule.onNodeWithTag(EDIT_TX_SAVE_BUTTON_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(LEDGER_HOME_SCREEN_TAG).fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithText("已更新支出：餐饮 ****").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("已更新支出：餐饮 ****").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("52.00", substring = true).fetchSemanticsNodes().isEmpty())

        val stored = runBlocking { repository.getTransactionById(txId)!! }
        assertEquals(Money.ofCents(5_200L), stored.amount)
        assertEquals("隐私修改备注", stored.note)
    }

    @Test
    fun systemBackButtonReturnsFromQuickEntryAndEditToLedgerHome() {
        val txId = runBlocking {
            repository.recordTransaction(
                QuickTransactionDraft(
                    type = TransactionType.EXPENSE,
                    amount = Money.ofCents(1_800L),
                    occurredAtEpochMillis = epochMillisOf(dec24, 9, 0),
                    localDateEpochDay = dec24.toEpochDay(),
                    categoryId = foodCategoryId,
                ),
            )
        }

        mountLedgerRoute()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(LEDGER_HOME_ADD_FAB_TAG).fetchSemanticsNodes().isNotEmpty()
        }

        // Navigate Home -> QuickEntry, then press Android system Back -> returns to Home
        composeRule.onNodeWithTag(LEDGER_HOME_ADD_FAB_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(QUICK_ENTRY_SCREEN_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.runOnUiThread {
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(LEDGER_HOME_SCREEN_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(LEDGER_HOME_SCREEN_TAG).assertIsDisplayed()

        // Navigate Home -> Detail -> Edit, then press Android system Back -> returns to Home
        composeRule.onNodeWithTag(ledgerTransactionRowTag(txId)).performClick()
        composeRule.onNodeWithTag(LEDGER_DETAIL_EDIT_BUTTON_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(EDIT_TX_SCREEN_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.runOnUiThread {
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(LEDGER_HOME_SCREEN_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(LEDGER_HOME_SCREEN_TAG).assertIsDisplayed()
    }
}

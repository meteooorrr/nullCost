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
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.database.entity.AccountEntity
import com.nullcost.core.database.entity.CategoryEntity
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.PRIVACY_EYE_TOGGLE_TAG
import com.nullcost.core.ui.ProvidePrivacyMask
import com.nullcost.core.ui.components.DAILY_SUMMARY_EXPENSE_TAG
import com.nullcost.core.ui.rememberPrivacyMaskController
import java.time.LocalDate
import java.time.ZoneId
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
class LedgerHomeRefundAndExcludeUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val fixedZone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val dec24: LocalDate = LocalDate.of(2026, 12, 24)
    private val fixedNowMillis: Long = dec24.atTime(11, 30).atZone(fixedZone).toInstant().toEpochMilli()

    private lateinit var database: NullCostDatabase
    private lateinit var repository: LedgerRepository

    private var foodCategoryId: Long = 0L
    private var bankId: Long = 0L

    @Before
    fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        repository = LedgerRepository(database = database, clock = { fixedNowMillis })

        foodCategoryId = database.categoryDao().insert(
            CategoryEntity(name = "餐饮", type = CategoryType.EXPENSE, iconKey = "food", colorArgb = 0xFFE57373L),
        )
        bankId = database.accountDao().insert(
            AccountEntity(name = "招商银行", type = AccountType.BANK_CARD, balanceCents = 100_000L),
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
    fun registersPartialAndFullRefundsFromHomeDetailDialogUpdatingSummariesAndBalance() {
        val expenseId = runBlocking {
            repository.recordTransaction(
                QuickTransactionDraft(
                    type = TransactionType.EXPENSE,
                    amount = Money.ofCents(10_000L),
                    occurredAtEpochMillis = epochMillisOf(dec24, 10, 0),
                    localDateEpochDay = dec24.toEpochDay(),
                    categoryId = foodCategoryId,
                    accountId = bankId,
                    note = "网购外套",
                ),
            )
        }
        assertEquals(90_000L, runBlocking { database.accountDao().getById(bankId)!!.balanceCents })

        mountLedgerRoute()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(ledgerTransactionRowTag(expenseId))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        // Open detail dialog -> wait for refund context -> enter partial refund 35.50 -> confirm
        composeRule.onNodeWithTag(ledgerTransactionRowTag(expenseId)).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(LEDGER_DETAIL_REFUND_BUTTON_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(LEDGER_DETAIL_REFUND_BUTTON_TAG).assertIsDisplayed().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(LEDGER_REFUND_AMOUNT_INPUT_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(LEDGER_REFUND_AMOUNT_INPUT_TAG).performTextReplacement("35.50")
        composeRule.onNodeWithTag(LEDGER_REFUND_CONFIRM_BUTTON_TAG).performClick()

        // Home net expense & daily expense immediately drop to ¥64.50; bank balance increases to 935.50
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(LEDGER_REFUND_DIALOG_TAG).fetchSemanticsNodes().isEmpty() &&
                composeRule.onAllNodesWithText("+¥35.50").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(LEDGER_MONTHLY_EXPENSE_TAG).assertTextEquals("¥64.50")
        composeRule.onNode(
            hasAnyAncestor(hasTestTag(ledgerDayHeaderTag(dec24.toEpochDay()))) and
                hasTestTag(DAILY_SUMMARY_EXPENSE_TAG),
        ).assertTextEquals("¥64.50")
        assertEquals(93_550L, runBlocking { database.accountDao().getById(bankId)!!.balanceCents })

        // Reopen expense detail -> displays 已退金额 ¥35.50 and 净支出 ¥64.50 -> register remaining full refund
        composeRule.onNodeWithTag(LEDGER_HOME_LIST_TAG)
            .performScrollToNode(hasTestTag(ledgerTransactionRowTag(expenseId)))
        composeRule.onNodeWithTag(ledgerTransactionRowTag(expenseId)).performClick()
        composeRule.onNodeWithTag(LEDGER_TRANSACTION_DETAIL_DIALOG_TAG).assertIsDisplayed()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(LEDGER_DETAIL_REFUNDED_AMOUNT_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(LEDGER_DETAIL_REFUNDED_AMOUNT_TAG).assertTextEquals("¥35.50")
        composeRule.onNodeWithTag(LEDGER_DETAIL_NET_EXPENSE_TAG).assertTextEquals("¥64.50")

        composeRule.onNodeWithTag(LEDGER_DETAIL_REFUND_BUTTON_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(LEDGER_REFUND_CONFIRM_BUTTON_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(LEDGER_REFUND_CONFIRM_BUTTON_TAG).performClick()

        // Home net expense drops to ¥0.00; bank balance fully restored to 1000.00
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(LEDGER_REFUND_DIALOG_TAG).fetchSemanticsNodes().isEmpty() &&
                composeRule.onAllNodesWithText("+¥64.50").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(LEDGER_MONTHLY_EXPENSE_TAG).assertTextEquals("¥0.00")
        assertEquals(100_000L, runBlocking { database.accountDao().getById(bankId)!!.balanceCents })

        // Reopen expense detail -> shows "已全额退款" and hides refund button
        composeRule.onNodeWithTag(LEDGER_HOME_LIST_TAG)
            .performScrollToNode(hasTestTag(ledgerTransactionRowTag(expenseId)))
        composeRule.onNodeWithTag(ledgerTransactionRowTag(expenseId)).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(LEDGER_DETAIL_FULLY_REFUNDED_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(LEDGER_DETAIL_FULLY_REFUNDED_TAG).assertTextEquals("已全额退款")
        assertTrue(composeRule.onAllNodesWithTag(LEDGER_DETAIL_REFUND_BUTTON_TAG).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun privacyModeMasksRefundDialogAndDetailRefundAmountsWithoutPlaintextLeak() {
        val expenseId = runBlocking {
            repository.recordTransaction(
                QuickTransactionDraft(
                    type = TransactionType.EXPENSE,
                    amount = Money.ofCents(10_000L),
                    occurredAtEpochMillis = epochMillisOf(dec24, 10, 0),
                    localDateEpochDay = dec24.toEpochDay(),
                    categoryId = foodCategoryId,
                    accountId = bankId,
                ),
            )
        }
        val refundId = runBlocking {
            repository.recordRefund(
                RefundDraft(
                    originalTransactionId = expenseId,
                    amount = Money.ofCents(3_550L),
                    occurredAtEpochMillis = epochMillisOf(dec24, 11, 0),
                    localDateEpochDay = dec24.toEpochDay(),
                    accountId = bankId,
                ),
            )
        }

        mountLedgerRoute()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(ledgerTransactionRowTag(expenseId))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        composeRule.onNodeWithTag(PRIVACY_EYE_TOGGLE_TAG).performClick()

        // Open expense detail: all refund summary amounts masked to ****
        composeRule.onNodeWithTag(LEDGER_HOME_LIST_TAG)
            .performScrollToNode(hasTestTag(ledgerTransactionRowTag(expenseId)))
        composeRule.onNodeWithTag(ledgerTransactionRowTag(expenseId)).performClick()
        composeRule.onNodeWithTag(LEDGER_TRANSACTION_DETAIL_DIALOG_TAG).assertIsDisplayed()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(LEDGER_DETAIL_REFUNDED_AMOUNT_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(LEDGER_DETAIL_AMOUNT_TAG).assertTextEquals("****")
        composeRule.onNodeWithTag(LEDGER_DETAIL_REFUNDED_AMOUNT_TAG).assertTextEquals("****")
        composeRule.onNodeWithTag(LEDGER_DETAIL_NET_EXPENSE_TAG).assertTextEquals("****")
        assertTrue(composeRule.onAllNodesWithText("35.50", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("64.50", substring = true).fetchSemanticsNodes().isEmpty())

        // Open refund dialog under privacy mode -> amounts & input masked, full-refund chip hidden
        composeRule.onNodeWithTag(LEDGER_DETAIL_REFUND_BUTTON_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(LEDGER_REFUND_AMOUNT_MASKED_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(LEDGER_REFUND_ORIGINAL_AMOUNT_TAG).assertTextEquals("****")
        composeRule.onNodeWithTag(LEDGER_REFUND_REMAINING_AMOUNT_TAG).assertTextEquals("****")
        composeRule.onNodeWithTag(LEDGER_REFUND_AMOUNT_MASKED_TAG).assertTextEquals("****")
        assertTrue(composeRule.onAllNodesWithTag(LEDGER_REFUND_AMOUNT_INPUT_TAG).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag(LEDGER_REFUND_FULL_CHIP_TAG).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("64.50", substring = true).fetchSemanticsNodes().isEmpty())

        // Confirm default full refund under privacy mode -> snackbar masks amount without leaking ¥64.50
        composeRule.onNodeWithTag(LEDGER_REFUND_CONFIRM_BUTTON_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("已登记全额退款：餐饮 ****").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(composeRule.onAllNodesWithText("64.50", substring = true).fetchSemanticsNodes().isEmpty())

        // Open refund transaction detail under privacy mode -> linked original expense amount also masked
        composeRule.onNodeWithTag(LEDGER_HOME_LIST_TAG).performScrollToIndex(1)
        composeRule.onNodeWithTag(ledgerTransactionRowTag(refundId)).performClick()
        composeRule.onNodeWithTag(LEDGER_TRANSACTION_DETAIL_DIALOG_TAG).assertIsDisplayed()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(LEDGER_DETAIL_ORIGINAL_EXPENSE_AMOUNT_TAG)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithTag(LEDGER_DETAIL_ORIGINAL_EXPENSE_AMOUNT_TAG).assertTextEquals("****")
        assertTrue(composeRule.onAllNodesWithText("100.00", substring = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun togglesExcludeFromStatsInEditScreenUpdatingHomeSummaryAndBadge() {
        val txId = runBlocking {
            repository.recordTransaction(
                QuickTransactionDraft(
                    type = TransactionType.EXPENSE,
                    amount = Money.ofCents(6_000L),
                    occurredAtEpochMillis = epochMillisOf(dec24, 10, 0),
                    localDateEpochDay = dec24.toEpochDay(),
                    categoryId = foodCategoryId,
                    accountId = bankId,
                    note = "客户午餐",
                ),
            )
        }

        mountLedgerRoute()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(ledgerTransactionRowTag(txId)).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(LEDGER_MONTHLY_EXPENSE_TAG).assertTextEquals("¥60.00")

        // Home -> Detail -> Edit -> toggle EDIT_TX_EXCLUDE_STATS_CHIP_TAG -> Save
        composeRule.onNodeWithTag(ledgerTransactionRowTag(txId)).performClick()
        composeRule.onNodeWithTag(LEDGER_DETAIL_EDIT_BUTTON_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(EDIT_TX_LIST_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(EDIT_TX_LIST_TAG)
            .performScrollToNode(hasTestTag(EDIT_TX_EXCLUDE_STATS_CHIP_TAG))
        composeRule.onNodeWithTag(EDIT_TX_EXCLUDE_STATS_CHIP_TAG).performClick()
        composeRule.onNodeWithTag(EDIT_TX_LIST_TAG)
            .performScrollToNode(hasTestTag(EDIT_TX_SAVE_BUTTON_TAG))
        composeRule.onNodeWithTag(EDIT_TX_SAVE_BUTTON_TAG).performClick()

        // Returns to Home: expense summary drops to ¥0.00 and excluded badge & snackbar hint appear
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(LEDGER_HOME_SCREEN_TAG).fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithText("报销/不计收支").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(LEDGER_MONTHLY_EXPENSE_TAG).assertTextEquals("¥0.00")
        composeRule.onNode(
            hasAnyAncestor(hasTestTag(ledgerDayHeaderTag(dec24.toEpochDay()))) and
                hasTestTag(DAILY_SUMMARY_EXPENSE_TAG),
        ).assertTextEquals("¥0.00")
        composeRule.onNodeWithText("已更新支出：餐饮 ¥60.00（不计入收支）").assertIsDisplayed()
        assertTrue(runBlocking { repository.getTransactionById(txId)!!.excludeFromStats })
    }

    @Test
    fun refundDialogDisplaysOverRefundValidationErrorWithoutDismissing() {
        val expenseId = runBlocking {
            repository.recordTransaction(
                QuickTransactionDraft(
                    type = TransactionType.EXPENSE,
                    amount = Money.ofCents(5_000L),
                    occurredAtEpochMillis = epochMillisOf(dec24, 10, 0),
                    localDateEpochDay = dec24.toEpochDay(),
                    categoryId = foodCategoryId,
                    accountId = bankId,
                ),
            )
        }

        mountLedgerRoute()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(ledgerTransactionRowTag(expenseId)).fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag(ledgerTransactionRowTag(expenseId)).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(LEDGER_DETAIL_REFUND_BUTTON_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(LEDGER_DETAIL_REFUND_BUTTON_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(LEDGER_REFUND_AMOUNT_INPUT_TAG).fetchSemanticsNodes().isNotEmpty()
        }

        // Enter amount exceeding remaining 50.00 -> shows error inside dialog and does not dismiss
        composeRule.onNodeWithTag(LEDGER_REFUND_AMOUNT_INPUT_TAG).performTextReplacement("60.00")
        composeRule.onNodeWithTag(LEDGER_REFUND_CONFIRM_BUTTON_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(LEDGER_REFUND_ERROR_TEXT_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(LEDGER_REFUND_DIALOG_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(LEDGER_REFUND_ERROR_TEXT_TAG)
            .assertTextEquals("退款金额不能超过剩余可退金额")
        assertTrue(runBlocking { repository.getRefundsForTransaction(expenseId).isEmpty() })
    }
}

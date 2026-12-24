package com.nullcost.feature.assets

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.LoanDirection
import com.nullcost.core.model.Money
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.PRIVACY_EYE_TOGGLE_TAG
import com.nullcost.core.ui.ProvidePrivacyMask
import com.nullcost.core.ui.components.CONFIRM_ACTION_CONFIRM_TAG
import com.nullcost.core.ui.components.CONFIRM_ACTION_DIALOG_TAG
import com.nullcost.core.ui.components.EMPTY_STATE_VIEW_TAG
import com.nullcost.core.ui.rememberPrivacyMaskController
import java.time.LocalDate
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
class LoanScreenUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var database: NullCostDatabase
    private lateinit var assetsRepository: AssetsRepository
    private lateinit var loanRepository: LoanRepository
    private val fixedToday: LocalDate = LocalDate.of(2026, 6, 15)

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        assetsRepository = AssetsRepository(
            database = database,
            clock = { 1_781_481_600_000L },
        )
        loanRepository = LoanRepository(
            database = database,
            clock = { 1_781_481_600_000L },
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun mountAssetsRoute() {
        composeRule.setContent {
            NullCostTheme {
                val privacyController = rememberPrivacyMaskController()
                ProvidePrivacyMask(controller = privacyController) {
                    AssetsRoute(
                        repository = assetsRepository,
                        loanRepository = loanRepository,
                        todayEpochDayProvider = { fixedToday.toEpochDay() },
                    )
                }
            }
        }
    }

    private fun scrollToTag(tag: String) {
        composeRule.onNodeWithTag(ASSETS_LIST_TAG).performScrollToNode(hasTestTag(tag))
    }

    private fun waitForTag(tag: String) {
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitForTagGone(tag: String) {
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty()
        }
    }

    private fun dismissPendingSnackbars() {
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(10_000L)
        composeRule.waitForIdle()
    }

    private fun createLoanViaDialog(
        direction: LoanDirection,
        counterparty: String,
        principal: String,
        accountId: Long? = null,
        note: String? = null,
    ) {
        composeRule.onNodeWithTag(LOAN_ADD_FAB_TAG).performClick()
        composeRule.onNodeWithTag(LOAN_EDITOR_DIALOG_TAG).assertIsDisplayed()
        if (direction == LoanDirection.BORROW) {
            composeRule.onNodeWithTag(LOAN_EDITOR_DIRECTION_BORROW_TAG).performScrollTo().performClick()
        }
        composeRule.onNodeWithTag(LOAN_EDITOR_COUNTERPARTY_INPUT_TAG).performScrollTo().performTextInput(counterparty)
        composeRule.onNodeWithTag(LOAN_EDITOR_PRINCIPAL_INPUT_TAG).performScrollTo().performTextInput(principal)
        accountId?.let { id ->
            composeRule.onNodeWithTag(loanEditorAccountRowTag(id)).performScrollTo().performClick()
            composeRule.onNodeWithTag(LOAN_EDITOR_ACCOUNT_HINT_TAG).performScrollTo().assertIsDisplayed()
        }
        note?.let { text ->
            composeRule.onNodeWithTag(LOAN_EDITOR_NOTE_INPUT_TAG).performScrollTo().performTextInput(text)
        }
        composeRule.onNodeWithTag(LOAN_EDITOR_SAVE_BUTTON_TAG).performClick()
        waitForTagGone(LOAN_EDITOR_DIALOG_TAG)
    }

    @Test
    fun createsLendAndBorrowWithAccountLinkageReflectsInAccountsTabAndCompletesPartialToFullSettlement() {
        val bankId = runBlocking {
            assetsRepository.createAccount(
                AccountCreateDraft("招商储蓄卡", AccountType.BANK_CARD, Money.ofYuan(10_000L)),
            )
        }
        mountAssetsRoute()
        waitForTag(ASSETS_TAB_LOANS_TAG)
        composeRule.onNodeWithTag(ASSETS_TAB_LOANS_TAG).performClick()
        waitForTag(LOAN_ADD_FAB_TAG)
        scrollToTag(EMPTY_STATE_VIEW_TAG)
        composeRule.onNodeWithTag(EMPTY_STATE_VIEW_TAG).assertIsDisplayed()

        createLoanViaDialog(LoanDirection.LEND, "张三", "1500", accountId = bankId, note = "垫付车票")
        scrollToTag(LOAN_LEND_SECTION_HEADER_TAG)
        val lendLoan = runBlocking { loanRepository.observeActiveLoans().first().single() }

        createLoanViaDialog(LoanDirection.BORROW, "李四", "600")
        scrollToTag(LOAN_SUMMARY_CARD_TAG)
        composeRule.onNodeWithTag(LOAN_SUMMARY_LEND_VALUE_TAG).assertTextEquals("¥1,500.00")
        composeRule.onNodeWithTag(LOAN_SUMMARY_BORROW_VALUE_TAG).assertTextEquals("¥600.00")

        // Verify Accounts tab reflects Net Worth & Asset/Liability unsettled loan rows, then click back to Loans
        composeRule.onNodeWithTag(ASSETS_TAB_ACCOUNTS_TAG).performClick()
        waitForTag(ASSETS_ADD_FAB_TAG)
        scrollToTag(ASSETS_NET_WORTH_CARD_TAG)
        composeRule.onNodeWithTag(ASSETS_TOTAL_ASSETS_VALUE_TAG).assertTextEquals("¥10,000.00")
        composeRule.onNodeWithTag(ASSETS_TOTAL_LIABILITIES_VALUE_TAG).assertTextEquals("¥600.00")
        composeRule.onNodeWithTag(ASSETS_NET_WORTH_VALUE_TAG).assertTextEquals("¥9,400.00")
        scrollToTag(ASSETS_UNSETTLED_LEND_CARD_TAG)
        composeRule.onNodeWithTag(ASSETS_UNSETTLED_LEND_AMOUNT_TAG, useUnmergedTree = true)
            .assertTextEquals("¥1,500.00")
        scrollToTag(ASSETS_LOAN_ONLY_LIABILITY_HEADER_TAG)
        composeRule.onNodeWithTag(ASSETS_LOAN_ONLY_LIABILITY_TOTAL_TAG).assertTextEquals("¥600.00")
        scrollToTag(ASSETS_UNSETTLED_BORROW_CARD_TAG)
        composeRule.onNodeWithTag(ASSETS_LIST_TAG).performTouchInput { swipeUp() }
        composeRule.onNodeWithTag(ASSETS_UNSETTLED_BORROW_AMOUNT_TAG, useUnmergedTree = true)
            .assertTextEquals("¥600.00")
        dismissPendingSnackbars()
        composeRule.onNodeWithTag(ASSETS_UNSETTLED_BORROW_CARD_TAG).performClick()
        waitForTag(LOAN_ADD_FAB_TAG)

        // Partial repayment #1: 500
        scrollToTag(loanCardTag(lendLoan.id))
        composeRule.onNodeWithTag(ASSETS_LIST_TAG).performTouchInput {
            swipeUp(startY = centerY, endY = centerY - 80f)
        }
        composeRule.onNodeWithTag(loanRepayButtonTag(lendLoan.id)).performClick()
        composeRule.onNodeWithTag(LOAN_REPAYMENT_REMAINING_TAG).assertTextEquals("¥1,500.00")
        composeRule.onNodeWithTag(LOAN_REPAYMENT_AMOUNT_INPUT_TAG).performScrollTo().performTextInput("500")
        composeRule.onNodeWithTag(LOAN_REPAYMENT_NOTE_INPUT_TAG).performScrollTo().performTextInput("首期转账")
        composeRule.onNodeWithTag(LOAN_REPAYMENT_SAVE_BUTTON_TAG).performClick()
        waitForTagGone(LOAN_REPAYMENT_DIALOG_TAG)
        composeRule.onNodeWithTag(loanRemainingTag(lendLoan.id)).assertTextEquals("¥1,000.00")
        composeRule.onNodeWithTag(loanAmountsTag(lendLoan.id)).assertTextEquals("已还 ¥500.00 / 本金 ¥1,500.00")

        // Detail dialog shows installment history -> launch full settlement from detail
        composeRule.onNodeWithTag(loanDetailButtonTag(lendLoan.id)).performClick()
        val firstRepayment = runBlocking { loanRepository.getRepaymentsForLoan(lendLoan.id).single() }
        composeRule.onNodeWithTag(loanDetailRepaymentRowTag(firstRepayment.id)).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(LOAN_DETAIL_REPAY_BUTTON_TAG).performClick()
        composeRule.onNodeWithTag(LOAN_REPAYMENT_SETTLE_FULL_TOGGLE_TAG).performScrollTo().performClick()
        composeRule.onNodeWithTag(LOAN_REPAYMENT_SAVE_BUTTON_TAG).performClick()
        waitForTagGone(LOAN_REPAYMENT_DIALOG_TAG)
        scrollToTag(LOAN_SETTLED_TOGGLE_TAG)
        assertEquals(Money.ofYuan(10_000L), runBlocking { assetsRepository.getAccountById(bankId)!!.balance })
    }

    private data class PrivacyFixture(
        val bankId: Long,
        val loanId: Long,
        val firstRepaymentId: Long,
        val deletedLoanId: Long,
    )

    private fun seedPrivacyFixture(): PrivacyFixture = runBlocking {
        val bankId = assetsRepository.createAccount(
            AccountCreateDraft("隐私卡", AccountType.BANK_CARD, Money.ofYuan(8_888L)),
        )
        val loanId = loanRepository.createLoan(
            LoanCreateDraft(
                direction = LoanDirection.LEND,
                counterparty = "保密往来人",
                principal = Money.ofYuan(1_234L),
                occurredDateEpochDay = fixedToday.toEpochDay(),
                accountId = bankId,
            ),
        )
        val firstRepayment = loanRepository.recordRepayment(
            LoanRepaymentDraft(
                loanId = loanId,
                amount = Money.ofYuan(234L),
                repaidDateEpochDay = fixedToday.toEpochDay(),
                accountId = bankId,
                note = "隐私首期",
            ),
        )
        val deletedLoanId = loanRepository.createLoan(
            LoanCreateDraft(
                direction = LoanDirection.BORROW,
                counterparty = "已移除保密人",
                principal = Money.ofYuan(567L),
                occurredDateEpochDay = fixedToday.toEpochDay(),
            ),
        )
        loanRepository.softDeleteLoan(deletedLoanId)
        PrivacyFixture(
            bankId = bankId,
            loanId = loanId,
            firstRepaymentId = firstRepayment.repaymentId,
            deletedLoanId = deletedLoanId,
        )
    }

    @Test
    fun privacyEyeMasksLoanCardsDialogsAndSettleInFullNeverExposesDigits() {
        val fixture = seedPrivacyFixture()
        mountAssetsRoute()
        waitForTag(PRIVACY_EYE_TOGGLE_TAG)

        composeRule.onNodeWithTag(PRIVACY_EYE_TOGGLE_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("****").fetchSemanticsNodes().isNotEmpty()
        }
        scrollToTag(ASSETS_UNSETTLED_LEND_CARD_TAG)
        composeRule.onNodeWithTag(ASSETS_UNSETTLED_LEND_AMOUNT_TAG, useUnmergedTree = true).assertTextEquals("****")

        scrollToTag(ASSETS_TAB_LOANS_TAG)
        composeRule.onNodeWithTag(ASSETS_TAB_LOANS_TAG).performClick()
        waitForTag(LOAN_ADD_FAB_TAG)
        scrollToTag(LOAN_SUMMARY_CARD_TAG)
        composeRule.onNodeWithTag(LOAN_SUMMARY_LEND_VALUE_TAG).assertTextEquals("****")
        scrollToTag(loanCardTag(fixture.loanId))
        composeRule.onNodeWithTag(loanRemainingTag(fixture.loanId)).assertTextEquals("****")
        composeRule.onNodeWithTag(loanAmountsTag(fixture.loanId)).assertTextEquals("已还 **** / 本金 ****")
        assertTrue(composeRule.onAllNodesWithText("1,234", substring = true).fetchSemanticsNodes().isEmpty())

        // Detail dialog -> overview & repayment installment row masked
        composeRule.onNodeWithTag(ASSETS_LIST_TAG).performTouchInput { swipeUp() }
        composeRule.onNodeWithTag(loanDetailButtonTag(fixture.loanId)).performClick()
        composeRule.onNodeWithTag(LOAN_DETAIL_PRINCIPAL_TAG).performScrollTo().assertTextEquals("****")
        composeRule.onNodeWithTag(LOAN_DETAIL_REPAID_TAG).performScrollTo().assertTextEquals("****")
        composeRule.onNodeWithTag(LOAN_DETAIL_REMAINING_TAG).performScrollTo().assertTextEquals("****")
        composeRule.onNodeWithTag(loanDetailRepaymentAmountTag(fixture.firstRepaymentId))
            .performScrollTo()
            .assertTextEquals("****")
        composeRule.onNodeWithTag(LOAN_DETAIL_CLOSE_BUTTON_TAG).performClick()

        // Edit dialog -> principal masked
        composeRule.onNodeWithTag(loanEditButtonTag(fixture.loanId)).performClick()
        composeRule.onNodeWithTag(LOAN_EDITOR_READONLY_PRINCIPAL_TAG).performScrollTo().assertTextEquals("****")
        composeRule.onNodeWithTag(LOAN_EDITOR_CANCEL_BUTTON_TAG).performClick()

        // DeletedLoanCard -> amounts masked
        scrollToTag(LOAN_DELETED_TOGGLE_TAG)
        composeRule.onNodeWithTag(ASSETS_LIST_TAG).performTouchInput { swipeUp() }
        composeRule.onNodeWithTag(LOAN_DELETED_TOGGLE_TAG).performClick()
        scrollToTag(loanDeletedAmountsTag(fixture.deletedLoanId))
        composeRule.onNodeWithTag(loanDeletedAmountsTag(fixture.deletedLoanId))
            .assertTextEquals("本金 **** · 已还 ****")
        assertTrue(composeRule.onAllNodesWithText("567", substring = true).fetchSemanticsNodes().isEmpty())

        // Repayment dialog -> remaining & account balance masked, settleInFull never exposes digits
        scrollToTag(loanCardTag(fixture.loanId))
        composeRule.onNodeWithTag(ASSETS_LIST_TAG).performTouchInput {
            swipeUp(startY = centerY, endY = centerY - 80f)
        }
        composeRule.onNodeWithTag(loanRepayButtonTag(fixture.loanId)).performClick()
        composeRule.onNodeWithTag(LOAN_REPAYMENT_REMAINING_TAG).assertTextEquals("****")
        composeRule.onNodeWithTag(loanRepaymentAccountBalanceTag(fixture.bankId), useUnmergedTree = true)
            .performScrollTo()
            .assertTextEquals("****")
        composeRule.onNodeWithTag(LOAN_REPAYMENT_SETTLE_FULL_TOGGLE_TAG).performScrollTo().performClick()
        assertTrue(composeRule.onAllNodesWithTag(LOAN_REPAYMENT_AMOUNT_INPUT_TAG).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("1000", substring = true).fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithTag(LOAN_REPAYMENT_SAVE_BUTTON_TAG).performClick()

        waitForTagGone(LOAN_REPAYMENT_DIALOG_TAG)
        scrollToTag(LOAN_SETTLED_TOGGLE_TAG)
        assertTrue(composeRule.onAllNodesWithText("1,000", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(runBlocking { loanRepository.getLoanById(fixture.loanId)!!.settled })
    }

    @Test
    fun confirmsSoftDeleteAndRestoresLoanFromCollapsibleDeletedSection() {
        val bankId = runBlocking {
            assetsRepository.createAccount(
                AccountCreateDraft(
                    name = "活期卡",
                    type = AccountType.BANK_CARD,
                    initialBalance = Money.ofYuan(3_000L),
                ),
            )
        }
        val loanId = runBlocking {
            loanRepository.createLoan(
                LoanCreateDraft(
                    direction = LoanDirection.LEND,
                    counterparty = "可恢复往来人",
                    principal = Money.ofYuan(500L),
                    occurredDateEpochDay = fixedToday.toEpochDay(),
                    accountId = bankId,
                ),
            )
        }
        assertEquals(Money.ofYuan(2_500L), runBlocking { assetsRepository.getAccountById(bankId)!!.balance })

        mountAssetsRoute()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(ASSETS_TAB_LOANS_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(ASSETS_TAB_LOANS_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(LOAN_ADD_FAB_TAG).fetchSemanticsNodes().isNotEmpty()
        }

        // Soft-delete with confirmation dialog -> rolls back bank balance to 3,000
        composeRule.onNodeWithTag(ASSETS_LIST_TAG)
            .performScrollToNode(hasTestTag(loanCardTag(loanId)))
        composeRule.onNodeWithTag(ASSETS_LIST_TAG).performTouchInput { swipeUp() }
        composeRule.onNodeWithTag(loanDeleteButtonTag(loanId)).performClick()
        composeRule.onNodeWithTag(CONFIRM_ACTION_DIALOG_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(CONFIRM_ACTION_CONFIRM_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(CONFIRM_ACTION_DIALOG_TAG).fetchSemanticsNodes().isEmpty()
        }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            runBlocking { loanRepository.observeActiveLoans().first().isEmpty() }
        }
        assertEquals(Money.ofYuan(3_000L), runBlocking { assetsRepository.getAccountById(bankId)!!.balance })

        // Let snackbar dismiss, then expand deleted section and restore
        dismissPendingSnackbars()
        scrollToTag(LOAN_DELETED_TOGGLE_TAG)
        composeRule.onNodeWithTag(ASSETS_LIST_TAG).performTouchInput { swipeUp() }
        composeRule.onNodeWithTag(LOAN_DELETED_TOGGLE_TAG).performClick()
        scrollToTag(loanRestoreButtonTag(loanId))
        composeRule.onNodeWithTag(ASSETS_LIST_TAG).performTouchInput { swipeUp() }
        composeRule.onNodeWithTag(loanRestoreButtonTag(loanId)).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            runBlocking { loanRepository.observeActiveLoans().first().size == 1 }
        }
        composeRule.onNodeWithTag(ASSETS_LIST_TAG)
            .performScrollToNode(hasTestTag(LOAN_LEND_SECTION_HEADER_TAG))
        assertEquals(Money.ofYuan(2_500L), runBlocking { assetsRepository.getAccountById(bankId)!!.balance })
    }
}

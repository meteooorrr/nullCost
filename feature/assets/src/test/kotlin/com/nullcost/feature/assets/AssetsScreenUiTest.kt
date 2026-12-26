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
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.database.entity.LoanEntity
import com.nullcost.core.database.entity.TransactionEntity
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.LoanDirection
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.PRIVACY_EYE_TOGGLE_TAG
import com.nullcost.core.ui.ProvidePrivacyMask
import com.nullcost.core.ui.components.CONFIRM_ACTION_CONFIRM_TAG
import com.nullcost.core.ui.components.CONFIRM_ACTION_DIALOG_TAG
import com.nullcost.core.ui.components.CONFIRM_ACTION_DISMISS_TAG
import com.nullcost.core.ui.components.EMPTY_STATE_ACTION_TAG
import com.nullcost.core.ui.components.EMPTY_STATE_VIEW_TAG
import com.nullcost.core.ui.rememberPrivacyMaskController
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
class AssetsScreenUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var database: NullCostDatabase
    private lateinit var repository: AssetsRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        repository = AssetsRepository(
            database = database,
            clock = { 1_700_000_000_000L },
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
                    AssetsRoute(repository = repository)
                }
            }
        }
    }

    @Test
    fun emptyStateOpensEditorAndCreatesGroupedAssetAndLiabilityAccounts() {
        mountAssetsRoute()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(EMPTY_STATE_VIEW_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("暂无账户").assertIsDisplayed()

        composeRule.onNodeWithTag(ASSETS_LIST_TAG)
            .performScrollToNode(hasTestTag(EMPTY_STATE_ACTION_TAG))
        composeRule.onNodeWithTag(ASSETS_LIST_TAG).performTouchInput { swipeUp() }
        composeRule.onNodeWithTag(EMPTY_STATE_ACTION_TAG).performClick()
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_DIALOG_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_NAME_INPUT_TAG).performScrollTo().performTextInput("招商银行")
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_BALANCE_INPUT_TAG).performScrollTo().performTextInput("12500.50")
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_SAVE_BUTTON_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(ASSETS_ASSET_GROUP_HEADER_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("资产账户 · 1个").assertIsDisplayed()
        composeRule.onNodeWithTag(ASSETS_ASSET_GROUP_TOTAL_TAG).assertTextEquals("¥12,500.50")

        composeRule.onNodeWithTag(ASSETS_ADD_FAB_TAG).performClick()
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_DIALOG_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(accountTypeChipTag(AccountType.CREDIT_CARD)).performScrollTo().performClick()
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_NAME_INPUT_TAG).performScrollTo().performTextInput("招行信用卡")
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_BALANCE_INPUT_TAG).performScrollTo().performTextInput("3200.00")
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_CREDIT_LIMIT_INPUT_TAG).performScrollTo().performTextInput("20000")
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_BILLING_DAY_INPUT_TAG).performScrollTo().performTextInput("5")
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_DUE_DAY_INPUT_TAG).performScrollTo().performTextInput("25")
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_SAVE_BUTTON_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(ASSETS_LIABILITY_GROUP_HEADER_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(ASSETS_LIST_TAG)
            .performScrollToNode(hasTestTag(ASSETS_LIABILITY_GROUP_HEADER_TAG))
        composeRule.onNodeWithText("负债账户 · 1个").assertIsDisplayed()
        composeRule.onNodeWithTag(ASSETS_LIABILITY_GROUP_TOTAL_TAG).assertTextEquals("¥3,200.00")

        val creditCard = runBlocking { database.accountDao().getAll().single { it.isLiability } }
        composeRule.onNodeWithTag(ASSETS_LIST_TAG)
            .performScrollToNode(hasTestTag(assetAccountCardTag(creditCard.id)))
        composeRule.onNodeWithTag(assetAccountBalanceTag(creditCard.id)).assertTextEquals("¥3,200.00")
        composeRule.onNodeWithTag(assetAccountLimitTag(creditCard.id)).assertTextEquals("额度 ¥20,000.00")
        composeRule.onNodeWithTag(assetAccountAvailableCreditTag(creditCard.id)).assertTextEquals("可用 ¥16,800.00")
        composeRule.onNodeWithTag(assetAccountBillingDayTag(creditCard.id)).assertTextEquals("账单日 每月5日")
        composeRule.onNodeWithTag(assetAccountDueDayTag(creditCard.id)).assertTextEquals("还款日 每月25日")
    }

    @Test
    fun createLiabilityOverpaymentViaSignToggleStoresNegativeBalanceAndDisplaysOverpayment() {
        mountAssetsRoute()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(EMPTY_STATE_VIEW_TAG).fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag(ASSETS_ADD_FAB_TAG).performClick()
        composeRule.onNodeWithTag(accountTypeChipTag(AccountType.CREDIT_CARD)).performScrollTo().performClick()
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_NAME_INPUT_TAG).performScrollTo().performTextInput("溢缴信用卡")
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_BALANCE_SIGN_NEGATIVE_TAG).performScrollTo().performClick()
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_BALANCE_INPUT_TAG).performScrollTo().performTextInput("200.50")
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_SAVE_BUTTON_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(ASSETS_LIABILITY_GROUP_HEADER_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        val saved = runBlocking { database.accountDao().getAll().single() }
        assertEquals(-20_050L, saved.balanceCents)
        composeRule.onNodeWithText("溢缴").assertIsDisplayed()
        composeRule.onNodeWithTag(assetAccountBalanceTag(saved.id)).assertTextEquals("-¥200.50")

        composeRule.onNodeWithTag(assetAccountEditButtonTag(saved.id)).performClick()
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_READONLY_BALANCE_LABEL_TAG)
            .performScrollTo()
            .assertTextEquals("当前溢缴")
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_READONLY_BALANCE_TAG)
            .performScrollTo()
            .assertTextEquals("-¥200.50")
    }

    @Test
    fun editDialogLocksPolarityDisplaysReadOnlyBalanceAndPreservesAmount() {
        val bankId = runBlocking {
            repository.createAccount(
                AccountCreateDraft(
                    name = "工资卡",
                    type = AccountType.BANK_CARD,
                    initialBalance = Money.ofCents(987_654L),
                    includeInNetWorth = true,
                ),
            )
        }

        mountAssetsRoute()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(assetAccountCardTag(bankId)).fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag(assetAccountEditButtonTag(bankId)).performClick()
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_DIALOG_TAG).assertIsDisplayed()

        assertTrue(
            composeRule.onAllNodesWithTag(accountTypeChipTag(AccountType.CREDIT_CARD))
                .fetchSemanticsNodes()
                .isEmpty(),
        )
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_READONLY_BALANCE_TAG)
            .performScrollTo()
            .assertTextEquals("¥9,876.54")

        composeRule.onNodeWithTag(accountTypeChipTag(AccountType.ALIPAY)).performScrollTo().performClick()
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_NAME_INPUT_TAG).performScrollTo().performTextClearance()
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_NAME_INPUT_TAG).performTextInput("余额宝主卡")
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_INCLUDE_NET_WORTH_SWITCH_TAG).performScrollTo().performClick()
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_SAVE_BUTTON_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(ACCOUNT_EDITOR_DIALOG_TAG).fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithText("余额宝主卡").assertIsDisplayed()
        composeRule.onNodeWithText("不计入净资产").assertIsDisplayed()
        composeRule.onNodeWithTag(assetAccountBalanceTag(bankId)).assertTextEquals("¥9,876.54")
        assertEquals(987_654L, runBlocking { database.accountDao().getById(bankId)!!.balanceCents })
    }

    @Test
    fun archiveRequiresConfirmationAndArchivedAccountCanBeExpandedAndRestoredEvenWhenEmpty() {
        val wechatId = runBlocking {
            repository.createAccount(
                AccountCreateDraft(
                    name = "微信零钱",
                    type = AccountType.WECHAT,
                    initialBalance = Money.ofCents(45_600L),
                ),
            )
        }

        mountAssetsRoute()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(assetAccountCardTag(wechatId)).fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag(ASSETS_LIST_TAG)
            .performScrollToNode(hasTestTag(assetAccountArchiveButtonTag(wechatId)))
        composeRule.onNodeWithTag(ASSETS_LIST_TAG).performTouchInput { swipeUp() }
        composeRule.onNodeWithTag(assetAccountArchiveButtonTag(wechatId)).performClick()
        composeRule.onNodeWithTag(CONFIRM_ACTION_DIALOG_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(CONFIRM_ACTION_DISMISS_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(CONFIRM_ACTION_DIALOG_TAG).fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag(assetAccountCardTag(wechatId)).assertIsDisplayed()

        composeRule.onNodeWithTag(assetAccountArchiveButtonTag(wechatId)).performClick()
        composeRule.onNodeWithTag(CONFIRM_ACTION_CONFIRM_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(EMPTY_STATE_VIEW_TAG).fetchSemanticsNodes().isNotEmpty()
        }

        // Wait for transient archive snackbar to dismiss before interacting with bottom list items.
        composeRule.mainClock.advanceTimeBy(5_000L)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(ASSETS_LIST_TAG)
            .performScrollToNode(hasTestTag(ASSETS_ARCHIVED_TOGGLE_TAG))
        composeRule.onNodeWithText("已归档账户 (1)").assertIsDisplayed()
        composeRule.onNodeWithTag(ASSETS_ARCHIVED_TOGGLE_TAG).performClick()
        composeRule.onNodeWithTag(ASSETS_LIST_TAG)
            .performScrollToNode(hasTestTag(assetAccountRestoreButtonTag(wechatId)))
        composeRule.onNodeWithTag(ASSETS_LIST_TAG).performTouchInput { swipeUp() }
        composeRule.onNodeWithTag(assetAccountRestoreButtonTag(wechatId)).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(ASSETS_ASSET_GROUP_HEADER_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(assetAccountBalanceTag(wechatId)).assertTextEquals("¥456.00")
    }

    @Test
    fun privacyEyeToggleMasksAllBalancesSubtotalsArchivedBalanceAndEditCreditLimit() {
        val (bankId, cardId, archivedId) = seedPrivacyMaskAccounts()

        mountAssetsRoute()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(assetAccountCardTag(bankId)).fetchSemanticsNodes().isNotEmpty()
        }

        // Toggle privacy eye ON
        composeRule.onNodeWithTag(PRIVACY_EYE_TOGGLE_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("****").fetchSemanticsNodes().isNotEmpty()
        }

        // Verify asset group subtotal & balance are masked
        composeRule.onNodeWithTag(ASSETS_ASSET_GROUP_TOTAL_TAG).assertTextEquals("****")
        composeRule.onNodeWithTag(assetAccountBalanceTag(bankId)).assertTextEquals("****")
        assertTrue(composeRule.onAllNodesWithText("5,432.10", substring = true).fetchSemanticsNodes().isEmpty())

        // Verify liability group subtotal, balance, credit limit, and available credit are masked
        composeRule.onNodeWithTag(ASSETS_LIST_TAG)
            .performScrollToNode(hasTestTag(assetAccountCardTag(cardId)))
        composeRule.onNodeWithTag(ASSETS_LIABILITY_GROUP_TOTAL_TAG).assertTextEquals("****")
        composeRule.onNodeWithTag(assetAccountBalanceTag(cardId)).assertTextEquals("****")
        composeRule.onNodeWithTag(assetAccountLimitTag(cardId)).assertTextEquals("额度 ****")
        composeRule.onNodeWithTag(assetAccountAvailableCreditTag(cardId)).assertTextEquals("可用 ****")
        assertTrue(composeRule.onAllNodesWithText("1,234.50", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("10,000.00", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("8,765.50", substring = true).fetchSemanticsNodes().isEmpty())

        // Verify archived account balance is masked when expanded under privacy mode
        composeRule.onNodeWithTag(ASSETS_LIST_TAG)
            .performScrollToNode(hasTestTag(ASSETS_ARCHIVED_TOGGLE_TAG))
        composeRule.onNodeWithTag(ASSETS_LIST_TAG).performTouchInput { swipeUp() }
        composeRule.onNodeWithTag(ASSETS_ARCHIVED_TOGGLE_TAG).performClick()
        composeRule.onNodeWithTag(ASSETS_LIST_TAG)
            .performScrollToNode(hasTestTag(assetAccountBalanceTag(archivedId)))
        composeRule.onNodeWithTag(assetAccountBalanceTag(archivedId)).assertTextEquals("****")
        assertTrue(composeRule.onAllNodesWithText("789.00", substring = true).fetchSemanticsNodes().isEmpty())

        // Verify edit dialog masks BOTH read-only balance AND saved creditLimit without plaintext leak
        composeRule.onNodeWithTag(ASSETS_LIST_TAG)
            .performScrollToNode(hasTestTag(assetAccountEditButtonTag(cardId)))
        composeRule.onNodeWithTag(assetAccountEditButtonTag(cardId)).performClick()
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_READONLY_BALANCE_TAG)
            .performScrollTo()
            .assertTextEquals("****")
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_CREDIT_LIMIT_MASKED_TAG)
            .performScrollTo()
            .assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag(ACCOUNT_EDITOR_CREDIT_LIMIT_INPUT_TAG).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("10000.00", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("10,000.00", substring = true).fetchSemanticsNodes().isEmpty())

        // Saving metadata under privacy mode preserves creditLimit intact
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_NOTE_INPUT_TAG).performScrollTo().performTextInput("隐私备注")
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_SAVE_BUTTON_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(ACCOUNT_EDITOR_DIALOG_TAG).fetchSemanticsNodes().isEmpty()
        }
        assertEquals(1_000_000L, runBlocking { database.accountDao().getById(cardId)!!.creditLimitCents })

        // Toggle privacy eye OFF -> exact formatted amounts reappear
        composeRule.onNodeWithTag(PRIVACY_EYE_TOGGLE_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("****").fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag(assetAccountBalanceTag(cardId)).assertTextEquals("¥1,234.50")
        composeRule.onNodeWithTag(assetAccountLimitTag(cardId)).assertTextEquals("额度 ¥10,000.00")
        composeRule.onNodeWithTag(assetAccountAvailableCreditTag(cardId)).assertTextEquals("可用 ¥8,765.50")
    }

    private fun seedPrivacyMaskAccounts(): Triple<Long, Long, Long> = runBlocking {
        val bankId = repository.createAccount(
            AccountCreateDraft(
                name = "储蓄卡",
                type = AccountType.BANK_CARD,
                initialBalance = Money.ofCents(543_210L),
            ),
        )
        val cardId = repository.createAccount(
            AccountCreateDraft(
                name = "花呗账户",
                type = AccountType.HUABEI,
                initialBalance = Money.ofCents(123_450L),
                creditLimit = Money.ofCents(1_000_000L),
                billingDay = 1,
                dueDay = 9,
            ),
        )
        val archivedId = repository.createAccount(
            AccountCreateDraft(
                name = "旧现金盒",
                type = AccountType.CASH,
                initialBalance = Money.ofCents(78_900L),
            ),
        )
        repository.archiveAccount(archivedId)
        Triple(bankId, cardId, archivedId)
    }

    @Test
    fun createDialogShowsFieldValidationErrorsForInvalidLiabilityInputs() {
        mountAssetsRoute()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(EMPTY_STATE_VIEW_TAG).fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag(ASSETS_ADD_FAB_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(ACCOUNT_EDITOR_DIALOG_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(accountTypeChipTag(AccountType.OTHER_LIABILITY)).performScrollTo().performClick()
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_BALANCE_INPUT_TAG).performScrollTo().performTextInput("12.345")
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_CREDIT_LIMIT_INPUT_TAG).performScrollTo().performTextInput("-100")
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_BILLING_DAY_INPUT_TAG).performScrollTo().performTextInput("0")
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_DUE_DAY_INPUT_TAG).performScrollTo().performTextInput("32")
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_SAVE_BUTTON_TAG).performClick()

        composeRule.onNodeWithTag(ACCOUNT_EDITOR_DIALOG_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("请输入账户名称").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("请输入有效金额（最多两位小数）").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("信用额度不能为负数").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("账单日需为 1-31 的整数").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("还款日需为 1-31 的整数").performScrollTo().assertIsDisplayed()
        assertTrue(runBlocking { database.accountDao().getAll().isEmpty() })
    }

    @Test
    fun netWorthSummaryCardDisplaysZeroOnEmptyUpdatesLiveAndShowsExcludedAccountNote() {
        mountAssetsRoute()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(ASSETS_NET_WORTH_CARD_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(ASSETS_NET_WORTH_VALUE_TAG).assertTextEquals("¥0.00")
        composeRule.onNodeWithTag(ASSETS_TOTAL_ASSETS_VALUE_TAG).assertTextEquals("¥0.00")
        composeRule.onNodeWithTag(ASSETS_TOTAL_LIABILITIES_VALUE_TAG).assertTextEquals("¥0.00")

        runBlocking {
            repository.createAccount(
                AccountCreateDraft(
                    name = "招商储蓄卡",
                    type = AccountType.BANK_CARD,
                    initialBalance = Money.ofCents(1_500_000L),
                    includeInNetWorth = true,
                ),
            )
            repository.createAccount(
                AccountCreateDraft(
                    name = "代管账户",
                    type = AccountType.OTHER_ASSET,
                    initialBalance = Money.ofCents(300_000L),
                    includeInNetWorth = false,
                ),
            )
            repository.createAccount(
                AccountCreateDraft(
                    name = "招行信用卡",
                    type = AccountType.CREDIT_CARD,
                    initialBalance = Money.ofCents(420_000L),
                    includeInNetWorth = true,
                ),
            )
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(ASSETS_EXCLUDED_ACCOUNTS_NOTE_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(ASSETS_TOTAL_ASSETS_VALUE_TAG).assertTextEquals("¥15,000.00")
        composeRule.onNodeWithTag(ASSETS_TOTAL_LIABILITIES_VALUE_TAG).assertTextEquals("¥4,200.00")
        composeRule.onNodeWithTag(ASSETS_NET_WORTH_VALUE_TAG).assertTextEquals("¥10,800.00")
        composeRule.onNodeWithTag(ASSETS_EXCLUDED_ACCOUNTS_NOTE_TAG).assertTextEquals("已排除 1 个不计入净资产账户")

        runBlocking {
            database.loanDao().insertLoan(
                LoanEntity(
                    direction = LoanDirection.LEND,
                    counterparty = "朋友",
                    principalCents = 100_000L,
                    repaidCents = 0L,
                    occurredDateEpochDay = 19_675L,
                    settled = false,
                ),
            )
        }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(ASSETS_ACTIVE_LOANS_NOTE_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(ASSETS_ACTIVE_LOANS_NOTE_TAG).assertTextEquals("已含 1 笔未结清借支")
        composeRule.onNodeWithTag(ASSETS_TOTAL_ASSETS_VALUE_TAG).assertTextEquals("¥16,000.00")
        composeRule.onNodeWithTag(ASSETS_NET_WORTH_VALUE_TAG).assertTextEquals("¥11,800.00")
    }

    @Test
    fun calibrationDialogFlowValidatesZeroDeltaCalibratesAssetAndLiabilityOverpayment() {
        val (bankId, cardId) = runBlocking {
            val bank = repository.createAccount(
                AccountCreateDraft(
                    name = "工资卡",
                    type = AccountType.BANK_CARD,
                    initialBalance = Money.ofCents(100_000L),
                ),
            )
            val card = repository.createAccount(
                AccountCreateDraft(
                    name = "招行信用卡",
                    type = AccountType.CREDIT_CARD,
                    initialBalance = Money.ofCents(30_000L),
                ),
            )
            bank to card
        }

        mountAssetsRoute()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(assetAccountCalibrateButtonTag(bankId)).fetchSemanticsNodes().isNotEmpty()
        }

        // Open calibration dialog on asset account
        composeRule.onNodeWithTag(assetAccountCalibrateButtonTag(bankId)).performClick()
        composeRule.onNodeWithTag(BALANCE_CALIBRATION_DIALOG_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(BALANCE_CALIBRATION_CURRENT_BALANCE_TAG).assertTextEquals("¥1,000.00")
        composeRule.onNodeWithTag(BALANCE_CALIBRATION_DELTA_PREVIEW_TAG).assertTextEquals("--")

        // Enter identical target balance -> validation error
        composeRule.onNodeWithTag(BALANCE_CALIBRATION_TARGET_INPUT_TAG).performScrollTo().performTextInput("1000.00")
        composeRule.onNodeWithTag(BALANCE_CALIBRATION_CONFIRM_BUTTON_TAG).performClick()
        composeRule.onNodeWithText("目标余额与当前余额一致，无需校准").performScrollTo().assertIsDisplayed()

        // Enter higher target balance -> live preview & save
        composeRule.onNodeWithTag(BALANCE_CALIBRATION_TARGET_INPUT_TAG).performScrollTo().performTextClearance()
        composeRule.onNodeWithTag(BALANCE_CALIBRATION_TARGET_INPUT_TAG).performTextInput("1250.50")
        composeRule.onNodeWithTag(BALANCE_CALIBRATION_DELTA_PREVIEW_TAG)
            .performScrollTo()
            .assertTextEquals("+¥250.50")
        composeRule.onNodeWithTag(BALANCE_CALIBRATION_NOTE_INPUT_TAG).performScrollTo().performTextInput("月末盘点")
        composeRule.onNodeWithTag(BALANCE_CALIBRATION_CONFIRM_BUTTON_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(BALANCE_CALIBRATION_DIALOG_TAG).fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag(ASSETS_TOTAL_ASSETS_VALUE_TAG).assertTextEquals("¥1,250.50")
        composeRule.onNodeWithTag(ASSETS_NET_WORTH_VALUE_TAG).assertTextEquals("¥950.50")
        composeRule.onNodeWithTag(assetAccountBalanceTag(bankId)).assertTextEquals("¥1,250.50")

        // Wait for transient calibration snackbar to dismiss and clear bottom FAB before editing lower card
        composeRule.mainClock.advanceTimeBy(5_000L)
        composeRule.waitForIdle()

        // Launch calibration from Edit Account dialog shortcut on liability account & set overpayment via sign toggle
        composeRule.onNodeWithTag(ASSETS_LIST_TAG)
            .performScrollToNode(hasTestTag(assetAccountEditButtonTag(cardId)))
        composeRule.onNodeWithTag(ASSETS_LIST_TAG).performTouchInput { swipeUp() }
        composeRule.onNodeWithTag(assetAccountEditButtonTag(cardId)).performClick()
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_DIALOG_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_CALIBRATE_BUTTON_TAG).performScrollTo().performClick()
        composeRule.onNodeWithTag(BALANCE_CALIBRATION_DIALOG_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(BALANCE_CALIBRATION_SIGN_NEGATIVE_TAG).performScrollTo().performClick()
        composeRule.onNodeWithTag(BALANCE_CALIBRATION_TARGET_INPUT_TAG).performScrollTo().performTextInput("50.00")
        composeRule.onNodeWithTag(BALANCE_CALIBRATION_DELTA_PREVIEW_TAG)
            .performScrollTo()
            .assertTextEquals("-¥350.00")
        composeRule.onNodeWithTag(BALANCE_CALIBRATION_CONFIRM_BUTTON_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(BALANCE_CALIBRATION_DIALOG_TAG).fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag(ASSETS_LIST_TAG)
            .performScrollToNode(hasTestTag(ASSETS_NET_WORTH_CARD_TAG))
        composeRule.onNodeWithTag(ASSETS_TOTAL_LIABILITIES_VALUE_TAG).assertTextEquals("-¥50.00")
        composeRule.onNodeWithTag(ASSETS_NET_WORTH_VALUE_TAG).assertTextEquals("¥1,300.50")

        val txs = runBlocking { database.transactionDao().getAllForBackup() }
        assertEquals(2, txs.size)
        assertTrue(txs.all { it.type == TransactionType.BALANCE_ADJUSTMENT && it.excludeFromStats })
        assertEquals(listOf(25_050L, -35_000L), txs.map { it.amountCents })
        assertEquals("月末盘点", txs.first().note)
    }

    @Test
    fun privacyEyeMasksNetWorthSummaryCardCalibrationDialogAndOverpaidLiabilityPolarityLabels() {
        val (bankId, overpaidCardId) = runBlocking {
            val bank = repository.createAccount(
                AccountCreateDraft(
                    name = "隐私储蓄卡",
                    type = AccountType.BANK_CARD,
                    initialBalance = Money.ofCents(888_880L),
                ),
            )
            val card = repository.createAccount(
                AccountCreateDraft(
                    name = "溢缴信用卡",
                    type = AccountType.CREDIT_CARD,
                    initialBalance = Money.ofCents(-25_000L),
                ),
            )
            bank to card
        }

        mountAssetsRoute()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(assetAccountCardTag(bankId)).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(ASSETS_LIST_TAG)
            .performScrollToNode(hasTestTag(assetAccountCardTag(overpaidCardId)))
        composeRule.onNodeWithText("溢缴").assertIsDisplayed()

        composeRule.onNodeWithTag(PRIVACY_EYE_TOGGLE_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("****").fetchSemanticsNodes().isNotEmpty()
        }

        // Overpaid liability card hides "溢缴" polarity label while masked
        assertTrue(composeRule.onAllNodesWithText("溢缴").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("待还").fetchSemanticsNodes().isEmpty())

        // Edit dialog on overpaid liability card shows neutral "当前余额" label instead of "当前溢缴"
        composeRule.onNodeWithTag(ASSETS_LIST_TAG)
            .performScrollToNode(hasTestTag(assetAccountEditButtonTag(overpaidCardId)))
        composeRule.onNodeWithTag(ASSETS_LIST_TAG).performTouchInput { swipeUp() }
        composeRule.onNodeWithTag(assetAccountEditButtonTag(overpaidCardId)).performClick()
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_READONLY_BALANCE_LABEL_TAG)
            .performScrollTo()
            .assertTextEquals("当前余额")
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_READONLY_BALANCE_TAG)
            .performScrollTo()
            .assertTextEquals("****")
        composeRule.onNodeWithTag(ACCOUNT_EDITOR_CANCEL_BUTTON_TAG).performClick()

        composeRule.onNodeWithTag(ASSETS_LIST_TAG)
            .performScrollToNode(hasTestTag(ASSETS_NET_WORTH_CARD_TAG))
        composeRule.onNodeWithTag(ASSETS_NET_WORTH_VALUE_TAG).assertTextEquals("****")
        composeRule.onNodeWithTag(ASSETS_TOTAL_ASSETS_VALUE_TAG).assertTextEquals("****")
        composeRule.onNodeWithTag(ASSETS_TOTAL_LIABILITIES_VALUE_TAG).assertTextEquals("****")

        composeRule.onNodeWithTag(ASSETS_LIST_TAG)
            .performScrollToNode(hasTestTag(assetAccountCalibrateButtonTag(bankId)))
        composeRule.onNodeWithTag(assetAccountCalibrateButtonTag(bankId)).performClick()
        composeRule.onNodeWithTag(BALANCE_CALIBRATION_DIALOG_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(BALANCE_CALIBRATION_CURRENT_BALANCE_TAG).assertTextEquals("****")
        assertTrue(composeRule.onAllNodesWithText("8,888.80", substring = true).fetchSemanticsNodes().isEmpty())

        composeRule.onNodeWithTag(BALANCE_CALIBRATION_TARGET_INPUT_TAG).performScrollTo().performTextInput("9000")
        composeRule.onNodeWithTag(BALANCE_CALIBRATION_DELTA_PREVIEW_TAG)
            .performScrollTo()
            .assertTextEquals("****")
        assertTrue(composeRule.onAllNodesWithText("111.20", substring = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun archivedZeroReferenceAccountCanBePermanentlyDeletedAfterConfirmation() {
        val accountId = runBlocking {
            val id = repository.createAccount(
                AccountCreateDraft(
                    name = "误建测试卡",
                    type = AccountType.CASH,
                    initialBalance = Money.ZERO,
                ),
            )
            repository.archiveAccount(id)
            id
        }

        mountAssetsRoute()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(EMPTY_STATE_VIEW_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(ASSETS_LIST_TAG)
            .performScrollToNode(hasTestTag(ASSETS_ARCHIVED_TOGGLE_TAG))
        composeRule.onNodeWithTag(ASSETS_ARCHIVED_TOGGLE_TAG).performClick()

        composeRule.onNodeWithTag(ASSETS_LIST_TAG)
            .performScrollToNode(hasTestTag(assetAccountDeleteButtonTag(accountId)))
        composeRule.onNodeWithTag(ASSETS_LIST_TAG).performTouchInput { swipeUp() }
        composeRule.onNodeWithTag(assetAccountDeleteButtonTag(accountId)).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(CONFIRM_ACTION_DIALOG_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("永久删除账户「误建测试卡」？").assertIsDisplayed()

        // Cancel preserves the archived account.
        composeRule.onNodeWithTag(CONFIRM_ACTION_DISMISS_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(CONFIRM_ACTION_DIALOG_TAG).fetchSemanticsNodes().isEmpty()
        }
        assertTrue(runBlocking { database.accountDao().getById(accountId) != null })

        // Confirm permanently removes the archived account.
        composeRule.onNodeWithTag(assetAccountDeleteButtonTag(accountId)).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(CONFIRM_ACTION_DIALOG_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(CONFIRM_ACTION_CONFIRM_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(assetAccountCardTag(accountId)).fetchSemanticsNodes().isEmpty()
        }
        assertEquals(null, runBlocking { database.accountDao().getById(accountId) })
    }

    @Test
    fun archivedReferencedAccountBlocksPermanentDeleteAndPreservesAccount() {
        val accountId = runBlocking {
            val id = repository.createAccount(
                AccountCreateDraft(
                    name = "老工资卡",
                    type = AccountType.BANK_CARD,
                    initialBalance = Money.ofCents(50_000L),
                ),
            )
            database.transactionDao().insert(
                TransactionEntity(
                    type = TransactionType.EXPENSE,
                    amountCents = 3_000L,
                    occurredAtEpochMillis = 1_700_000_000_000L,
                    localDateEpochDay = 19_675L,
                    accountId = id,
                ),
            )
            repository.archiveAccount(id)
            id
        }

        mountAssetsRoute()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(EMPTY_STATE_VIEW_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(ASSETS_LIST_TAG)
            .performScrollToNode(hasTestTag(ASSETS_ARCHIVED_TOGGLE_TAG))
        composeRule.onNodeWithTag(ASSETS_ARCHIVED_TOGGLE_TAG).performClick()

        composeRule.onNodeWithTag(ASSETS_LIST_TAG)
            .performScrollToNode(hasTestTag(assetAccountDeleteButtonTag(accountId)))
        composeRule.onNodeWithTag(ASSETS_LIST_TAG).performTouchInput { swipeUp() }
        composeRule.onNodeWithTag(assetAccountDeleteButtonTag(accountId)).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("无法永久删除", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(composeRule.onAllNodesWithTag(CONFIRM_ACTION_DIALOG_TAG).fetchSemanticsNodes().isEmpty())
        assertTrue(runBlocking { database.accountDao().getById(accountId) != null })
    }
}

package com.nullcost.feature.assets

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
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
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.Money
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.PRIVACY_EYE_TOGGLE_TAG
import com.nullcost.core.ui.ProvidePrivacyMask
import com.nullcost.core.ui.components.CONFIRM_ACTION_CONFIRM_TAG
import com.nullcost.core.ui.components.CONFIRM_ACTION_DIALOG_TAG
import com.nullcost.core.ui.components.CONFIRM_ACTION_DISMISS_TAG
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
class SavingsPlanScreenUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var database: NullCostDatabase
    private lateinit var assetsRepository: AssetsRepository
    private lateinit var savingsPlanRepository: SavingsPlanRepository
    private val fixedToday: LocalDate = LocalDate.of(2026, 6, 15)

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        assetsRepository = AssetsRepository(
            database = database,
            clock = { 1_781_481_600_000L },
        )
        savingsPlanRepository = SavingsPlanRepository(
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
                        savingsPlanRepository = savingsPlanRepository,
                        todayEpochDayProvider = { fixedToday.toEpochDay() },
                    )
                }
            }
        }
    }

    @Test
    fun switchesTabsCreatesMultiplePlansAndDisplaysLiveProgressAndMonthlyGap() {
        val bankId = runBlocking {
            assetsRepository.createAccount(
                AccountCreateDraft(
                    name = "招商储蓄卡",
                    type = AccountType.BANK_CARD,
                    initialBalance = Money.ofYuan(12_000L),
                ),
            )
        }
        val alipayId = runBlocking {
            assetsRepository.createAccount(
                AccountCreateDraft(
                    name = "支付宝余额",
                    type = AccountType.ALIPAY,
                    initialBalance = Money.ofYuan(3_000L),
                ),
            )
        }

        mountAssetsRoute()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(ASSETS_ADD_FAB_TAG).fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag(ASSETS_TAB_SAVINGS_PLANS_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(SAVINGS_PLAN_ADD_FAB_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(EMPTY_STATE_VIEW_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("暂无存款计划").assertIsDisplayed()

        composeRule.onNodeWithTag(SAVINGS_PLAN_ADD_FAB_TAG).performClick()
        composeRule.onNodeWithTag(SAVINGS_PLAN_EDITOR_DIALOG_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(SAVINGS_PLAN_EDITOR_NAME_INPUT_TAG).performScrollTo().performTextInput("买房首付")
        composeRule.onNodeWithTag(SAVINGS_PLAN_EDITOR_TARGET_INPUT_TAG).performScrollTo().performTextInput("27000")
        composeRule.onNodeWithTag(SAVINGS_PLAN_EDITOR_PRESET_6M_TAG).performScrollTo().performClick()
        composeRule.onNodeWithTag(savingsPlanEditorAccountRowTag(bankId)).performScrollTo().performClick()
        composeRule.onNodeWithTag(savingsPlanEditorAccountRowTag(alipayId)).performScrollTo().performClick()
        composeRule.onNodeWithTag(SAVINGS_PLAN_EDITOR_SAVE_BUTTON_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(SAVINGS_PLAN_OVERVIEW_BANNER_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        val createdPlan = runBlocking { savingsPlanRepository.observeActivePlans().first().single() }
        composeRule.onNodeWithTag(ASSETS_LIST_TAG)
            .performScrollToNode(hasTestTag(savingsPlanCardTag(createdPlan.id)))
        composeRule.onNodeWithTag(savingsPlanStatusBadgeTag(createdPlan.id)).assertTextEquals("进行中")
        composeRule.onNodeWithTag(savingsPlanAmountsTag(createdPlan.id))
            .assertTextEquals("已存 ¥15,000.00 / 目标 ¥27,000.00")
        composeRule.onNodeWithTag(savingsPlanProgressPercentTag(createdPlan.id)).assertTextEquals("55.5%")
        composeRule.onNodeWithTag(savingsPlanRemainingTag(createdPlan.id)).assertTextEquals("还差 ¥12,000.00")
        composeRule.onNodeWithTag(savingsPlanGapTag(createdPlan.id))
            .assertTextContains("剩余 6 个月 · 月均需存 ¥2,000.00/月", substring = true)
    }

    @Test
    fun displaysCompletedAndOverdueBadgesAndHonorsPrivacyEyeInCardsAndEditor() {
        val bankId = runBlocking {
            assetsRepository.createAccount(
                AccountCreateDraft(name = "主力卡", type = AccountType.BANK_CARD, initialBalance = Money.ofYuan(10_000L)),
            )
        }
        val completedId = runBlocking {
            savingsPlanRepository.createPlan(
                SavingsPlanCreateDraft(
                    name = "应急储备",
                    targetAmount = Money.ofYuan(8_000L),
                    targetDateEpochDay = fixedToday.minusDays(2).toEpochDay(),
                    linkedAccountIds = listOf(bankId),
                ),
            )
        }
        val overdueId = runBlocking {
            savingsPlanRepository.createPlan(
                SavingsPlanCreateDraft(
                    name = "购车计划",
                    targetAmount = Money.ofYuan(25_000L),
                    targetDateEpochDay = fixedToday.minusDays(7).toEpochDay(),
                    linkedAccountIds = listOf(bankId),
                ),
            )
        }

        mountAssetsRoute()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(ASSETS_TAB_SAVINGS_PLANS_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(ASSETS_TAB_SAVINGS_PLANS_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(SAVINGS_PLAN_OVERVIEW_BANNER_TAG).fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag(ASSETS_LIST_TAG)
            .performScrollToNode(hasTestTag(savingsPlanCardTag(completedId)))
        composeRule.onNodeWithTag(savingsPlanStatusBadgeTag(completedId)).assertTextEquals("已完成")
        composeRule.onNodeWithTag(savingsPlanProgressPercentTag(completedId)).assertTextEquals("100%")
        composeRule.onNodeWithTag(savingsPlanRemainingTag(completedId)).assertTextEquals("已达成目标")

        composeRule.onNodeWithTag(ASSETS_LIST_TAG)
            .performScrollToNode(hasTestTag(savingsPlanCardTag(overdueId)))
        composeRule.onNodeWithTag(savingsPlanStatusBadgeTag(overdueId)).assertTextEquals("已逾期 7 天")
        composeRule.onNodeWithTag(savingsPlanGapTag(overdueId))
            .assertTextContains("需一次性补足 ¥15,000.00", substring = true)

        // Toggle privacy eye ON -> card monetary values mask to ****
        composeRule.onNodeWithTag(PRIVACY_EYE_TOGGLE_TAG).performClick()
        composeRule.onNodeWithTag(savingsPlanAmountsTag(overdueId)).assertTextEquals("已存 **** / 目标 ****")
        composeRule.onNodeWithTag(savingsPlanRemainingTag(overdueId)).assertTextEquals("还差 ****")
        composeRule.onNodeWithTag(savingsPlanGapTag(overdueId))
            .assertTextContains("需一次性补足 ****", substring = true)

        // Open edit dialog while privacy eye is ON -> target amount masked, no plaintext digits exposed
        composeRule.onNodeWithTag(ASSETS_LIST_TAG)
            .performScrollToNode(hasTestTag(savingsPlanCardTag(overdueId)))
        composeRule.onNodeWithTag(savingsPlanEditButtonTag(overdueId)).performClick()
        composeRule.onNodeWithTag(SAVINGS_PLAN_EDITOR_DIALOG_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(SAVINGS_PLAN_EDITOR_TARGET_MASKED_TAG).assertIsDisplayed()
        assertTrue(
            composeRule.onAllNodesWithTag(SAVINGS_PLAN_EDITOR_TARGET_INPUT_TAG).fetchSemanticsNodes().isEmpty(),
        )
        assertTrue(composeRule.onAllNodesWithText("25000.00", substring = true).fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithTag(savingsPlanEditorAccountBalanceTag(bankId), useUnmergedTree = true)
            .performScrollTo()
            .assertTextEquals("****")

        // Saving edited name under privacy mode preserves original targetAmount intact
        composeRule.onNodeWithTag(SAVINGS_PLAN_EDITOR_NAME_INPUT_TAG).performScrollTo().performTextClearance()
        composeRule.onNodeWithTag(SAVINGS_PLAN_EDITOR_NAME_INPUT_TAG).performTextInput("新能源购车")
        composeRule.onNodeWithTag(SAVINGS_PLAN_EDITOR_SAVE_BUTTON_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(SAVINGS_PLAN_EDITOR_DIALOG_TAG).fetchSemanticsNodes().isEmpty()
        }
        val persisted = runBlocking { savingsPlanRepository.getPlanById(overdueId)!! }
        assertEquals("新能源购车", persisted.name)
        assertEquals(Money.ofYuan(25_000L), persisted.targetAmount)
    }

    @Test
    fun confirmsArchiveAndRestoresSavingsPlanFromCollapsibleSection() {
        val planId = runBlocking {
            savingsPlanRepository.createPlan(
                SavingsPlanCreateDraft(
                    name = "旅行计划",
                    targetAmount = Money.ofYuan(6_000L),
                    targetDateEpochDay = fixedToday.plusMonths(3).toEpochDay(),
                ),
            )
        }

        mountAssetsRoute()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(ASSETS_TAB_SAVINGS_PLANS_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(ASSETS_TAB_SAVINGS_PLANS_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(SAVINGS_PLAN_OVERVIEW_BANNER_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(ASSETS_LIST_TAG)
            .performScrollToNode(hasTestTag(savingsPlanCardTag(planId)))

        // Cancel archive keeps plan active
        composeRule.onNodeWithTag(ASSETS_LIST_TAG).performTouchInput { swipeUp() }
        composeRule.onNodeWithTag(savingsPlanArchiveButtonTag(planId)).performClick()
        composeRule.onNodeWithTag(CONFIRM_ACTION_DIALOG_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(CONFIRM_ACTION_DISMISS_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(CONFIRM_ACTION_DIALOG_TAG).fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag(savingsPlanCardTag(planId)).assertIsDisplayed()

        // Confirm archive moves plan to collapsible archived section
        composeRule.onNodeWithTag(savingsPlanArchiveButtonTag(planId)).performClick()
        composeRule.onNodeWithTag(CONFIRM_ACTION_CONFIRM_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(EMPTY_STATE_VIEW_TAG).fetchSemanticsNodes().isNotEmpty()
        }

        // Wait for transient archive snackbar to dismiss before interacting with bottom list items.
        composeRule.mainClock.advanceTimeBy(5_000L)
        composeRule.waitForIdle()

        // Expand and restore
        composeRule.onNodeWithTag(ASSETS_LIST_TAG)
            .performScrollToNode(hasTestTag(SAVINGS_PLAN_ARCHIVED_TOGGLE_TAG))
        composeRule.onNodeWithTag(ASSETS_LIST_TAG).performTouchInput { swipeUp() }
        composeRule.onNodeWithText("已归档计划 (1)").assertIsDisplayed()
        composeRule.onNodeWithTag(SAVINGS_PLAN_ARCHIVED_TOGGLE_TAG).performClick()
        composeRule.onNodeWithTag(ASSETS_LIST_TAG)
            .performScrollToNode(hasTestTag(savingsPlanRestoreButtonTag(planId)))
        composeRule.onNodeWithTag(ASSETS_LIST_TAG).performTouchInput { swipeUp() }
        composeRule.onNodeWithTag(savingsPlanRestoreButtonTag(planId)).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(SAVINGS_PLAN_OVERVIEW_BANNER_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(ASSETS_LIST_TAG)
            .performScrollToNode(hasTestTag(savingsPlanCardTag(planId)))
        composeRule.onNodeWithTag(savingsPlanStatusBadgeTag(planId)).assertTextEquals("进行中")
    }

    @Test
    fun datePickerModalSelectsAndClearsDateAndCardsRenderDueTodayAndNegativeSaved() {
        val creditId = runBlocking {
            assetsRepository.createAccount(
                AccountCreateDraft(
                    name = "招行信用卡",
                    type = AccountType.CREDIT_CARD,
                    initialBalance = Money.ofYuan(1_000L),
                ),
            )
        }
        val dueTodayId = runBlocking {
            savingsPlanRepository.createPlan(
                SavingsPlanCreateDraft(
                    name = "今日清欠储蓄",
                    targetAmount = Money.ofYuan(2_000L),
                    targetDateEpochDay = fixedToday.toEpochDay(),
                    linkedAccountIds = listOf(creditId),
                ),
            )
        }

        mountAssetsRoute()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(ASSETS_TAB_SAVINGS_PLANS_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(ASSETS_TAB_SAVINGS_PLANS_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(SAVINGS_PLAN_OVERVIEW_BANNER_TAG).fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag(ASSETS_LIST_TAG)
            .performScrollToNode(hasTestTag(savingsPlanCardTag(dueTodayId)))
        composeRule.onNodeWithTag(savingsPlanStatusBadgeTag(dueTodayId)).assertTextEquals("今日到期")
        composeRule.onNodeWithTag(savingsPlanAmountsTag(dueTodayId))
            .assertTextEquals("已存 -¥1,000.00 / 目标 ¥2,000.00")
        composeRule.onNodeWithTag(savingsPlanProgressPercentTag(dueTodayId)).assertTextEquals("0%")
        composeRule.onNodeWithTag(savingsPlanRemainingTag(dueTodayId)).assertTextEquals("还差 ¥3,000.00")

        // Verify DatePickerModal select & clear date button inside editor
        composeRule.onNodeWithTag(SAVINGS_PLAN_ADD_FAB_TAG).performClick()
        composeRule.onNodeWithTag(SAVINGS_PLAN_EDITOR_DATE_DISPLAY_TAG).performScrollTo()
            .assertTextEquals("未设置目标日期")
        composeRule.onNodeWithTag(SAVINGS_PLAN_EDITOR_PICK_DATE_BUTTON_TAG).performScrollTo().performClick()
        composeRule.onNodeWithTag(SAVINGS_PLAN_DATE_PICKER_DIALOG_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(SAVINGS_PLAN_DATE_PICKER_CONFIRM_TAG).performClick()
        composeRule.onNodeWithTag(SAVINGS_PLAN_EDITOR_DATE_DISPLAY_TAG).performScrollTo()
            .assertTextEquals("2026-06-15")
        composeRule.onNodeWithTag(SAVINGS_PLAN_EDITOR_CLEAR_DATE_BUTTON_TAG).performScrollTo().performClick()
        composeRule.onNodeWithTag(SAVINGS_PLAN_EDITOR_DATE_DISPLAY_TAG).performScrollTo()
            .assertTextEquals("未设置目标日期")
        composeRule.onNodeWithTag(SAVINGS_PLAN_EDITOR_CANCEL_BUTTON_TAG).performClick()
    }

    @Test
    fun editDialogKeepsArchivedLinkedAccountVisibleOnUncheckAndPreservesOnRecheck() {
        val archivedAccId = runBlocking {
            assetsRepository.createAccount(
                AccountCreateDraft(
                    name = "已归档旧卡",
                    type = AccountType.BANK_CARD,
                    initialBalance = Money.ofYuan(4_000L),
                ),
            )
        }
        val planId = runBlocking {
            savingsPlanRepository.createPlan(
                SavingsPlanCreateDraft(
                    name = "历史储备",
                    targetAmount = Money.ofYuan(10_000L),
                    linkedAccountIds = listOf(archivedAccId),
                ),
            )
        }
        runBlocking { assetsRepository.archiveAccount(archivedAccId) }

        mountAssetsRoute()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(ASSETS_TAB_SAVINGS_PLANS_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(ASSETS_TAB_SAVINGS_PLANS_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(SAVINGS_PLAN_OVERVIEW_BANNER_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(ASSETS_LIST_TAG)
            .performScrollToNode(hasTestTag(savingsPlanCardTag(planId)))
        composeRule.onNodeWithTag(ASSETS_LIST_TAG).performTouchInput { swipeUp() }
        composeRule.onNodeWithTag(savingsPlanEditButtonTag(planId)).performClick()

        val rowTag = savingsPlanEditorAccountRowTag(archivedAccId)
        composeRule.onNodeWithTag(rowTag).performScrollTo().assertIsDisplayed()
        // Uncheck archived account: row stays visible in editor instead of disappearing
        composeRule.onNodeWithTag(rowTag).performClick()
        composeRule.onNodeWithTag(rowTag).assertIsDisplayed()
        // Re-check and save: link is preserved
        composeRule.onNodeWithTag(rowTag).performClick()
        composeRule.onNodeWithTag(SAVINGS_PLAN_EDITOR_SAVE_BUTTON_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(SAVINGS_PLAN_EDITOR_DIALOG_TAG).fetchSemanticsNodes().isEmpty()
        }
        val persistedLinkedIds = runBlocking { savingsPlanRepository.getPlanById(planId)!!.linkedAccountIds }
        assertEquals(listOf(archivedAccId), persistedLinkedIds)
    }

    @Test
    fun snackbarEffectsSerializesRapidMessagesAndMasksQueuedMonetarySnackbarOnPrivacyToggle() {
        var accountMsg by mutableStateOf<String?>(null)
        var accountId by mutableLongStateOf(0L)
        var planMsg by mutableStateOf<String?>(null)
        var planId by mutableLongStateOf(0L)
        var hideAmounts by mutableStateOf(false)

        composeRule.setContent {
            NullCostTheme(hideAmounts = hideAmounts) {
                val snackbarHostState = remember { SnackbarHostState() }
                AssetsSnackbarEffects(
                    snackbarHostState = snackbarHostState,
                    accountStatusMessage = accountMsg,
                    accountStatusMessageId = accountId,
                    onClearAccountStatus = { id -> if (accountId == id) accountMsg = null },
                    savingsPlanStatusMessage = planMsg,
                    savingsPlanStatusMessageId = planId,
                    onClearSavingsPlanStatus = { id -> if (planId == id) planMsg = null },
                )
                SnackbarHost(hostState = snackbarHostState)
            }
        }

        // Emit rapid consecutive account + plan status messages -> newer message is not clobbered
        composeRule.runOnIdle {
            accountId = 1L
            accountMsg = "已新增账户「招行」"
        }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("已新增账户「招行」").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.runOnIdle {
            planId = 1L
            planMsg = "已新建存款计划「旅行」"
        }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("已新建存款计划「旅行」").fetchSemanticsNodes().isNotEmpty()
        }

        // Toggle privacy eye ON while enqueuing a monetary calibration snackbar -> masked to ****
        composeRule.runOnIdle {
            hideAmounts = true
            accountId = 2L
            accountMsg = "已校准「招行」余额（差额 +¥500.00）"
        }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("已校准「招行」余额（差额 ****）").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(composeRule.onAllNodesWithText("500.00", substring = true).fetchSemanticsNodes().isEmpty())
    }
}

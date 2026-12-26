package com.nullcost.app

import android.content.Context
import android.os.Looper
import android.view.WindowManager
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import com.nullcost.core.ui.LocalSuppressNextPrivacyRelock
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.PRIVACY_EYE_TOGGLE_TAG
import com.nullcost.core.ui.ProvidePrivacyMask
import com.nullcost.core.ui.rememberPrivacyMaskController
import com.nullcost.feature.assets.ASSETS_SCREEN_TAG
import com.nullcost.feature.assets.AccountCreateDraft
import com.nullcost.feature.ledger.LEDGER_HOME_SCREEN_TAG
import com.nullcost.feature.ledger.QuickTransactionDraft
import com.nullcost.feature.settings.InMemoryPrivacyLockStore
import com.nullcost.feature.settings.PRIVACY_LOCK_ERROR_TAG
import com.nullcost.feature.settings.PRIVACY_LOCK_OVERLAY_TAG
import com.nullcost.feature.settings.PinHashEngine
import com.nullcost.feature.settings.PrivacyLockController
import com.nullcost.feature.settings.PrivacyLockOverlay
import com.nullcost.feature.settings.SETTINGS_HUB_TAG
import com.nullcost.feature.settings.pinDigitKeyTag
import com.nullcost.feature.stats.STATS_SCREEN_TAG
import java.time.YearMonth
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class NullCostAppShellTest {
    private val composeRule = createComposeRule()

    private lateinit var database: NullCostDatabase
    private lateinit var container: AppContainer
    private lateinit var lockController: PrivacyLockController

    private val databaseCleanupRule = object : ExternalResource() {
        override fun after() {
            shadowOf(Looper.getMainLooper()).idle()
            if (::database.isInitialized) {
                val latch = CountDownLatch(1)
                database.transactionExecutor.execute { latch.countDown() }
                latch.await(1L, TimeUnit.SECONDS)
                database.close()
            }
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @get:Rule
    val ruleChain: RuleChain = RuleChain.outerRule(databaseCleanupRule).around(composeRule)

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        val lockStore = InMemoryPrivacyLockStore()
        container = AppContainer(
            appContext = context,
            databaseOverride = database,
            privacyLockStoreOverride = lockStore,
        )
        lockController = PrivacyLockController(
            store = lockStore,
            pinHashEngine = PinHashEngine(iterations = PinHashEngine.MIN_ITERATIONS),
            cryptoDispatcher = Dispatchers.Unconfined,
        )
    }

    @Test
    fun bottomNavigationNavigatesAcrossAllFourDestinationsCleanly() {
        mountAppShellWithLockGate()

        composeRule.waitForIdle()
        composeRule.onNodeWithTag(LEDGER_HOME_SCREEN_TAG).assertIsDisplayed()
        composeRule.waitUntil(timeoutMillis = UI_WAIT_TIMEOUT_MS) {
            runBlocking { database.categoryDao().count() > 0 }
        }

        composeRule.onNode(bottomNavItemMatcher("统计")).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(STATS_SCREEN_TAG).assertIsDisplayed()

        composeRule.onNode(bottomNavItemMatcher("资产")).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ASSETS_SCREEN_TAG).assertIsDisplayed()

        composeRule.onNode(bottomNavItemMatcher("设置")).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(SETTINGS_HUB_TAG).assertIsDisplayed()

        composeRule.onNode(bottomNavItemMatcher("记账")).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(LEDGER_HOME_SCREEN_TAG).assertIsDisplayed()
        composeRule.waitUntil(timeoutMillis = UI_WAIT_TIMEOUT_MS) {
            runBlocking { database.categoryDao().count() > 0 }
        }
    }

    @Test
    fun globalPrivacyEyeToggleMasksAmountsAndPersistsAcrossTabs() {
        runBlocking {
            container.categoryTagRepository.ensureDefaultCategoriesSeeded()
            val expenseCat = container.ledgerRepository.observeActiveCategories(CategoryType.EXPENSE).first().first()
            val bankId = container.assetsRepository.createAccount(
                AccountCreateDraft("测试储蓄卡", AccountType.BANK_CARD, Money.ofYuan(5_000L)),
            )
            // Anchor on mid-month of the active YearMonth to avoid month-boundary midnight races
            val txDate = YearMonth.now().atDay(15)
            container.ledgerRepository.recordTransaction(
                QuickTransactionDraft(
                    type = TransactionType.EXPENSE,
                    amount = Money.ofYuan(88L),
                    occurredAtEpochMillis = txDate.atTime(10, 0)
                        .atZone(ZoneId.systemDefault())
                        .toInstant()
                        .toEpochMilli(),
                    localDateEpochDay = txDate.toEpochDay(),
                    categoryId = expenseCat.id,
                    accountId = bankId,
                    note = "隐私眼测试",
                ),
            )
        }

        mountAppShellWithLockGate()

        // Confirm unmasked amount renders on Ledger before toggling privacy eye
        composeRule.waitUntil(timeoutMillis = UI_WAIT_TIMEOUT_MS) {
            composeRule.onAllNodesWithText("88.00", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(PRIVACY_EYE_TOGGLE_TAG)
            .assertIsDisplayed()
            .assertStateDescription("金额已显示")

        // Toggle ON -> unmasked amount disappears and **** appears on Ledger
        composeRule.onNodeWithTag(PRIVACY_EYE_TOGGLE_TAG).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(PRIVACY_EYE_TOGGLE_TAG).assertStateDescription("金额已隐藏")
        assertEquals(0, composeRule.onAllNodesWithText("88.00", substring = true).fetchSemanticsNodes().size)
        assertTrue(composeRule.onAllNodesWithText("****", substring = true).fetchSemanticsNodes().isNotEmpty())

        // Switch to Assets tab -> masked state persists and hides ¥4,912.00 balance
        composeRule.onNode(bottomNavItemMatcher("资产")).performClick()
        composeRule.waitUntil(timeoutMillis = UI_WAIT_TIMEOUT_MS) {
            composeRule.onAllNodesWithTag(ASSETS_SCREEN_TAG).fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithText("****", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(PRIVACY_EYE_TOGGLE_TAG).assertStateDescription("金额已隐藏")
        assertEquals(0, composeRule.onAllNodesWithText("4,912.00", substring = true).fetchSemanticsNodes().size)

        // Toggle OFF on Assets tab -> unmasked balance (5000 - 88 = 4,912.00) reappears
        composeRule.onNodeWithTag(PRIVACY_EYE_TOGGLE_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = UI_WAIT_TIMEOUT_MS) {
            composeRule.onAllNodesWithText("4,912.00", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(PRIVACY_EYE_TOGGLE_TAG).assertStateDescription("金额已显示")
    }

    @Test
    fun privacyLockGateRendersOverlayHidesShellAndUnlocksWithValidPin() {
        runBlocking {
            assertTrue(lockController.enableLock("135790", "135790").succeeded)
        }
        assertTrue(lockController.lockNow())

        mountAppShellWithLockGate()

        composeRule.onNodeWithTag(PRIVACY_LOCK_OVERLAY_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("nullCost 已锁定").assertIsDisplayed()

        // Bottom navigation and financial ledger shell MUST NOT be composed while locked
        assertEquals(0, composeRule.onAllNodesWithTag(LEDGER_HOME_SCREEN_TAG).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("记账").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("统计").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("资产").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("设置").fetchSemanticsNodes().size)

        // Wrong PIN is rejected while staying locked
        enterPinDigits("000000")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(PRIVACY_LOCK_ERROR_TAG).assertIsDisplayed()
        assertTrue(lockController.state.value.isLocked)

        // Valid PIN unlocks the overlay and composes the normal app shell
        enterPinDigits("135790")
        composeRule.waitForIdle()
        assertFalse(lockController.state.value.isLocked)
        assertEquals(0, composeRule.onAllNodesWithTag(PRIVACY_LOCK_OVERLAY_TAG).fetchSemanticsNodes().size)
        composeRule.onNodeWithTag(LEDGER_HOME_SCREEN_TAG).assertIsDisplayed()
        composeRule.waitUntil(timeoutMillis = UI_WAIT_TIMEOUT_MS) {
            runBlocking { database.categoryDao().count() > 0 }
        }
        composeRule.onNode(bottomNavItemMatcher("统计")).assertIsDisplayed()
    }

    @Test
    fun mainActivityColdStartLockedSetsFlagSecureAndClearsOnUnlock() {
        val app = ApplicationProvider.getApplicationContext<NullCostApplication>()
        val appLock = app.container.privacyLockController
        runBlocking { assertTrue(appLock.enableLock("135790", "135790").succeeded) }
        assertTrue(appLock.lockNow())

        val activityController = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = activityController.get()
            assertTrue(appLock.state.value.isLocked)
            assertEquals(
                WindowManager.LayoutParams.FLAG_SECURE,
                activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE,
            )

            runBlocking { assertTrue(appLock.unlockWithPin("135790").succeeded) }
            composeRule.waitUntil(timeoutMillis = UI_WAIT_TIMEOUT_MS) {
                shadowOf(Looper.getMainLooper()).idle()
                (activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) == 0
            }
            assertFalse(appLock.state.value.isLocked)
            assertEquals(0, activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE)
        } finally {
            runBlocking {
                if (appLock.state.value.isLockEnabled) {
                    appLock.disableLock("135790")
                }
            }
            appLock.setFlagSecureEnabled(false)
            activityController.pause().stop().destroy()
            shadowOf(Looper.getMainLooper()).idle()
            app.container.database.close()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun mountAppShellWithLockGate() {
        composeRule.setContent {
            NullCostTheme {
                val navController = rememberNavController()
                val privacyController = rememberPrivacyMaskController()
                val lockState by lockController.state.collectAsState()

                if (lockState.isLocked) {
                    PrivacyLockOverlay(
                        controller = lockController,
                        autoPromptBiometric = false,
                    )
                } else {
                    CompositionLocalProvider(
                        LocalSuppressNextPrivacyRelock provides {
                            lockController.suppressNextRelock()
                        },
                    ) {
                        ProvidePrivacyMask(controller = privacyController) {
                            NullCostAppShell(
                                navController = navController,
                                ledgerRepository = container.ledgerRepository,
                                receiptOcrRecognizer = container.receiptOcrRecognizer,
                                receiptScreenshotArchiver = container.receiptScreenshotArchiver,
                                statsRepository = container.statsRepository,
                                safArtifactExporter = container.safArtifactExporter,
                                assetsRepository = container.assetsRepository,
                                savingsPlanRepository = container.savingsPlanRepository,
                                loanRepository = container.loanRepository,
                                categoryTagRepository = container.categoryTagRepository,
                                billImportRepository = container.billImportRepository,
                                migrationBackupRepository = container.migrationBackupRepository,
                                privacyLockController = lockController,
                            )
                        }
                    }
                }
            }
        }
    }

    private fun enterPinDigits(pin: String) {
        for (ch in pin) {
            composeRule.onNodeWithTag(pinDigitKeyTag(ch.digitToInt())).performClick()
        }
    }

    private fun bottomNavItemMatcher(label: String): SemanticsMatcher =
        hasText(label) and hasClickAction()

    private fun SemanticsNodeInteraction.assertStateDescription(expected: String) {
        val actual = fetchSemanticsNode().config[SemanticsProperties.StateDescription]
        assertEquals(expected, actual)
    }

    private companion object {
        const val UI_WAIT_TIMEOUT_MS: Long = 10_000L
    }
}

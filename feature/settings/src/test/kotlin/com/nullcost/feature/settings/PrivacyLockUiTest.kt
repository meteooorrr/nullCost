package com.nullcost.feature.settings

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.ui.NullCostTheme
import kotlinx.coroutines.Dispatchers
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
class PrivacyLockUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val fastEngine = PinHashEngine(iterations = PinHashEngine.MIN_ITERATIONS)
    private lateinit var database: NullCostDatabase
    private lateinit var categoryTagRepository: CategoryTagRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        categoryTagRepository = CategoryTagRepository(
            categoryDao = database.categoryDao(),
            tagDao = database.tagDao(),
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun lockOverlayHidesAllFinancialInfoHandlesWrongPinAndUnlocksWithCorrectPin() {
        val store = InMemoryPrivacyLockStore()
        val controller = PrivacyLockController(
            store = store,
            pinHashEngine = fastEngine,
            cryptoDispatcher = Dispatchers.Unconfined,
        )
        runBlocking { assertTrue(controller.enableLock("135790", "135790").succeeded) }
        assertTrue(controller.lockNow())

        composeRule.setContent {
            NullCostTheme {
                PrivacyLockOverlay(
                    controller = controller,
                    biometricGateway = FakeBiometricGateway(BiometricAvailability.NO_HARDWARE),
                    autoPromptBiometric = false,
                )
            }
        }

        composeRule.onNodeWithTag(PRIVACY_LOCK_OVERLAY_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("nullCost 已锁定").assertIsDisplayed()
        composeRule.onNodeWithText("输入 6 位 PIN 码解锁").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("¥", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("总资产", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("支出", substring = true).fetchSemanticsNodes().size)

        // Wrong PIN increments failed counter and displays remaining attempts.
        enterDigits("000000")
        composeRule.onNodeWithTag(PRIVACY_LOCK_ERROR_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("PIN 码错误，还可尝试 4 次").assertIsDisplayed()
        assertTrue(controller.state.value.isLocked)

        // Exercise backspace & clear before entering valid PIN.
        enterDigits("99")
        composeRule.onNodeWithTag(PRIVACY_LOCK_KEY_BACKSPACE).performClick()
        composeRule.onNodeWithTag(PRIVACY_LOCK_KEY_CLEAR).performClick()
        enterDigits("135790")

        composeRule.waitForIdle()
        assertFalse(controller.state.value.isLocked)
        assertEquals(0, controller.state.value.failedAttempts)
    }

    @Test
    fun lockOverlayDisplaysCooldownAfterFiveFailuresAndShowsBiometricOptionWhenAvailable() {
        val now = 500_000L
        val store = InMemoryPrivacyLockStore()
        val controller = PrivacyLockController(
            store = store,
            pinHashEngine = fastEngine,
            clock = { now },
            cryptoDispatcher = Dispatchers.Unconfined,
        )
        runBlocking { assertTrue(controller.enableLock("246810", "246810").succeeded) }
        assertTrue(controller.setBiometricEnabled(true, BiometricAvailability.AVAILABLE).succeeded)
        assertTrue(controller.lockNow(now))

        composeRule.setContent {
            NullCostTheme {
                PrivacyLockOverlay(
                    controller = controller,
                    biometricGateway = FakeBiometricGateway(BiometricAvailability.AVAILABLE),
                    autoPromptBiometric = false,
                )
            }
        }

        composeRule.onNodeWithTag(PRIVACY_LOCK_BIOMETRIC_BUTTON_TAG).assertIsDisplayed()

        repeat(5) {
            enterDigits("111111")
        }

        composeRule.onNodeWithTag(PRIVACY_LOCK_ERROR_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("30 秒", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag(PRIVACY_LOCK_KEY_1).assertIsNotEnabled()
    }

    @Test
    fun settingsFlowSupportsEnablingPinFlagSecureChangingPinAndDisablingLock() {
        val store = InMemoryPrivacyLockStore()
        val controller = PrivacyLockController(
            store = store,
            pinHashEngine = fastEngine,
            cryptoDispatcher = Dispatchers.Unconfined,
        )
        val biometricGateway = FakeBiometricGateway(BiometricAvailability.NONE_ENROLLED)
        val fakeLifecycleOwner = TestLifecycleOwner()

        composeRule.setContent {
            NullCostTheme {
                CompositionLocalProvider(LocalLifecycleOwner provides fakeLifecycleOwner) {
                    SettingsRoute(
                        repository = categoryTagRepository,
                        privacyLockController = controller,
                        biometricGateway = biometricGateway,
                    )
                }
            }
        }

        composeRule.onNodeWithTag(SETTINGS_HUB_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(SETTINGS_ENTRY_PRIVACY_LOCK_TAG).performClick()
        composeRule.onNodeWithTag(PRIVACY_LOCK_SETTINGS_SCREEN_TAG).assertIsDisplayed()

        // Toggle FLAG_SECURE independently while PIN lock is off.
        composeRule.onNodeWithTag(PRIVACY_LOCK_FLAG_SECURE_SWITCH_TAG).performClick()
        assertTrue(controller.state.value.flagSecureEnabled)
        assertFalse(controller.state.value.isLockEnabled)

        // Enable privacy lock via 6-digit PIN setup + confirmation dialog.
        composeRule.onNodeWithTag(PRIVACY_LOCK_ENABLE_SWITCH_TAG).performClick()
        composeRule.onNodeWithTag(PRIVACY_LOCK_PIN_DIALOG_TAG).assertIsDisplayed()
        enterDigits("246810")
        composeRule.onNodeWithText("再次输入以确认 PIN 码").assertIsDisplayed()
        enterDigits("246810")
        composeRule.waitForIdle()
        assertTrue(controller.state.value.isLockEnabled)

        // Biometric switch is disabled while NONE_ENROLLED, then refreshes on ON_RESUME.
        composeRule.onNodeWithTag(PRIVACY_LOCK_BIOMETRIC_SWITCH_TAG).assertIsNotEnabled()
        composeRule.onNodeWithText("设备尚未录入指纹或面部", substring = true).assertIsDisplayed()

        biometricGateway.availability = BiometricAvailability.AVAILABLE
        composeRule.runOnIdle {
            fakeLifecycleOwner.handleEvent(Lifecycle.Event.ON_RESUME)
        }
        composeRule.onNodeWithTag(PRIVACY_LOCK_BIOMETRIC_SWITCH_TAG).assertIsEnabled()

        // Change PIN: verify current once -> enter new -> confirm new.
        composeRule.onNodeWithTag(PRIVACY_LOCK_CHANGE_PIN_ROW_TAG).performClick()
        composeRule.onNodeWithTag(PRIVACY_LOCK_PIN_DIALOG_TAG).assertIsDisplayed()
        enterDigits("246810")
        composeRule.onNodeWithText("输入新 6 位数字 PIN 码").assertIsDisplayed()
        enterDigits("112233")
        composeRule.onNodeWithText("确认新 PIN 码").assertIsDisplayed()
        enterDigits("112233")
        composeRule.waitForIdle()
        runBlocking {
            assertTrue(controller.verifyCurrentPin("112233").succeeded)
            assertFalse(controller.verifyCurrentPin("246810").succeeded)
        }

        // Test lock button triggers immediate lock state.
        composeRule.onNodeWithTag(PRIVACY_LOCK_TEST_LOCK_BUTTON_TAG).performClick()
        assertTrue(controller.state.value.isLocked)
        runBlocking { assertTrue(controller.unlockWithPin("112233").succeeded) }

        // Disable lock requires verifying current PIN; FLAG_SECURE stays enabled.
        composeRule.onNodeWithTag(PRIVACY_LOCK_ENABLE_SWITCH_TAG).performClick()
        composeRule.onNodeWithTag(PRIVACY_LOCK_PIN_DIALOG_TAG).assertIsDisplayed()
        enterDigits("112233")
        composeRule.waitForIdle()
        assertFalse(controller.state.value.isLockEnabled)
        assertTrue(controller.state.value.flagSecureEnabled)

        // Return to Settings Hub.
        composeRule.onNodeWithTag(SETTINGS_BACK_BUTTON_TAG).performClick()
        composeRule.onNodeWithTag(SETTINGS_HUB_TAG).assertIsDisplayed()
    }

    private fun enterDigits(pin: String) {
        pin.forEach { ch ->
            composeRule.onNodeWithTag(pinDigitKeyTag(ch.digitToInt())).performClick()
        }
    }

    private class TestLifecycleOwner : LifecycleOwner {
        private val registry = LifecycleRegistry(this).apply {
            currentState = Lifecycle.State.STARTED
        }

        override val lifecycle: Lifecycle
            get() = registry

        fun handleEvent(event: Lifecycle.Event) {
            registry.handleLifecycleEvent(event)
        }
    }

    private class FakeBiometricGateway(
        var availability: BiometricAvailability,
    ) : BiometricAuthGateway {
        override fun checkAvailability(context: Context): BiometricAvailability = availability

        override fun authenticate(
            activity: FragmentActivity,
            onAuthenticated: () -> Unit,
            onFallbackToPin: () -> Unit,
            onError: (String) -> Unit,
        ) {
            if (availability.isAvailable) {
                onAuthenticated()
            } else {
                onError(availability.statusDescription())
            }
        }
    }
}

package com.nullcost.feature.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PrivacyLockControllerTest {
    private val fastEngine = PinHashEngine(iterations = PinHashEngine.MIN_ITERATIONS)

    @Test
    fun coldStartStartsUnlockedWhenDisabledAndLockedWhenEnabled() = runBlocking {
        val store = InMemoryPrivacyLockStore()
        val initialController = PrivacyLockController(
            store = store,
            pinHashEngine = fastEngine,
            clock = { 1_000L },
            cryptoDispatcher = Dispatchers.Unconfined,
        )
        assertFalse(initialController.state.value.isLockEnabled)
        assertFalse(initialController.state.value.isLocked)

        assertTrue(initialController.enableLock("123456", "123456").succeeded)
        assertTrue(initialController.state.value.isLockEnabled)
        assertFalse(initialController.state.value.isLocked)

        val relaunched = PrivacyLockController(
            store = store,
            pinHashEngine = fastEngine,
            clock = { 2_000L },
            cryptoDispatcher = Dispatchers.Unconfined,
        )
        assertTrue(relaunched.state.value.isLockEnabled)
        assertTrue(relaunched.state.value.hasPin)
        assertTrue(relaunched.state.value.isLocked)
        assertEquals(1L, relaunched.state.value.lockSessionId)
    }

    @Test
    fun backgroundAndForegroundRelocksAndSuppressionHonorsGraceWindow() = runBlocking {
        var now = 10_000L
        val store = InMemoryPrivacyLockStore()
        val controller = PrivacyLockController(
            store = store,
            pinHashEngine = fastEngine,
            clock = { now },
            cryptoDispatcher = Dispatchers.Unconfined,
            relockSuppressionWindowMillis = 120_000L,
        )
        assertTrue(controller.enableLock("246810", "246810").succeeded)
        assertFalse(controller.state.value.isLocked)

        // Simulates activity recreation / rotation where onStop skipped onAppBackgrounded.
        controller.onAppForegrounded(now)
        assertFalse(controller.state.value.isLocked)

        // Real backgrounding followed by foregrounding MUST lock and advance lockSessionId.
        controller.onAppBackgrounded(now)
        now += 5_000L
        controller.onAppForegrounded(now)
        assertTrue(controller.state.value.isLocked)
        val firstSessionId = controller.state.value.lockSessionId

        assertTrue(controller.unlockWithPin("246810", now).succeeded)
        assertFalse(controller.state.value.isLocked)

        // Returning from a system picker within the 120s grace window does not falsely relock.
        controller.suppressNextRelock(now)
        controller.onAppBackgrounded(now + 200L)
        now += 45_000L
        controller.onAppForegrounded(now)
        assertFalse(controller.state.value.isLocked)

        // Next real backgrounding without suppression still relocks.
        controller.onAppBackgrounded(now)
        now += 1_000L
        controller.onAppForegrounded(now)
        assertTrue(controller.state.value.isLocked)
        assertTrue(controller.state.value.lockSessionId > firstSessionId)
        assertTrue(controller.unlockWithPin("246810", now).succeeded)

        // Abandoning the system picker past the 120s grace window safely relocks on return.
        controller.suppressNextRelock(now)
        controller.onAppBackgrounded(now + 200L)
        now += 121_000L
        controller.onAppForegrounded(now)
        assertTrue(controller.state.value.isLocked)
        assertTrue(controller.unlockWithPin("246810", now).succeeded)

        // Wall-clock rollback during suppression also fails safe and relocks.
        controller.suppressNextRelock(now)
        controller.onAppBackgrounded(now)
        now -= 5_000L
        controller.onAppForegrounded(now)
        assertTrue(controller.state.value.isLocked)
    }

    @Test
    fun wrongPinAttemptsTriggerPersistedLockoutCooldownAndExpireCleanly() = runBlocking {
        var now = 100_000L
        val store = InMemoryPrivacyLockStore()
        val setup = PrivacyLockController(
            store = store,
            pinHashEngine = fastEngine,
            clock = { now },
            cryptoDispatcher = Dispatchers.Unconfined,
        )
        assertTrue(setup.enableLock("135790", "135790").succeeded)
        assertTrue(setup.lockNow(now))

        repeat(4) { index ->
            val result = setup.unlockWithPin("000000", now)
            assertFalse(result.succeeded)
            assertEquals(index + 1, setup.state.value.failedAttempts)
            assertEquals(0, setup.state.value.remainingLockoutSeconds)
            assertTrue(setup.state.value.isLocked)
        }

        val fifth = setup.unlockWithPin("000000", now)
        assertFalse(fifth.succeeded)
        assertEquals(5, setup.state.value.failedAttempts)
        assertEquals(30, setup.state.value.remainingLockoutSeconds)
        assertTrue(setup.state.value.isLockedOut)

        // Correct PIN is rejected while cooldown is active.
        now += 10_000L
        val blockedDuringCooldown = setup.unlockWithPin("135790", now)
        assertFalse(blockedDuringCooldown.succeeded)
        assertEquals(20, setup.state.value.remainingLockoutSeconds)

        // Killing and relaunching the app does not bypass active lockout.
        val relaunched = PrivacyLockController(
            store = store,
            pinHashEngine = fastEngine,
            clock = { now },
            cryptoDispatcher = Dispatchers.Unconfined,
        )
        assertTrue(relaunched.state.value.isLocked)
        assertEquals(20, relaunched.state.value.remainingLockoutSeconds)
        assertFalse(relaunched.unlockWithPin("135790", now).succeeded)

        // After 30 seconds pass, cooldown clears and valid PIN unlocks & resets attempts.
        now += 20_000L
        relaunched.refreshLockout(now)
        assertEquals(0, relaunched.state.value.remainingLockoutSeconds)
        assertEquals(0, relaunched.state.value.failedAttempts)
        assertTrue(relaunched.unlockWithPin("135790", now).succeeded)
        assertFalse(relaunched.state.value.isLocked)
    }

    @Test
    fun wallClockRollbackClampsPersistedLockoutAndPreventsOverflow() {
        val hashed = fastEngine.hashPin("135790")
        val now = 1_000_000L
        val store = InMemoryPrivacyLockStore(
            PrivacyLockConfig(
                lockEnabled = true,
                pinHashBase64 = hashed.hashBase64,
                pinSaltBase64 = hashed.saltBase64,
                pinIterations = hashed.iterations,
                failedAttempts = 5,
                lockoutUntilEpochMillis = Long.MAX_VALUE,
            ),
        )

        val controller = PrivacyLockController(
            store = store,
            pinHashEngine = fastEngine,
            clock = { now },
            cryptoDispatcher = Dispatchers.Unconfined,
            lockoutDurationMillis = 30_000L,
        )

        assertEquals(30, controller.state.value.remainingLockoutSeconds)
        assertEquals(now + 30_000L, store.readConfig().lockoutUntilEpochMillis)
    }

    @Test
    fun settingsPinVerificationAndDisableEnforceLockoutAndSingleVerificationSession() = runBlocking {
        var now = 200_000L
        val store = InMemoryPrivacyLockStore()
        val controller = PrivacyLockController(
            store = store,
            pinHashEngine = fastEngine,
            clock = { now },
            cryptoDispatcher = Dispatchers.Unconfined,
        )

        // FLAG_SECURE can be enabled independently before PIN lock is enabled.
        assertTrue(controller.setFlagSecureEnabled(true).succeeded)
        assertTrue(controller.state.value.flagSecureEnabled)
        assertFalse(controller.state.value.isLockEnabled)

        assertFalse(controller.enableLock("123456", "654321").succeeded)
        assertTrue(controller.enableLock("123456", "123456").succeeded)

        // changePinWithVerifiedSession rejects calls without verified current-PIN session.
        assertFalse(controller.changePinWithVerifiedSession("654321", "654321").succeeded)

        // 5 consecutive wrong verifications across verifyCurrentPin/disableLock/changePin trigger lockout.
        assertFalse(controller.verifyCurrentPin("999999", now).succeeded)
        assertFalse(controller.disableLock("999999", now).succeeded)
        assertFalse(controller.changePin("999999", "654321", "654321", now).succeeded)
        assertFalse(controller.verifyCurrentPin("888888", now).succeeded)
        assertFalse(controller.disableLock("777777", now).succeeded)
        assertEquals(5, controller.state.value.failedAttempts)
        assertEquals(30, controller.state.value.remainingLockoutSeconds)

        // Even the real PIN is blocked during settings lockout until 30s passes.
        assertFalse(controller.verifyCurrentPin("123456", now).succeeded)
        assertFalse(controller.disableLock("123456", now).succeeded)

        now += 30_000L
        assertTrue(controller.verifyCurrentPin("123456", now).succeeded)
        assertEquals(0, controller.state.value.failedAttempts)
        assertTrue(controller.changePinWithVerifiedSession("654321", "654321").succeeded)
        // Session is one-shot and cleared after completion.
        assertFalse(controller.changePinWithVerifiedSession("111111", "111111").succeeded)

        assertTrue(controller.lockNow(now))
        assertFalse(controller.unlockWithPin("123456", now).succeeded)
        assertTrue(controller.unlockWithPin("654321", now).succeeded)
        assertEquals(0, controller.state.value.failedAttempts)

        assertFalse(controller.disableLock("123456", now).succeeded)
        assertTrue(controller.disableLock("654321", now).succeeded)
        assertFalse(controller.state.value.isLockEnabled)
        assertFalse(controller.state.value.hasPin)
        assertFalse(controller.state.value.isLocked)
        assertTrue(controller.state.value.flagSecureEnabled)
        assertNull(store.readConfig().pinHashBase64)
        assertNull(store.readConfig().pinSaltBase64)
    }

    @Test
    fun pinCryptoDispatchesOffCallerAndExposesBusyStateWhileInFlight() = runTest {
        val cryptoDispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryPrivacyLockStore()
        val controller = PrivacyLockController(
            store = store,
            pinHashEngine = fastEngine,
            cryptoDispatcher = cryptoDispatcher,
        )

        val enableDeferred = async { controller.enableLock("135790", "135790") }
        testScheduler.runCurrent()
        assertTrue(enableDeferred.await().succeeded)
        assertFalse(controller.state.value.isBusy)

        assertTrue(controller.lockNow())
        val unlockDeferred = async { controller.unlockWithPin("135790") }
        // Advance only the caller launch before cryptoDispatcher executes the PBKDF2 block.
        assertFalse(unlockDeferred.isCompleted)
        testScheduler.advanceUntilIdle()
        assertTrue(unlockDeferred.await().succeeded)
        assertFalse(controller.state.value.isBusy)
        assertFalse(controller.state.value.isLocked)
    }

    @Test
    fun biometricToggleAndUnlockRespectAvailabilityAndResetFailedAttempts() = runBlocking {
        val store = InMemoryPrivacyLockStore()
        val controller = PrivacyLockController(
            store = store,
            pinHashEngine = fastEngine,
            cryptoDispatcher = Dispatchers.Unconfined,
        )

        assertFalse(controller.setBiometricEnabled(true, BiometricAvailability.AVAILABLE).succeeded)
        assertTrue(controller.enableLock("112233", "112233").succeeded)
        assertFalse(controller.setBiometricEnabled(true, BiometricAvailability.NONE_ENROLLED).succeeded)
        assertTrue(controller.setBiometricEnabled(true, BiometricAvailability.AVAILABLE).succeeded)
        assertTrue(controller.state.value.biometricEnabled)

        assertTrue(controller.lockNow())
        assertFalse(controller.unlockWithPin("000000").succeeded)
        assertEquals(1, controller.state.value.failedAttempts)

        assertTrue(controller.unlockWithBiometric().succeeded)
        assertFalse(controller.state.value.isLocked)
        assertEquals(0, controller.state.value.failedAttempts)
    }

    @Test
    fun sharedPreferencesStorePersistsSaltedHashWithoutPlaintextPin() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsName = "test_privacy_lock_prefs"
        val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val store = SharedPreferencesPrivacyLockStore(context, prefsName)
        val controller = PrivacyLockController(
            store = store,
            pinHashEngine = fastEngine,
            cryptoDispatcher = Dispatchers.Unconfined,
        )
        assertTrue(controller.enableLock("739104", "739104").succeeded)
        assertTrue(controller.setFlagSecureEnabled(true).succeeded)

        val rawValues = prefs.all.values.joinToString(separator = "|") { it.toString() }
        assertFalse("Plaintext PIN must never appear in SharedPreferences", rawValues.contains("739104"))

        val reloaded = PrivacyLockController(
            store = store,
            pinHashEngine = fastEngine,
            cryptoDispatcher = Dispatchers.Unconfined,
        )
        assertTrue(reloaded.state.value.isLockEnabled)
        assertTrue(reloaded.state.value.isLocked)
        assertTrue(reloaded.state.value.flagSecureEnabled)
        assertTrue(reloaded.unlockWithPin("739104").succeeded)
        assertFalse(reloaded.state.value.isLocked)
    }
}

package com.nullcost.feature.settings

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * UI-observable snapshot of local privacy lock status and brute-force cooldown state.
 */
data class PrivacyLockState(
    val isLockEnabled: Boolean = false,
    val hasPin: Boolean = false,
    val isLocked: Boolean = false,
    val biometricEnabled: Boolean = false,
    val flagSecureEnabled: Boolean = false,
    val failedAttempts: Int = 0,
    val remainingLockoutSeconds: Int = 0,
    val isBusy: Boolean = false,
    val lockSessionId: Long = 0L,
    val errorMessage: String? = null,
    val statusMessage: String? = null,
) {
    val isLockedOut: Boolean
        get() = remainingLockoutSeconds > 0

    val isVerifying: Boolean
        get() = isBusy
}

/**
 * Result returned by privacy lock mutations (PIN setup, verification, change, disable, toggle).
 */
data class PrivacyLockActionResult(
    val succeeded: Boolean,
    val message: String? = null,
)

/**
 * Pure-local state machine governing cold-start lock, background/foreground relock,
 * off-main-thread salted PBKDF2 PIN verification, persisted brute-force cooldown,
 * bounded system-picker relock suppression, and FLAG_SECURE state.
 */
class PrivacyLockController(
    private val store: PrivacyLockStore,
    private val pinHashEngine: PinHashEngine = PinHashEngine(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val cryptoDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val maxFailedAttempts: Int = DEFAULT_MAX_FAILED_ATTEMPTS,
    private val lockoutDurationMillis: Long = DEFAULT_LOCKOUT_DURATION_MILLIS,
    private val relockSuppressionWindowMillis: Long = DEFAULT_RELOCK_SUPPRESSION_WINDOW_MILLIS,
) {
    private val cryptoMutex = Mutex()
    private var config: PrivacyLockConfig
    private var wasBackgrounded: Boolean = false
    private var suppressedAtEpochMillis: Long? = null
    private var suppressRelockUntilEpochMillis: Long? = null
    private var verifiedChangePinHashSnapshot: String? = null
    private var lockSessionCounter: Long = 0L

    private val _state: MutableStateFlow<PrivacyLockState>
    val state: StateFlow<PrivacyLockState>

    init {
        val loaded = store.readConfig()
        val now = clock()
        config = loaded.normalizeLockout(now, lockoutDurationMillis)
        if (config != loaded) {
            store.saveConfig(config)
        }
        val activeLock = config.lockEnabled && config.hasPin
        if (activeLock) {
            lockSessionCounter = 1L
        }
        _state = MutableStateFlow(
            buildState(
                isLocked = activeLock,
                nowEpochMillis = now,
                errorMessage = null,
                statusMessage = null,
            ),
        )
        state = _state.asStateFlow()
    }

    fun suppressNextRelock(nowEpochMillis: Long = clock()) {
        suppressedAtEpochMillis = nowEpochMillis
        val safeWindow = relockSuppressionWindowMillis.coerceAtLeast(0L)
        suppressRelockUntilEpochMillis = if (nowEpochMillis <= Long.MAX_VALUE - safeWindow) {
            nowEpochMillis + safeWindow
        } else {
            Long.MAX_VALUE
        }
    }

    fun onAppBackgrounded(nowEpochMillis: Long = clock()) {
        verifiedChangePinHashSnapshot = null
        val activeLock = config.lockEnabled && config.hasPin
        if (!activeLock) {
            wasBackgrounded = false
            suppressedAtEpochMillis = null
            suppressRelockUntilEpochMillis = null
            return
        }
        wasBackgrounded = true
        val start = suppressedAtEpochMillis
        val until = suppressRelockUntilEpochMillis
        if (start != null && until != null && nowEpochMillis !in start..until) {
            suppressedAtEpochMillis = null
            suppressRelockUntilEpochMillis = null
        }
        refreshLockout(nowEpochMillis)
    }

    fun onAppForegrounded(nowEpochMillis: Long = clock()) {
        val start = suppressedAtEpochMillis
        val until = suppressRelockUntilEpochMillis
        suppressedAtEpochMillis = null
        suppressRelockUntilEpochMillis = null

        val normalized = config.normalizeLockout(nowEpochMillis, lockoutDurationMillis)
        if (normalized != config) {
            config = normalized
            store.saveConfig(config)
        }

        val withinSuppressionWindow = start != null &&
            until != null &&
            nowEpochMillis in start..until
        val lockActive = config.lockEnabled && config.hasPin
        val shouldRelock = wasBackgrounded && !withinSuppressionWindow && lockActive
        wasBackgrounded = false
        if (shouldRelock) {
            verifiedChangePinHashSnapshot = null
            lockSessionCounter += 1L
            _state.value = buildState(
                isLocked = true,
                nowEpochMillis = nowEpochMillis,
                errorMessage = null,
                statusMessage = null,
            )
        } else {
            refreshLockout(nowEpochMillis)
        }
    }

    fun lockNow(nowEpochMillis: Long = clock()): Boolean {
        if (!config.lockEnabled || !config.hasPin) {
            return false
        }
        wasBackgrounded = false
        suppressedAtEpochMillis = null
        suppressRelockUntilEpochMillis = null
        verifiedChangePinHashSnapshot = null
        lockSessionCounter += 1L
        _state.value = buildState(
            isLocked = true,
            nowEpochMillis = nowEpochMillis,
            errorMessage = null,
            statusMessage = null,
        )
        return true
    }

    fun refreshLockout(nowEpochMillis: Long = clock()) {
        val normalized = config.normalizeLockout(nowEpochMillis, lockoutDurationMillis)
        val cooldownJustExpired = config.lockoutUntilEpochMillis > 0L && normalized.lockoutUntilEpochMillis == 0L
        if (normalized != config) {
            config = normalized
            store.saveConfig(config)
        }
        val current = _state.value
        val remainingSeconds = config.remainingLockoutSeconds(nowEpochMillis, lockoutDurationMillis)
        val updatedError = if (cooldownJustExpired) null else current.errorMessage
        _state.value = buildState(
            isLocked = current.isLocked,
            nowEpochMillis = nowEpochMillis,
            isBusy = current.isBusy,
            errorMessage = updatedError,
            statusMessage = current.statusMessage,
            remainingSecondsOverride = remainingSeconds,
        )
    }

    suspend fun verifyCurrentPin(
        pin: String,
        nowEpochMillis: Long = clock(),
    ): PrivacyLockActionResult = cryptoMutex.withLock {
        if (!config.lockEnabled || !config.hasPin) {
            return@withLock PrivacyLockActionResult(succeeded = false, message = "应用隐私锁尚未开启")
        }
        _state.value = _state.value.copy(isBusy = true, errorMessage = null)
        try {
            val verification = verifyPinLocked(pin = pin, nowEpochMillis = nowEpochMillis)
            if (verification.succeeded) {
                verifiedChangePinHashSnapshot = config.pinHashBase64
                _state.value = buildState(
                    isLocked = _state.value.isLocked,
                    nowEpochMillis = nowEpochMillis,
                    errorMessage = null,
                    statusMessage = _state.value.statusMessage,
                    remainingSecondsOverride = 0,
                )
            }
            verification
        } finally {
            if (_state.value.isBusy) {
                _state.value = _state.value.copy(isBusy = false)
            }
        }
    }

    fun clearVerifiedPinSession() {
        verifiedChangePinHashSnapshot = null
    }

    suspend fun unlockWithPin(
        pin: String,
        nowEpochMillis: Long = clock(),
    ): PrivacyLockActionResult = cryptoMutex.withLock {
        if (!config.lockEnabled || !config.hasPin) {
            _state.value = buildState(isLocked = false, nowEpochMillis = nowEpochMillis)
            return@withLock PrivacyLockActionResult(succeeded = true)
        }
        _state.value = _state.value.copy(isBusy = true, errorMessage = null)
        try {
            val verification = verifyPinLocked(pin = pin, nowEpochMillis = nowEpochMillis)
            if (verification.succeeded) {
                wasBackgrounded = false
                verifiedChangePinHashSnapshot = null
                _state.value = buildState(
                    isLocked = false,
                    nowEpochMillis = nowEpochMillis,
                    errorMessage = null,
                    statusMessage = null,
                    remainingSecondsOverride = 0,
                )
            }
            verification
        } finally {
            if (_state.value.isBusy) {
                _state.value = _state.value.copy(isBusy = false)
            }
        }
    }

    fun unlockWithBiometric(nowEpochMillis: Long = clock()): PrivacyLockActionResult {
        if (!config.lockEnabled || !config.hasPin || !config.biometricEnabled) {
            val message = "未开启生物识别解锁，请使用 PIN 码。"
            _state.value = _state.value.copy(errorMessage = message)
            return PrivacyLockActionResult(succeeded = false, message = message)
        }
        config = config.copy(failedAttempts = 0, lockoutUntilEpochMillis = 0L)
        wasBackgrounded = false
        verifiedChangePinHashSnapshot = null
        store.saveConfig(config)
        _state.value = buildState(
            isLocked = false,
            nowEpochMillis = nowEpochMillis,
            errorMessage = null,
            statusMessage = null,
            remainingSecondsOverride = 0,
        )
        return PrivacyLockActionResult(succeeded = true)
    }

    suspend fun enableLock(
        newPin: String,
        confirmPin: String,
    ): PrivacyLockActionResult = cryptoMutex.withLock {
        val validationError = pinHashEngine.validatePinPair(newPin, confirmPin)
        if (validationError != null) {
            return@withLock PrivacyLockActionResult(succeeded = false, message = validationError)
        }
        persistHashedPinLocked(
            newPin = newPin,
            isLockedAfterSave = false,
            statusMessage = "已开启应用隐私锁",
        )
    }

    suspend fun changePin(
        currentPin: String,
        newPin: String,
        confirmPin: String,
        nowEpochMillis: Long = clock(),
    ): PrivacyLockActionResult = cryptoMutex.withLock {
        if (!config.lockEnabled || !config.hasPin) {
            return@withLock PrivacyLockActionResult(succeeded = false, message = "请先开启应用隐私锁")
        }
        _state.value = _state.value.copy(isBusy = true, errorMessage = null)
        try {
            val verification = verifyPinLocked(pin = currentPin, nowEpochMillis = nowEpochMillis)
            if (!verification.succeeded) {
                return@withLock verification
            }
            val pairError = pinHashEngine.validatePinPair(newPin, confirmPin)
            if (pairError != null) {
                return@withLock PrivacyLockActionResult(succeeded = false, message = pairError)
            }
            persistHashedPinLocked(
                newPin = newPin,
                isLockedAfterSave = _state.value.isLocked,
                statusMessage = "PIN 码已更新",
            )
        } finally {
            if (_state.value.isBusy) {
                _state.value = _state.value.copy(isBusy = false)
            }
        }
    }

    suspend fun changePinWithVerifiedSession(
        newPin: String,
        confirmPin: String,
    ): PrivacyLockActionResult = cryptoMutex.withLock {
        val hasVerifiedSession = verifiedChangePinHashSnapshot != null &&
            verifiedChangePinHashSnapshot == config.pinHashBase64
        val sessionValid = config.lockEnabled && config.hasPin && hasVerifiedSession
        if (!sessionValid) {
            return@withLock PrivacyLockActionResult(succeeded = false, message = "请先验证当前 PIN 码")
        }
        val pairError = pinHashEngine.validatePinPair(newPin, confirmPin)
        if (pairError != null) {
            return@withLock PrivacyLockActionResult(succeeded = false, message = pairError)
        }
        persistHashedPinLocked(
            newPin = newPin,
            isLockedAfterSave = _state.value.isLocked,
            statusMessage = "PIN 码已更新",
        )
    }

    suspend fun disableLock(
        currentPin: String,
        nowEpochMillis: Long = clock(),
    ): PrivacyLockActionResult = cryptoMutex.withLock {
        if (!config.lockEnabled || !config.hasPin) {
            return@withLock PrivacyLockActionResult(succeeded = false, message = "应用隐私锁尚未开启")
        }
        _state.value = _state.value.copy(isBusy = true, errorMessage = null)
        try {
            val verification = verifyPinLocked(pin = currentPin, nowEpochMillis = nowEpochMillis)
            if (!verification.succeeded) {
                return@withLock verification
            }
            config = config.copy(
                lockEnabled = false,
                biometricEnabled = false,
                pinHashBase64 = null,
                pinSaltBase64 = null,
                pinIterations = PinHashEngine.DEFAULT_ITERATIONS,
                failedAttempts = 0,
                lockoutUntilEpochMillis = 0L,
            )
            wasBackgrounded = false
            suppressedAtEpochMillis = null
            suppressRelockUntilEpochMillis = null
            verifiedChangePinHashSnapshot = null
            store.saveConfig(config)
            val message = "已关闭应用隐私锁"
            _state.value = buildState(
                isLocked = false,
                nowEpochMillis = nowEpochMillis,
                errorMessage = null,
                statusMessage = message,
            )
            PrivacyLockActionResult(succeeded = true, message = message)
        } finally {
            if (_state.value.isBusy) {
                _state.value = _state.value.copy(isBusy = false)
            }
        }
    }

    fun setBiometricEnabled(
        enabled: Boolean,
        availability: BiometricAvailability,
    ): PrivacyLockActionResult {
        if (enabled) {
            val error = when {
                !config.lockEnabled || !config.hasPin -> "请先开启应用隐私锁并设置 PIN 码"
                !availability.isAvailable -> availability.statusDescription()
                else -> null
            }
            if (error != null) {
                return PrivacyLockActionResult(succeeded = false, message = error)
            }
        }
        config = config.copy(biometricEnabled = enabled)
        store.saveConfig(config)
        val message = if (enabled) "已开启指纹 / 面部快速解锁" else "已关闭指纹 / 面部快速解锁"
        _state.value = buildState(
            isLocked = _state.value.isLocked,
            nowEpochMillis = clock(),
            isBusy = _state.value.isBusy,
            errorMessage = null,
            statusMessage = message,
        )
        return PrivacyLockActionResult(succeeded = true, message = message)
    }

    fun setFlagSecureEnabled(enabled: Boolean): PrivacyLockActionResult {
        config = config.copy(flagSecureEnabled = enabled)
        store.saveConfig(config)
        val message = if (enabled) {
            "已开启隐藏最近任务缩略图与防截屏"
        } else {
            "已关闭防截屏保护"
        }
        _state.value = buildState(
            isLocked = _state.value.isLocked,
            nowEpochMillis = clock(),
            isBusy = _state.value.isBusy,
            errorMessage = null,
            statusMessage = message,
        )
        return PrivacyLockActionResult(succeeded = true, message = message)
    }

    fun clearStatusMessage() {
        _state.value = _state.value.copy(statusMessage = null)
    }

    private suspend fun persistHashedPinLocked(
        newPin: String,
        isLockedAfterSave: Boolean,
        statusMessage: String,
    ): PrivacyLockActionResult {
        _state.value = _state.value.copy(isBusy = true, errorMessage = null)
        return try {
            val hashed = withContext(cryptoDispatcher) { pinHashEngine.hashPin(newPin) }
            config = config.copy(
                lockEnabled = true,
                pinHashBase64 = hashed.hashBase64,
                pinSaltBase64 = hashed.saltBase64,
                pinIterations = hashed.iterations,
                failedAttempts = 0,
                lockoutUntilEpochMillis = 0L,
            )
            verifiedChangePinHashSnapshot = null
            store.saveConfig(config)
            _state.value = buildState(
                isLocked = isLockedAfterSave,
                nowEpochMillis = clock(),
                errorMessage = null,
                statusMessage = statusMessage,
            )
            PrivacyLockActionResult(succeeded = true, message = statusMessage)
        } finally {
            if (_state.value.isBusy) {
                _state.value = _state.value.copy(isBusy = false)
            }
        }
    }

    private suspend fun verifyPinLocked(
        pin: String,
        nowEpochMillis: Long,
    ): PrivacyLockActionResult {
        val normalized = config.normalizeLockout(nowEpochMillis, lockoutDurationMillis)
        if (normalized != config) {
            config = normalized
            store.saveConfig(config)
        }
        val activeLockout = config.remainingLockoutSeconds(nowEpochMillis, lockoutDurationMillis)
        if (activeLockout > 0) {
            val message = "输错次数过多，请 $activeLockout 秒后重试"
            _state.value = buildState(
                isLocked = _state.value.isLocked,
                nowEpochMillis = nowEpochMillis,
                errorMessage = message,
                remainingSecondsOverride = activeLockout,
            )
            return PrivacyLockActionResult(succeeded = false, message = message)
        }
        if (!pinHashEngine.isValidPinFormat(pin)) {
            val message = "请输入 ${PinHashEngine.PIN_LENGTH} 位数字 PIN 码"
            _state.value = _state.value.copy(isBusy = false, errorMessage = message)
            return PrivacyLockActionResult(succeeded = false, message = message)
        }
        val expectedHash = config.pinHashBase64
        val salt = config.pinSaltBase64
        val iterations = config.pinIterations
        val matched = withContext(cryptoDispatcher) {
            pinHashEngine.verifyPin(
                candidatePin = pin,
                expectedHashBase64 = expectedHash,
                saltBase64 = salt,
                iterations = iterations,
            )
        }
        return if (matched) {
            config = config.copy(failedAttempts = 0, lockoutUntilEpochMillis = 0L)
            store.saveConfig(config)
            PrivacyLockActionResult(succeeded = true)
        } else {
            val nextAttempts = config.failedAttempts + 1
            val enteredLockout = nextAttempts >= maxFailedAttempts
            val lockoutUntil = if (enteredLockout) {
                nowEpochMillis + lockoutDurationMillis
            } else {
                0L
            }
            config = config.copy(
                failedAttempts = nextAttempts,
                lockoutUntilEpochMillis = lockoutUntil,
            )
            store.saveConfig(config)
            val remainingSeconds = config.remainingLockoutSeconds(nowEpochMillis, lockoutDurationMillis)
            val message = if (enteredLockout) {
                "PIN 码连续输错 $maxFailedAttempts 次，请 $remainingSeconds 秒后重试"
            } else {
                "PIN 码错误，还可尝试 ${maxFailedAttempts - nextAttempts} 次"
            }
            _state.value = buildState(
                isLocked = _state.value.isLocked,
                nowEpochMillis = nowEpochMillis,
                errorMessage = message,
                remainingSecondsOverride = remainingSeconds,
            )
            PrivacyLockActionResult(succeeded = false, message = message)
        }
    }

    private fun buildState(
        isLocked: Boolean,
        nowEpochMillis: Long,
        isBusy: Boolean = false,
        errorMessage: String? = null,
        statusMessage: String? = null,
        remainingSecondsOverride: Int? = null,
    ): PrivacyLockState {
        val activeLock = config.lockEnabled && config.hasPin
        val remaining = remainingSecondsOverride
            ?: config.remainingLockoutSeconds(nowEpochMillis, lockoutDurationMillis)
        return PrivacyLockState(
            isLockEnabled = activeLock,
            hasPin = config.hasPin,
            isLocked = activeLock && isLocked,
            biometricEnabled = activeLock && config.biometricEnabled,
            flagSecureEnabled = config.flagSecureEnabled,
            failedAttempts = config.failedAttempts,
            remainingLockoutSeconds = remaining,
            isBusy = isBusy,
            lockSessionId = lockSessionCounter,
            errorMessage = errorMessage,
            statusMessage = statusMessage,
        )
    }

    companion object {
        const val DEFAULT_MAX_FAILED_ATTEMPTS: Int = 5
        const val DEFAULT_LOCKOUT_DURATION_MILLIS: Long = 30_000L
        const val DEFAULT_RELOCK_SUPPRESSION_WINDOW_MILLIS: Long = 120_000L
    }
}

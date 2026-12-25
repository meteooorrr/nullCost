package com.nullcost.feature.settings

import android.content.Context
import android.content.SharedPreferences

/**
 * Local privacy lock configuration stored in app-private preferences.
 * Only salted PBKDF2 hash metadata is stored; plaintext PINs are never persisted.
 */
data class PrivacyLockConfig(
    val lockEnabled: Boolean = false,
    val biometricEnabled: Boolean = false,
    val flagSecureEnabled: Boolean = false,
    val pinHashBase64: String? = null,
    val pinSaltBase64: String? = null,
    val pinIterations: Int = PinHashEngine.DEFAULT_ITERATIONS,
    val failedAttempts: Int = 0,
    val lockoutUntilEpochMillis: Long = 0L,
) {
    val hasPin: Boolean
        get() = !pinHashBase64.isNullOrBlank() &&
            !pinSaltBase64.isNullOrBlank() &&
            pinIterations >= PinHashEngine.MIN_ITERATIONS

    fun remainingLockoutSeconds(
        nowEpochMillis: Long,
        maxLockoutDurationMillis: Long = PrivacyLockController.DEFAULT_LOCKOUT_DURATION_MILLIS,
    ): Int {
        if (lockoutUntilEpochMillis <= nowEpochMillis) {
            return 0
        }
        val safeMaxDuration = maxLockoutDurationMillis.coerceAtLeast(0L)
        val clampedRemainingMillis = (lockoutUntilEpochMillis - nowEpochMillis)
            .coerceIn(0L, safeMaxDuration)
        if (clampedRemainingMillis <= 0L) {
            return 0
        }
        return ((clampedRemainingMillis + MILLIS_PER_SECOND - 1L) / MILLIS_PER_SECOND).toInt()
    }

    fun normalizeLockout(
        nowEpochMillis: Long,
        maxLockoutDurationMillis: Long = PrivacyLockController.DEFAULT_LOCKOUT_DURATION_MILLIS,
    ): PrivacyLockConfig {
        if (lockoutUntilEpochMillis <= 0L) {
            return this
        }
        if (nowEpochMillis >= lockoutUntilEpochMillis) {
            return copy(failedAttempts = 0, lockoutUntilEpochMillis = 0L)
        }
        val safeMaxDuration = maxLockoutDurationMillis.coerceAtLeast(0L)
        val maxAllowedUntil = if (nowEpochMillis <= Long.MAX_VALUE - safeMaxDuration) {
            nowEpochMillis + safeMaxDuration
        } else {
            Long.MAX_VALUE
        }
        return if (lockoutUntilEpochMillis > maxAllowedUntil) {
            copy(lockoutUntilEpochMillis = maxAllowedUntil)
        } else {
            this
        }
    }

    private companion object {
        const val MILLIS_PER_SECOND: Long = 1_000L
    }
}

/**
 * Abstraction for persisting [PrivacyLockConfig] locally on device.
 */
interface PrivacyLockStore {
    fun readConfig(): PrivacyLockConfig

    fun saveConfig(config: PrivacyLockConfig)
}

/**
 * Lightweight in-memory [PrivacyLockStore] for unit tests and Compose previews.
 */
class InMemoryPrivacyLockStore(
    initialConfig: PrivacyLockConfig = PrivacyLockConfig(),
) : PrivacyLockStore {
    private var currentConfig: PrivacyLockConfig = initialConfig

    override fun readConfig(): PrivacyLockConfig = currentConfig

    override fun saveConfig(config: PrivacyLockConfig) {
        currentConfig = config
    }
}

/**
 * [PrivacyLockStore] backed by app-private [SharedPreferences].
 */
class SharedPreferencesPrivacyLockStore(
    private val preferences: SharedPreferences,
) : PrivacyLockStore {
    constructor(
        context: Context,
        preferencesName: String = DEFAULT_PREFERENCES_NAME,
    ) : this(
        preferences = context.applicationContext.getSharedPreferences(
            preferencesName,
            Context.MODE_PRIVATE,
        ),
    )

    override fun readConfig(): PrivacyLockConfig {
        val pinHash = preferences.getString(KEY_PIN_HASH, null)?.trim()?.ifEmpty { null }
        val pinSalt = preferences.getString(KEY_PIN_SALT, null)?.trim()?.ifEmpty { null }
        val iterations = preferences.getInt(KEY_PIN_ITERATIONS, PinHashEngine.DEFAULT_ITERATIONS)
        val failedAttempts = preferences.getInt(KEY_FAILED_ATTEMPTS, 0).coerceAtLeast(0)
        val lockoutUntil = preferences.getLong(KEY_LOCKOUT_UNTIL, 0L).coerceAtLeast(0L)
        return PrivacyLockConfig(
            lockEnabled = preferences.getBoolean(KEY_LOCK_ENABLED, false),
            biometricEnabled = preferences.getBoolean(KEY_BIOMETRIC_ENABLED, false),
            flagSecureEnabled = preferences.getBoolean(KEY_FLAG_SECURE_ENABLED, false),
            pinHashBase64 = pinHash,
            pinSaltBase64 = pinSalt,
            pinIterations = iterations,
            failedAttempts = failedAttempts,
            lockoutUntilEpochMillis = lockoutUntil,
        )
    }

    override fun saveConfig(config: PrivacyLockConfig) {
        val editor = preferences.edit()
            .putBoolean(KEY_LOCK_ENABLED, config.lockEnabled)
            .putBoolean(KEY_BIOMETRIC_ENABLED, config.biometricEnabled)
            .putBoolean(KEY_FLAG_SECURE_ENABLED, config.flagSecureEnabled)
            .putInt(KEY_PIN_ITERATIONS, config.pinIterations)
            .putInt(KEY_FAILED_ATTEMPTS, config.failedAttempts.coerceAtLeast(0))
            .putLong(KEY_LOCKOUT_UNTIL, config.lockoutUntilEpochMillis.coerceAtLeast(0L))
        if (config.pinHashBase64.isNullOrBlank()) {
            editor.remove(KEY_PIN_HASH)
        } else {
            editor.putString(KEY_PIN_HASH, config.pinHashBase64)
        }
        if (config.pinSaltBase64.isNullOrBlank()) {
            editor.remove(KEY_PIN_SALT)
        } else {
            editor.putString(KEY_PIN_SALT, config.pinSaltBase64)
        }
        editor.apply()
    }

    companion object {
        const val DEFAULT_PREFERENCES_NAME: String = "nullcost_privacy_lock"
        private const val KEY_LOCK_ENABLED: String = "privacy_lock_enabled"
        private const val KEY_BIOMETRIC_ENABLED: String = "privacy_biometric_enabled"
        private const val KEY_FLAG_SECURE_ENABLED: String = "privacy_flag_secure_enabled"
        private const val KEY_PIN_HASH: String = "privacy_pin_hash_b64"
        private const val KEY_PIN_SALT: String = "privacy_pin_salt_b64"
        private const val KEY_PIN_ITERATIONS: String = "privacy_pin_iterations"
        private const val KEY_FAILED_ATTEMPTS: String = "privacy_failed_attempts"
        private const val KEY_LOCKOUT_UNTIL: String = "privacy_lockout_until_epoch_ms"
    }
}

package com.nullcost.feature.settings

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Persisted salted PBKDF2-HMAC-SHA256 digest metadata for the local privacy PIN.
 * Plaintext PINs are never stored anywhere.
 */
data class HashedPin(
    val hashBase64: String,
    val saltBase64: String,
    val iterations: Int,
)

/**
 * Pure-local PBKDF2-HMAC-SHA256 PIN hashing and constant-time verification engine.
 */
class PinHashEngine(
    private val iterations: Int = DEFAULT_ITERATIONS,
    private val secureRandom: SecureRandom = SecureRandom(),
) {
    init {
        require(iterations >= MIN_ITERATIONS) {
            "PBKDF2 iterations must be at least $MIN_ITERATIONS."
        }
    }

    fun isValidPinFormat(pin: String): Boolean =
        pin.length == PIN_LENGTH && pin.all { it in '0'..'9' }

    fun validatePinPair(newPin: String, confirmPin: String): String? = when {
        !isValidPinFormat(newPin) -> "PIN 码必须为 $PIN_LENGTH 位数字"
        newPin != confirmPin -> "两次输入的 PIN 码不一致"
        else -> null
    }

    fun hashPin(pin: String): HashedPin {
        require(isValidPinFormat(pin)) {
            "PIN 码必须为 $PIN_LENGTH 位数字。"
        }
        val salt = ByteArray(SALT_LENGTH_BYTES).also { secureRandom.nextBytes(it) }
        val derived = deriveKey(
            pin = pin,
            salt = salt,
            iterations = iterations,
            keyLengthBits = DERIVED_KEY_LENGTH_BITS,
        )
        val encoder = Base64.getEncoder()
        return HashedPin(
            hashBase64 = encoder.encodeToString(derived),
            saltBase64 = encoder.encodeToString(salt),
            iterations = iterations,
        )
    }

    fun verifyPin(
        candidatePin: String,
        expectedHashBase64: String?,
        saltBase64: String?,
        iterations: Int,
    ): Boolean {
        val inputsValid = isValidPinFormat(candidatePin) &&
            !expectedHashBase64.isNullOrBlank() &&
            !saltBase64.isNullOrBlank() &&
            iterations >= MIN_ITERATIONS
        if (!inputsValid) {
            return false
        }
        val expectedHash = decodeNonEmptyBase64OrNull(expectedHashBase64.orEmpty())
        val salt = decodeNonEmptyBase64OrNull(saltBase64.orEmpty())
        if (expectedHash == null || salt == null) {
            return false
        }
        val actualHash = deriveKey(
            pin = candidatePin,
            salt = salt,
            iterations = iterations,
            keyLengthBits = expectedHash.size * BITS_PER_BYTE,
        )
        return MessageDigest.isEqual(actualHash, expectedHash)
    }

    private fun decodeNonEmptyBase64OrNull(value: String): ByteArray? = try {
        Base64.getDecoder().decode(value).takeIf { it.isNotEmpty() }
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun deriveKey(
        pin: String,
        salt: ByteArray,
        iterations: Int,
        keyLengthBits: Int,
    ): ByteArray {
        val chars = pin.toCharArray()
        val spec = PBEKeySpec(chars, salt, iterations, keyLengthBits)
        return try {
            SecretKeyFactory.getInstance(KDF_ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            chars.fill('\u0000')
        }
    }

    companion object {
        const val PIN_LENGTH: Int = 6
        const val DEFAULT_ITERATIONS: Int = 120_000
        const val MIN_ITERATIONS: Int = 10_000
        const val SALT_LENGTH_BYTES: Int = 16
        const val DERIVED_KEY_LENGTH_BITS: Int = 256
        const val KDF_ALGORITHM: String = "PBKDF2WithHmacSHA256"
        private const val BITS_PER_BYTE: Int = 8
    }
}

package com.nullcost.feature.settings

import android.content.Context
import android.content.ContextWrapper
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/**
 * Local device biometric hardware and enrollment readiness.
 */
enum class BiometricAvailability {
    AVAILABLE,
    NO_HARDWARE,
    HARDWARE_UNAVAILABLE,
    NONE_ENROLLED,
    UNSUPPORTED,
    ;

    val isAvailable: Boolean
        get() = this == AVAILABLE

    fun statusDescription(): String = when (this) {
        AVAILABLE -> "设备已录入指纹或面部，解锁时可优先使用生物识别"
        NO_HARDWARE -> "当前设备不支持指纹或面部生物识别硬件"
        HARDWARE_UNAVAILABLE -> "生物识别硬件暂不可用，请稍后重试或使用 PIN 码"
        NONE_ENROLLED -> "设备尚未录入指纹或面部，请先在系统安全设置中录入"
        UNSUPPORTED -> "当前系统暂不支持本地生物识别，请使用 PIN 码解锁"
    }
}

/**
 * Testable bridge around AndroidX [BiometricManager] and [BiometricPrompt].
 */
interface BiometricAuthGateway {
    fun checkAvailability(context: Context): BiometricAvailability

    fun authenticate(
        activity: FragmentActivity,
        onAuthenticated: () -> Unit,
        onFallbackToPin: () -> Unit = {},
        onError: (String) -> Unit,
    )
}

/**
 * Production local-only biometric authentication bridge.
 */
class BiometricAuthBridge : BiometricAuthGateway {
    override fun checkAvailability(context: Context): BiometricAvailability {
        val status = BiometricManager.from(context).canAuthenticate(ALLOWED_AUTHENTICATORS)
        return when (status) {
            BiometricManager.BIOMETRIC_SUCCESS -> BiometricAvailability.AVAILABLE
            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> BiometricAvailability.NO_HARDWARE
            BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> BiometricAvailability.HARDWARE_UNAVAILABLE
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricAvailability.NONE_ENROLLED
            else -> BiometricAvailability.UNSUPPORTED
        }
    }

    override fun authenticate(
        activity: FragmentActivity,
        onAuthenticated: () -> Unit,
        onFallbackToPin: () -> Unit,
        onError: (String) -> Unit,
    ) {
        val availability = checkAvailability(activity)
        if (!availability.isAvailable) {
            onError(availability.statusDescription())
            return
        }
        val executor = ContextCompat.getMainExecutor(activity)
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onAuthenticated()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                val isUserFallback = errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                    errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                    errorCode == BiometricPrompt.ERROR_CANCELED
                if (isUserFallback) {
                    onFallbackToPin()
                } else {
                    val message = errString.toString().trim().ifEmpty {
                        "生物识别暂不可用，请使用 PIN 码解锁。"
                    }
                    onError(message)
                }
            }
        }

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("验证身份以解锁 nullCost")
            .setSubtitle("仅在本地离线验证，不上传任何生物特征")
            .setNegativeButtonText("使用 PIN 码")
            .setAllowedAuthenticators(ALLOWED_AUTHENTICATORS)
            .build()

        runCatching {
            BiometricPrompt(activity, executor, callback).authenticate(promptInfo)
        }.onFailure {
            onError("无法调起生物识别，请使用 PIN 码解锁。")
        }
    }

    companion object {
        const val ALLOWED_AUTHENTICATORS: Int =
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.BIOMETRIC_WEAK
    }
}

internal tailrec fun Context.findFragmentActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findFragmentActivity()
    else -> null
}

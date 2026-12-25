package com.nullcost.feature.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nullcost.core.ui.NullCostTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

const val PRIVACY_LOCK_OVERLAY_TAG: String = "privacy_lock_overlay"
const val PRIVACY_LOCK_ERROR_TAG: String = "privacy_lock_error_message"
const val PRIVACY_LOCK_BIOMETRIC_BUTTON_TAG: String = "privacy_lock_biometric_button"
const val PRIVACY_LOCK_BUSY_INDICATOR_TAG: String = "privacy_lock_busy_indicator"

private const val LOCKOUT_TICK_INTERVAL_MILLIS: Long = 500L

/**
 * Full-screen local privacy lock overlay.
 * Intentionally renders zero financial data, amounts, accounts, or transaction summaries.
 */
@Composable
fun PrivacyLockOverlay(
    controller: PrivacyLockController,
    modifier: Modifier = Modifier,
    biometricGateway: BiometricAuthGateway = remember { BiometricAuthBridge() },
    autoPromptBiometric: Boolean = true,
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val lockState by controller.state.collectAsState()
    val biometricAvailability = remember(context, biometricGateway) {
        biometricGateway.checkAvailability(context)
    }
    val canUseBiometric = lockState.biometricEnabled && biometricAvailability.isAvailable

    var enteredPin by remember { mutableStateOf("") }
    var biometricNotice by remember { mutableStateOf<String?>(null) }
    var lastAutoPromptedSessionId by rememberSaveable { mutableStateOf(-1L) }

    // Consume Back so the lock overlay cannot be dismissed without valid authentication.
    BackHandler(enabled = true) {}

    LaunchedEffect(lockState.isLockedOut) {
        while (lockState.isLockedOut) {
            delay(LOCKOUT_TICK_INTERVAL_MILLIS)
            controller.refreshLockout()
        }
    }

    val triggerBiometric = rememberBiometricTrigger(
        canUseBiometric = canUseBiometric,
        isBusy = lockState.isBusy,
        biometricGateway = biometricGateway,
        onAuthenticated = {
            biometricNotice = null
            enteredPin = ""
            controller.unlockWithBiometric()
        },
        onFallbackToPin = { biometricNotice = null },
        onError = { biometricNotice = it },
    )

    LaunchedEffect(lockState.isLocked, lockState.lockSessionId, canUseBiometric, autoPromptBiometric) {
        val shouldPrompt = lockState.isLocked && canUseBiometric && autoPromptBiometric
        if (shouldPrompt && lastAutoPromptedSessionId != lockState.lockSessionId) {
            lastAutoPromptedSessionId = lockState.lockSessionId
            triggerBiometric()
        }
    }

    PrivacyLockOverlayContent(
        lockState = lockState,
        enteredPin = enteredPin,
        canUseBiometric = canUseBiometric,
        biometricNotice = biometricNotice,
        onDigitClick = { digit ->
            if (!lockState.isLockedOut && !lockState.isBusy && enteredPin.length < PinHashEngine.PIN_LENGTH) {
                biometricNotice = null
                val nextPin = enteredPin + digit.toString()
                enteredPin = nextPin
                if (nextPin.length >= PinHashEngine.PIN_LENGTH) {
                    coroutineScope.launch {
                        controller.unlockWithPin(nextPin)
                        enteredPin = ""
                    }
                }
            }
        },
        onClearClick = {
            if (!lockState.isBusy) {
                enteredPin = ""
                biometricNotice = null
            }
        },
        onBackspaceClick = {
            if (!lockState.isBusy && enteredPin.isNotEmpty()) {
                enteredPin = enteredPin.dropLast(1)
            }
        },
        onRequestBiometric = triggerBiometric,
        modifier = modifier,
    )
}

@Composable
private fun rememberBiometricTrigger(
    canUseBiometric: Boolean,
    isBusy: Boolean,
    biometricGateway: BiometricAuthGateway,
    onAuthenticated: () -> Unit,
    onFallbackToPin: () -> Unit,
    onError: (String) -> Unit,
): () -> Unit {
    val context = LocalContext.current
    return {
        val activity = context.findFragmentActivity()
        if (activity != null && canUseBiometric && !isBusy) {
            biometricGateway.authenticate(
                activity = activity,
                onAuthenticated = onAuthenticated,
                onFallbackToPin = onFallbackToPin,
                onError = onError,
            )
        }
    }
}

@Composable
internal fun PrivacyLockOverlayContent(
    lockState: PrivacyLockState,
    enteredPin: String,
    canUseBiometric: Boolean,
    biometricNotice: String?,
    onDigitClick: (Int) -> Unit,
    onClearClick: () -> Unit,
    onBackspaceClick: () -> Unit,
    onRequestBiometric: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    val displayedMessage = when {
        lockState.isLockedOut -> "输错次数过多，请 ${lockState.remainingLockoutSeconds} 秒后重试"
        !lockState.errorMessage.isNullOrBlank() -> lockState.errorMessage
        !biometricNotice.isNullOrBlank() -> biometricNotice
        else -> null
    }
    val keypadEnabled = !lockState.isLockedOut && !lockState.isBusy

    Surface(
        modifier = modifier
            .fillMaxSize()
            .testTag(PRIVACY_LOCK_OVERLAY_TAG),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.xl, vertical = spacing.sm),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            PrivacyLockHeader(
                isLockedOut = lockState.isLockedOut,
                isBusy = lockState.isBusy,
            )

            Spacer(modifier = Modifier.height(spacing.md))

            PinDotIndicators(
                enteredCount = enteredPin.length,
                isError = displayedMessage != null,
            )

            Spacer(modifier = Modifier.height(spacing.xs))

            PrivacyLockStatusSlot(
                isBusy = lockState.isBusy,
                displayedMessage = displayedMessage,
            )

            Spacer(modifier = Modifier.height(spacing.sm))

            NumericPinKeypad(
                enabled = keypadEnabled,
                onDigitClick = onDigitClick,
                onClearClick = onClearClick,
                onBackspaceClick = onBackspaceClick,
            )

            if (canUseBiometric) {
                Spacer(modifier = Modifier.height(spacing.sm))
                OutlinedButton(
                    onClick = onRequestBiometric,
                    enabled = !lockState.isBusy,
                    modifier = Modifier.testTag(PRIVACY_LOCK_BIOMETRIC_BUTTON_TAG),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Fingerprint,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(spacing.xs))
                    Text(text = "使用生物识别解锁")
                }
            }

            Spacer(modifier = Modifier.height(spacing.sm))

            Text(
                text = "100% 本地离线验证 · 账本内容已隐藏",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun PrivacyLockStatusSlot(
    isBusy: Boolean,
    displayedMessage: String?,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(22.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (isBusy) {
            LinearProgressIndicator(
                modifier = Modifier
                    .width(160.dp)
                    .testTag(PRIVACY_LOCK_BUSY_INDICATOR_TAG),
            )
        } else if (displayedMessage != null) {
            Text(
                text = displayedMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
                modifier = Modifier.testTag(PRIVACY_LOCK_ERROR_TAG),
            )
        }
    }
}

@Composable
private fun PrivacyLockHeader(
    isLockedOut: Boolean,
    isBusy: Boolean,
) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = Modifier.size(44.dp),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Outlined.Shield,
                contentDescription = "隐私锁保护中",
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(24.dp),
            )
        }
    }

    Spacer(modifier = Modifier.height(spacing.sm))

    Text(
        text = "nullCost 已锁定",
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
    )

    Spacer(modifier = Modifier.height(2.dp))

    Text(
        text = when {
            isBusy -> "正在校验 PIN 码…"
            isLockedOut -> "请等待安全冷却倒计时结束后重试"
            else -> "输入 6 位 PIN 码解锁"
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

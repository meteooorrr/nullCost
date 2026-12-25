package com.nullcost.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material.icons.outlined.ScreenshotMonitor
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nullcost.core.ui.NullCostTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

const val PRIVACY_LOCK_SETTINGS_SCREEN_TAG: String = "privacy_lock_settings_screen"
const val PRIVACY_LOCK_ENABLE_SWITCH_TAG: String = "privacy_lock_enable_switch"
const val PRIVACY_LOCK_CHANGE_PIN_ROW_TAG: String = "privacy_lock_change_pin_row"
const val PRIVACY_LOCK_BIOMETRIC_SWITCH_TAG: String = "privacy_lock_biometric_switch"
const val PRIVACY_LOCK_FLAG_SECURE_SWITCH_TAG: String = "privacy_lock_flag_secure_switch"
const val PRIVACY_LOCK_TEST_LOCK_BUTTON_TAG: String = "privacy_lock_test_lock_button"
const val PRIVACY_LOCK_PIN_DIALOG_TAG: String = "privacy_lock_pin_dialog"
const val PRIVACY_LOCK_PIN_DIALOG_ERROR_TAG: String = "privacy_lock_pin_dialog_error"
const val PRIVACY_LOCK_PIN_DIALOG_CANCEL_TAG: String = "privacy_lock_pin_dialog_cancel"

private const val SETTINGS_LOCKOUT_TICK_MILLIS: Long = 500L

private sealed interface PinDialogStep {
    val title: String
    val subtitle: String
    val enforcesLockout: Boolean

    data object EnableEnterNew : PinDialogStep {
        override val title: String = "设置 6 位数字 PIN 码"
        override val subtitle: String = "启用后每次冷启动或切回前台都需要解锁"
        override val enforcesLockout: Boolean = false
    }

    data class EnableConfirmNew(val firstPin: String) : PinDialogStep {
        override val title: String = "再次输入以确认 PIN 码"
        override val subtitle: String = "请重复输入刚才设置的 6 位数字 PIN 码"
        override val enforcesLockout: Boolean = false
    }

    data object DisableVerifyCurrent : PinDialogStep {
        override val title: String = "验证当前 PIN 码"
        override val subtitle: String = "关闭隐私锁前请先输入当前 6 位 PIN 码"
        override val enforcesLockout: Boolean = true
    }

    data object ChangeVerifyCurrent : PinDialogStep {
        override val title: String = "验证当前 PIN 码"
        override val subtitle: String = "修改前请先输入当前使用的 6 位 PIN 码"
        override val enforcesLockout: Boolean = true
    }

    data object ChangeEnterNew : PinDialogStep {
        override val title: String = "输入新 6 位数字 PIN 码"
        override val subtitle: String = "请设置一个新的 6 位数字 PIN 码"
        override val enforcesLockout: Boolean = false
    }

    data class ChangeConfirmNew(val newPin: String) : PinDialogStep {
        override val title: String = "确认新 PIN 码"
        override val subtitle: String = "请再次输入新的 6 位数字 PIN 码"
        override val enforcesLockout: Boolean = false
    }
}

private data class PinDialogState(
    val step: PinDialogStep,
    val enteredPin: String = "",
    val errorMessage: String? = null,
)

@Composable
fun PrivacyLockSettingsRoute(
    controller: PrivacyLockController,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    biometricGateway: BiometricAuthGateway = remember { BiometricAuthBridge() },
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val lockState by controller.state.collectAsState()
    var biometricAvailability by remember(context, biometricGateway) {
        mutableStateOf(biometricGateway.checkAvailability(context))
    }
    val snackbarHostState = remember { SnackbarHostState() }
    var dialogState by remember { mutableStateOf<PinDialogState?>(null) }

    DisposableEffect(lifecycleOwner, context, biometricGateway) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                biometricAvailability = biometricGateway.checkAvailability(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(lockState.isLockedOut) {
        while (lockState.isLockedOut) {
            delay(SETTINGS_LOCKOUT_TICK_MILLIS)
            controller.refreshLockout()
        }
    }

    LaunchedEffect(lockState.statusMessage) {
        val message = lockState.statusMessage
        if (message != null) {
            snackbarHostState.showSnackbar(message = message)
            controller.clearStatusMessage()
        }
    }

    PrivacyLockSettingsScreen(
        lockState = lockState,
        biometricAvailability = biometricAvailability,
        snackbarHostState = snackbarHostState,
        onBack = onBack,
        onToggleLock = { targetEnabled ->
            dialogState = if (targetEnabled) {
                PinDialogState(step = PinDialogStep.EnableEnterNew)
            } else {
                PinDialogState(step = PinDialogStep.DisableVerifyCurrent)
            }
        },
        onChangePinClick = {
            dialogState = PinDialogState(step = PinDialogStep.ChangeVerifyCurrent)
        },
        onToggleBiometric = { targetEnabled ->
            controller.setBiometricEnabled(
                enabled = targetEnabled,
                availability = biometricAvailability,
            )
        },
        onToggleFlagSecure = { targetEnabled ->
            controller.setFlagSecureEnabled(targetEnabled)
        },
        onTestLockNow = { controller.lockNow() },
        modifier = modifier,
    )

    dialogState?.let { activeDialog ->
        PrivacyLockPinDialogHost(
            activeDialog = activeDialog,
            lockState = lockState,
            controller = controller,
            onUpdateDialog = { dialogState = it },
        )
    }
}

@Composable
private fun PrivacyLockPinDialogHost(
    activeDialog: PinDialogState,
    lockState: PrivacyLockState,
    controller: PrivacyLockController,
    onUpdateDialog: (PinDialogState?) -> Unit,
) {
    val coroutineScope = rememberCoroutineScope()
    val blockedByLockout = activeDialog.step.enforcesLockout && lockState.isLockedOut
    PinSetupModalDialog(
        state = activeDialog,
        isBusy = lockState.isBusy,
        lockedOutSeconds = if (blockedByLockout) lockState.remainingLockoutSeconds else 0,
        onDigitClick = { digit ->
            if (!lockState.isBusy && !blockedByLockout && activeDialog.enteredPin.length < PinHashEngine.PIN_LENGTH) {
                val nextPin = activeDialog.enteredPin + digit.toString()
                onUpdateDialog(activeDialog.copy(enteredPin = nextPin, errorMessage = null))
                if (nextPin.length >= PinHashEngine.PIN_LENGTH) {
                    coroutineScope.launch {
                        val nextState = submitCompletePinForStep(
                            current = activeDialog,
                            pin = nextPin,
                            controller = controller,
                        )
                        onUpdateDialog(nextState)
                    }
                }
            }
        },
        onClearClick = {
            if (!lockState.isBusy) {
                onUpdateDialog(activeDialog.copy(enteredPin = "", errorMessage = null))
            }
        },
        onBackspaceClick = {
            if (!lockState.isBusy && activeDialog.enteredPin.isNotEmpty()) {
                onUpdateDialog(
                    activeDialog.copy(
                        enteredPin = activeDialog.enteredPin.dropLast(1),
                        errorMessage = null,
                    ),
                )
            }
        },
        onDismiss = {
            if (!lockState.isBusy) {
                controller.clearVerifiedPinSession()
                onUpdateDialog(null)
            }
        },
    )
}

private suspend fun submitCompletePinForStep(
    current: PinDialogState,
    pin: String,
    controller: PrivacyLockController,
): PinDialogState? = when (val step = current.step) {
    PinDialogStep.EnableEnterNew -> PinDialogState(
        step = PinDialogStep.EnableConfirmNew(firstPin = pin),
    )

    is PinDialogStep.EnableConfirmNew -> submitEnableConfirmPin(
        firstPin = step.firstPin,
        confirmPin = pin,
        controller = controller,
    )

    PinDialogStep.DisableVerifyCurrent -> submitDisableVerifyPin(
        current = current,
        pin = pin,
        controller = controller,
    )

    PinDialogStep.ChangeVerifyCurrent -> submitChangeVerifyPin(
        current = current,
        pin = pin,
        controller = controller,
    )

    PinDialogStep.ChangeEnterNew -> PinDialogState(
        step = PinDialogStep.ChangeConfirmNew(newPin = pin),
    )

    is PinDialogStep.ChangeConfirmNew -> submitChangeConfirmPin(
        newPin = step.newPin,
        confirmPin = pin,
        controller = controller,
    )
}

private suspend fun submitEnableConfirmPin(
    firstPin: String,
    confirmPin: String,
    controller: PrivacyLockController,
): PinDialogState? {
    val result = controller.enableLock(newPin = firstPin, confirmPin = confirmPin)
    return if (result.succeeded) {
        null
    } else {
        PinDialogState(
            step = PinDialogStep.EnableEnterNew,
            errorMessage = result.message ?: "两次输入的 PIN 码不一致，请重新设置",
        )
    }
}

private suspend fun submitDisableVerifyPin(
    current: PinDialogState,
    pin: String,
    controller: PrivacyLockController,
): PinDialogState? {
    val result = controller.disableLock(currentPin = pin)
    return if (result.succeeded) {
        null
    } else {
        current.copy(
            enteredPin = "",
            errorMessage = result.message ?: "当前 PIN 码不正确",
        )
    }
}

private suspend fun submitChangeVerifyPin(
    current: PinDialogState,
    pin: String,
    controller: PrivacyLockController,
): PinDialogState {
    val result = controller.verifyCurrentPin(pin = pin)
    return if (result.succeeded) {
        PinDialogState(step = PinDialogStep.ChangeEnterNew)
    } else {
        current.copy(
            enteredPin = "",
            errorMessage = result.message ?: "当前 PIN 码不正确",
        )
    }
}

private suspend fun submitChangeConfirmPin(
    newPin: String,
    confirmPin: String,
    controller: PrivacyLockController,
): PinDialogState? {
    val result = controller.changePinWithVerifiedSession(
        newPin = newPin,
        confirmPin = confirmPin,
    )
    return if (result.succeeded) {
        null
    } else {
        PinDialogState(
            step = PinDialogStep.ChangeEnterNew,
            errorMessage = result.message ?: "两次输入的新 PIN 码不一致，请重新输入",
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacyLockSettingsScreen(
    lockState: PrivacyLockState,
    biometricAvailability: BiometricAvailability,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onToggleLock: (Boolean) -> Unit,
    onChangePinClick: () -> Unit,
    onToggleBiometric: (Boolean) -> Unit,
    onToggleFlagSecure: (Boolean) -> Unit,
    onTestLockNow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag(PRIVACY_LOCK_SETTINGS_SCREEN_TAG),
        topBar = {
            TopAppBar(
                title = { Text(text = "隐私锁与防截屏") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag(SETTINGS_BACK_BUTTON_TAG),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "返回",
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = spacing.lg, vertical = spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            item(key = "app_lock_card") {
                AppPrivacyLockCard(
                    lockState = lockState,
                    biometricAvailability = biometricAvailability,
                    onToggleLock = onToggleLock,
                    onChangePinClick = onChangePinClick,
                    onToggleBiometric = onToggleBiometric,
                    onTestLockNow = onTestLockNow,
                )
            }

            item(key = "flag_secure_card") {
                FlagSecureCard(
                    flagSecureEnabled = lockState.flagSecureEnabled,
                    onToggleFlagSecure = onToggleFlagSecure,
                )
            }

            item(key = "local_security_banner") {
                LocalSecurityExplainBanner()
            }
        }
    }
}

@Composable
private fun AppPrivacyLockCard(
    lockState: PrivacyLockState,
    biometricAvailability: BiometricAvailability,
    onToggleLock: (Boolean) -> Unit,
    onChangePinClick: () -> Unit,
    onToggleBiometric: (Boolean) -> Unit,
    onTestLockNow: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
    ) {
        Column(modifier = Modifier.padding(vertical = spacing.xs)) {
            PrivacySwitchRow(
                icon = Icons.Outlined.Lock,
                title = "应用隐私锁（启动与切回前台锁定）",
                subtitle = if (lockState.isLockEnabled) {
                    "已开启 · 使用本地加盐 PBKDF2 哈希校验 6 位 PIN 码"
                } else {
                    "开启后冷启动或从后台切回将先展示锁屏界面，不泄露账目"
                },
                checked = lockState.isLockEnabled,
                enabled = true,
                onCheckedChange = onToggleLock,
                switchTestTag = PRIVACY_LOCK_ENABLE_SWITCH_TAG,
            )

            if (lockState.isLockEnabled) {
                EnabledPrivacyLockControls(
                    biometricEnabled = lockState.biometricEnabled,
                    biometricAvailability = biometricAvailability,
                    onChangePinClick = onChangePinClick,
                    onToggleBiometric = onToggleBiometric,
                    onTestLockNow = onTestLockNow,
                )
            }
        }
    }
}

@Composable
private fun EnabledPrivacyLockControls(
    biometricEnabled: Boolean,
    biometricAvailability: BiometricAvailability,
    onChangePinClick: () -> Unit,
    onToggleBiometric: (Boolean) -> Unit,
    onTestLockNow: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = spacing.lg),
        color = NullCostTheme.colors.subtleDivider,
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onChangePinClick)
            .padding(horizontal = spacing.lg, vertical = spacing.md)
            .testTag(PRIVACY_LOCK_CHANGE_PIN_ROW_TAG),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        Icon(
            imageVector = Icons.Outlined.Password,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "修改 6 位数字 PIN 码",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = "需先验证当前 PIN 码，更新后生成全新随机盐值哈希",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    HorizontalDivider(
        modifier = Modifier.padding(horizontal = spacing.lg),
        color = NullCostTheme.colors.subtleDivider,
    )
    PrivacySwitchRow(
        icon = Icons.Outlined.Fingerprint,
        title = "指纹 / 面部快速解锁",
        subtitle = biometricAvailability.statusDescription(),
        checked = biometricEnabled,
        enabled = biometricAvailability.isAvailable,
        onCheckedChange = onToggleBiometric,
        switchTestTag = PRIVACY_LOCK_BIOMETRIC_SWITCH_TAG,
    )

    HorizontalDivider(
        modifier = Modifier.padding(horizontal = spacing.lg),
        color = NullCostTheme.colors.subtleDivider,
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.lg, vertical = spacing.md),
        horizontalArrangement = Arrangement.End,
    ) {
        OutlinedButton(
            onClick = onTestLockNow,
            modifier = Modifier.testTag(PRIVACY_LOCK_TEST_LOCK_BUTTON_TAG),
        ) {
            Icon(
                imageVector = Icons.Outlined.Lock,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(spacing.xs))
            Text(text = "立即锁定测试")
        }
    }
}

@Composable
private fun FlagSecureCard(
    flagSecureEnabled: Boolean,
    onToggleFlagSecure: (Boolean) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
    ) {
        Column(modifier = Modifier.padding(vertical = spacing.xs)) {
            PrivacySwitchRow(
                icon = Icons.Outlined.ScreenshotMonitor,
                title = "隐藏最近任务缩略图与防截屏 (FLAG_SECURE)",
                subtitle = "开启后 Android 最近任务多任务切换预览将隐藏账本画面，并禁止系统截屏与录屏；" +
                    "可独立于 PIN 隐私锁使用。",
                checked = flagSecureEnabled,
                enabled = true,
                onCheckedChange = onToggleFlagSecure,
                switchTestTag = PRIVACY_LOCK_FLAG_SECURE_SWITCH_TAG,
            )
        }
    }
}

@Composable
private fun PrivacySwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    switchTestTag: String,
) {
    val spacing = NullCostTheme.spacing
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.lg, vertical = spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            },
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                },
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(switchTestTag),
        )
    }
}

@Composable
private fun LocalSecurityExplainBanner() {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier.padding(spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Icon(
                imageVector = Icons.Outlined.Shield,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = "纯本地安全机制：PIN 码绝不以明文落盘，仅保存随机盐 PBKDF2-HMAC-SHA256 哈希；" +
                    "连续输错 5 次自动触发 30 秒本地冷却保护，全程零联网。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PinSetupModalDialog(
    state: PinDialogState,
    isBusy: Boolean,
    lockedOutSeconds: Int,
    onDigitClick: (Int) -> Unit,
    onClearClick: () -> Unit,
    onBackspaceClick: () -> Unit,
    onDismiss: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val displayedError = if (lockedOutSeconds > 0) {
        "输错次数过多，请 $lockedOutSeconds 秒后重试"
    } else {
        state.errorMessage
    }
    val keypadEnabled = !isBusy && lockedOutSeconds <= 0

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(PRIVACY_LOCK_PIN_DIALOG_TAG),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier.padding(spacing.lg),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = state.step.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(spacing.xs))
                Text(
                    text = state.step.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(spacing.md))
                PinDotIndicators(
                    enteredCount = state.enteredPin.length,
                    isError = displayedError != null,
                )
                Spacer(modifier = Modifier.height(spacing.xs))
                PinDialogStatusSlot(isBusy = isBusy, errorMessage = displayedError)
                Spacer(modifier = Modifier.height(spacing.sm))
                NumericPinKeypad(
                    enabled = keypadEnabled,
                    onDigitClick = onDigitClick,
                    onClearClick = onClearClick,
                    onBackspaceClick = onBackspaceClick,
                )
                Spacer(modifier = Modifier.height(spacing.sm))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        onClick = onDismiss,
                        enabled = !isBusy,
                        modifier = Modifier.testTag(PRIVACY_LOCK_PIN_DIALOG_CANCEL_TAG),
                    ) {
                        Text(text = "取消")
                    }
                }
            }
        }
    }
}

@Composable
private fun PinDialogStatusSlot(
    isBusy: Boolean,
    errorMessage: String?,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(22.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (isBusy) {
            LinearProgressIndicator(modifier = Modifier.width(140.dp))
        } else if (errorMessage != null) {
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
                modifier = Modifier.testTag(PRIVACY_LOCK_PIN_DIALOG_ERROR_TAG),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PrivacyLockUnavailableScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag(PRIVACY_LOCK_SETTINGS_SCREEN_TAG),
        topBar = {
            TopAppBar(
                title = { Text(text = "隐私锁与防截屏") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag(SETTINGS_BACK_BUTTON_TAG),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "返回",
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(spacing.lg),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Text(
                text = "隐私锁服务尚未装配",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = "当前入口未注入隐私锁控制器，请在应用容器装配 PrivacyLockController 后使用。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

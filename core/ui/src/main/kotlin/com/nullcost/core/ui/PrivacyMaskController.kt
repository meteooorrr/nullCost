package com.nullcost.core.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription

/**
 * Hoisted state holder for the global amount-hiding ("eye toggle") privacy switch.
 */
@Immutable
data class PrivacyMaskController(
    val hideAmounts: Boolean,
    val onToggle: () -> Unit,
)

/**
 * CompositionLocal flag indicating whether monetary amounts should be masked as `****`.
 */
val LocalHideAmounts = compositionLocalOf { false }

/**
 * CompositionLocal controller exposing both the current privacy flag and its toggle callback.
 */
val LocalPrivacyMaskController = compositionLocalOf {
    PrivacyMaskController(hideAmounts = false, onToggle = {})
}

/**
 * Remembers a local [PrivacyMaskController] for standalone screens, previews, or tests.
 */
@Composable
fun rememberPrivacyMaskController(initialHidden: Boolean = false): PrivacyMaskController {
    var hidden by remember(initialHidden) { mutableStateOf(initialHidden) }
    return remember(hidden) {
        PrivacyMaskController(
            hideAmounts = hidden,
            onToggle = { hidden = !hidden },
        )
    }
}

/**
 * Provides global amount-hiding state to a Compose subtree.
 */
@Composable
fun ProvidePrivacyMask(
    hideAmounts: Boolean,
    onToggle: () -> Unit = {},
    content: @Composable () -> Unit,
) {
    val controller = remember(hideAmounts, onToggle) {
        PrivacyMaskController(hideAmounts = hideAmounts, onToggle = onToggle)
    }
    CompositionLocalProvider(
        LocalHideAmounts provides hideAmounts,
        LocalPrivacyMaskController provides controller,
        content = content,
    )
}

/**
 * Provides [controller] to a Compose subtree.
 */
@Composable
fun ProvidePrivacyMask(
    controller: PrivacyMaskController,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalHideAmounts provides controller.hideAmounts,
        LocalPrivacyMaskController provides controller,
        content = content,
    )
}

/**
 * Global "eye" icon button that toggles amount masking across the UI.
 */
@Composable
fun PrivacyEyeToggleButton(
    modifier: Modifier = Modifier,
    hideAmounts: Boolean = LocalPrivacyMaskController.current.hideAmounts,
    onToggle: () -> Unit = LocalPrivacyMaskController.current.onToggle,
    tint: Color = LocalContentColor.current,
) {
    val icon = if (hideAmounts) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility
    val description = if (hideAmounts) "显示金额" else "隐藏金额"
    val stateText = if (hideAmounts) "金额已隐藏" else "金额已显示"

    IconButton(
        onClick = onToggle,
        modifier = modifier
            .testTag(PRIVACY_EYE_TOGGLE_TAG)
            .semantics {
                role = Role.Switch
                stateDescription = stateText
            },
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = tint,
        )
    }
}

const val PRIVACY_EYE_TOGGLE_TAG: String = "nullcost_privacy_eye_toggle"

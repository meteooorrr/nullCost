package com.nullcost.feature.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nullcost.core.ui.NullCostTheme

const val PRIVACY_LOCK_DOTS_TAG: String = "privacy_lock_pin_dots"
const val PRIVACY_LOCK_KEY_0: String = "privacy_lock_key_0"
const val PRIVACY_LOCK_KEY_1: String = "privacy_lock_key_1"
const val PRIVACY_LOCK_KEY_2: String = "privacy_lock_key_2"
const val PRIVACY_LOCK_KEY_3: String = "privacy_lock_key_3"
const val PRIVACY_LOCK_KEY_4: String = "privacy_lock_key_4"
const val PRIVACY_LOCK_KEY_5: String = "privacy_lock_key_5"
const val PRIVACY_LOCK_KEY_6: String = "privacy_lock_key_6"
const val PRIVACY_LOCK_KEY_7: String = "privacy_lock_key_7"
const val PRIVACY_LOCK_KEY_8: String = "privacy_lock_key_8"
const val PRIVACY_LOCK_KEY_9: String = "privacy_lock_key_9"
const val PRIVACY_LOCK_KEY_CLEAR: String = "privacy_lock_key_clear"
const val PRIVACY_LOCK_KEY_BACKSPACE: String = "privacy_lock_key_backspace"

fun pinDigitKeyTag(digit: Int): String = "privacy_lock_key_$digit"

@Composable
internal fun PinDotIndicators(
    enteredCount: Int,
    totalCount: Int = PinHashEngine.PIN_LENGTH,
    isError: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val activeColor = if (isError) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primary
    }
    val emptyBorderColor = if (isError) {
        MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    Row(
        modifier = modifier
            .testTag(PRIVACY_LOCK_DOTS_TAG)
            .semantics {
                contentDescription = "已输入 $enteredCount / $totalCount 位 PIN 码"
            },
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(totalCount) { index ->
            val filled = index < enteredCount
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .clip(CircleShape)
                    .then(
                        if (filled) {
                            Modifier.background(activeColor)
                        } else {
                            Modifier.border(width = 1.5.dp, color = emptyBorderColor, shape = CircleShape)
                        },
                    ),
            )
        }
    }
}

@Composable
internal fun NumericPinKeypad(
    enabled: Boolean,
    onDigitClick: (Int) -> Unit,
    onClearClick: () -> Unit,
    onBackspaceClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    Column(
        modifier = modifier
            .widthIn(max = 320.dp)
            .fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PinDigitRow(digits = listOf(1, 2, 3), enabled = enabled, onDigitClick = onDigitClick)
        PinDigitRow(digits = listOf(4, 5, 6), enabled = enabled, onDigitClick = onDigitClick)
        PinDigitRow(digits = listOf(7, 8, 9), enabled = enabled, onDigitClick = onDigitClick)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            PinActionKey(
                label = "清空",
                enabled = enabled,
                onClick = onClearClick,
                modifier = Modifier
                    .weight(1f)
                    .testTag(PRIVACY_LOCK_KEY_CLEAR),
            )
            PinDigitKey(
                digit = 0,
                enabled = enabled,
                onClick = { onDigitClick(0) },
                modifier = Modifier
                    .weight(1f)
                    .testTag(PRIVACY_LOCK_KEY_0),
            )
            PinBackspaceKey(
                enabled = enabled,
                onClick = onBackspaceClick,
                modifier = Modifier
                    .weight(1f)
                    .testTag(PRIVACY_LOCK_KEY_BACKSPACE),
            )
        }
    }
}

@Composable
private fun PinDigitRow(
    digits: List<Int>,
    enabled: Boolean,
    onDigitClick: (Int) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        digits.forEach { digit ->
            PinDigitKey(
                digit = digit,
                enabled = enabled,
                onClick = { onDigitClick(digit) },
                modifier = Modifier
                    .weight(1f)
                    .testTag(pinDigitKeyTag(digit)),
            )
        }
    }
}

@Composable
private fun PinDigitKey(
    digit: Int,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(48.dp),
        shape = MaterialTheme.shapes.medium,
        color = if (enabled) {
            MaterialTheme.colorScheme.surfaceContainerLow
        } else {
            MaterialTheme.colorScheme.surfaceContainerLowest
        },
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = digit.toString(),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Medium,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                },
            )
        }
    }
}

@Composable
private fun PinActionKey(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(48.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                },
            )
        }
    }
}

@Composable
private fun PinBackspaceKey(
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(48.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.Backspace,
                contentDescription = "退格",
                tint = if (enabled) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                },
            )
        }
    }
}

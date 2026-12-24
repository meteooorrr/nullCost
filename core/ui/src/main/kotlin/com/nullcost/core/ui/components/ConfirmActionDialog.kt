package com.nullcost.core.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag

/**
 * Reusable secondary confirmation dialog for critical and destructive actions
 * (such as permanent recycle-bin deletion, backup overwrite, or batch undo).
 */
@Composable
fun ConfirmActionDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    dismissLabel: String = "取消",
    isDestructive: Boolean = false,
    icon: ImageVector? = null,
) {
    val resolvedIcon = icon ?: if (isDestructive) Icons.Outlined.WarningAmber else null

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = modifier.testTag(CONFIRM_ACTION_DIALOG_TAG),
        icon = resolvedIcon?.let { vector ->
            {
                Icon(
                    imageVector = vector,
                    contentDescription = null,
                    tint = if (isDestructive) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                )
            }
        },
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        confirmButton = {
            if (isDestructive) {
                Button(
                    onClick = onConfirm,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier.testTag(CONFIRM_ACTION_CONFIRM_TAG),
                ) {
                    Text(text = confirmLabel)
                }
            } else {
                TextButton(
                    onClick = onConfirm,
                    modifier = Modifier.testTag(CONFIRM_ACTION_CONFIRM_TAG),
                ) {
                    Text(text = confirmLabel)
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag(CONFIRM_ACTION_DISMISS_TAG),
            ) {
                Text(text = dismissLabel)
            }
        },
    )
}

const val CONFIRM_ACTION_DIALOG_TAG: String = "nullcost_confirm_action_dialog"
const val CONFIRM_ACTION_CONFIRM_TAG: String = "nullcost_confirm_action_confirm"
const val CONFIRM_ACTION_DISMISS_TAG: String = "nullcost_confirm_action_dismiss"

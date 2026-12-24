package com.nullcost.feature.ledger

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nullcost.core.ui.LocalHideAmounts
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.PrivacyEyeToggleButton
import com.nullcost.core.ui.TransactionAmountText
import com.nullcost.core.ui.components.CategoryIconBadge
import com.nullcost.core.ui.components.ConfirmActionDialog
import com.nullcost.core.ui.components.EmptyStateView

const val RECYCLE_BIN_SCREEN_TAG: String = "recycle_bin_screen"
const val RECYCLE_BIN_BACK_BUTTON_TAG: String = "recycle_bin_back_button"
const val RECYCLE_BIN_LIST_TAG: String = "recycle_bin_list"
const val RECYCLE_BIN_INFO_BANNER_TAG: String = "recycle_bin_info_banner"

fun recycleBinItemTag(transactionId: Long): String = "recycle_bin_item_$transactionId"

fun recycleBinAmountTag(transactionId: Long): String = "recycle_bin_amount_$transactionId"

fun recycleBinRestoreButtonTag(transactionId: Long): String = "recycle_bin_restore_$transactionId"

fun recycleBinPurgeButtonTag(transactionId: Long): String = "recycle_bin_purge_$transactionId"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecycleBinScreen(
    uiState: RecycleBinUiState,
    snackbarHostState: SnackbarHostState,
    onNavigateBack: () -> Unit,
    onRestoreClick: (Long) -> Unit,
    onRequestPurge: (Long) -> Unit,
    onConfirmPurge: () -> Unit,
    onDismissPurgeDialog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val titleText = if (uiState.items.isEmpty()) "回收站" else "回收站 (${uiState.items.size})"

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag(RECYCLE_BIN_SCREEN_TAG),
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag(RECYCLE_BIN_BACK_BUTTON_TAG),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "返回",
                        )
                    }
                },
                title = { Text(text = titleText) },
                actions = { PrivacyEyeToggleButton() },
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        if (uiState.items.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                EmptyStateView(
                    title = "回收站为空",
                    description = "删除的流水会暂存在这里，支持随时恢复，系统永不自动清空。",
                    icon = Icons.Outlined.DeleteOutline,
                )
            }
        } else {
            RecycleBinListContent(
                items = uiState.items,
                isActionInFlight = uiState.isActionInFlight,
                onRestoreClick = onRestoreClick,
                onRequestPurge = onRequestPurge,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )
        }
    }

    uiState.pendingPurgeItem?.let { pendingItem ->
        val hideAmounts = LocalHideAmounts.current
        ConfirmActionDialog(
            title = "确认彻底删除？",
            message = formatPurgeConfirmMessage(item = pendingItem, hideAmounts = hideAmounts),
            confirmLabel = "彻底删除",
            dismissLabel = "取消",
            isDestructive = true,
            onConfirm = {
                if (!uiState.isActionInFlight) onConfirmPurge()
            },
            onDismiss = {
                if (!uiState.isActionInFlight) onDismissPurgeDialog()
            },
        )
    }
}

@Composable
private fun RecycleBinListContent(
    items: List<RecycleBinTransactionItem>,
    isActionInFlight: Boolean,
    onRestoreClick: (Long) -> Unit,
    onRequestPurge: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    LazyColumn(
        modifier = modifier.testTag(RECYCLE_BIN_LIST_TAG),
        contentPadding = PaddingValues(
            horizontal = spacing.lg,
            vertical = spacing.md,
        ),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        item(key = "recycle_bin_retention_banner") {
            RecycleBinRetentionBanner()
        }
        items(
            items = items,
            key = { it.transaction.id },
        ) { item ->
            RecycleBinTransactionCard(
                item = item,
                enabled = !isActionInFlight,
                onRestoreClick = { onRestoreClick(item.transaction.id) },
                onRequestPurge = { onRequestPurge(item.transaction.id) },
            )
        }
    }
}

@Composable
private fun RecycleBinRetentionBanner() {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(RECYCLE_BIN_INFO_BANNER_TAG),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.md, vertical = spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = "回收站内的流水不计入统计与账户余额，系统永不自动清空，可随时一键恢复或手动彻底删除。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RecycleBinTransactionCard(
    item: RecycleBinTransactionItem,
    enabled: Boolean,
    onRestoreClick: () -> Unit,
    onRequestPurge: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val ledgerItem = item.ledgerItem
    val detailParts = buildList {
        if (ledgerItem.transaction.note.isNotBlank()) add(ledgerItem.transaction.note)
        if (ledgerItem.tagNames.isNotEmpty()) {
            add(ledgerItem.tagNames.joinToString(" ") { "#$it" })
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(recycleBinItemTag(ledgerItem.transaction.id)),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(spacing.lg),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            RecycleBinCardHeader(ledgerItem = ledgerItem)

            if (detailParts.isNotEmpty()) {
                Text(
                    text = detailParts.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = item.deletedAtLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = ledgerItem.statsStatusLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }

            HorizontalDivider(color = NullCostTheme.colors.subtleDivider)

            RecycleBinCardActions(
                transactionId = ledgerItem.transaction.id,
                enabled = enabled,
                onRestoreClick = onRestoreClick,
                onRequestPurge = onRequestPurge,
            )
        }
    }
}

@Composable
private fun RecycleBinCardActions(
    transactionId: Long,
    enabled: Boolean,
    onRestoreClick: () -> Unit,
    onRequestPurge: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(spacing.sm, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilledTonalButton(
            onClick = onRestoreClick,
            enabled = enabled,
            modifier = Modifier.testTag(recycleBinRestoreButtonTag(transactionId)),
        ) {
            Icon(
                imageVector = Icons.Outlined.Restore,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(spacing.xs))
            Text(text = "恢复")
        }
        OutlinedButton(
            onClick = onRequestPurge,
            enabled = enabled,
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = MaterialTheme.colorScheme.error,
            ),
            border = BorderStroke(
                width = 1.dp,
                color = if (enabled) {
                    MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
                } else {
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
                },
            ),
            modifier = Modifier.testTag(recycleBinPurgeButtonTag(transactionId)),
        ) {
            Icon(
                imageVector = Icons.Outlined.DeleteForever,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(spacing.xs))
            Text(text = "彻底删除")
        }
    }
}

@Composable
private fun RecycleBinCardHeader(ledgerItem: LedgerTransactionItem) {
    val spacing = NullCostTheme.spacing
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryIconBadge(
            iconKey = ledgerItem.iconKey,
            colorArgb = ledgerItem.colorArgb,
            size = 40.dp,
            iconSize = 20.dp,
        )
        Spacer(modifier = Modifier.width(spacing.md))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                Text(
                    text = ledgerItem.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (ledgerItem.isExcludedBadgeVisible) {
                    Surface(
                        shape = MaterialTheme.shapes.extraSmall,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Text(
                            text = ledgerItem.excludedBadgeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            Text(
                text = "${ledgerItem.fullDateTimeLabel} · ${ledgerItem.accountSummary}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(spacing.sm))
        TransactionAmountText(
            amount = ledgerItem.transaction.amount,
            type = ledgerItem.transaction.type,
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.testTag(recycleBinAmountTag(ledgerItem.transaction.id)),
        )
    }
}

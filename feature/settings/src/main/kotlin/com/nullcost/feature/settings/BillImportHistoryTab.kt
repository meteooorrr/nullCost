package com.nullcost.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nullcost.core.model.ImportBatch
import com.nullcost.core.model.ImportSource
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.components.EmptyStateView

@Composable
internal fun BillImportHistoryTab(
    batches: List<ImportBatch>,
    isBusy: Boolean,
    onRequestRevert: (ImportBatch) -> Unit,
    onGoToWizard: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    if (batches.isEmpty()) {
        EmptyStateView(
            title = "暂无历史账单导入记录",
            description = "完成微信、支付宝或自定义表格导入后，每个导入批次都会记录在此，支持随时整批软撤销。",
            icon = Icons.Outlined.History,
            actionLabel = "前往导入账单",
            onActionClick = onGoToWizard,
            modifier = modifier.fillMaxSize(),
        )
        return
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag(BILL_IMPORT_HISTORY_LIST_TAG),
        contentPadding = PaddingValues(horizontal = spacing.lg, vertical = spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        items(
            items = batches,
            key = { batch -> batch.id },
        ) { batch ->
            ImportBatchCard(
                batch = batch,
                isBusy = isBusy,
                onRequestRevert = { onRequestRevert(batch) },
            )
        }
    }
}

@Composable
private fun ImportBatchCard(
    batch: ImportBatch,
    isBusy: Boolean,
    onRequestRevert: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(billImportBatchCardTag(batch.id)),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(spacing.lg),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            ImportBatchHeaderRow(batch = batch)

            Text(
                text = batch.fileName,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            Text(
                text = "导入 ${batch.importedCount} 笔 · 跳过重复 ${batch.skippedDuplicateCount} 笔",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text(
                text = "导入时间：${formatBackupTimestamp(batch.createdAtEpochMillis)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            batch.revertedAtEpochMillis?.let { revertedAt ->
                Text(
                    text = "撤销时间：${formatBackupTimestamp(revertedAt)}（对应流水已软删除至回收站）",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (!batch.isReverted) {
                OutlinedButton(
                    onClick = onRequestRevert,
                    enabled = !isBusy,
                    modifier = Modifier.testTag(billImportBatchRevertButtonTag(batch.id)),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.RestoreFromTrash,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(spacing.xs))
                    Text(text = "撤销整批导入")
                }
            }
        }
    }
}

@Composable
private fun ImportBatchHeaderRow(batch: ImportBatch) {
    val spacing = NullCostTheme.spacing
    val sourceLabel = when (batch.source) {
        ImportSource.WECHAT -> "微信账单"
        ImportSource.ALIPAY -> "支付宝账单"
        ImportSource.CUSTOM_CSV -> "自定义 CSV"
        ImportSource.CUSTOM_XLSX -> "自定义 XLSX"
    }
    val statusContainerColor = if (batch.isReverted) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val statusContentColor = if (batch.isReverted) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Text(
                text = "批次 #${batch.id}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.secondaryContainer,
            ) {
                Text(
                    text = sourceLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }

        Surface(
            shape = MaterialTheme.shapes.small,
            color = statusContainerColor,
        ) {
            Text(
                text = if (batch.isReverted) "已撤销" else "生效中",
                style = MaterialTheme.typography.labelSmall,
                color = statusContentColor,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
    }
}

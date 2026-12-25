package com.nullcost.feature.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nullcost.core.ui.NullCostTheme

@Composable
internal fun BillImportSourceStep(
    selectedSource: BillImportSourceOption,
    isBusy: Boolean,
    errorMessage: String?,
    onSelectSource: (BillImportSourceOption) -> Unit,
    onPickFile: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = spacing.lg, vertical = spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        NoBalanceMutationBanner()

        Text(
            text = "第一步：选择账单来源",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )

        BillSourceOptionCard(
            title = "微信支付账单",
            subtitle = "支持官方导出的 .csv / .xlsx 账单明细，自动识别退款与不计收支中性交易",
            icon = Icons.AutoMirrored.Outlined.Chat,
            selected = selectedSource == BillImportSourceOption.WECHAT,
            onClick = { onSelectSource(BillImportSourceOption.WECHAT) },
            modifier = Modifier.testTag(BILL_IMPORT_SOURCE_WECHAT_TAG),
        )

        BillSourceOptionCard(
            title = "支付宝账单",
            subtitle = "支持 GBK / UTF-8 CSV 及 XLSX，自动过滤交易关闭/未支付/失败订单",
            icon = Icons.Outlined.AccountBalanceWallet,
            selected = selectedSource == BillImportSourceOption.ALIPAY,
            onClick = { onSelectSource(BillImportSourceOption.ALIPAY) },
            modifier = Modifier.testTag(BILL_IMPORT_SOURCE_ALIPAY_TAG),
        )

        BillSourceOptionCard(
            title = "自定义表格（CSV / XLSX）",
            subtitle = "自由映射日期、金额、收支方向、分类、商户、备注与标签列，支持多工作表",
            icon = Icons.Outlined.TableChart,
            selected = selectedSource == BillImportSourceOption.CUSTOM,
            onClick = { onSelectSource(BillImportSourceOption.CUSTOM) },
            modifier = Modifier.testTag(BILL_IMPORT_SOURCE_CUSTOM_TAG),
        )

        if (errorMessage != null) {
            ImportErrorBanner(message = errorMessage)
        }

        Spacer(modifier = Modifier.height(spacing.xs))

        Button(
            onClick = onPickFile,
            enabled = !isBusy,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(BILL_IMPORT_PICK_FILE_BUTTON_TAG),
        ) {
            Icon(
                imageVector = Icons.Outlined.UploadFile,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.size(spacing.sm))
            Text(text = "选择本地账单文件（CSV / XLSX）")
        }
    }
}

@Composable
internal fun NoBalanceMutationBanner(modifier: Modifier = Modifier) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(BILL_IMPORT_NO_BALANCE_BANNER_TAG),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Row(
            modifier = Modifier.padding(spacing.md),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Icon(
                imageVector = Icons.Outlined.Shield,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(20.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "仅补录历史流水 · 绝不改动当前账户余额",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Text(
                    text = "导入记录不绑定账户余额，原账单支付方式仅保留为可读备注；每次导入分配独立批次号，支持随时整批软撤销。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
    }
}

@Composable
private fun BillSourceOptionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    val borderColor = if (selected) MaterialTheme.colorScheme.primary else NullCostTheme.colors.subtleDivider
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
    } else {
        MaterialTheme.colorScheme.surface
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        color = containerColor,
        border = BorderStroke(width = if (selected) 1.5.dp else 1.dp, color = borderColor),
        tonalElevation = if (selected) 2.dp else 1.dp,
    ) {
        Row(
            modifier = Modifier.padding(spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            RadioButton(selected = selected, onClick = onClick)
        }
    }
}

@Composable
internal fun ImportErrorBanner(message: String) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.errorContainer,
    ) {
        Row(
            modifier = Modifier.padding(spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
    }
}

@Composable
internal fun BillImportCompletedStep(
    result: BillImportCommitResult,
    onViewHistory: () -> Unit,
    onContinueImport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = spacing.lg, vertical = spacing.xl),
        verticalArrangement = Arrangement.spacedBy(spacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(BILL_IMPORT_COMPLETED_CARD_TAG),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp,
        ) {
            Column(
                modifier = Modifier.padding(spacing.lg),
                verticalArrangement = Arrangement.spacedBy(spacing.sm),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = Icons.Outlined.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(48.dp),
                )
                Text(
                    text = "历史账单导入完成",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "批次 #${result.batchId} · ${result.fileName}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "成功补录 ${result.importedCount} 笔历史流水 · 跳过重复 ${result.skippedDuplicateCount} 笔",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (result.createdCategoryNames.isNotEmpty()) {
                    Text(
                        text = "已新建分类：${result.createdCategoryNames.joinToString("、")}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Text(
                    text = "当前所有账户余额均未被修改；如需撤回，可随时在「导入记录」页按批次整批撤销。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Button(
            onClick = onViewHistory,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(BILL_IMPORT_VIEW_HISTORY_BUTTON_TAG),
        ) {
            Text(text = "查看导入记录")
        }

        OutlinedButton(
            onClick = onContinueImport,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(BILL_IMPORT_CONTINUE_BUTTON_TAG),
        ) {
            Text(text = "继续导入其他账单")
        }
    }
}

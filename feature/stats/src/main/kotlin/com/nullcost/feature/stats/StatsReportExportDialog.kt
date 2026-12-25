package com.nullcost.feature.stats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nullcost.core.storage.SafDirectoryHealth
import com.nullcost.core.storage.SafHealthStatus
import com.nullcost.core.ui.NullCostTheme

const val STATS_EXPORT_BUTTON_TAG: String = "stats_export_button"
const val STATS_EXPORT_DIALOG_TAG: String = "stats_export_dialog"
const val STATS_EXPORT_PERIOD_TAG: String = "stats_export_period"
const val STATS_EXPORT_FILENAME_TAG: String = "stats_export_filename"
const val STATS_EXPORT_PRIVACY_SWITCH_TAG: String = "stats_export_privacy_switch"
const val STATS_EXPORT_SAF_HINT_TAG: String = "stats_export_saf_hint"
const val STATS_EXPORT_SAF_BUTTON_TAG: String = "stats_export_saf_button"
const val STATS_EXPORT_SYSTEM_SAVE_BUTTON_TAG: String = "stats_export_system_save_button"
const val STATS_EXPORT_CANCEL_BUTTON_TAG: String = "stats_export_cancel_button"
const val STATS_EXPORT_PROGRESS_TAG: String = "stats_export_progress"

@Composable
internal fun StatsReportExportDialog(
    period: StatsPeriod,
    exportState: StatsReportExportUiState,
    hasSafExporter: Boolean,
    onToggleMaskAmounts: (Boolean) -> Unit,
    onExportToSafCharts: () -> Unit,
    onExportToSystemSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val spec = StatsReportExportSpec.fromPeriod(period)
    val contentHint = if (period.granularity == StatsGranularity.MONTH) {
        "高清 PNG（1080px）· 含汇总KPI、趋势图、分类占比及月度每日分布"
    } else {
        "高清 PNG（1080px）· 含汇总KPI、同比/环比、趋势图及分类占比"
    }

    val isBusy = exportState.isExporting || exportState.isAwaitingSystemSavePicker

    AlertDialog(
        modifier = Modifier.testTag(STATS_EXPORT_DIALOG_TAG),
        onDismissRequest = {
            if (!isBusy) onDismiss()
        },
        title = {
            Text(
                text = "导出统计报表",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(spacing.md),
            ) {
                ExportPeriodSummaryBox(
                    period = period,
                    spec = spec,
                    contentHint = contentHint,
                )

                ExportPrivacyToggleRow(
                    checked = exportState.maskAmounts,
                    enabled = !isBusy,
                    onCheckedChange = onToggleMaskAmounts,
                )

                ExportSafStatusHint(
                    hasSafExporter = hasSafExporter,
                    safHealth = exportState.safHealth,
                )

                if (exportState.isExporting) {
                    ExportProgressIndicatorRow(activeTarget = exportState.activeTarget)
                }

                HorizontalDivider(color = NullCostTheme.colors.subtleDivider)

                ExportActionButtonsColumn(
                    hasSafExporter = hasSafExporter,
                    isExporting = isBusy,
                    onExportToSafCharts = onExportToSafCharts,
                    onExportToSystemSave = onExportToSystemSave,
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isBusy,
                modifier = Modifier.testTag(STATS_EXPORT_CANCEL_BUTTON_TAG),
            ) {
                Text(text = "取消")
            }
        },
    )
}

@Composable
private fun ExportPeriodSummaryBox(
    period: StatsPeriod,
    spec: StatsReportExportSpec,
    contentHint: String,
) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Text(
                text = period.label,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag(STATS_EXPORT_PERIOD_TAG),
            )
            Text(
                text = period.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "文件名：${spec.fileName}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.testTag(STATS_EXPORT_FILENAME_TAG),
            )
            Text(
                text = contentHint,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ExportPrivacyToggleRow(
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = NullCostTheme.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = "隐私打码导出（隐藏金额）",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "开启后报表中的具体金额、纵轴刻度与差额均以 **** 隐藏",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(STATS_EXPORT_PRIVACY_SWITCH_TAG),
        )
    }
}

@Composable
private fun ExportSafStatusHint(
    hasSafExporter: Boolean,
    safHealth: SafDirectoryHealth?,
) {
    val (title, detail, isWarning) = when {
        !hasSafExporter -> Triple(
            "公开存储目录未接入",
            "可直接使用下方「另存为 PNG」通过系统文件保存报表。",
            false,
        )

        safHealth == null -> Triple(
            "支持公开目录导出",
            "可只增不删写入 Documents/NullCost/charts/，重复导出自动保留历史副本。",
            false,
        )

        safHealth.status == SafHealthStatus.HEALTHY -> Triple(
            "公开目录已就绪",
            "将只增不删写入 ${safHealth.rootDisplayName ?: "NullCost"}/charts/。",
            false,
        )

        else -> Triple(
            safHealth.guidance.title,
            safHealth.guidance.reason,
            true,
        )
    }

    val containerColor = if (isWarning) {
        NullCostTheme.colors.warningContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val titleColor = if (isWarning) {
        NullCostTheme.colors.warning
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(STATS_EXPORT_SAF_HINT_TAG),
        shape = MaterialTheme.shapes.small,
        color = containerColor,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(NullCostTheme.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ExportProgressIndicatorRow(activeTarget: StatsReportExportTarget?) {
    val label = when (activeTarget) {
        StatsReportExportTarget.SAF_CHARTS -> "正在渲染并写入 NullCost/charts..."
        StatsReportExportTarget.SYSTEM_SAVE -> "正在渲染并保存 PNG 报表..."
        null -> "正在渲染高清 PNG 报表..."
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(STATS_EXPORT_PROGRESS_TAG),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NullCostTheme.spacing.sm),
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            strokeWidth = 2.dp,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ExportActionButtonsColumn(
    hasSafExporter: Boolean,
    isExporting: Boolean,
    onExportToSafCharts: () -> Unit,
    onExportToSystemSave: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(NullCostTheme.spacing.sm),
    ) {
        if (hasSafExporter) {
            Button(
                onClick = onExportToSafCharts,
                enabled = !isExporting,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(STATS_EXPORT_SAF_BUTTON_TAG),
            ) {
                Text(text = "保存到 NullCost/charts")
            }
            OutlinedButton(
                onClick = onExportToSystemSave,
                enabled = !isExporting,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(STATS_EXPORT_SYSTEM_SAVE_BUTTON_TAG),
            ) {
                Text(text = "另存为 PNG")
            }
        } else {
            Button(
                onClick = onExportToSystemSave,
                enabled = !isExporting,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(STATS_EXPORT_SYSTEM_SAVE_BUTTON_TAG),
            ) {
                Text(text = "另存为 PNG")
            }
        }
    }
}

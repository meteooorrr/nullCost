package com.nullcost.feature.settings

import android.app.Activity
import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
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
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nullcost.core.storage.MigrationBackupContract
import com.nullcost.core.storage.SafDirectoryHealth
import com.nullcost.core.storage.SafHealthStatus
import com.nullcost.core.storage.StorageDirectorySpec
import com.nullcost.core.storage.StorageSubdirectory
import com.nullcost.core.ui.LocalSuppressNextPrivacyRelock
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.components.ConfirmActionDialog
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

const val DATA_BACKUP_SCREEN_TAG: String = "data_backup_screen"
const val DATA_BACKUP_LIST_TAG: String = "data_backup_list"
const val DATA_BACKUP_SAF_STATUS_CARD_TAG: String = "data_backup_saf_status_card"
const val DATA_BACKUP_SAF_HEALTH_BADGE_TAG: String = "data_backup_saf_health_badge"
const val DATA_BACKUP_SAF_BIND_BUTTON_TAG: String = "data_backup_saf_bind_button"
const val DATA_BACKUP_SAF_REPAIR_BUTTON_TAG: String = "data_backup_saf_repair_button"
const val DATA_BACKUP_EXPORT_CSV_BUTTON_TAG: String = "data_backup_export_csv_button"
const val DATA_BACKUP_CREATE_BACKUP_BUTTON_TAG: String = "data_backup_create_backup_button"
const val DATA_BACKUP_SAVE_AS_BUTTON_TAG: String = "data_backup_save_as_button"
const val DATA_BACKUP_RESTORE_BUTTON_TAG: String = "data_backup_restore_button"

private const val MAX_DISPLAYED_BACKUP_FILES: Int = 5
private const val BYTES_PER_KIB: Long = 1024L
private const val MISSING_PICKER_ERROR: String = "未找到可用的系统文件选择器，请检查系统文档应用是否启用。"
private val BACKUP_TIME_DISPLAY_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.CHINA)

private class DataBackupLaunchers(
    val launchTreePicker: () -> Unit,
    val launchCreateDocument: (suggestedName: String) -> Unit,
    val launchOpenBackup: () -> Unit,
)

@Composable
private fun rememberDataBackupLaunchers(
    viewModel: DataBackupViewModel,
): DataBackupLaunchers {
    val context = LocalContext.current
    val suppressNextPrivacyRelock = LocalSuppressNextPrivacyRelock.current

    val treeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val uri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && uri != null) {
            viewModel.onSafDirectorySelected(uri.toString())
        }
    }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(MigrationBackupContract.MIME_TYPE_ZIP),
    ) { uri ->
        if (uri != null) {
            viewModel.writePendingManualBackupToUri(context.contentResolver, uri)
        } else {
            viewModel.clearPendingManualBackupSave()
        }
    }

    val openBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.inspectBackupFromUri(context.contentResolver, uri)
        }
    }

    return DataBackupLaunchers(
        launchTreePicker = {
            try {
                suppressNextPrivacyRelock()
                treeLauncher.launch(viewModel.buildOpenDocumentTreeIntent())
            } catch (_: ActivityNotFoundException) {
                viewModel.reportError(MISSING_PICKER_ERROR)
            }
        },
        launchCreateDocument = { suggestedName ->
            try {
                suppressNextPrivacyRelock()
                createDocumentLauncher.launch(suggestedName)
            } catch (_: ActivityNotFoundException) {
                viewModel.clearPendingManualBackupSave()
                viewModel.reportError(MISSING_PICKER_ERROR)
            }
        },
        launchOpenBackup = {
            try {
                suppressNextPrivacyRelock()
                openBackupLauncher.launch(arrayOf(MigrationBackupContract.MIME_TYPE_ZIP, "*/*"))
            } catch (_: ActivityNotFoundException) {
                viewModel.reportError(MISSING_PICKER_ERROR)
            }
        },
    )
}

@Composable
fun DataBackupRoute(
    repository: MigrationBackupRepository,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onPickSafDirectoryOverride: (() -> Unit)? = null,
    onSaveBackupAsOverride: (() -> Unit)? = null,
    onPickRestoreFileOverride: (() -> Unit)? = null,
) {
    val viewModel: DataBackupViewModel = viewModel(
        factory = DataBackupViewModel.factory(repository),
    )
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val launchers = rememberDataBackupLaunchers(viewModel = viewModel)

    LaunchedEffect(uiState.feedbackMessageId, uiState.feedbackMessage) {
        val message = uiState.feedbackMessage
        if (message != null) {
            val id = uiState.feedbackMessageId
            snackbarHostState.showSnackbar(message = message)
            viewModel.clearFeedbackMessage(id)
        }
    }

    DataBackupScreen(
        uiState = uiState,
        snackbarHostState = snackbarHostState,
        onBack = onBack,
        onBindSafDirectory = {
            onPickSafDirectoryOverride?.invoke() ?: launchers.launchTreePicker()
        },
        onRepairSubdirectories = viewModel::repairMissingSubdirectories,
        onExportYearlyCsvs = viewModel::exportYearlyCsvs,
        onCreateSafBackup = viewModel::createSafMigrationBackup,
        onSaveBackupAs = {
            if (onSaveBackupAsOverride != null) {
                onSaveBackupAsOverride()
            } else {
                viewModel.prepareBackupForManualSave(launchers.launchCreateDocument)
            }
        },
        onPickRestoreBackup = {
            onPickRestoreFileOverride?.invoke() ?: launchers.launchOpenBackup()
        },
        onConfirmRestore = viewModel::confirmPendingRestore,
        onDismissRestore = viewModel::dismissPendingRestore,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DataBackupScreen(
    uiState: DataBackupUiState,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onBindSafDirectory: () -> Unit,
    onRepairSubdirectories: () -> Unit,
    onExportYearlyCsvs: () -> Unit,
    onCreateSafBackup: () -> Unit,
    onSaveBackupAs: () -> Unit,
    onPickRestoreBackup: () -> Unit,
    onConfirmRestore: () -> Unit,
    onDismissRestore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag(DATA_BACKUP_SCREEN_TAG),
        topBar = {
            TopAppBar(
                title = { Text(text = "数据存储与迁移备份") },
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
                .padding(innerPadding)
                .testTag(DATA_BACKUP_LIST_TAG),
            contentPadding = PaddingValues(
                horizontal = spacing.lg,
                vertical = spacing.md,
            ),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            if (uiState.isBusy) {
                item(key = "busy_indicator") {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }

            item(key = "saf_status_card") {
                SafDirectoryStatusCard(
                    health = uiState.safHealth,
                    isBusy = uiState.isBusy,
                    lastCsvExportSummary = uiState.lastCsvExportSummary,
                    onBindDirectory = onBindSafDirectory,
                    onRepairSubdirectories = onRepairSubdirectories,
                    onExportYearlyCsvs = onExportYearlyCsvs,
                )
            }

            item(key = "migration_backup_card") {
                MigrationBackupActionCard(
                    health = uiState.safHealth,
                    isBusy = uiState.isBusy,
                    lastBackupSummary = uiState.lastBackupSummary,
                    existingBackupFiles = uiState.existingBackupFiles,
                    onCreateSafBackup = onCreateSafBackup,
                    onSaveBackupAs = onSaveBackupAs,
                )
            }

            item(key = "migration_restore_card") {
                MigrationRestoreActionCard(
                    isBusy = uiState.isBusy,
                    onPickRestoreBackup = onPickRestoreBackup,
                )
            }
        }
    }

    uiState.pendingRestore?.let { pending ->
        RestoreBackupConfirmDialog(
            pending = pending,
            onConfirm = onConfirmRestore,
            onDismiss = onDismissRestore,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SafDirectoryStatusCard(
    health: SafDirectoryHealth,
    isBusy: Boolean,
    lastCsvExportSummary: String?,
    onBindDirectory: () -> Unit,
    onRepairSubdirectories: () -> Unit,
    onExportYearlyCsvs: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val displayRoot = health.rootDisplayName ?: StorageDirectorySpec.RECOMMENDED_ROOT_RELATIVE_PATH

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(DATA_BACKUP_SAF_STATUS_CARD_TAG),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(spacing.lg),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FolderOpen,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "公开目录（SAF）",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                SafHealthBadge(status = health.status)
            }

            Text(
                text = "目录：$displayRoot · ${health.guidance.title}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = health.guidance.reason,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            SubdirectoryStatusChips(health = health)

            if (lastCsvExportSummary != null) {
                Text(
                    text = lastCsvExportSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            Spacer(modifier = Modifier.height(spacing.xs))
            SafDirectoryActionButtons(
                health = health,
                isBusy = isBusy,
                onBindDirectory = onBindDirectory,
                onRepairSubdirectories = onRepairSubdirectories,
                onExportYearlyCsvs = onExportYearlyCsvs,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SafDirectoryActionButtons(
    health: SafDirectoryHealth,
    isBusy: Boolean,
    onBindDirectory: () -> Unit,
    onRepairSubdirectories: () -> Unit,
    onExportYearlyCsvs: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Button(
            onClick = onBindDirectory,
            enabled = !isBusy,
            modifier = Modifier.testTag(DATA_BACKUP_SAF_BIND_BUTTON_TAG),
        ) {
            Text(text = "授权/更换目录")
        }

        if (health.guidance.canAutoRepairSubdirectories) {
            OutlinedButton(
                onClick = onRepairSubdirectories,
                enabled = !isBusy,
                modifier = Modifier.testTag(DATA_BACKUP_SAF_REPAIR_BUTTON_TAG),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Build,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.size(spacing.xs))
                Text(text = "修复缺失子目录")
            }
        }

        OutlinedButton(
            onClick = onExportYearlyCsvs,
            enabled = !isBusy && health.isWritableRootAvailable,
            modifier = Modifier.testTag(DATA_BACKUP_EXPORT_CSV_BUTTON_TAG),
        ) {
            Icon(
                imageVector = Icons.Outlined.TableChart,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.size(spacing.xs))
            Text(text = "导出年度 CSV")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubdirectoryStatusChips(health: SafDirectoryHealth) {
    val spacing = NullCostTheme.spacing
    val existingSet = health.existingSubdirectories.toSet()
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        StorageSubdirectory.entries.forEach { subdir ->
            val present = subdir in existingSet
            val containerColor = if (present) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            }
            val contentColor = if (present) {
                MaterialTheme.colorScheme.onSecondaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
            Surface(
                shape = MaterialTheme.shapes.small,
                color = containerColor,
            ) {
                Text(
                    text = "${subdir.directoryName}/",
                    style = MaterialTheme.typography.labelSmall,
                    color = contentColor,
                    modifier = Modifier.padding(horizontal = spacing.sm, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun SafHealthBadge(status: SafHealthStatus) {
    val spacing = NullCostTheme.spacing
    val (label, containerColor, contentColor) = when (status) {
        SafHealthStatus.HEALTHY -> Triple(
            "目录正常",
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
        )

        SafHealthStatus.SUBDIRECTORIES_MISSING -> Triple(
            "子目录缺失",
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
        )

        SafHealthStatus.NOT_BOUND -> Triple(
            "未绑定",
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )

        SafHealthStatus.PERMISSION_REVOKED,
        SafHealthStatus.READ_ONLY_PERMISSION,
        SafHealthStatus.DIRECTORY_UNAVAILABLE,
        -> Triple(
            "需重新授权",
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
        )
    }

    Surface(
        shape = MaterialTheme.shapes.small,
        color = containerColor,
        modifier = Modifier.testTag(DATA_BACKUP_SAF_HEALTH_BADGE_TAG),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = spacing.sm, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = if (status == SafHealthStatus.HEALTHY) {
                    Icons.Outlined.CheckCircle
                } else {
                    Icons.Outlined.WarningAmber
                },
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MigrationBackupActionCard(
    health: SafDirectoryHealth,
    isBusy: Boolean,
    lastBackupSummary: String?,
    existingBackupFiles: List<String>,
    onCreateSafBackup: () -> Unit,
    onSaveBackupAs: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(spacing.lg),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Backup,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "换机迁移一键完整备份",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            Text(
                text = "完整打包全部 11 张数据表（流水、回收站、账户、分类、标签、存款计划、借支、纠偏词典与导入批次），" +
                    "附带 SHA-256 完整性校验清单，按时间只增不删写入 backups/。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (lastBackupSummary != null) {
                Text(
                    text = lastBackupSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                verticalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                Button(
                    onClick = onCreateSafBackup,
                    enabled = !isBusy && health.isWritableRootAvailable,
                    modifier = Modifier.testTag(DATA_BACKUP_CREATE_BACKUP_BUTTON_TAG),
                ) {
                    Text(text = "一键生成迁移备份")
                }

                OutlinedButton(
                    onClick = onSaveBackupAs,
                    enabled = !isBusy,
                    modifier = Modifier.testTag(DATA_BACKUP_SAVE_AS_BUTTON_TAG),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.SaveAlt,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(spacing.xs))
                    Text(text = "导出备份包另存为")
                }
            }

            if (existingBackupFiles.isNotEmpty()) {
                ExistingBackupsList(existingBackupFiles = existingBackupFiles)
            }
        }
    }
}

@Composable
private fun ExistingBackupsList(existingBackupFiles: List<String>) {
    val spacing = NullCostTheme.spacing
    HorizontalDivider(
        modifier = Modifier.padding(vertical = spacing.xs),
        color = NullCostTheme.colors.subtleDivider,
    )
    Text(
        text = "backups/ 现有备份包（共 ${existingBackupFiles.size} 个）",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    existingBackupFiles.take(MAX_DISPLAYED_BACKUP_FILES).forEach { name ->
        Text(
            text = "• $name",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MigrationRestoreActionCard(
    isBusy: Boolean,
    onPickRestoreBackup: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(spacing.lg),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Restore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "全量校验与一键恢复",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            Text(
                text = "恢复前严格校验 ZIP 结构、版本、SHA-256 校验和与关联完整性；" +
                    "执行覆盖前会自动为当前数据库生成安全快照，防止意外数据丢失。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedButton(
                onClick = onPickRestoreBackup,
                enabled = !isBusy,
                modifier = Modifier.testTag(DATA_BACKUP_RESTORE_BUTTON_TAG),
            ) {
                Icon(
                    imageVector = Icons.Outlined.VerifiedUser,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.size(spacing.xs))
                Text(text = "选择备份包恢复")
            }
        }
    }
}

@Composable
private fun RestoreBackupConfirmDialog(
    pending: PendingBackupRestore,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val preview = pending.preview
    val counts = preview.recordCounts
    val formattedTime = formatBackupTimestamp(preview.exportedAtEpochMillis)
    val shortHash = preview.payloadSha256.take(12)
    val sizeKb = ((preview.zipByteSize + BYTES_PER_KIB - 1L) / BYTES_PER_KIB).coerceAtLeast(1L)

    val message = buildString {
        appendLine("文件：${pending.sourceDisplayName}（约 $sizeKb KB）")
        appendLine("导出时间：$formattedTime")
        appendLine("校验状态：SHA-256 校验通过（$shortHash… · Schema V${preview.databaseSchemaVersion}）")
        appendLine()
        appendLine("备份内容明细：")
        appendLine(
            "• 流水：${counts.transactions} 笔" +
                "（有效 ${counts.activeTransactions} 笔，回收站 ${counts.deletedTransactions} 笔）",
        )
        appendLine("• 账户：${counts.accounts} 个 · 分类：${counts.categories} 个 · 标签：${counts.tags} 个")
        appendLine("• 存款计划：${counts.savingsPlans} 个 · 借支：${counts.loans} 笔（还款 ${counts.loanRepayments} 笔）")
        appendLine("• 纠偏规则：${counts.correctionRules} 条 · 导入批次：${counts.importBatches} 批")
        appendLine()
        append("恢复前将自动备份当前数据快照，确认使用该备份全量覆盖当前账本？")
    }

    ConfirmActionDialog(
        title = "确认恢复迁移备份？",
        message = message,
        confirmLabel = "确认全量恢复",
        isDestructive = true,
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DataBackupUnavailableScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag(DATA_BACKUP_SCREEN_TAG),
        topBar = {
            TopAppBar(
                title = { Text(text = "数据存储与迁移备份") },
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
                text = "迁移备份服务尚未装配",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = "当前入口未注入迁移备份仓库，请在应用容器装配 MigrationBackupRepository 后使用。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

internal fun formatBackupTimestamp(
    epochMillis: Long,
    zoneId: ZoneId = ZoneId.systemDefault(),
): String = Instant.ofEpochMilli(epochMillis)
    .atZone(zoneId)
    .format(BACKUP_TIME_DISPLAY_FORMATTER)

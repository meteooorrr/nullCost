package com.nullcost.feature.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.ThemeController
import com.nullcost.core.ui.ThemePreferences
import com.nullcost.core.ui.components.ConfirmActionDialog

const val SETTINGS_ROUTE: String = "settings"
const val SETTINGS_HUB_TAG: String = "settings_hub_screen"
const val SETTINGS_ENTRY_CATEGORIES_TAG: String = "settings_entry_categories"
const val SETTINGS_ENTRY_TAGS_TAG: String = "settings_entry_tags"
const val SETTINGS_ENTRY_APPEARANCE_TAG: String = "settings_entry_appearance"
const val SETTINGS_ENTRY_BILL_IMPORT_TAG: String = "settings_entry_bill_import"
const val SETTINGS_ENTRY_BACKUP_TAG: String = "settings_entry_backup"
const val SETTINGS_ENTRY_PRIVACY_LOCK_TAG: String = "settings_entry_privacy_lock"
const val SETTINGS_BACK_BUTTON_TAG: String = "settings_back_button"

private enum class SettingsSection {
    HUB,
    CATEGORIES,
    TAGS,
    APPEARANCE,
    BILL_IMPORT,
    DATA_BACKUP,
    PRIVACY_LOCK,
}

@Composable
fun SettingsRoute(
    modifier: Modifier = Modifier,
    repository: CategoryTagRepository? = null,
    billImportRepository: BillImportRepository? = null,
    migrationBackupRepository: MigrationBackupRepository? = null,
    privacyLockController: PrivacyLockController? = null,
    biometricGateway: BiometricAuthGateway? = null,
    themeController: ThemeController? = null,
) {
    if (repository == null) {
        SettingsFallbackHub(modifier = modifier)
        return
    }

    val viewModel: CategoryTagManagementViewModel = viewModel(
        factory = CategoryTagManagementViewModel.factory(repository),
    )
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    var currentSection by rememberSaveable { mutableStateOf(SettingsSection.HUB) }

    BackHandler(enabled = currentSection != SettingsSection.HUB) {
        currentSection = SettingsSection.HUB
    }

    LaunchedEffect(uiState.feedbackMessage) {
        val message = uiState.feedbackMessage
        if (message != null) {
            snackbarHostState.showSnackbar(message = message)
            viewModel.clearFeedbackMessage()
        }
    }

    SettingsSectionContent(
        currentSection = currentSection,
        uiState = uiState,
        snackbarHostState = snackbarHostState,
        viewModel = viewModel,
        billImportRepository = billImportRepository,
        migrationBackupRepository = migrationBackupRepository,
        privacyLockController = privacyLockController,
        biometricGateway = biometricGateway,
        themeController = themeController,
        onNavigateSection = { currentSection = it },
        modifier = modifier,
    )

    SettingsManagementDialogs(
        uiState = uiState,
        viewModel = viewModel,
    )
}

@Composable
private fun SettingsSectionContent(
    currentSection: SettingsSection,
    uiState: CategoryTagUiState,
    snackbarHostState: SnackbarHostState,
    viewModel: CategoryTagManagementViewModel,
    billImportRepository: BillImportRepository?,
    migrationBackupRepository: MigrationBackupRepository?,
    privacyLockController: PrivacyLockController?,
    biometricGateway: BiometricAuthGateway?,
    themeController: ThemeController?,
    onNavigateSection: (SettingsSection) -> Unit,
    modifier: Modifier = Modifier,
) {
    val privacyLockState = privacyLockController?.state?.collectAsState()?.value
    val themePreferences = themeController?.preferences?.collectAsState()?.value

    when (currentSection) {
        SettingsSection.HUB -> SettingsHubScreen(
            uiState = uiState,
            privacyLockState = privacyLockState,
            themePreferences = themePreferences,
            snackbarHostState = snackbarHostState,
            onOpenCategories = { onNavigateSection(SettingsSection.CATEGORIES) },
            onOpenTags = { onNavigateSection(SettingsSection.TAGS) },
            onOpenAppearance = { onNavigateSection(SettingsSection.APPEARANCE) },
            onOpenBillImport = { onNavigateSection(SettingsSection.BILL_IMPORT) },
            onOpenDataBackup = { onNavigateSection(SettingsSection.DATA_BACKUP) },
            onOpenPrivacyLock = { onNavigateSection(SettingsSection.PRIVACY_LOCK) },
            modifier = modifier,
        )

        SettingsSection.CATEGORIES -> CategoryManagementScreen(
            uiState = uiState,
            snackbarHostState = snackbarHostState,
            onBack = { onNavigateSection(SettingsSection.HUB) },
            onSelectType = viewModel::selectCategoryType,
            onAddCategory = { viewModel.openCategoryEditor(existing = null) },
            onEditCategory = { viewModel.openCategoryEditor(existing = it) },
            onMoveCategory = viewModel::moveCategory,
            onArchiveCategory = { viewModel.requestArchiveCategory(it) },
            onRestoreCategory = viewModel::restoreCategory,
            modifier = modifier,
        )

        SettingsSection.TAGS -> TagManagementScreen(
            uiState = uiState,
            snackbarHostState = snackbarHostState,
            onBack = { onNavigateSection(SettingsSection.HUB) },
            onAddTag = { viewModel.openTagEditor(existing = null) },
            onEditTag = { viewModel.openTagEditor(existing = it) },
            onMoveTag = viewModel::moveTag,
            onArchiveTag = { viewModel.requestArchiveTag(it) },
            onRestoreTag = viewModel::restoreTag,
            onDeleteTag = viewModel::requestPermanentDeleteTag,
            modifier = modifier,
        )

        SettingsSection.APPEARANCE -> SettingsAppearanceSection(
            themeController = themeController,
            onBack = { onNavigateSection(SettingsSection.HUB) },
            modifier = modifier,
        )

        SettingsSection.BILL_IMPORT -> SettingsBillImportSection(
            billImportRepository = billImportRepository,
            onBack = { onNavigateSection(SettingsSection.HUB) },
            modifier = modifier,
        )

        SettingsSection.DATA_BACKUP -> SettingsDataBackupSection(
            migrationBackupRepository = migrationBackupRepository,
            onBack = { onNavigateSection(SettingsSection.HUB) },
            modifier = modifier,
        )

        SettingsSection.PRIVACY_LOCK -> SettingsPrivacyLockSection(
            privacyLockController = privacyLockController,
            biometricGateway = biometricGateway,
            onBack = { onNavigateSection(SettingsSection.HUB) },
            modifier = modifier,
        )
    }
}

@Composable
private fun SettingsAppearanceSection(
    themeController: ThemeController?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val controller = themeController ?: remember { ThemeController() }
    AppearanceSettingsRoute(
        controller = controller,
        onBack = onBack,
        modifier = modifier,
    )
}

@Composable
private fun SettingsBillImportSection(
    billImportRepository: BillImportRepository?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (billImportRepository != null) {
        BillImportRoute(repository = billImportRepository, onBack = onBack, modifier = modifier)
    } else {
        BillImportUnavailableScreen(onBack = onBack, modifier = modifier)
    }
}

@Composable
private fun SettingsDataBackupSection(
    migrationBackupRepository: MigrationBackupRepository?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (migrationBackupRepository != null) {
        DataBackupRoute(repository = migrationBackupRepository, onBack = onBack, modifier = modifier)
    } else {
        DataBackupUnavailableScreen(onBack = onBack, modifier = modifier)
    }
}

@Composable
private fun SettingsPrivacyLockSection(
    privacyLockController: PrivacyLockController?,
    biometricGateway: BiometricAuthGateway?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (privacyLockController != null) {
        PrivacyLockSettingsRoute(
            controller = privacyLockController,
            biometricGateway = biometricGateway ?: remember { BiometricAuthBridge() },
            onBack = onBack,
            modifier = modifier,
        )
    } else {
        PrivacyLockUnavailableScreen(onBack = onBack, modifier = modifier)
    }
}

@Composable
private fun SettingsManagementDialogs(
    uiState: CategoryTagUiState,
    viewModel: CategoryTagManagementViewModel,
) {
    uiState.categoryEditor?.let { editor ->
        CategoryEditorDialog(
            editor = editor,
            onNameChange = { viewModel.updateCategoryEditor(name = it) },
            onIconSelect = { viewModel.updateCategoryEditor(iconKey = it) },
            onColorSelect = { viewModel.updateCategoryEditor(colorArgb = it) },
            onSave = viewModel::saveCategoryEditor,
            onDismiss = viewModel::dismissEditor,
        )
    }

    uiState.tagEditor?.let { editor ->
        TagEditorDialog(
            editor = editor,
            onNameChange = { viewModel.updateTagEditor(name = it) },
            onColorSelect = { viewModel.updateTagEditor(colorArgb = it) },
            onSave = viewModel::saveTagEditor,
            onDismiss = viewModel::dismissEditor,
        )
    }

    uiState.pendingArchiveCategory?.let { category ->
        ConfirmActionDialog(
            title = "停用分类「${category.name}」？",
            message = "停用后将从快捷记账列表中隐藏，但历史流水记录与统计报表完全不受影响，随时可恢复启用。",
            confirmLabel = "确认停用",
            onConfirm = viewModel::confirmArchiveCategory,
            onDismiss = { viewModel.requestArchiveCategory(null) },
        )
    }

    uiState.pendingArchiveTag?.let { tag ->
        ConfirmActionDialog(
            title = "停用标签「${tag.name}」？",
            message = "停用后将不再出现在新建标签选项中，已关联的历史流水不受影响，随时可恢复启用。",
            confirmLabel = "确认停用",
            onConfirm = viewModel::confirmArchiveTag,
            onDismiss = { viewModel.requestArchiveTag(null) },
        )
    }

    uiState.pendingPermanentDeleteTag?.let { pending ->
        val deleteMessage = if (pending.linkedTransactionCount > 0) {
            "该标签当前关联了 ${pending.linkedTransactionCount} 笔历史账单（含回收站）。" +
                "永久删除后将自动解除这些账单上的该标签（不会删除账单本身），且操作无法恢复。"
        } else {
            "该标签未关联任何账单。永久删除后将彻底移除且无法恢复，请确认是否继续。"
        }
        ConfirmActionDialog(
            title = "永久删除标签「${pending.tag.name}」？",
            message = deleteMessage,
            confirmLabel = "永久删除",
            isDestructive = true,
            onConfirm = viewModel::confirmPermanentDeleteTag,
            onDismiss = { viewModel.requestPermanentDeleteTag(null) },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsHubScreen(
    uiState: CategoryTagUiState,
    privacyLockState: PrivacyLockState?,
    themePreferences: ThemePreferences?,
    snackbarHostState: SnackbarHostState,
    onOpenCategories: () -> Unit,
    onOpenTags: () -> Unit,
    onOpenAppearance: () -> Unit,
    onOpenBillImport: () -> Unit,
    onOpenDataBackup: () -> Unit,
    onOpenPrivacyLock: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    val tagSubtitle = if (uiState.activeTags.isEmpty()) {
        "暂无启用标签，点击新增"
    } else {
        "已启用 ${uiState.activeTags.size} 个标签"
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag(SETTINGS_HUB_TAG),
        topBar = {
            TopAppBar(title = { Text(text = "设置") })
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.lg, vertical = spacing.sm),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            SettingsLedgerConfigSection(
                uiState = uiState,
                tagSubtitle = tagSubtitle,
                themePreferences = themePreferences,
                onOpenCategories = onOpenCategories,
                onOpenTags = onOpenTags,
                onOpenAppearance = onOpenAppearance,
            )

            SettingsPrivacySecuritySection(
                privacyLockState = privacyLockState,
                onOpenPrivacyLock = onOpenPrivacyLock,
            )

            SettingsDataMigrationSection(
                onOpenBillImport = onOpenBillImport,
                onOpenDataBackup = onOpenDataBackup,
            )

            OfflinePrivacyBanner()
        }
    }
}

@Composable
private fun SettingsLedgerConfigSection(
    uiState: CategoryTagUiState,
    tagSubtitle: String,
    themePreferences: ThemePreferences?,
    onOpenCategories: () -> Unit,
    onOpenTags: () -> Unit,
    onOpenAppearance: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val activeTheme = themePreferences ?: ThemePreferences()
    Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        Text(
            text = "账本与外观",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp,
        ) {
            Column {
                SettingsEntryRow(
                    icon = Icons.Outlined.Category,
                    title = "快捷分类管理",
                    subtitle = "支出 ${uiState.activeExpenseCount} 项 · 收入 ${uiState.activeIncomeCount} 项",
                    onClick = onOpenCategories,
                    modifier = Modifier.testTag(SETTINGS_ENTRY_CATEGORIES_TAG),
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = spacing.lg),
                    color = NullCostTheme.colors.subtleDivider,
                )
                SettingsEntryRow(
                    icon = Icons.AutoMirrored.Outlined.Label,
                    title = "可选标签管理",
                    subtitle = tagSubtitle,
                    onClick = onOpenTags,
                    modifier = Modifier.testTag(SETTINGS_ENTRY_TAGS_TAG),
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = spacing.lg),
                    color = NullCostTheme.colors.subtleDivider,
                )
                SettingsEntryRow(
                    icon = Icons.Outlined.Palette,
                    title = "外观与主题",
                    subtitle = "${activeTheme.preset.displayName} · ${activeTheme.mode.displayName}",
                    onClick = onOpenAppearance,
                    modifier = Modifier.testTag(SETTINGS_ENTRY_APPEARANCE_TAG),
                )
            }
        }
    }
}

@Composable
private fun SettingsPrivacySecuritySection(
    privacyLockState: PrivacyLockState?,
    onOpenPrivacyLock: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val lockStatusText = when {
        privacyLockState?.isLockEnabled == true && privacyLockState.flagSecureEnabled ->
            "已开启 · PIN / 生物识别 · 防截屏已开启"

        privacyLockState?.isLockEnabled == true ->
            "已开启 · 本地生物识别 / PIN 码保护"

        privacyLockState?.flagSecureEnabled == true ->
            "未开启 · 防截屏与缩略图隐藏已开启"

        else -> "未开启 · 本地指纹/面部与 PIN 码保护"
    }

    Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        Text(
            text = "安全与隐私",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp,
        ) {
            SettingsEntryRow(
                icon = Icons.Outlined.Lock,
                title = "隐私锁与防截屏",
                subtitle = lockStatusText,
                onClick = onOpenPrivacyLock,
                modifier = Modifier.testTag(SETTINGS_ENTRY_PRIVACY_LOCK_TAG),
            )
        }
    }
}

@Composable
private fun SettingsDataMigrationSection(
    onOpenBillImport: () -> Unit,
    onOpenDataBackup: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        Text(
            text = "数据与迁移",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp,
        ) {
            Column {
                SettingsEntryRow(
                    icon = Icons.Outlined.UploadFile,
                    title = "历史账单导入",
                    subtitle = "微信 / 支付宝 / 自定义表格 · 仅补录流水、支持按批次撤销",
                    onClick = onOpenBillImport,
                    modifier = Modifier.testTag(SETTINGS_ENTRY_BILL_IMPORT_TAG),
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = spacing.lg),
                    color = NullCostTheme.colors.subtleDivider,
                )
                SettingsEntryRow(
                    icon = Icons.Outlined.Backup,
                    title = "数据存储与迁移备份",
                    subtitle = "公开目录 SAF · 年度 CSV · 一键备份与全量恢复",
                    onClick = onOpenDataBackup,
                    modifier = Modifier.testTag(SETTINGS_ENTRY_BACKUP_TAG),
                )
            }
        }
    }
}

@Composable
private fun SettingsEntryRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = spacing.lg, vertical = spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        Surface(
            modifier = Modifier.size(40.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun OfflinePrivacyBanner() {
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
                text = "100% 离线本地存储 · 停用分类或标签仅隐藏入口，不影响历史账单统计",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SettingsFallbackHub(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag(SETTINGS_HUB_TAG),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = "nullCost · 设置")
    }
}

package com.nullcost.feature.assets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nullcost.core.model.Account
import com.nullcost.core.model.Money
import com.nullcost.core.model.SavingsPlan
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.PrivacyEyeToggleButton
import com.nullcost.core.ui.components.EmptyStateView

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssetsScreen(
    uiState: AssetsUiState,
    snackbarHostState: SnackbarHostState,
    onAddAccount: () -> Unit,
    onCalibrateAccount: (Account) -> Unit,
    onEditAccount: (Account) -> Unit,
    onRequestArchiveAccount: (Account) -> Unit,
    onRestoreAccount: (Account) -> Unit,
    onToggleArchivedSection: () -> Unit,
    modifier: Modifier = Modifier,
    selectedTab: AssetsTab = AssetsTab.ACCOUNTS,
    onSelectTab: (AssetsTab) -> Unit = {},
    savingsPlanUiState: SavingsPlanUiState = SavingsPlanUiState(isLoading = false),
    onAddSavingsPlan: () -> Unit = {},
    onEditSavingsPlan: (SavingsPlan) -> Unit = {},
    onRequestArchiveSavingsPlan: (SavingsPlan) -> Unit = {},
    onRestoreSavingsPlan: (SavingsPlan) -> Unit = {},
    onToggleArchivedSavingsPlans: () -> Unit = {},
) {
    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag(ASSETS_SCREEN_TAG),
        topBar = {
            TopAppBar(
                title = { Text(text = "资产") },
                actions = { PrivacyEyeToggleButton() },
            )
        },
        floatingActionButton = {
            AssetsFloatingActionButton(
                selectedTab = selectedTab,
                onAddAccount = onAddAccount,
                onAddSavingsPlan = onAddSavingsPlan,
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        if (uiState.isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )
        } else {
            AssetsContentList(
                uiState = uiState,
                selectedTab = selectedTab,
                onSelectTab = onSelectTab,
                savingsPlanUiState = savingsPlanUiState,
                onAddAccount = onAddAccount,
                onCalibrateAccount = onCalibrateAccount,
                onEditAccount = onEditAccount,
                onRequestArchiveAccount = onRequestArchiveAccount,
                onRestoreAccount = onRestoreAccount,
                onToggleArchivedSection = onToggleArchivedSection,
                onAddSavingsPlan = onAddSavingsPlan,
                onEditSavingsPlan = onEditSavingsPlan,
                onRequestArchiveSavingsPlan = onRequestArchiveSavingsPlan,
                onRestoreSavingsPlan = onRestoreSavingsPlan,
                onToggleArchivedSavingsPlans = onToggleArchivedSavingsPlans,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )
        }
    }
}

@Composable
private fun AssetsFloatingActionButton(
    selectedTab: AssetsTab,
    onAddAccount: () -> Unit,
    onAddSavingsPlan: () -> Unit,
) {
    if (selectedTab == AssetsTab.ACCOUNTS) {
        ExtendedFloatingActionButton(
            onClick = onAddAccount,
            icon = { Icon(imageVector = Icons.Outlined.Add, contentDescription = null) },
            text = { Text(text = "新增账户") },
            modifier = Modifier.testTag(ASSETS_ADD_FAB_TAG),
        )
    } else {
        ExtendedFloatingActionButton(
            onClick = onAddSavingsPlan,
            icon = { Icon(imageVector = Icons.Outlined.Add, contentDescription = null) },
            text = { Text(text = "新建计划") },
            modifier = Modifier.testTag(SAVINGS_PLAN_ADD_FAB_TAG),
        )
    }
}

@Composable
private fun AssetsContentList(
    uiState: AssetsUiState,
    selectedTab: AssetsTab,
    onSelectTab: (AssetsTab) -> Unit,
    savingsPlanUiState: SavingsPlanUiState,
    onAddAccount: () -> Unit,
    onCalibrateAccount: (Account) -> Unit,
    onEditAccount: (Account) -> Unit,
    onRequestArchiveAccount: (Account) -> Unit,
    onRestoreAccount: (Account) -> Unit,
    onToggleArchivedSection: () -> Unit,
    onAddSavingsPlan: () -> Unit,
    onEditSavingsPlan: (SavingsPlan) -> Unit,
    onRequestArchiveSavingsPlan: (SavingsPlan) -> Unit,
    onRestoreSavingsPlan: (SavingsPlan) -> Unit,
    onToggleArchivedSavingsPlans: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    LazyColumn(
        modifier = modifier.testTag(ASSETS_LIST_TAG),
        contentPadding = PaddingValues(
            start = spacing.lg,
            top = spacing.md,
            end = spacing.lg,
            bottom = 96.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        item(key = "net_worth_summary") {
            NetWorthSummaryCard(
                summary = uiState.netWorthSummary,
                excludedFromNetWorthCount = uiState.excludedFromNetWorthCount,
                activeUnsettledLoanCount = uiState.activeUnsettledLoanCount,
            )
        }

        item(key = "assets_tab_switcher") {
            AssetsSectionTabSwitcher(
                selectedTab = selectedTab,
                activePlanCount = savingsPlanUiState.activePlans.size,
                onSelectTab = onSelectTab,
            )
        }

        if (selectedTab == AssetsTab.ACCOUNTS) {
            accountTabItems(
                uiState = uiState,
                topSpacing = spacing.sm,
                actions = AccountTabActions(
                    onAddAccount = onAddAccount,
                    onCalibrateAccount = onCalibrateAccount,
                    onEditAccount = onEditAccount,
                    onRequestArchiveAccount = onRequestArchiveAccount,
                    onRestoreAccount = onRestoreAccount,
                    onToggleArchivedSection = onToggleArchivedSection,
                ),
            )
        } else {
            savingsPlanTabItems(
                savingsPlanUiState = savingsPlanUiState,
                topSpacing = spacing.sm,
                onAddSavingsPlan = onAddSavingsPlan,
                onEditSavingsPlan = onEditSavingsPlan,
                onRequestArchiveSavingsPlan = onRequestArchiveSavingsPlan,
                onRestoreSavingsPlan = onRestoreSavingsPlan,
                onToggleArchivedSavingsPlans = onToggleArchivedSavingsPlans,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AssetsSectionTabSwitcher(
    selectedTab: AssetsTab,
    activePlanCount: Int,
    onSelectTab: (AssetsTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val plansLabel = if (activePlanCount > 0) "存款计划 ($activePlanCount)" else "存款计划"
    SingleChoiceSegmentedButtonRow(
        modifier = modifier.fillMaxWidth(),
    ) {
        SegmentedButton(
            selected = selectedTab == AssetsTab.ACCOUNTS,
            onClick = { onSelectTab(AssetsTab.ACCOUNTS) },
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
            modifier = Modifier.testTag(ASSETS_TAB_ACCOUNTS_TAG),
            label = {
                Text(
                    text = "账户明细",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
        )
        SegmentedButton(
            selected = selectedTab == AssetsTab.SAVINGS_PLANS,
            onClick = { onSelectTab(AssetsTab.SAVINGS_PLANS) },
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
            modifier = Modifier.testTag(ASSETS_TAB_SAVINGS_PLANS_TAG),
            label = {
                Text(
                    text = plansLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
        )
    }
}

private fun LazyListScope.accountTabItems(
    uiState: AssetsUiState,
    topSpacing: Dp,
    actions: AccountTabActions,
) {
    if (!uiState.isLoading && !uiState.hasActiveAccounts) {
        item(key = "empty_state") {
            EmptyStateView(
                title = "暂无账户",
                description = "添加银行卡、支付宝、微信、现金或信用卡，按资产与负债分组查看当前明细余额",
                icon = Icons.Outlined.AccountBalanceWallet,
                actionLabel = "新增账户",
                onActionClick = actions.onAddAccount,
            )
        }
    }

    activeAccountGroupItems(
        accounts = uiState.assetAccounts,
        total = uiState.assetGroupTotal,
        isLiability = false,
        onCalibrateAccount = actions.onCalibrateAccount,
        onEditAccount = actions.onEditAccount,
        onRequestArchiveAccount = actions.onRequestArchiveAccount,
    )

    activeAccountGroupItems(
        accounts = uiState.liabilityAccounts,
        total = uiState.liabilityGroupTotal,
        isLiability = true,
        onCalibrateAccount = actions.onCalibrateAccount,
        onEditAccount = actions.onEditAccount,
        onRequestArchiveAccount = actions.onRequestArchiveAccount,
    )

    archivedAccountsSection(
        archivedAccounts = uiState.archivedAccounts,
        expanded = uiState.isArchivedExpanded,
        topSpacing = topSpacing,
        onToggle = actions.onToggleArchivedSection,
        onRestoreAccount = actions.onRestoreAccount,
    )
}

private fun LazyListScope.savingsPlanTabItems(
    savingsPlanUiState: SavingsPlanUiState,
    topSpacing: Dp,
    onAddSavingsPlan: () -> Unit,
    onEditSavingsPlan: (SavingsPlan) -> Unit,
    onRequestArchiveSavingsPlan: (SavingsPlan) -> Unit,
    onRestoreSavingsPlan: (SavingsPlan) -> Unit,
    onToggleArchivedSavingsPlans: () -> Unit,
) {
    if (!savingsPlanUiState.isLoading && !savingsPlanUiState.hasActivePlans) {
        item(key = "savings_plans_empty_state") {
            EmptyStateView(
                title = "暂无存款计划",
                description = "创建多个专项储蓄目标，自由勾选计入账户，自动追踪完成进度与月均储蓄缺口",
                icon = Icons.Outlined.Savings,
                actionLabel = "新建计划",
                onActionClick = onAddSavingsPlan,
            )
        }
    }

    if (savingsPlanUiState.hasActivePlans) {
        item(key = "savings_plans_overview_banner") {
            SavingsPlanOverviewBanner(
                activeCount = savingsPlanUiState.activePlans.size,
                completedCount = savingsPlanUiState.completedPlanCount,
                overdueCount = savingsPlanUiState.overduePlanCount,
            )
        }
        items(
            items = savingsPlanUiState.activePlans,
            key = { "savings_plan_${it.plan.id}" },
        ) { item ->
            SavingsPlanCard(
                item = item,
                onEdit = { onEditSavingsPlan(item.plan) },
                onArchive = { onRequestArchiveSavingsPlan(item.plan) },
            )
        }
    }

    archivedSavingsPlansSection(
        archivedPlans = savingsPlanUiState.archivedPlans,
        expanded = savingsPlanUiState.isArchivedExpanded,
        topSpacing = topSpacing,
        onToggle = onToggleArchivedSavingsPlans,
        onRestorePlan = onRestoreSavingsPlan,
    )
}

private fun LazyListScope.activeAccountGroupItems(
    accounts: List<Account>,
    total: Money,
    isLiability: Boolean,
    onCalibrateAccount: (Account) -> Unit,
    onEditAccount: (Account) -> Unit,
    onRequestArchiveAccount: (Account) -> Unit,
) {
    if (accounts.isEmpty()) return
    val keyPrefix = if (isLiability) "liability" else "asset"
    val headerTitle = if (isLiability) {
        "负债账户 · ${accounts.size}个"
    } else {
        "资产账户 · ${accounts.size}个"
    }
    val headerTag = if (isLiability) ASSETS_LIABILITY_GROUP_HEADER_TAG else ASSETS_ASSET_GROUP_HEADER_TAG
    val totalTag = if (isLiability) ASSETS_LIABILITY_GROUP_TOTAL_TAG else ASSETS_ASSET_GROUP_TOTAL_TAG

    item(key = "${keyPrefix}_group_header") {
        AccountGroupHeader(
            title = headerTitle,
            total = total,
            isLiability = isLiability,
            headerTag = headerTag,
            totalTag = totalTag,
        )
    }
    items(
        items = accounts,
        key = { "${keyPrefix}_${it.id}" },
    ) { account ->
        ActiveAccountCard(
            account = account,
            onCalibrate = { onCalibrateAccount(account) },
            onEdit = { onEditAccount(account) },
            onArchive = { onRequestArchiveAccount(account) },
        )
    }
}

private fun LazyListScope.archivedAccountsSection(
    archivedAccounts: List<Account>,
    expanded: Boolean,
    topSpacing: Dp,
    onToggle: () -> Unit,
    onRestoreAccount: (Account) -> Unit,
) {
    if (archivedAccounts.isEmpty()) return
    item(key = "archived_section_header") {
        ArchivedSectionHeader(
            count = archivedAccounts.size,
            expanded = expanded,
            onToggle = onToggle,
            modifier = Modifier.padding(top = topSpacing),
        )
    }
    if (expanded) {
        items(
            items = archivedAccounts,
            key = { "archived_${it.id}" },
        ) { account ->
            ArchivedAccountCard(
                account = account,
                onRestore = { onRestoreAccount(account) },
            )
        }
    }
}

private fun LazyListScope.archivedSavingsPlansSection(
    archivedPlans: List<SavingsPlanItemUiModel>,
    expanded: Boolean,
    topSpacing: Dp,
    onToggle: () -> Unit,
    onRestorePlan: (SavingsPlan) -> Unit,
) {
    if (archivedPlans.isEmpty()) return
    item(key = "archived_savings_plans_header") {
        ArchivedSavingsPlanSectionHeader(
            count = archivedPlans.size,
            expanded = expanded,
            onToggle = onToggle,
            modifier = Modifier.padding(top = topSpacing),
        )
    }
    if (expanded) {
        items(
            items = archivedPlans,
            key = { "archived_savings_plan_${it.plan.id}" },
        ) { item ->
            ArchivedSavingsPlanCard(
                item = item,
                onRestore = { onRestorePlan(item.plan) },
            )
        }
    }
}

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
import androidx.compose.material.icons.outlined.Handshake
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nullcost.core.model.Account
import com.nullcost.core.model.LoanDirection
import com.nullcost.core.model.LoanRecord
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
    onRequestPermanentDeleteAccount: (Account) -> Unit = {},
    selectedTab: AssetsTab = AssetsTab.ACCOUNTS,
    onSelectTab: (AssetsTab) -> Unit = {},
    savingsPlanUiState: SavingsPlanUiState = SavingsPlanUiState(isLoading = false),
    onAddSavingsPlan: () -> Unit = {},
    onEditSavingsPlan: (SavingsPlan) -> Unit = {},
    onRequestArchiveSavingsPlan: (SavingsPlan) -> Unit = {},
    onRestoreSavingsPlan: (SavingsPlan) -> Unit = {},
    onToggleArchivedSavingsPlans: () -> Unit = {},
    loanUiState: LoanUiState = LoanUiState(isLoading = false),
    onSelectLoanFilter: (LoanDirectionFilter) -> Unit = {},
    onAddLoan: () -> Unit = {},
    onRepayLoan: (LoanRecord) -> Unit = {},
    onOpenLoanDetail: (Long) -> Unit = {},
    onEditLoan: (LoanRecord) -> Unit = {},
    onRequestDeleteLoan: (LoanRecord) -> Unit = {},
    onRestoreLoan: (LoanRecord) -> Unit = {},
    onToggleSettledLoans: () -> Unit = {},
    onToggleDeletedLoans: () -> Unit = {},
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
            if (!uiState.isLoading) {
                AssetsFloatingActionButton(
                    selectedTab = selectedTab,
                    onAddAccount = onAddAccount,
                    onAddSavingsPlan = onAddSavingsPlan,
                    onAddLoan = onAddLoan,
                )
            }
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
                loanUiState = loanUiState,
                onAddAccount = onAddAccount,
                onCalibrateAccount = onCalibrateAccount,
                onEditAccount = onEditAccount,
                onRequestArchiveAccount = onRequestArchiveAccount,
                onRestoreAccount = onRestoreAccount,
                onRequestPermanentDeleteAccount = onRequestPermanentDeleteAccount,
                onToggleArchivedSection = onToggleArchivedSection,
                onAddSavingsPlan = onAddSavingsPlan,
                onEditSavingsPlan = onEditSavingsPlan,
                onRequestArchiveSavingsPlan = onRequestArchiveSavingsPlan,
                onRestoreSavingsPlan = onRestoreSavingsPlan,
                onToggleArchivedSavingsPlans = onToggleArchivedSavingsPlans,
                loanActions = LoanTabActions(
                    onSelectFilter = onSelectLoanFilter,
                    onAddLoan = onAddLoan,
                    onRepayLoan = onRepayLoan,
                    onOpenLoanDetail = onOpenLoanDetail,
                    onEditLoan = onEditLoan,
                    onRequestDeleteLoan = onRequestDeleteLoan,
                    onRestoreLoan = onRestoreLoan,
                    onToggleSettledLoans = onToggleSettledLoans,
                    onToggleDeletedLoans = onToggleDeletedLoans,
                ),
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
    onAddLoan: () -> Unit,
) {
    when (selectedTab) {
        AssetsTab.ACCOUNTS -> ExtendedFloatingActionButton(
            onClick = onAddAccount,
            icon = { Icon(imageVector = Icons.Outlined.Add, contentDescription = null) },
            text = { Text(text = "新增账户") },
            modifier = Modifier.testTag(ASSETS_ADD_FAB_TAG),
        )

        AssetsTab.SAVINGS_PLANS -> ExtendedFloatingActionButton(
            onClick = onAddSavingsPlan,
            icon = { Icon(imageVector = Icons.Outlined.Add, contentDescription = null) },
            text = { Text(text = "新建计划") },
            modifier = Modifier.testTag(SAVINGS_PLAN_ADD_FAB_TAG),
        )

        AssetsTab.LOANS -> ExtendedFloatingActionButton(
            onClick = onAddLoan,
            icon = { Icon(imageVector = Icons.Outlined.Add, contentDescription = null) },
            text = { Text(text = "记一笔借支") },
            modifier = Modifier.testTag(LOAN_ADD_FAB_TAG),
        )
    }
}

@Composable
private fun AssetsContentList(
    uiState: AssetsUiState,
    selectedTab: AssetsTab,
    onSelectTab: (AssetsTab) -> Unit,
    savingsPlanUiState: SavingsPlanUiState,
    loanUiState: LoanUiState,
    onAddAccount: () -> Unit,
    onCalibrateAccount: (Account) -> Unit,
    onEditAccount: (Account) -> Unit,
    onRequestArchiveAccount: (Account) -> Unit,
    onRestoreAccount: (Account) -> Unit,
    onRequestPermanentDeleteAccount: (Account) -> Unit,
    onToggleArchivedSection: () -> Unit,
    onAddSavingsPlan: () -> Unit,
    onEditSavingsPlan: (SavingsPlan) -> Unit,
    onRequestArchiveSavingsPlan: (SavingsPlan) -> Unit,
    onRestoreSavingsPlan: (SavingsPlan) -> Unit,
    onToggleArchivedSavingsPlans: () -> Unit,
    loanActions: LoanTabActions,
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
                onSelectTab = onSelectTab,
            )
        }

        when (selectedTab) {
            AssetsTab.ACCOUNTS -> accountTabItems(
                uiState = uiState,
                topSpacing = spacing.sm,
                actions = AccountTabActions(
                    onAddAccount = onAddAccount,
                    onCalibrateAccount = onCalibrateAccount,
                    onEditAccount = onEditAccount,
                    onRequestArchiveAccount = onRequestArchiveAccount,
                    onRestoreAccount = onRestoreAccount,
                    onRequestPermanentDeleteAccount = onRequestPermanentDeleteAccount,
                    onToggleArchivedSection = onToggleArchivedSection,
                    onOpenLoansTab = { onSelectTab(AssetsTab.LOANS) },
                ),
            )

            AssetsTab.SAVINGS_PLANS -> savingsPlanTabItems(
                savingsPlanUiState = savingsPlanUiState,
                topSpacing = spacing.sm,
                onAddSavingsPlan = onAddSavingsPlan,
                onEditSavingsPlan = onEditSavingsPlan,
                onRequestArchiveSavingsPlan = onRequestArchiveSavingsPlan,
                onRestoreSavingsPlan = onRestoreSavingsPlan,
                onToggleArchivedSavingsPlans = onToggleArchivedSavingsPlans,
            )

            AssetsTab.LOANS -> loanTabItems(
                loanUiState = loanUiState,
                topSpacing = spacing.sm,
                actions = loanActions,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AssetsSectionTabSwitcher(
    selectedTab: AssetsTab,
    onSelectTab: (AssetsTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    SingleChoiceSegmentedButtonRow(
        modifier = modifier.fillMaxWidth(),
    ) {
        SegmentedButton(
            selected = selectedTab == AssetsTab.ACCOUNTS,
            onClick = { onSelectTab(AssetsTab.ACCOUNTS) },
            icon = {},
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 3),
            modifier = Modifier.testTag(ASSETS_TAB_ACCOUNTS_TAG),
            label = {
                Text(
                    text = "账户明细",
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            },
        )
        SegmentedButton(
            selected = selectedTab == AssetsTab.SAVINGS_PLANS,
            onClick = { onSelectTab(AssetsTab.SAVINGS_PLANS) },
            icon = {},
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 3),
            modifier = Modifier.testTag(ASSETS_TAB_SAVINGS_PLANS_TAG),
            label = {
                Text(
                    text = "存款计划",
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            },
        )
        SegmentedButton(
            selected = selectedTab == AssetsTab.LOANS,
            onClick = { onSelectTab(AssetsTab.LOANS) },
            icon = {},
            shape = SegmentedButtonDefaults.itemShape(index = 2, count = 3),
            modifier = Modifier.testTag(ASSETS_TAB_LOANS_TAG),
            label = {
                Text(
                    text = "借支台账",
                    maxLines = 1,
                    softWrap = false,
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

    if (uiState.unsettledLendCount > 0) {
        if (uiState.assetAccounts.isEmpty()) {
            item(key = "loan_only_asset_header") {
                AccountGroupHeader(
                    title = "资产明细",
                    total = uiState.unsettledLendTotal,
                    isLiability = false,
                    headerTag = ASSETS_LOAN_ONLY_ASSET_HEADER_TAG,
                    totalTag = ASSETS_LOAN_ONLY_ASSET_TOTAL_TAG,
                )
            }
        }
        item(key = "unsettled_lend_detail_card") {
            UnsettledLoanDetailCard(
                direction = LoanDirection.LEND,
                count = uiState.unsettledLendCount,
                totalRemaining = uiState.unsettledLendTotal,
                onClick = actions.onOpenLoansTab,
            )
        }
    }

    activeAccountGroupItems(
        accounts = uiState.liabilityAccounts,
        total = uiState.liabilityGroupTotal,
        isLiability = true,
        onCalibrateAccount = actions.onCalibrateAccount,
        onEditAccount = actions.onEditAccount,
        onRequestArchiveAccount = actions.onRequestArchiveAccount,
    )

    if (uiState.unsettledBorrowCount > 0) {
        if (uiState.liabilityAccounts.isEmpty()) {
            item(key = "loan_only_liability_header") {
                AccountGroupHeader(
                    title = "负债明细",
                    total = uiState.unsettledBorrowTotal,
                    isLiability = true,
                    headerTag = ASSETS_LOAN_ONLY_LIABILITY_HEADER_TAG,
                    totalTag = ASSETS_LOAN_ONLY_LIABILITY_TOTAL_TAG,
                )
            }
        }
        item(key = "unsettled_borrow_detail_card") {
            UnsettledLoanDetailCard(
                direction = LoanDirection.BORROW,
                count = uiState.unsettledBorrowCount,
                totalRemaining = uiState.unsettledBorrowTotal,
                onClick = actions.onOpenLoansTab,
            )
        }
    }

    archivedAccountsSection(
        archivedAccounts = uiState.archivedAccounts,
        expanded = uiState.isArchivedExpanded,
        topSpacing = topSpacing,
        onToggle = actions.onToggleArchivedSection,
        onRestoreAccount = actions.onRestoreAccount,
        onRequestPermanentDeleteAccount = actions.onRequestPermanentDeleteAccount,
    )
}

private fun LazyListScope.loanTabItems(
    loanUiState: LoanUiState,
    topSpacing: Dp,
    actions: LoanTabActions,
) {
    item(key = "loan_summary_card") {
        LoanSummaryCard(
            unsettledLendTotal = loanUiState.unsettledLendTotal,
            unsettledLendCount = loanUiState.unsettledLendLoans.size,
            unsettledBorrowTotal = loanUiState.unsettledBorrowTotal,
            unsettledBorrowCount = loanUiState.unsettledBorrowLoans.size,
        )
    }

    item(key = "loan_direction_filter") {
        LoanDirectionFilterRow(
            selectedFilter = loanUiState.filter,
            onSelectFilter = actions.onSelectFilter,
        )
    }

    if (!loanUiState.isLoading && !loanUiState.hasAnyActiveUnsettledLoans) {
        item(key = "loans_empty_state") {
            EmptyStateView(
                title = "暂无未结清借支",
                description = "拆分记录借出（别人欠我）与借入（我欠别人），支持分次还款核销与账户资金联动",
                icon = Icons.Outlined.Handshake,
                actionLabel = "记一笔借支",
                onActionClick = actions.onAddLoan,
            )
        }
    } else if (!loanUiState.isLoading && !loanUiState.hasVisibleUnsettledLoans) {
        item(key = "loans_filter_empty") {
            val emptyLabel = when (loanUiState.filter) {
                LoanDirectionFilter.LEND -> "当前筛选下暂无未结清借出记录"
                LoanDirectionFilter.BORROW -> "当前筛选下暂无未结清借入记录"
                LoanDirectionFilter.ALL -> "暂无未结清借支"
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Text(
                    text = emptyLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(NullCostTheme.spacing.md),
                )
            }
        }
    }

    unsettledLoansSection(
        title = "借出 · 别人欠我 (${loanUiState.visibleUnsettledLendLoans.size})",
        headerTag = LOAN_LEND_SECTION_HEADER_TAG,
        loans = loanUiState.visibleUnsettledLendLoans,
        keyPrefix = "unsettled_lend",
        actions = actions,
    )

    unsettledLoansSection(
        title = "借入 · 我欠别人 (${loanUiState.visibleUnsettledBorrowLoans.size})",
        headerTag = LOAN_BORROW_SECTION_HEADER_TAG,
        loans = loanUiState.visibleUnsettledBorrowLoans,
        keyPrefix = "unsettled_borrow",
        actions = actions,
    )

    settledLoansSection(
        settledLoans = loanUiState.visibleSettledLoans,
        expanded = loanUiState.isSettledExpanded,
        topSpacing = topSpacing,
        actions = actions,
    )

    deletedLoansSection(
        deletedLoans = loanUiState.deletedLoans,
        expanded = loanUiState.isDeletedExpanded,
        topSpacing = topSpacing,
        onToggle = actions.onToggleDeletedLoans,
        onRestoreLoan = actions.onRestoreLoan,
    )
}

private fun LazyListScope.settledLoansSection(
    settledLoans: List<LoanItemUiModel>,
    expanded: Boolean,
    topSpacing: Dp,
    actions: LoanTabActions,
) {
    if (settledLoans.isEmpty()) return
    item(key = "settled_loans_header") {
        LoanCollapsibleSectionHeader(
            title = "已结清借支 (${settledLoans.size})",
            expanded = expanded,
            tag = LOAN_SETTLED_TOGGLE_TAG,
            onToggle = actions.onToggleSettledLoans,
            modifier = Modifier.padding(top = topSpacing),
        )
    }
    if (expanded) {
        items(
            items = settledLoans,
            key = { "settled_loan_${it.loan.id}" },
        ) { item ->
            LoanCard(
                item = item,
                onRepay = {},
                onOpenDetail = { actions.onOpenLoanDetail(item.loan.id) },
                onEdit = { actions.onEditLoan(item.loan) },
                onDelete = { actions.onRequestDeleteLoan(item.loan) },
            )
        }
    }
}

private fun LazyListScope.deletedLoansSection(
    deletedLoans: List<LoanItemUiModel>,
    expanded: Boolean,
    topSpacing: Dp,
    onToggle: () -> Unit,
    onRestoreLoan: (LoanRecord) -> Unit,
) {
    if (deletedLoans.isEmpty()) return
    item(key = "deleted_loans_header") {
        LoanCollapsibleSectionHeader(
            title = "已移除借支 (${deletedLoans.size})",
            expanded = expanded,
            tag = LOAN_DELETED_TOGGLE_TAG,
            onToggle = onToggle,
            modifier = Modifier.padding(top = topSpacing),
        )
    }
    if (expanded) {
        items(
            items = deletedLoans,
            key = { "deleted_loan_${it.loan.id}" },
        ) { item ->
            DeletedLoanCard(
                item = item,
                onRestore = { onRestoreLoan(item.loan) },
            )
        }
    }
}

private fun LazyListScope.unsettledLoansSection(
    title: String,
    headerTag: String,
    loans: List<LoanItemUiModel>,
    keyPrefix: String,
    actions: LoanTabActions,
) {
    if (loans.isEmpty()) return
    item(key = "${keyPrefix}_header") {
        LoanSectionHeader(
            title = title,
            tag = headerTag,
        )
    }
    items(
        items = loans,
        key = { "${keyPrefix}_${it.loan.id}" },
    ) { item ->
        LoanCard(
            item = item,
            onRepay = { actions.onRepayLoan(item.loan) },
            onOpenDetail = { actions.onOpenLoanDetail(item.loan.id) },
            onEdit = { actions.onEditLoan(item.loan) },
            onDelete = { actions.onRequestDeleteLoan(item.loan) },
        )
    }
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
    onRequestPermanentDeleteAccount: (Account) -> Unit,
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
                onDelete = { onRequestPermanentDeleteAccount(account) },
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

package com.nullcost.feature.assets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nullcost.core.model.Account
import com.nullcost.core.model.Money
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
            ExtendedFloatingActionButton(
                onClick = onAddAccount,
                icon = { Icon(imageVector = Icons.Outlined.Add, contentDescription = null) },
                text = { Text(text = "新增账户") },
                modifier = Modifier.testTag(ASSETS_ADD_FAB_TAG),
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
            AssetsAccountList(
                uiState = uiState,
                onAddAccount = onAddAccount,
                onCalibrateAccount = onCalibrateAccount,
                onEditAccount = onEditAccount,
                onRequestArchiveAccount = onRequestArchiveAccount,
                onRestoreAccount = onRestoreAccount,
                onToggleArchivedSection = onToggleArchivedSection,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )
        }
    }
}

@Composable
private fun AssetsAccountList(
    uiState: AssetsUiState,
    onAddAccount: () -> Unit,
    onCalibrateAccount: (Account) -> Unit,
    onEditAccount: (Account) -> Unit,
    onRequestArchiveAccount: (Account) -> Unit,
    onRestoreAccount: (Account) -> Unit,
    onToggleArchivedSection: () -> Unit,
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

        if (!uiState.isLoading && !uiState.hasActiveAccounts) {
            item(key = "empty_state") {
                EmptyStateView(
                    title = "暂无账户",
                    description = "添加银行卡、支付宝、微信、现金或信用卡，按资产与负债分组查看当前明细余额",
                    icon = Icons.Outlined.AccountBalanceWallet,
                    actionLabel = "新增账户",
                    onActionClick = onAddAccount,
                )
            }
        }

        activeAccountGroupItems(
            accounts = uiState.assetAccounts,
            total = uiState.assetGroupTotal,
            isLiability = false,
            onCalibrateAccount = onCalibrateAccount,
            onEditAccount = onEditAccount,
            onRequestArchiveAccount = onRequestArchiveAccount,
        )

        activeAccountGroupItems(
            accounts = uiState.liabilityAccounts,
            total = uiState.liabilityGroupTotal,
            isLiability = true,
            onCalibrateAccount = onCalibrateAccount,
            onEditAccount = onEditAccount,
            onRequestArchiveAccount = onRequestArchiveAccount,
        )

        archivedAccountsSection(
            archivedAccounts = uiState.archivedAccounts,
            expanded = uiState.isArchivedExpanded,
            topSpacing = spacing.sm,
            onToggle = onToggleArchivedSection,
            onRestoreAccount = onRestoreAccount,
        )
    }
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

package com.nullcost.feature.assets

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nullcost.core.model.Account
import com.nullcost.core.model.Money
import com.nullcost.core.ui.LocalHideAmounts
import com.nullcost.core.ui.MoneyMaskFormatter
import com.nullcost.core.ui.MoneyText
import com.nullcost.core.ui.MoneyTone
import com.nullcost.core.ui.NullCostTheme

internal fun resolveAccountBalanceTone(
    isLiability: Boolean,
    balance: Money,
    hideAmounts: Boolean,
): MoneyTone = when {
    hideAmounts -> MoneyTone.DEFAULT
    isLiability && balance.isPositive -> MoneyTone.EXPENSE
    isLiability && balance.isNegative -> MoneyTone.INCOME
    !isLiability && balance.isNegative -> MoneyTone.EXPENSE
    else -> MoneyTone.DEFAULT
}

@Composable
internal fun AccountGroupHeader(
    title: String,
    total: Money,
    isLiability: Boolean,
    headerTag: String,
    totalTag: String,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    val hideAmounts = LocalHideAmounts.current
    val tone = resolveAccountBalanceTone(
        isLiability = isLiability,
        balance = total,
        hideAmounts = hideAmounts,
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = spacing.sm, bottom = spacing.xs)
            .testTag(headerTag),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        MoneyText(
            money = total,
            hideAmounts = hideAmounts,
            tone = tone,
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.testTag(totalTag),
        )
    }
}

@Composable
internal fun ActiveAccountCard(
    account: Account,
    onCalibrate: () -> Unit,
    onEdit: () -> Unit,
    onArchive: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    val spec = AccountTypeCatalog.specFor(account.type)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(assetAccountCardTag(account.id)),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(spacing.md)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.md),
            ) {
                AccountIconBadge(account = account, dimmed = false)
                AccountIdentityColumn(
                    account = account,
                    typeLabel = spec.label,
                    modifier = Modifier.weight(1f),
                )
                ActiveAccountBalanceColumn(account = account)
            }

            if (account.isLiability && hasLiabilityMetadata(account)) {
                LiabilityMetadataStrip(
                    account = account,
                    modifier = Modifier.padding(top = spacing.sm),
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(top = spacing.sm),
                color = NullCostTheme.colors.subtleDivider,
            )

            ActiveAccountCardActions(
                accountId = account.id,
                onCalibrate = onCalibrate,
                onEdit = onEdit,
                onArchive = onArchive,
            )
        }
    }
}

@Composable
private fun ActiveAccountBalanceColumn(account: Account) {
    val hideAmounts = LocalHideAmounts.current
    val balanceTone = resolveAccountBalanceTone(
        isLiability = account.isLiability,
        balance = account.balance,
        hideAmounts = hideAmounts,
    )
    Column(horizontalAlignment = Alignment.End) {
        if (account.isLiability && !hideAmounts) {
            Text(
                text = if (account.balance.isNegative) "溢缴" else "待还",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        MoneyText(
            money = account.balance,
            hideAmounts = hideAmounts,
            tone = balanceTone,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.testTag(assetAccountBalanceTag(account.id)),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActiveAccountCardActions(
    accountId: Long,
    onCalibrate: () -> Unit,
    onEdit: () -> Unit,
    onArchive: () -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        TextButton(
            onClick = onCalibrate,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            modifier = Modifier.testTag(assetAccountCalibrateButtonTag(accountId)),
        ) {
            Icon(
                imageVector = Icons.Outlined.Tune,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = "校准",
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
        TextButton(
            onClick = onEdit,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            modifier = Modifier.testTag(assetAccountEditButtonTag(accountId)),
        ) {
            Icon(
                imageVector = Icons.Outlined.Edit,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = "编辑",
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
        TextButton(
            onClick = onArchive,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            modifier = Modifier.testTag(assetAccountArchiveButtonTag(accountId)),
        ) {
            Icon(
                imageVector = Icons.Outlined.Archive,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = "归档",
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
    }
}

@Composable
private fun AccountIdentityColumn(
    account: Account,
    typeLabel: String,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = account.name,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = typeLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!account.includeInNetWorth) {
                AccountMetaPill(label = "不计入净资产")
            }
        }
        if (account.note.isNotBlank()) {
            Text(
                text = account.note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiabilityMetadataStrip(
    account: Account,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    val hideAmounts = LocalHideAmounts.current
    val limit = account.creditLimit
    val available = account.availableCredit

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        FlowRow(
            modifier = Modifier.padding(horizontal = spacing.sm, vertical = spacing.xs),
            horizontalArrangement = Arrangement.spacedBy(spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            if (limit != null) {
                val formattedLimit = MoneyMaskFormatter.format(
                    money = limit,
                    hideAmounts = hideAmounts,
                    currencySymbol = MoneyMaskFormatter.DEFAULT_CURRENCY_SYMBOL,
                    withGrouping = true,
                )
                Text(
                    text = "额度 $formattedLimit",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag(assetAccountLimitTag(account.id)),
                )
            }
            if (available != null) {
                val formattedAvailable = MoneyMaskFormatter.format(
                    money = available,
                    hideAmounts = hideAmounts,
                    currencySymbol = MoneyMaskFormatter.DEFAULT_CURRENCY_SYMBOL,
                    withGrouping = true,
                )
                Text(
                    text = "可用 $formattedAvailable",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (!hideAmounts && available.isNegative) {
                        NullCostTheme.colors.expense
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.testTag(assetAccountAvailableCreditTag(account.id)),
                )
            }
            account.billingDay?.let { billingDay ->
                Text(
                    text = "账单日 ${AccountFormValidator.formatMonthDay(billingDay)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag(assetAccountBillingDayTag(account.id)),
                )
            }
            account.dueDay?.let { dueDay ->
                Text(
                    text = "还款日 ${AccountFormValidator.formatMonthDay(dueDay)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag(assetAccountDueDayTag(account.id)),
                )
            }
        }
    }
}

@Composable
internal fun ArchivedSectionHeader(
    count: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .testTag(ASSETS_ARCHIVED_TOGGLE_TAG),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.md, vertical = spacing.sm),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "已归档账户 ($count)",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Icon(
                imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = if (expanded) "收起已归档账户" else "展开已归档账户",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ArchivedAccountCard(
    account: Account,
    onRestore: () -> Unit,
    onDelete: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    val spec = AccountTypeCatalog.specFor(account.type)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(assetAccountCardTag(account.id)),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(horizontal = spacing.md, vertical = spacing.sm)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.md),
            ) {
                AccountIconBadge(
                    account = account,
                    dimmed = true,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = account.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = spec.label,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        AccountMetaPill(label = "已归档")
                    }
                }
                MoneyText(
                    money = account.balance,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag(assetAccountBalanceTag(account.id)),
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(top = spacing.sm),
                color = NullCostTheme.colors.subtleDivider,
            )

            ArchivedAccountCardActions(
                accountId = account.id,
                onRestore = onRestore,
                onDelete = onDelete,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ArchivedAccountCardActions(
    accountId: Long,
    onRestore: () -> Unit,
    onDelete: () -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        TextButton(
            onClick = onRestore,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            modifier = Modifier.testTag(assetAccountRestoreButtonTag(accountId)),
        ) {
            Icon(
                imageVector = Icons.Outlined.Restore,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = "恢复",
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
        TextButton(
            onClick = onDelete,
            colors = ButtonDefaults.textButtonColors(
                contentColor = MaterialTheme.colorScheme.error,
            ),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            modifier = Modifier.testTag(assetAccountDeleteButtonTag(accountId)),
        ) {
            Icon(
                imageVector = Icons.Outlined.DeleteForever,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = "删除",
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
    }
}

@Composable
private fun AccountIconBadge(
    account: Account,
    dimmed: Boolean,
) {
    val spec = AccountTypeCatalog.specFor(account.type)
    val accent = Color(account.colorArgb)
    val bgColor = if (dimmed) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        accent.copy(alpha = 0.14f)
    }
    val tint = if (dimmed) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        accent
    }

    Surface(
        modifier = Modifier.size(42.dp),
        shape = CircleShape,
        color = bgColor,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = spec.icon,
                contentDescription = spec.label,
                tint = tint,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun AccountMetaPill(label: String) {
    Surface(
        shape = MaterialTheme.shapes.extraSmall,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

private fun hasLiabilityMetadata(account: Account): Boolean =
    account.creditLimit != null || account.billingDay != null || account.dueDay != null

package com.nullcost.feature.assets

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.nullcost.core.model.Money
import com.nullcost.core.model.NetWorthSummary
import com.nullcost.core.ui.LocalHideAmounts
import com.nullcost.core.ui.MoneyText
import com.nullcost.core.ui.MoneyTone
import com.nullcost.core.ui.NullCostTheme

/**
 * Top overview banner displaying real-time Net Worth, Total Assets, and Total Liabilities.
 * Automatically honors [LocalHideAmounts] (`****`) without leaking monetary sign via color.
 */
@Composable
internal fun NetWorthSummaryCard(
    summary: NetWorthSummary,
    excludedFromNetWorthCount: Int,
    activeUnsettledLoanCount: Int,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    val hideAmounts = LocalHideAmounts.current
    val netWorthTone = when {
        hideAmounts -> MoneyTone.DEFAULT
        summary.netWorth.isNegative -> MoneyTone.EXPENSE
        else -> MoneyTone.DEFAULT
    }
    val assetsTone = when {
        hideAmounts -> MoneyTone.DEFAULT
        summary.totalAssets.isNegative -> MoneyTone.EXPENSE
        else -> MoneyTone.DEFAULT
    }
    val liabilitiesTone = when {
        hideAmounts -> MoneyTone.DEFAULT
        summary.totalLiabilities.isPositive -> MoneyTone.EXPENSE
        summary.totalLiabilities.isNegative -> MoneyTone.INCOME
        else -> MoneyTone.DEFAULT
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(ASSETS_NET_WORTH_CARD_TAG),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.lg, vertical = spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "净资产",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                MoneyText(
                    money = summary.netWorth,
                    hideAmounts = hideAmounts,
                    tone = netWorthTone,
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.testTag(ASSETS_NET_WORTH_VALUE_TAG),
                )
            }

            HorizontalDivider(color = NullCostTheme.colors.subtleDivider)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.lg),
            ) {
                NetWorthMetricColumn(
                    label = "总资产",
                    amount = summary.totalAssets,
                    hideAmounts = hideAmounts,
                    tone = assetsTone,
                    tag = ASSETS_TOTAL_ASSETS_VALUE_TAG,
                    modifier = Modifier.weight(1f),
                )
                NetWorthMetricColumn(
                    label = "总负债",
                    amount = summary.totalLiabilities,
                    hideAmounts = hideAmounts,
                    tone = liabilitiesTone,
                    tag = ASSETS_TOTAL_LIABILITIES_VALUE_TAG,
                    modifier = Modifier.weight(1f),
                )
            }

            if (excludedFromNetWorthCount > 0 || activeUnsettledLoanCount > 0) {
                NetWorthSummaryNotes(
                    excludedFromNetWorthCount = excludedFromNetWorthCount,
                    activeUnsettledLoanCount = activeUnsettledLoanCount,
                )
            }
        }
    }
}

@Composable
private fun NetWorthMetricColumn(
    label: String,
    amount: Money,
    hideAmounts: Boolean,
    tone: MoneyTone,
    tag: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        MoneyText(
            money = amount,
            hideAmounts = hideAmounts,
            tone = tone,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.testTag(tag),
        )
    }
}

@Composable
private fun NetWorthSummaryNotes(
    excludedFromNetWorthCount: Int,
    activeUnsettledLoanCount: Int,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (excludedFromNetWorthCount > 0) {
            Text(
                text = "已排除 $excludedFromNetWorthCount 个不计入净资产账户",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag(ASSETS_EXCLUDED_ACCOUNTS_NOTE_TAG),
            )
        }
        if (activeUnsettledLoanCount > 0) {
            Text(
                text = "已含 $activeUnsettledLoanCount 笔未结清借支",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag(ASSETS_ACTIVE_LOANS_NOTE_TAG),
            )
        }
    }
}

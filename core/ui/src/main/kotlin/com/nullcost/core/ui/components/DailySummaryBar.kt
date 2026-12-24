package com.nullcost.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.nullcost.core.model.DailySummary
import com.nullcost.core.model.Money
import com.nullcost.core.ui.LocalHideAmounts
import com.nullcost.core.ui.MoneyText
import com.nullcost.core.ui.MoneyTone
import com.nullcost.core.ui.NullCostTheme
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * Formats an epoch-day integer into a concise Chinese daily header (e.g. "12月24日 周四 · 今天").
 */
fun formatDailySummaryDate(
    epochDay: Long,
    todayEpochDay: Long? = null,
    includeYear: Boolean = false,
): String {
    val date = LocalDate.ofEpochDay(epochDay)
    val datePart = if (includeYear) {
        "${date.year}年${date.monthValue}月${date.dayOfMonth}日"
    } else {
        "${date.monthValue}月${date.dayOfMonth}日"
    }
    val weekday = when (date.dayOfWeek) {
        DayOfWeek.MONDAY -> "周一"
        DayOfWeek.TUESDAY -> "周二"
        DayOfWeek.WEDNESDAY -> "周三"
        DayOfWeek.THURSDAY -> "周四"
        DayOfWeek.FRIDAY -> "周五"
        DayOfWeek.SATURDAY -> "周六"
        DayOfWeek.SUNDAY -> "周日"
    }
    val relativeSuffix = when {
        todayEpochDay == null -> ""
        epochDay == todayEpochDay -> " · 今天"
        epochDay == todayEpochDay - 1L -> " · 昨天"
        else -> ""
    }
    return "$datePart $weekday$relativeSuffix"
}

/**
 * Convenience overload rendering a [DailySummary] directly.
 */
@Composable
fun DailySummaryBar(
    summary: DailySummary,
    modifier: Modifier = Modifier,
    todayEpochDay: Long? = null,
    includeYear: Boolean = false,
    hideAmounts: Boolean = LocalHideAmounts.current,
    showNetBalance: Boolean = true,
) {
    DailySummaryBar(
        dateLabel = formatDailySummaryDate(
            epochDay = summary.localDateEpochDay,
            todayEpochDay = todayEpochDay,
            includeYear = includeYear,
        ),
        totalIncome = summary.totalIncome,
        totalExpense = summary.totalExpense,
        netBalance = summary.netBalance,
        modifier = modifier,
        hideAmounts = hideAmounts,
        showNetBalance = showNetBalance,
    )
}

/**
 * Reusable daily summary header bar displaying the date label along with
 * daily total income, total expense, and net balance. Automatically honors [LocalHideAmounts].
 */
@Composable
fun DailySummaryBar(
    dateLabel: String,
    totalIncome: Money,
    totalExpense: Money,
    netBalance: Money,
    modifier: Modifier = Modifier,
    hideAmounts: Boolean = LocalHideAmounts.current,
    showNetBalance: Boolean = true,
) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(DAILY_SUMMARY_BAR_TAG),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.small,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.md, vertical = spacing.sm),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = dateLabel,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (showNetBalance) {
                    SummaryMetricItem(
                        label = "结余",
                        amount = netBalance,
                        hideAmounts = hideAmounts,
                        tone = MoneyTone.AUTO_SIGNED,
                        showSign = true,
                        tag = DAILY_SUMMARY_NET_TAG,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.lg),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SummaryMetricItem(
                    label = "支",
                    amount = totalExpense,
                    hideAmounts = hideAmounts,
                    tone = MoneyTone.EXPENSE,
                    showSign = false,
                    tag = DAILY_SUMMARY_EXPENSE_TAG,
                )
                SummaryMetricItem(
                    label = "收",
                    amount = totalIncome,
                    hideAmounts = hideAmounts,
                    tone = MoneyTone.INCOME,
                    showSign = false,
                    tag = DAILY_SUMMARY_INCOME_TAG,
                )
            }
        }
    }
}

@Composable
private fun SummaryMetricItem(
    label: String,
    amount: Money,
    hideAmounts: Boolean,
    tone: MoneyTone,
    showSign: Boolean,
    tag: String,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(NullCostTheme.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        MoneyText(
            money = amount,
            hideAmounts = hideAmounts,
            showSign = showSign,
            tone = tone,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.testTag(tag),
        )
    }
}

const val DAILY_SUMMARY_BAR_TAG: String = "nullcost_daily_summary_bar"
const val DAILY_SUMMARY_INCOME_TAG: String = "nullcost_daily_summary_income"
const val DAILY_SUMMARY_EXPENSE_TAG: String = "nullcost_daily_summary_expense"
const val DAILY_SUMMARY_NET_TAG: String = "nullcost_daily_summary_net"

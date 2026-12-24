package com.nullcost.core.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType

/**
 * Semantic color intent for displaying monetary values.
 */
enum class MoneyTone {
    DEFAULT,
    INCOME,
    EXPENSE,
    TRANSFER,
    AUTO_SIGNED,
}

/**
 * Pure Kotlin formatter honoring the global privacy hide-amount flag (`****`).
 */
object MoneyMaskFormatter {
    const val MASKED_PLACEHOLDER: String = "****"
    const val DEFAULT_CURRENCY_SYMBOL: String = "¥"

    fun format(
        money: Money,
        hideAmounts: Boolean,
        showSign: Boolean = false,
        currencySymbol: String = "",
        withGrouping: Boolean = false,
    ): String = if (hideAmounts) {
        MASKED_PLACEHOLDER
    } else {
        money.formatYuan(
            showSign = showSign,
            currencySymbol = currencySymbol,
            withGrouping = withGrouping,
        )
    }

    /**
     * Formats [amount] with the canonical ledger sign prefix for [type].
     */
    fun formatForTransactionType(
        amount: Money,
        type: TransactionType,
        hideAmounts: Boolean,
        currencySymbol: String = DEFAULT_CURRENCY_SYMBOL,
        withGrouping: Boolean = true,
    ): String {
        if (hideAmounts) return MASKED_PLACEHOLDER
        val formatted = when (type) {
            TransactionType.EXPENSE -> formatSignedExpense(amount, currencySymbol, withGrouping)
            TransactionType.INCOME,
            TransactionType.REFUND,
            -> amount.formatYuan(
                showSign = amount.isPositive,
                currencySymbol = currencySymbol,
                withGrouping = withGrouping,
            )
            TransactionType.TRANSFER,
            TransactionType.DEBT_REPAYMENT,
            -> amount.formatYuan(
                showSign = false,
                currencySymbol = currencySymbol,
                withGrouping = withGrouping,
            )
            TransactionType.BALANCE_ADJUSTMENT -> amount.formatYuan(
                showSign = true,
                currencySymbol = currencySymbol,
                withGrouping = withGrouping,
            )
        }
        return formatted
    }

    private fun formatSignedExpense(
        amount: Money,
        currencySymbol: String,
        withGrouping: Boolean,
    ): String {
        val base = amount.formatYuan(
            showSign = false,
            currencySymbol = currencySymbol,
            withGrouping = withGrouping,
        )
        return if (amount.isPositive) "-$base" else base
    }
}

/**
 * Unified monetary text component that automatically honors [LocalHideAmounts]
 * and renders numbers with tabular numerals (`tnum`).
 */
@Composable
fun MoneyText(
    money: Money,
    modifier: Modifier = Modifier,
    hideAmounts: Boolean = LocalHideAmounts.current,
    currencySymbol: String = MoneyMaskFormatter.DEFAULT_CURRENCY_SYMBOL,
    showSign: Boolean = false,
    withGrouping: Boolean = true,
    tone: MoneyTone = MoneyTone.DEFAULT,
    color: Color = Color.Unspecified,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    maxLines: Int = 1,
    overflow: TextOverflow = TextOverflow.Ellipsis,
    textAlign: TextAlign? = null,
) {
    val displayText = MoneyMaskFormatter.format(
        money = money,
        hideAmounts = hideAmounts,
        showSign = showSign,
        currencySymbol = currencySymbol,
        withGrouping = withGrouping,
    )
    val resolvedColor = resolveMoneyColor(
        explicitColor = color,
        tone = tone,
        money = money,
        hideAmounts = hideAmounts,
    )

    Text(
        text = displayText,
        modifier = modifier,
        color = resolvedColor,
        style = style.copy(fontFeatureSettings = "tnum"),
        maxLines = maxLines,
        overflow = overflow,
        textAlign = textAlign,
    )
}

/**
 * Renders a transaction's monetary amount using the canonical sign and semantic tone for [type].
 */
@Composable
fun TransactionAmountText(
    amount: Money,
    type: TransactionType,
    modifier: Modifier = Modifier,
    hideAmounts: Boolean = LocalHideAmounts.current,
    currencySymbol: String = MoneyMaskFormatter.DEFAULT_CURRENCY_SYMBOL,
    withGrouping: Boolean = true,
    color: Color = Color.Unspecified,
    style: TextStyle = MaterialTheme.typography.titleMedium,
    maxLines: Int = 1,
    overflow: TextOverflow = TextOverflow.Ellipsis,
    textAlign: TextAlign? = null,
) {
    val displayText = MoneyMaskFormatter.formatForTransactionType(
        amount = amount,
        type = type,
        hideAmounts = hideAmounts,
        currencySymbol = currencySymbol,
        withGrouping = withGrouping,
    )
    val tone = when (type) {
        TransactionType.EXPENSE -> MoneyTone.EXPENSE
        TransactionType.INCOME,
        TransactionType.REFUND,
        -> MoneyTone.INCOME
        TransactionType.TRANSFER,
        TransactionType.DEBT_REPAYMENT,
        -> MoneyTone.TRANSFER
        TransactionType.BALANCE_ADJUSTMENT -> MoneyTone.AUTO_SIGNED
    }
    val resolvedColor = resolveMoneyColor(
        explicitColor = color,
        tone = tone,
        money = amount,
        hideAmounts = hideAmounts,
    )

    Text(
        text = displayText,
        modifier = modifier,
        color = resolvedColor,
        style = style.copy(fontFeatureSettings = "tnum"),
        maxLines = maxLines,
        overflow = overflow,
        textAlign = textAlign,
    )
}

@Composable
private fun resolveMoneyColor(
    explicitColor: Color,
    tone: MoneyTone,
    money: Money,
    hideAmounts: Boolean,
): Color {
    if (explicitColor != Color.Unspecified) return explicitColor
    if (hideAmounts && tone == MoneyTone.AUTO_SIGNED) {
        return MaterialTheme.colorScheme.onSurfaceVariant
    }
    val extended = NullCostTheme.colors
    return when (tone) {
        MoneyTone.DEFAULT -> MaterialTheme.colorScheme.onSurface
        MoneyTone.INCOME -> extended.income
        MoneyTone.EXPENSE -> extended.expense
        MoneyTone.TRANSFER -> extended.transfer
        MoneyTone.AUTO_SIGNED -> when {
            money.isPositive -> extended.income
            money.isNegative -> extended.expense
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }
    }
}

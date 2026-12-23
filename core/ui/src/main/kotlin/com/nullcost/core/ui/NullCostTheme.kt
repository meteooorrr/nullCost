package com.nullcost.core.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import com.nullcost.core.model.Money

private val LightColors = lightColorScheme()
private val DarkColors = darkColorScheme()

@Composable
fun NullCostTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}

object MoneyMaskFormatter {
    const val MASKED_PLACEHOLDER: String = "****"

    fun format(money: Money, hideAmounts: Boolean, showSign: Boolean = false): String =
        if (hideAmounts) MASKED_PLACEHOLDER else money.formatYuan(showSign = showSign)
}

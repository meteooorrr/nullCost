package com.nullcost.core.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import com.nullcost.core.ui.theme.LocalNullCostColors
import com.nullcost.core.ui.theme.LocalNullCostSpacing
import com.nullcost.core.ui.theme.NullCostDarkColorScheme
import com.nullcost.core.ui.theme.NullCostDarkExtendedColors
import com.nullcost.core.ui.theme.NullCostExtendedColors
import com.nullcost.core.ui.theme.NullCostLightColorScheme
import com.nullcost.core.ui.theme.NullCostLightExtendedColors
import com.nullcost.core.ui.theme.NullCostShapes
import com.nullcost.core.ui.theme.NullCostSpacing
import com.nullcost.core.ui.theme.NullCostTypography

/**
 * Convenience accessors for nullCost design system tokens inside [NullCostTheme].
 */
object NullCostTheme {
    val colors: NullCostExtendedColors
        @Composable
        @ReadOnlyComposable
        get() = LocalNullCostColors.current

    val spacing: NullCostSpacing
        @Composable
        @ReadOnlyComposable
        get() = LocalNullCostSpacing.current
}

/**
 * Minimalist Material 3 theme for nullCost supporting light and dark appearance
 * along with semantic finance colors, spacing tokens, and global amount privacy state.
 */
@Composable
fun NullCostTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    hideAmounts: Boolean = LocalHideAmounts.current,
    onToggleHideAmounts: () -> Unit = LocalPrivacyMaskController.current.onToggle,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) NullCostDarkColorScheme else NullCostLightColorScheme
    val extendedColors = if (darkTheme) NullCostDarkExtendedColors else NullCostLightExtendedColors
    val spacing = NullCostSpacing()
    val privacyController = PrivacyMaskController(
        hideAmounts = hideAmounts,
        onToggle = onToggleHideAmounts,
    )

    CompositionLocalProvider(
        LocalNullCostColors provides extendedColors,
        LocalNullCostSpacing provides spacing,
        LocalHideAmounts provides hideAmounts,
        LocalPrivacyMaskController provides privacyController,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = NullCostTypography,
            shapes = NullCostShapes,
            content = content,
        )
    }
}

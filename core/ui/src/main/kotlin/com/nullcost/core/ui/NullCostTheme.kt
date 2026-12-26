package com.nullcost.core.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import com.nullcost.core.ui.theme.LocalNullCostColors
import com.nullcost.core.ui.theme.LocalNullCostSpacing
import com.nullcost.core.ui.theme.LocalNullCostThemePreset
import com.nullcost.core.ui.theme.NullCostExtendedColors
import com.nullcost.core.ui.theme.NullCostShapes
import com.nullcost.core.ui.theme.NullCostSpacing
import com.nullcost.core.ui.theme.NullCostThemePreset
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

    val themePreset: NullCostThemePreset
        @Composable
        @ReadOnlyComposable
        get() = LocalNullCostThemePreset.current
}

/**
 * Minimalist Material 3 theme for nullCost supporting multiple curated color presets,
 * light and dark appearance, semantic finance colors, spacing tokens, and global amount privacy state.
 */
@Composable
fun NullCostTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    themePreset: NullCostThemePreset = NullCostThemePreset.DEFAULT,
    hideAmounts: Boolean = LocalHideAmounts.current,
    onToggleHideAmounts: () -> Unit = LocalPrivacyMaskController.current.onToggle,
    content: @Composable () -> Unit,
) {
    val palette = themePreset.palette()
    val colorScheme = if (darkTheme) palette.darkColorScheme else palette.lightColorScheme
    val extendedColors = if (darkTheme) palette.darkExtendedColors else palette.lightExtendedColors
    val spacing = NullCostSpacing()
    val privacyController = PrivacyMaskController(
        hideAmounts = hideAmounts,
        onToggle = onToggleHideAmounts,
    )

    CompositionLocalProvider(
        LocalNullCostColors provides extendedColors,
        LocalNullCostSpacing provides spacing,
        LocalNullCostThemePreset provides themePreset,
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

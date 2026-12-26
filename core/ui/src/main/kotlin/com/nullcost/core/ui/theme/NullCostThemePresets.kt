package com.nullcost.core.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * Curated Material 3 color presets for nullCost.
 * Defaults to [SKY_BLUE]; all presets preserve high-contrast semantic income/expense colors.
 */
enum class NullCostThemePreset(
    val storageKey: String,
    val displayName: String,
    val description: String,
    val previewColorArgb: Long,
) {
    SKY_BLUE(
        storageKey = "sky_blue",
        displayName = "晴空浅蓝",
        description = "清透冰蓝底面与晴空蓝主色（默认）",
        previewColorArgb = 0xFF2684D6L,
    ),
    EMERALD(
        storageKey = "emerald",
        displayName = "翡翠青绿",
        description = "沉稳清雅的经典翡翠绿配色",
        previewColorArgb = 0xFF1F6E5CL,
    ),
    LAVENDER(
        storageKey = "lavender",
        displayName = "薰衣草淡紫",
        description = "柔和低饱和的雾岚淡紫调",
        previewColorArgb = 0xFF6B5B9EL,
    ),
    WARM_APRICOT(
        storageKey = "warm_apricot",
        displayName = "暖杏琥珀",
        description = "温润舒适的米杏焦糖质感",
        previewColorArgb = 0xFFB86B2BL,
    ),
    SAKURA_PINK(
        storageKey = "sakura_pink",
        displayName = "樱花粉黛",
        description = "轻盈柔和的淡粉玫瑰色调",
        previewColorArgb = 0xFFC25576L,
    ),
    GRAPHITE(
        storageKey = "graphite",
        displayName = "极简石墨灰",
        description = "克制纯粹的中性极简灰调",
        previewColorArgb = 0xFF465460L,
    ),
    ;

    val previewColor: Color
        get() = Color(previewColorArgb)

    fun palette(): NullCostThemePalette = when (this) {
        SKY_BLUE -> SkyBluePalette
        EMERALD -> EmeraldPalette
        LAVENDER -> LavenderPalette
        WARM_APRICOT -> WarmApricotPalette
        SAKURA_PINK -> SakuraPinkPalette
        GRAPHITE -> GraphitePalette
    }

    companion object {
        val DEFAULT: NullCostThemePreset = SKY_BLUE

        fun fromStorageKey(key: String?): NullCostThemePreset =
            entries.firstOrNull { it.storageKey == key } ?: DEFAULT
    }
}

/**
 * Appearance light/dark preference mode.
 */
enum class NullCostThemeMode(
    val storageKey: String,
    val displayName: String,
) {
    SYSTEM(storageKey = "system", displayName = "跟随系统"),
    LIGHT(storageKey = "light", displayName = "浅色模式"),
    DARK(storageKey = "dark", displayName = "深色模式"),
    ;

    fun resolveDarkTheme(systemInDarkTheme: Boolean): Boolean = when (this) {
        SYSTEM -> systemInDarkTheme
        LIGHT -> false
        DARK -> true
    }

    companion object {
        val DEFAULT: NullCostThemeMode = SYSTEM

        fun fromStorageKey(key: String?): NullCostThemeMode =
            entries.firstOrNull { it.storageKey == key } ?: DEFAULT
    }
}

/**
 * Paired Light/Dark Material 3 schemes and semantic finance extended colors for a theme preset.
 */
@Immutable
data class NullCostThemePalette(
    val lightColorScheme: ColorScheme,
    val darkColorScheme: ColorScheme,
    val lightExtendedColors: NullCostExtendedColors,
    val darkExtendedColors: NullCostExtendedColors,
)

private val SharedLightIncome = Color(0xFF1D8A65)
private val SharedLightIncomeContainer = Color(0xFFE2F5EE)
private val SharedLightExpense = Color(0xFFC94040)
private val SharedLightExpenseContainer = Color(0xFFFCEAEA)
private val SharedLightWarning = Color(0xFFB87514)
private val SharedLightWarningContainer = Color(0xFFFCF3E3)

private val SharedDarkIncome = Color(0xFF6DD5B0)
private val SharedDarkIncomeContainer = Color(0xFF123B2D)
private val SharedDarkExpense = Color(0xFFF08787)
private val SharedDarkExpenseContainer = Color(0xFF471E1E)
private val SharedDarkWarning = Color(0xFFE8B25E)
private val SharedDarkWarningContainer = Color(0xFF423012)

private fun lightExtended(
    transfer: Color = Color(0xFF3F6C94),
    transferContainer: Color = Color(0xFFE6F0F8),
    subtleDivider: Color = Color(0xFFE6EBF0),
): NullCostExtendedColors = NullCostExtendedColors(
    income = SharedLightIncome,
    incomeContainer = SharedLightIncomeContainer,
    expense = SharedLightExpense,
    expenseContainer = SharedLightExpenseContainer,
    transfer = transfer,
    transferContainer = transferContainer,
    warning = SharedLightWarning,
    warningContainer = SharedLightWarningContainer,
    subtleDivider = subtleDivider,
)

private fun darkExtended(
    transfer: Color = Color(0xFF8AB8E0),
    transferContainer: Color = Color(0xFF1A3247),
    subtleDivider: Color = Color(0xFF273138),
): NullCostExtendedColors = NullCostExtendedColors(
    income = SharedDarkIncome,
    incomeContainer = SharedDarkIncomeContainer,
    expense = SharedDarkExpense,
    expenseContainer = SharedDarkExpenseContainer,
    transfer = transfer,
    transferContainer = transferContainer,
    warning = SharedDarkWarning,
    warningContainer = SharedDarkWarningContainer,
    subtleDivider = subtleDivider,
)

private val SkyBluePalette = NullCostThemePalette(
    lightColorScheme = lightColorScheme(
        primary = Color(0xFF2684D6),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFD9EEFF),
        onPrimaryContainer = Color(0xFF093459),
        secondary = Color(0xFF4C6478),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFDCE9F5),
        onSecondaryContainer = Color(0xFF162F42),
        tertiary = Color(0xFF3A7D7B),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFD4EFEF),
        onTertiaryContainer = Color(0xFF0A3736),
        background = Color(0xFFF4F8FC),
        onBackground = Color(0xFF141B22),
        surface = Color(0xFFFFFFFF),
        onSurface = Color(0xFF141B22),
        surfaceVariant = Color(0xFFE8F0F8),
        onSurfaceVariant = Color(0xFF566573),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF1F6FB),
        surfaceContainer = Color(0xFFEBF2F8),
        surfaceContainerHigh = Color(0xFFE3ECF5),
        surfaceContainerHighest = Color(0xFFDAE6F1),
        outline = Color(0xFFC1CFE0),
        outlineVariant = Color(0xFFDCE6F0),
        error = Color(0xFFC63D3D),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFDE7E7),
        onErrorContainer = Color(0xFF5F1414),
    ),
    darkColorScheme = darkColorScheme(
        primary = Color(0xFF7EC4FF),
        onPrimary = Color(0xFF063356),
        primaryContainer = Color(0xFF144D7D),
        onPrimaryContainer = Color(0xFFD3ECFF),
        secondary = Color(0xFFB2CBE0),
        onSecondary = Color(0xFF1C3346),
        secondaryContainer = Color(0xFF2E465A),
        onSecondaryContainer = Color(0xFFD6E7F5),
        tertiary = Color(0xFF8CD2CE),
        onTertiary = Color(0xFF0A3735),
        tertiaryContainer = Color(0xFF1F4F4D),
        onTertiaryContainer = Color(0xFFCFF1EF),
        background = Color(0xFF0E141A),
        onBackground = Color(0xFFE6EEF5),
        surface = Color(0xFF151D25),
        onSurface = Color(0xFFE6EEF5),
        surfaceVariant = Color(0xFF222D38),
        onSurfaceVariant = Color(0xFF97A7B6),
        surfaceContainerLowest = Color(0xFF0B1015),
        surfaceContainerLow = Color(0xFF131A22),
        surfaceContainer = Color(0xFF1A242E),
        surfaceContainerHigh = Color(0xFF222E3A),
        surfaceContainerHighest = Color(0xFF2B3846),
        outline = Color(0xFF415263),
        outlineVariant = Color(0xFF273440),
        error = Color(0xFFF28B82),
        onError = Color(0xFF5B1212),
        errorContainer = Color(0xFF8C2323),
        onErrorContainer = Color(0xFFFDE7E7),
    ),
    lightExtendedColors = lightExtended(
        transfer = Color(0xFF4E6294),
        transferContainer = Color(0xFFE7ECF8),
        subtleDivider = Color(0xFFE4ECF3),
    ),
    darkExtendedColors = darkExtended(
        transfer = Color(0xFF9BB0E3),
        transferContainer = Color(0xFF1E2C47),
        subtleDivider = Color(0xFF24303B),
    ),
)

private val EmeraldPalette = NullCostThemePalette(
    lightColorScheme = lightColorScheme(
        primary = Color(0xFF1F6E5C),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFD4EFE6),
        onPrimaryContainer = Color(0xFF09382D),
        secondary = Color(0xFF4A635D),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFDDE7E3),
        onSecondaryContainer = Color(0xFF1B312C),
        tertiary = Color(0xFF3D5E78),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFD5E6F5),
        onTertiaryContainer = Color(0xFF0F2A3E),
        background = Color(0xFFF7F8FA),
        onBackground = Color(0xFF151A1E),
        surface = Color(0xFFFFFFFF),
        onSurface = Color(0xFF151A1E),
        surfaceVariant = Color(0xFFEDF1F4),
        onSurfaceVariant = Color(0xFF5A656E),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF5F7F9),
        surfaceContainer = Color(0xFFEFF2F5),
        surfaceContainerHigh = Color(0xFFE7ECF0),
        surfaceContainerHighest = Color(0xFFDFE5EA),
        outline = Color(0xFFC5CED6),
        outlineVariant = Color(0xFFE3E8EC),
        error = Color(0xFFC63D3D),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFDE7E7),
        onErrorContainer = Color(0xFF5F1414),
    ),
    darkColorScheme = darkColorScheme(
        primary = Color(0xFF7ED4BE),
        onPrimary = Color(0xFF06382D),
        primaryContainer = Color(0xFF145244),
        onPrimaryContainer = Color(0xFFC6F0E4),
        secondary = Color(0xFFB3CCC5),
        onSecondary = Color(0xFF1F3530),
        secondaryContainer = Color(0xFF354C46),
        onSecondaryContainer = Color(0xFFCFE7E0),
        tertiary = Color(0xFFA5C8E4),
        onTertiary = Color(0xFF103249),
        tertiaryContainer = Color(0xFF264962),
        onTertiaryContainer = Color(0xFFD2E7F8),
        background = Color(0xFF0F1417),
        onBackground = Color(0xFFE8EEF2),
        surface = Color(0xFF161C20),
        onSurface = Color(0xFFE8EEF2),
        surfaceVariant = Color(0xFF232B31),
        onSurfaceVariant = Color(0xFF9AA6B0),
        surfaceContainerLowest = Color(0xFF0C1013),
        surfaceContainerLow = Color(0xFF141A1E),
        surfaceContainer = Color(0xFF1B2227),
        surfaceContainerHigh = Color(0xFF232B31),
        surfaceContainerHighest = Color(0xFF2C363E),
        outline = Color(0xFF42505A),
        outlineVariant = Color(0xFF2A343B),
        error = Color(0xFFF28B82),
        onError = Color(0xFF5B1212),
        errorContainer = Color(0xFF8C2323),
        onErrorContainer = Color(0xFFFDE7E7),
    ),
    lightExtendedColors = lightExtended(),
    darkExtendedColors = darkExtended(),
)

private val LavenderPalette = NullCostThemePalette(
    lightColorScheme = lightColorScheme(
        primary = Color(0xFF6B5B9E),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFEAE4FA),
        onPrimaryContainer = Color(0xFF261A4A),
        secondary = Color(0xFF625B73),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFE7E1F2),
        onSecondaryContainer = Color(0xFF231D30),
        tertiary = Color(0xFF4B6D8A),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFD8E8F6),
        onTertiaryContainer = Color(0xFF122C42),
        background = Color(0xFFF8F7FC),
        onBackground = Color(0xFF191721),
        surface = Color(0xFFFFFFFF),
        onSurface = Color(0xFF191721),
        surfaceVariant = Color(0xFFEEEBF6),
        onSurfaceVariant = Color(0xFF615C6E),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF5F3FA),
        surfaceContainer = Color(0xFFEFEBF7),
        surfaceContainerHigh = Color(0xFFE8E3F3),
        surfaceContainerHighest = Color(0xFFE0DAEE),
        outline = Color(0xFFC9C2D9),
        outlineVariant = Color(0xFFE4DFF0),
        error = Color(0xFFC63D3D),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFDE7E7),
        onErrorContainer = Color(0xFF5F1414),
    ),
    darkColorScheme = darkColorScheme(
        primary = Color(0xFFC4B5F2),
        onPrimary = Color(0xFF2D2056),
        primaryContainer = Color(0xFF483B73),
        onPrimaryContainer = Color(0xFFEAE4FA),
        secondary = Color(0xFFC6BEDA),
        onSecondary = Color(0xFF2F293F),
        secondaryContainer = Color(0xFF423B52),
        onSecondaryContainer = Color(0xFFE7E1F2),
        tertiary = Color(0xFFA7C8E6),
        onTertiary = Color(0xFF12324A),
        tertiaryContainer = Color(0xFF2A4A64),
        onTertiaryContainer = Color(0xFFD8E8F6),
        background = Color(0xFF121018),
        onBackground = Color(0xFFECE9F5),
        surface = Color(0xFF191622),
        onSurface = Color(0xFFECE9F5),
        surfaceVariant = Color(0xFF272233),
        onSurfaceVariant = Color(0xFFA49EB2),
        surfaceContainerLowest = Color(0xFF0E0C13),
        surfaceContainerLow = Color(0xFF17141F),
        surfaceContainer = Color(0xFF201C2B),
        surfaceContainerHigh = Color(0xFF282336),
        surfaceContainerHighest = Color(0xFF322C42),
        outline = Color(0xFF4B445E),
        outlineVariant = Color(0xFF312C40),
        error = Color(0xFFF28B82),
        onError = Color(0xFF5B1212),
        errorContainer = Color(0xFF8C2323),
        onErrorContainer = Color(0xFFFDE7E7),
    ),
    lightExtendedColors = lightExtended(subtleDivider = Color(0xFFE9E5F2)),
    darkExtendedColors = darkExtended(subtleDivider = Color(0xFF2D283A)),
)

private val WarmApricotPalette = NullCostThemePalette(
    lightColorScheme = lightColorScheme(
        primary = Color(0xFFB86B2B),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFFCE7D4),
        onPrimaryContainer = Color(0xFF472305),
        secondary = Color(0xFF735B49),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFF0E3D8),
        onSecondaryContainer = Color(0xFF2D1F14),
        tertiary = Color(0xFF4A6B66),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFD8ECE8),
        onTertiaryContainer = Color(0xFF102E2A),
        background = Color(0xFFFCF9F5),
        onBackground = Color(0xFF1F1A16),
        surface = Color(0xFFFFFFFF),
        onSurface = Color(0xFF1F1A16),
        surfaceVariant = Color(0xFFF5EEE6),
        onSurfaceVariant = Color(0xFF6E6157),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFFAF5EF),
        surfaceContainer = Color(0xFFF4EDE5),
        surfaceContainerHigh = Color(0xFFEEE5DC),
        surfaceContainerHighest = Color(0xFFE7DDD3),
        outline = Color(0xFFD5C6B8),
        outlineVariant = Color(0xFFEAE0D6),
        error = Color(0xFFC63D3D),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFDE7E7),
        onErrorContainer = Color(0xFF5F1414),
    ),
    darkColorScheme = darkColorScheme(
        primary = Color(0xFFF0B684),
        onPrimary = Color(0xFF4D2605),
        primaryContainer = Color(0xFF734117),
        onPrimaryContainer = Color(0xFFFCE7D4),
        secondary = Color(0xFFD9C0AD),
        onSecondary = Color(0xFF3A291C),
        secondaryContainer = Color(0xFF4F3D2F),
        onSecondaryContainer = Color(0xFFF0E3D8),
        tertiary = Color(0xFFA2CCC5),
        onTertiary = Color(0xFF133631),
        tertiaryContainer = Color(0xFF294E48),
        onTertiaryContainer = Color(0xFFD8ECE8),
        background = Color(0xFF171310),
        onBackground = Color(0xFFF2ECE6),
        surface = Color(0xFF1F1A16),
        onSurface = Color(0xFFF2ECE6),
        surfaceVariant = Color(0xFF2E2620),
        onSurfaceVariant = Color(0xFFB0A296),
        surfaceContainerLowest = Color(0xFF120F0C),
        surfaceContainerLow = Color(0xFF1C1714),
        surfaceContainer = Color(0xFF26201B),
        surfaceContainerHigh = Color(0xFF302922),
        surfaceContainerHighest = Color(0xFF3B322A),
        outline = Color(0xFF594C41),
        outlineVariant = Color(0xFF3A312A),
        error = Color(0xFFF28B82),
        onError = Color(0xFF5B1212),
        errorContainer = Color(0xFF8C2323),
        onErrorContainer = Color(0xFFFDE7E7),
    ),
    lightExtendedColors = lightExtended(subtleDivider = Color(0xFFEFE7DF)),
    darkExtendedColors = darkExtended(subtleDivider = Color(0xFF332B24)),
)

private val SakuraPinkPalette = NullCostThemePalette(
    lightColorScheme = lightColorScheme(
        primary = Color(0xFFC25576),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFFCE3EB),
        onPrimaryContainer = Color(0xFF4D1125),
        secondary = Color(0xFF755861),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFF2E1E6),
        onSecondaryContainer = Color(0xFF2E1B21),
        tertiary = Color(0xFF5C6B8A),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFDFE6F5),
        onTertiaryContainer = Color(0xFF182540),
        background = Color(0xFFFCF7F9),
        onBackground = Color(0xFF20171A),
        surface = Color(0xFFFFFFFF),
        onSurface = Color(0xFF20171A),
        surfaceVariant = Color(0xFFF6ECF0),
        onSurfaceVariant = Color(0xFF6E5C62),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFFAF3F6),
        surfaceContainer = Color(0xFFF5EBF0),
        surfaceContainerHigh = Color(0xFFEFE3E8),
        surfaceContainerHighest = Color(0xFFE8DAE0),
        outline = Color(0xFFD6C2CA),
        outlineVariant = Color(0xFFECE0E5),
        error = Color(0xFFC63D3D),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFDE7E7),
        onErrorContainer = Color(0xFF5F1414),
    ),
    darkColorScheme = darkColorScheme(
        primary = Color(0xFFF5A9C0),
        onPrimary = Color(0xFF541429),
        primaryContainer = Color(0xFF7A2E46),
        onPrimaryContainer = Color(0xFFFCE3EB),
        secondary = Color(0xFFDABDC6),
        onSecondary = Color(0xFF3B252C),
        secondaryContainer = Color(0xFF523B43),
        onSecondaryContainer = Color(0xFFF2E1E6),
        tertiary = Color(0xFFB5C4E6),
        onTertiary = Color(0xFF1F2D49),
        tertiaryContainer = Color(0xFF364564),
        onTertiaryContainer = Color(0xFFDFE6F5),
        background = Color(0xFF171113),
        onBackground = Color(0xFFF4EAED),
        surface = Color(0xFF1F171A),
        onSurface = Color(0xFFF4EAED),
        surfaceVariant = Color(0xFF2E2327),
        onSurfaceVariant = Color(0xFFB09CA3),
        surfaceContainerLowest = Color(0xFF120D0F),
        surfaceContainerLow = Color(0xFF1C1517),
        surfaceContainer = Color(0xFF261D20),
        surfaceContainerHigh = Color(0xFF302529),
        surfaceContainerHighest = Color(0xFF3B2E33),
        outline = Color(0xFF5B474E),
        outlineVariant = Color(0xFF3B2D32),
        error = Color(0xFFF28B82),
        onError = Color(0xFF5B1212),
        errorContainer = Color(0xFF8C2323),
        onErrorContainer = Color(0xFFFDE7E7),
    ),
    lightExtendedColors = lightExtended(subtleDivider = Color(0xFFF0E5EA)),
    darkExtendedColors = darkExtended(subtleDivider = Color(0xFF34272B)),
)

private val GraphitePalette = NullCostThemePalette(
    lightColorScheme = lightColorScheme(
        primary = Color(0xFF465460),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFE2E8EE),
        onPrimaryContainer = Color(0xFF182128),
        secondary = Color(0xFF5B6670),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFE7ECEF),
        onSecondaryContainer = Color(0xFF20282F),
        tertiary = Color(0xFF4A6678),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFDCE9F2),
        onTertiaryContainer = Color(0xFF142A38),
        background = Color(0xFFF7F8F9),
        onBackground = Color(0xFF161A1D),
        surface = Color(0xFFFFFFFF),
        onSurface = Color(0xFF161A1D),
        surfaceVariant = Color(0xFFECEFF2),
        onSurfaceVariant = Color(0xFF5E676E),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF3F5F7),
        surfaceContainer = Color(0xFFECEFF2),
        surfaceContainerHigh = Color(0xFFE4E8EC),
        surfaceContainerHighest = Color(0xFFDCE1E6),
        outline = Color(0xFFC3CBD2),
        outlineVariant = Color(0xFFDFE4E8),
        error = Color(0xFFC63D3D),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFDE7E7),
        onErrorContainer = Color(0xFF5F1414),
    ),
    darkColorScheme = darkColorScheme(
        primary = Color(0xFFB8C6D2),
        onPrimary = Color(0xFF1D2831),
        primaryContainer = Color(0xFF36434E),
        onPrimaryContainer = Color(0xFFE2E8EE),
        secondary = Color(0xFFBDC6CE),
        onSecondary = Color(0xFF262F37),
        secondaryContainer = Color(0xFF3B444C),
        onSecondaryContainer = Color(0xFFE7ECEF),
        tertiary = Color(0xFFA9C5D9),
        onTertiary = Color(0xFF193040),
        tertiaryContainer = Color(0xFF2E4759),
        onTertiaryContainer = Color(0xFFDCE9F2),
        background = Color(0xFF101214),
        onBackground = Color(0xFFEAECEF),
        surface = Color(0xFF171A1D),
        onSurface = Color(0xFFEAECEF),
        surfaceVariant = Color(0xFF24292E),
        onSurfaceVariant = Color(0xFF9CA4AB),
        surfaceContainerLowest = Color(0xFF0C0E10),
        surfaceContainerLow = Color(0xFF15181B),
        surfaceContainer = Color(0xFF1E2226),
        surfaceContainerHigh = Color(0xFF262B30),
        surfaceContainerHighest = Color(0xFF2F353B),
        outline = Color(0xFF474F57),
        outlineVariant = Color(0xFF2E343A),
        error = Color(0xFFF28B82),
        onError = Color(0xFF5B1212),
        errorContainer = Color(0xFF8C2323),
        onErrorContainer = Color(0xFFFDE7E7),
    ),
    lightExtendedColors = lightExtended(subtleDivider = Color(0xFFE5E9ED)),
    darkExtendedColors = darkExtended(subtleDivider = Color(0xFF2A2F35)),
)

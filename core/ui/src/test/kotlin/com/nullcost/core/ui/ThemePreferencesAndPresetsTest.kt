package com.nullcost.core.ui

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.ui.theme.NullCostThemeMode
import com.nullcost.core.ui.theme.NullCostThemePreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ThemePreferencesAndPresetsTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun allSixPresetsHaveUniqueKeysNamesAndDistinctLightDarkPalettes() {
        val presets = NullCostThemePreset.entries
        assertEquals(6, presets.size)
        assertEquals(NullCostThemePreset.SKY_BLUE, NullCostThemePreset.DEFAULT)
        assertEquals(presets.size, presets.map { it.storageKey }.distinct().size)
        assertEquals(presets.size, presets.map { it.displayName }.distinct().size)
        assertEquals(presets.size, presets.map { it.palette().lightColorScheme.primary }.distinct().size)

        presets.forEach { preset ->
            val palette = preset.palette()
            assertNotEquals(palette.lightColorScheme.background, palette.darkColorScheme.background)
            assertNotEquals(palette.lightColorScheme.primary, palette.darkColorScheme.primary)
            assertNotEquals(palette.lightExtendedColors.income, palette.lightExtendedColors.expense)
            assertNotEquals(palette.darkExtendedColors.income, palette.darkExtendedColors.expense)
        }
    }

    @Test
    fun themeModeResolvesDarkThemeCorrectlyAndUnknownKeysFallBackToDefaults() {
        assertTrue(NullCostThemeMode.SYSTEM.resolveDarkTheme(systemInDarkTheme = true))
        assertFalse(NullCostThemeMode.SYSTEM.resolveDarkTheme(systemInDarkTheme = false))
        assertFalse(NullCostThemeMode.LIGHT.resolveDarkTheme(systemInDarkTheme = true))
        assertTrue(NullCostThemeMode.DARK.resolveDarkTheme(systemInDarkTheme = false))

        assertEquals(NullCostThemePreset.SKY_BLUE, NullCostThemePreset.fromStorageKey("unknown_preset"))
        assertEquals(NullCostThemeMode.SYSTEM, NullCostThemeMode.fromStorageKey("unknown_mode"))
    }

    @Test
    fun sharedPreferencesStorePersistsPresetAndModeAcrossControllerReloads() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsName = "test_appearance_prefs_${System.nanoTime()}"
        val store = SharedPreferencesThemePreferenceStore(context = context, prefsName = prefsName)

        val controller = ThemeController(store = store)
        assertEquals(NullCostThemePreset.SKY_BLUE, controller.preferences.value.preset)
        assertEquals(NullCostThemeMode.SYSTEM, controller.preferences.value.mode)

        controller.selectPreset(NullCostThemePreset.LAVENDER)
        controller.selectMode(NullCostThemeMode.DARK)

        val reloaded = ThemeController(
            store = SharedPreferencesThemePreferenceStore(context = context, prefsName = prefsName),
        )
        assertEquals(NullCostThemePreset.LAVENDER, reloaded.preferences.value.preset)
        assertEquals(NullCostThemeMode.DARK, reloaded.preferences.value.mode)
    }

    @Test
    fun nullCostThemePropagatesSelectedPresetAndColorScheme() {
        var observedPreset: NullCostThemePreset? = null
        var observedPrimary: Color? = null

        composeRule.setContent {
            NullCostTheme(
                darkTheme = false,
                themePreset = NullCostThemePreset.SAKURA_PINK,
            ) {
                observedPreset = NullCostTheme.themePreset
                observedPrimary = MaterialTheme.colorScheme.primary
            }
        }
        composeRule.waitForIdle()

        assertEquals(NullCostThemePreset.SAKURA_PINK, observedPreset)
        assertEquals(NullCostThemePreset.SAKURA_PINK.palette().lightColorScheme.primary, observedPrimary)
    }
}

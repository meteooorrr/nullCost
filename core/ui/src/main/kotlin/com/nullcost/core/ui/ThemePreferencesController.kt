package com.nullcost.core.ui

import android.content.Context
import androidx.compose.runtime.Immutable
import com.nullcost.core.ui.theme.NullCostThemeMode
import com.nullcost.core.ui.theme.NullCostThemePreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Local device appearance preferences (theme preset + light/dark mode).
 */
@Immutable
data class ThemePreferences(
    val preset: NullCostThemePreset = NullCostThemePreset.DEFAULT,
    val mode: NullCostThemeMode = NullCostThemeMode.DEFAULT,
) {
    fun resolveDarkTheme(systemInDarkTheme: Boolean): Boolean =
        mode.resolveDarkTheme(systemInDarkTheme = systemInDarkTheme)
}

/**
 * Persistence abstraction for [ThemePreferences], stored locally outside Room.
 */
interface ThemePreferenceStore {
    fun load(): ThemePreferences
    fun save(preferences: ThemePreferences)
}

/**
 * Pure-memory [ThemePreferenceStore] for tests and previews.
 */
class InMemoryThemePreferenceStore(
    initial: ThemePreferences = ThemePreferences(),
) : ThemePreferenceStore {
    @Volatile
    private var current: ThemePreferences = initial

    override fun load(): ThemePreferences = current

    override fun save(preferences: ThemePreferences) {
        current = preferences
    }
}

/**
 * Local [android.content.SharedPreferences] persistence for appearance settings.
 */
class SharedPreferencesThemePreferenceStore(
    context: Context,
    prefsName: String = DEFAULT_PREFS_NAME,
) : ThemePreferenceStore {
    private val prefs = context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    override fun load(): ThemePreferences = ThemePreferences(
        preset = NullCostThemePreset.fromStorageKey(prefs.getString(KEY_THEME_PRESET, null)),
        mode = NullCostThemeMode.fromStorageKey(prefs.getString(KEY_THEME_MODE, null)),
    )

    override fun save(preferences: ThemePreferences) {
        prefs.edit()
            .putString(KEY_THEME_PRESET, preferences.preset.storageKey)
            .putString(KEY_THEME_MODE, preferences.mode.storageKey)
            .apply()
    }

    companion object {
        const val DEFAULT_PREFS_NAME: String = "nullcost_appearance_prefs"
        private const val KEY_THEME_PRESET: String = "theme_preset"
        private const val KEY_THEME_MODE: String = "theme_mode"
    }
}

/**
 * Reactive controller for app-wide theme preset and light/dark mode preferences.
 */
class ThemeController(
    private val store: ThemePreferenceStore = InMemoryThemePreferenceStore(),
) {
    private val _preferences = MutableStateFlow(store.load())
    val preferences: StateFlow<ThemePreferences> = _preferences.asStateFlow()

    fun selectPreset(preset: NullCostThemePreset) {
        val current = _preferences.value
        if (current.preset == preset) return
        val updated = current.copy(preset = preset)
        store.save(updated)
        _preferences.value = updated
    }

    fun selectMode(mode: NullCostThemeMode) {
        val current = _preferences.value
        if (current.mode == mode) return
        val updated = current.copy(mode = mode)
        store.save(updated)
        _preferences.value = updated
    }
}

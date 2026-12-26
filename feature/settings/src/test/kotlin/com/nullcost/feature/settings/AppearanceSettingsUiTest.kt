package com.nullcost.feature.settings

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.ui.InMemoryThemePreferenceStore
import com.nullcost.core.ui.MoneyMaskFormatter
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.ThemeController
import com.nullcost.core.ui.theme.NullCostThemeMode
import com.nullcost.core.ui.theme.NullCostThemePreset
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppearanceSettingsUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var database: NullCostDatabase
    private lateinit var repository: CategoryTagRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, NullCostDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = CategoryTagRepository(
            categoryDao = database.categoryDao(),
            tagDao = database.tagDao(),
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun settingsHubOpensAppearanceScreenAndPersistsThemeAndModeSelections() {
        val store = InMemoryThemePreferenceStore()
        val themeController = ThemeController(store = store)

        composeRule.setContent {
            NullCostTheme {
                SettingsRoute(
                    repository = repository,
                    themeController = themeController,
                )
            }
        }

        composeRule.onNodeWithTag(SETTINGS_ENTRY_APPEARANCE_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("晴空浅蓝 · 跟随系统").assertIsDisplayed()
        composeRule.onNodeWithTag(SETTINGS_ENTRY_APPEARANCE_TAG).performClick()

        composeRule.onNodeWithTag(APPEARANCE_SETTINGS_SCREEN_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(APPEARANCE_MODE_TAG_PREFIX + NullCostThemeMode.DARK.storageKey)
            .performClick()
        composeRule.onNodeWithTag(APPEARANCE_PRESET_TAG_PREFIX + NullCostThemePreset.LAVENDER.storageKey)
            .performScrollTo()
            .performClick()

        assertEquals(NullCostThemeMode.DARK, themeController.preferences.value.mode)
        assertEquals(NullCostThemePreset.LAVENDER, themeController.preferences.value.preset)
        assertEquals(NullCostThemeMode.DARK, store.load().mode)
        assertEquals(NullCostThemePreset.LAVENDER, store.load().preset)

        composeRule.onNodeWithTag(SETTINGS_BACK_BUTTON_TAG).performClick()
        composeRule.onNodeWithText("薰衣草淡紫 · 深色模式").assertIsDisplayed()
    }

    @Test
    fun appearancePreviewHonorsGlobalPrivacyAmountMask() {
        val themeController = ThemeController()

        composeRule.setContent {
            NullCostTheme(hideAmounts = true) {
                AppearanceSettingsRoute(
                    controller = themeController,
                    onBack = {},
                )
            }
        }

        composeRule.onNodeWithText(MoneyMaskFormatter.MASKED_PLACEHOLDER).assertIsDisplayed()
    }
}

package com.nullcost.feature.settings

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.ui.NullCostTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SettingsRouteTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var database: NullCostDatabase
    private lateinit var categoryTagRepository: CategoryTagRepository
    private lateinit var billImportRepository: BillImportRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        categoryTagRepository = CategoryTagRepository(
            categoryDao = database.categoryDao(),
            tagDao = database.tagDao(),
        )
        billImportRepository = BillImportRepository(database = database)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun routeKeyMatchesContract() {
        assertEquals("settings", SETTINGS_ROUTE)
    }

    @Test
    fun settingsHubDisplaysBillImportEntryAndNavigatesToBillImportRoute() {
        composeRule.setContent {
            NullCostTheme {
                SettingsRoute(
                    repository = categoryTagRepository,
                    billImportRepository = billImportRepository,
                )
            }
        }

        composeRule.onNodeWithTag(SETTINGS_HUB_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(SETTINGS_ENTRY_BILL_IMPORT_TAG).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("历史账单导入").assertIsDisplayed()

        composeRule.onNodeWithTag(SETTINGS_ENTRY_BILL_IMPORT_TAG).performClick()
        composeRule.onNodeWithTag(BILL_IMPORT_SCREEN_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(BILL_IMPORT_NO_BALANCE_BANNER_TAG).assertIsDisplayed()

        composeRule.onNodeWithTag(SETTINGS_BACK_BUTTON_TAG).performClick()
        composeRule.onNodeWithTag(SETTINGS_HUB_TAG).assertIsDisplayed()
    }
}

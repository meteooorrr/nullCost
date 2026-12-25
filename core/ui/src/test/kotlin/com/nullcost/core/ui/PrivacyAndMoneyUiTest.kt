package com.nullcost.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import com.nullcost.core.ui.theme.NullCostDarkColorScheme
import com.nullcost.core.ui.theme.NullCostDarkExtendedColors
import com.nullcost.core.ui.theme.NullCostLightColorScheme
import com.nullcost.core.ui.theme.NullCostLightExtendedColors
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PrivacyAndMoneyUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun themeProvidesExpectedLightAndDarkTokens() {
        var lightBg: Color? = null
        var lightIncome: Color? = null
        var darkBg: Color? = null
        var darkIncome: Color? = null

        composeRule.setContent {
            NullCostTheme(darkTheme = false) {
                lightBg = MaterialTheme.colorScheme.background
                lightIncome = NullCostTheme.colors.income
            }
            NullCostTheme(darkTheme = true) {
                darkBg = MaterialTheme.colorScheme.background
                darkIncome = NullCostTheme.colors.income
            }
        }
        composeRule.waitForIdle()

        assertEquals(NullCostLightColorScheme.background, lightBg)
        assertEquals(NullCostLightExtendedColors.income, lightIncome)
        assertEquals(NullCostDarkColorScheme.background, darkBg)
        assertEquals(NullCostDarkExtendedColors.income, darkIncome)
    }

    @Test
    fun privacyEyeToggleMasksAndUnmasksMoneyComponents() {
        composeRule.setContent {
            val privacyController = rememberPrivacyMaskController(initialHidden = false)
            NullCostTheme(darkTheme = false) {
                ProvidePrivacyMask(controller = privacyController) {
                    Column {
                        PrivacyEyeToggleButton()
                        MoneyText(
                            money = Money(123456L),
                            modifier = Modifier.testTag("balance_amount"),
                        )
                        TransactionAmountText(
                            amount = Money(3550L),
                            type = TransactionType.EXPENSE,
                            modifier = Modifier.testTag("expense_amount"),
                        )
                        TransactionAmountText(
                            amount = Money(800000L),
                            type = TransactionType.INCOME,
                            modifier = Modifier.testTag("income_amount"),
                        )
                    }
                }
            }
        }

        composeRule.onNodeWithTag("balance_amount").assertTextEquals("¥1,234.56")
        composeRule.onNodeWithTag("expense_amount").assertTextEquals("-¥35.50")
        composeRule.onNodeWithTag("income_amount").assertTextEquals("+¥8,000.00")
        composeRule.onNodeWithContentDescription("隐藏金额").assertExists()

        // Toggle eye to hide amounts
        composeRule.onNodeWithTag(PRIVACY_EYE_TOGGLE_TAG).performClick()

        composeRule.onNodeWithTag("balance_amount").assertTextEquals(MoneyMaskFormatter.MASKED_PLACEHOLDER)
        composeRule.onNodeWithTag("expense_amount").assertTextEquals(MoneyMaskFormatter.MASKED_PLACEHOLDER)
        composeRule.onNodeWithTag("income_amount").assertTextEquals(MoneyMaskFormatter.MASKED_PLACEHOLDER)
        composeRule.onNodeWithTag(PRIVACY_EYE_TOGGLE_TAG, useUnmergedTree = false)
            .assertExists()
        composeRule.onNodeWithContentDescription("显示金额").assertExists()

        // Toggle eye again to restore visible amounts
        composeRule.onNodeWithTag(PRIVACY_EYE_TOGGLE_TAG).performClick()

        composeRule.onNodeWithTag("balance_amount").assertTextEquals("¥1,234.56")
        composeRule.onNodeWithTag("expense_amount").assertTextEquals("-¥35.50")
        composeRule.onNodeWithTag("income_amount").assertTextEquals("+¥8,000.00")
        composeRule.onNodeWithContentDescription("隐藏金额").assertContentDescriptionEquals("隐藏金额")
    }

    @Test
    fun localSuppressNextPrivacyRelockProvidesDefaultNoOpAndCustomHook() {
        var suppressCalls = 0
        composeRule.setContent {
            NullCostTheme {
                val defaultSuppress = LocalSuppressNextPrivacyRelock.current
                Column {
                    Button(
                        onClick = { defaultSuppress() },
                        modifier = Modifier.testTag("default_suppress"),
                    ) {
                        Text(text = "default")
                    }
                    CompositionLocalProvider(
                        LocalSuppressNextPrivacyRelock provides { suppressCalls += 1 },
                    ) {
                        val providedSuppress = LocalSuppressNextPrivacyRelock.current
                        Button(
                            onClick = { providedSuppress() },
                            modifier = Modifier.testTag("provided_suppress"),
                        ) {
                            Text(text = "provided")
                        }
                    }
                }
            }
        }

        composeRule.onNodeWithTag("default_suppress").performClick()
        assertEquals(0, suppressCalls)
        composeRule.onNodeWithTag("provided_suppress").performClick()
        assertEquals(1, suppressCalls)
    }
}

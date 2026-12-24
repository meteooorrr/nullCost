package com.nullcost.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.nullcost.core.model.Category
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.DailySummary
import com.nullcost.core.model.Money
import com.nullcost.core.ui.components.CATEGORY_ICON_BADGE_TAG
import com.nullcost.core.ui.components.CONFIRM_ACTION_CONFIRM_TAG
import com.nullcost.core.ui.components.CONFIRM_ACTION_DIALOG_TAG
import com.nullcost.core.ui.components.CONFIRM_ACTION_DISMISS_TAG
import com.nullcost.core.ui.components.CategoryIconBadge
import com.nullcost.core.ui.components.ConfirmActionDialog
import com.nullcost.core.ui.components.DAILY_SUMMARY_BAR_TAG
import com.nullcost.core.ui.components.DAILY_SUMMARY_EXPENSE_TAG
import com.nullcost.core.ui.components.DAILY_SUMMARY_INCOME_TAG
import com.nullcost.core.ui.components.DAILY_SUMMARY_NET_TAG
import com.nullcost.core.ui.components.DailySummaryBar
import com.nullcost.core.ui.components.EMPTY_STATE_ACTION_TAG
import com.nullcost.core.ui.components.EMPTY_STATE_VIEW_TAG
import com.nullcost.core.ui.components.EmptyStateView
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CoreUiComponentsTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun dailySummaryBarRendersTotalsAndHonorsGlobalPrivacyMask() {
        val epochDay = LocalDate.of(2026, 12, 24).toEpochDay()
        val summary = DailySummary(
            localDateEpochDay = epochDay,
            totalIncome = Money(50000L),
            totalExpense = Money(12850L),
            netBalance = Money(37150L),
            transactionCount = 3,
        )

        composeRule.setContent {
            val privacyController = rememberPrivacyMaskController(initialHidden = false)
            NullCostTheme(darkTheme = false) {
                ProvidePrivacyMask(controller = privacyController) {
                    Column {
                        PrivacyEyeToggleButton()
                        DailySummaryBar(summary = summary, todayEpochDay = epochDay)
                    }
                }
            }
        }

        composeRule.onNodeWithTag(DAILY_SUMMARY_BAR_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("12月24日 周四 · 今天").assertIsDisplayed()
        composeRule.onNodeWithTag(DAILY_SUMMARY_EXPENSE_TAG).assertTextEquals("¥128.50")
        composeRule.onNodeWithTag(DAILY_SUMMARY_INCOME_TAG).assertTextEquals("¥500.00")
        composeRule.onNodeWithTag(DAILY_SUMMARY_NET_TAG).assertTextEquals("+¥371.50")

        composeRule.onNodeWithTag(PRIVACY_EYE_TOGGLE_TAG).performClick()

        composeRule.onNodeWithTag(DAILY_SUMMARY_EXPENSE_TAG).assertTextEquals("****")
        composeRule.onNodeWithTag(DAILY_SUMMARY_INCOME_TAG).assertTextEquals("****")
        composeRule.onNodeWithTag(DAILY_SUMMARY_NET_TAG).assertTextEquals("****")
    }

    @Test
    fun categoryIconBadgeRendersDomainCategoryAndFallbackIcons() {
        val activeCategory = Category(
            id = 1L,
            name = "餐饮",
            type = CategoryType.EXPENSE,
            iconKey = "food",
            colorArgb = 0xFFE57373L,
        )
        val archivedCategory = Category(
            id = 2L,
            name = "旧分类",
            type = CategoryType.EXPENSE,
            iconKey = "non_existent_icon",
            colorArgb = 0xFF607D8BL,
            archived = true,
        )

        composeRule.setContent {
            NullCostTheme(darkTheme = true) {
                Column {
                    CategoryIconBadge(category = activeCategory, selected = true)
                    CategoryIconBadge(category = archivedCategory, selected = false)
                }
            }
        }

        composeRule.onAllNodesWithTag(CATEGORY_ICON_BADGE_TAG).assertCountEquals(2)
        composeRule.onNode(hasContentDescription("餐饮"))
            .assertIsDisplayed()
            .assertContentDescriptionEquals("餐饮")
        composeRule.onNode(hasContentDescription("旧分类"))
            .assertIsDisplayed()
            .assertContentDescriptionEquals("旧分类")
    }

    @Test
    fun emptyStateViewRendersTextAndTriggersActionCallback() {
        var actionClicks = 0
        composeRule.setContent {
            NullCostTheme {
                EmptyStateView(
                    title = "暂无流水记录",
                    description = "记一笔日常消费，或导入历史账单",
                    actionLabel = "立即记账",
                    onActionClick = { actionClicks++ },
                )
            }
        }

        composeRule.onNodeWithTag(EMPTY_STATE_VIEW_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("暂无流水记录").assertIsDisplayed()
        composeRule.onNodeWithText("记一笔日常消费，或导入历史账单").assertIsDisplayed()
        composeRule.onNodeWithTag(EMPTY_STATE_ACTION_TAG).performClick()
        assertEquals(1, actionClicks)
    }

    @Test
    fun confirmActionDialogHandlesDestructiveConfirmAndDismissCallbacks() {
        var confirmed = 0
        var dismissed = 0

        composeRule.setContent {
            NullCostTheme {
                ConfirmActionDialog(
                    title = "彻底删除记录？",
                    message = "删除后无法恢复，仅影响回收站内此条目。",
                    confirmLabel = "彻底删除",
                    dismissLabel = "保留",
                    isDestructive = true,
                    onConfirm = { confirmed++ },
                    onDismiss = { dismissed++ },
                )
            }
        }

        composeRule.onNodeWithTag(CONFIRM_ACTION_DIALOG_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("彻底删除记录？").assertIsDisplayed()
        composeRule.onNodeWithText("删除后无法恢复，仅影响回收站内此条目。").assertIsDisplayed()

        composeRule.onNodeWithTag(CONFIRM_ACTION_CONFIRM_TAG).performClick()
        assertEquals(1, confirmed)

        composeRule.onNodeWithTag(CONFIRM_ACTION_DISMISS_TAG).performClick()
        assertEquals(1, dismissed)
    }

    @Test
    fun confirmActionDialogHandlesStandardConfirmation() {
        var confirmed = 0

        composeRule.setContent {
            NullCostTheme {
                ConfirmActionDialog(
                    title = "恢复备份",
                    message = "恢复前将自动保存当前数据快照。",
                    confirmLabel = "确认恢复",
                    isDestructive = false,
                    onConfirm = { confirmed++ },
                    onDismiss = {},
                )
            }
        }

        composeRule.onNodeWithText("恢复备份").assertIsDisplayed()
        composeRule.onNodeWithTag(CONFIRM_ACTION_CONFIRM_TAG).performClick()
        assertEquals(1, confirmed)
    }
}

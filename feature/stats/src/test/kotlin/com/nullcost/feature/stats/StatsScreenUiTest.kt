package com.nullcost.feature.stats

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.database.entity.AccountEntity
import com.nullcost.core.database.entity.CategoryEntity
import com.nullcost.core.database.entity.TransactionEntity
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.TransactionType
import com.nullcost.core.ui.MoneyMaskFormatter
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.PRIVACY_EYE_TOGGLE_TAG
import com.nullcost.core.ui.ProvidePrivacyMask
import com.nullcost.core.ui.components.EMPTY_STATE_VIEW_TAG
import com.nullcost.core.ui.rememberPrivacyMaskController
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class StatsScreenUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val fixedToday = LocalDate.of(2026, 5, 15)
    private lateinit var database: NullCostDatabase
    private lateinit var repository: StatsRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        repository = StatsRepository(database = database)
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun mountStatsRoute(initialHidden: Boolean = false) {
        composeRule.setContent {
            NullCostTheme {
                val privacyController = rememberPrivacyMaskController(initialHidden = initialHidden)
                ProvidePrivacyMask(controller = privacyController) {
                    StatsRoute(
                        repository = repository,
                        todayProvider = { fixedToday },
                    )
                }
            }
        }
    }

    @Test
    fun rendersEmptyStateWhenNoCountableTransactionsExist() {
        runBlocking {
            // Insert only non-countable transactions (transfer + excludeFromStats)
            database.transactionDao().insertAll(
                listOf(
                    txEntity(
                        type = TransactionType.TRANSFER,
                        amountCents = 50_000L,
                        epochDay = fixedToday.toEpochDay(),
                        accountId = 1L,
                        targetAccountId = 2L,
                    ),
                    txEntity(
                        type = TransactionType.EXPENSE,
                        amountCents = 12_000L,
                        epochDay = fixedToday.toEpochDay(),
                        excludeFromStats = true,
                    ),
                ),
            )
        }

        mountStatsRoute()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(STATS_SUMMARY_CARD_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(STATS_SUMMARY_EXPENSE_TAG).assertTextEquals("¥0.00")
        composeRule.onNodeWithTag(STATS_SUMMARY_INCOME_TAG).assertTextEquals("¥0.00")
        composeRule.onNodeWithTag(STATS_SUMMARY_COUNT_TAG).assertTextEquals("计入 0 笔")

        composeRule.onNodeWithTag(STATS_LIST_TAG)
            .performScrollToNode(hasTestTag(STATS_TREND_CHART_CARD_TAG))
        composeRule.onNodeWithTag(STATS_TREND_CHART_CANVAS_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(STATS_CHART_HINT_TAG).assertIsDisplayed()

        composeRule.onNodeWithTag(STATS_LIST_TAG)
            .performScrollToNode(hasTestTag(EMPTY_STATE_VIEW_TAG))
        composeRule.onNodeWithText("2026年5月暂无统计数据").assertIsDisplayed()

        // Empty month also renders empty category breakdown & monthly heatmap safely without crash
        composeRule.onNodeWithTag(STATS_LIST_TAG)
            .performScrollToNode(hasTestTag(STATS_CATEGORY_BREAKDOWN_CARD_TAG))
        composeRule.onNodeWithTag(STATS_CATEGORY_EMPTY_TAG).assertIsDisplayed()

        composeRule.onNodeWithTag(STATS_LIST_TAG)
            .performScrollToNode(hasTestTag(STATS_MONTHLY_DIST_CARD_TAG))
        composeRule.onNodeWithTag(STATS_MONTHLY_DIST_HEATMAP_GRID_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(STATS_MONTHLY_DIST_HINT_TAG).assertIsDisplayed()
    }

    @Test
    fun switchesGranularitiesBrowsesHistoricalPeriodsViaPickerAndReturnsToCurrent() {
        runBlocking {
            database.transactionDao().insertAll(
                listOf(
                    // 2022 historical data
                    txEntity(TransactionType.EXPENSE, 80_000L, LocalDate.of(2022, 8, 12).toEpochDay()),
                    txEntity(TransactionType.INCOME, 200_000L, LocalDate.of(2022, 8, 20).toEpochDay()),
                    // 2024 leap-year February
                    txEntity(TransactionType.EXPENSE, 29_900L, LocalDate.of(2024, 2, 29).toEpochDay()),
                    // 2024-12-30..2025-01-05 cross-year week
                    txEntity(TransactionType.EXPENSE, 6_000L, LocalDate.of(2024, 12, 31).toEpochDay()),
                    txEntity(TransactionType.EXPENSE, 4_000L, LocalDate.of(2025, 1, 2).toEpochDay()),
                    // Current month (2026-05) with partial refund
                    txEntity(TransactionType.EXPENSE, 15_000L, LocalDate.of(2026, 5, 14).toEpochDay()),
                    txEntity(TransactionType.REFUND, 2_500L, LocalDate.of(2026, 5, 15).toEpochDay()),
                    txEntity(TransactionType.INCOME, 100_000L, LocalDate.of(2026, 5, 15).toEpochDay()),
                ),
            )
        }

        mountStatsRoute()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(STATS_SUMMARY_CARD_TAG).fetchSemanticsNodes().isNotEmpty()
        }

        // Default MONTH (2026年5月): net expense = 15000 - 2500 = 12500 (¥125.00), income = ¥1,000.00, net = +¥875.00
        composeRule.onNodeWithTag(STATS_SUMMARY_EXPENSE_TAG).assertTextEquals("¥125.00")
        composeRule.onNodeWithTag(STATS_SUMMARY_INCOME_TAG).assertTextEquals("¥1,000.00")
        composeRule.onNodeWithTag(STATS_SUMMARY_NET_TAG).assertTextEquals("+¥875.00")
        composeRule.onNodeWithTag(STATS_SUMMARY_COUNT_TAG).assertTextEquals("计入 3 笔")

        // Open MONTH picker -> pick historical 2024年2月 via quick year chip + month grid
        composeRule.onNodeWithTag(STATS_PERIOD_LABEL_TAG).performClick()
        composeRule.onNodeWithTag(STATS_PICKER_DIALOG_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(statsPickerQuickYearTag(2024)).performClick()
        composeRule.onNodeWithTag(statsPickerMonthOptionTag(2)).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("2024年2月").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(STATS_SUMMARY_EXPENSE_TAG).assertTextEquals("¥299.00")
        composeRule.onNodeWithTag(STATS_PERIOD_TODAY_CHIP_TAG).assertIsDisplayed()

        // Switch to YEAR -> inspects 2024 (29900 + 6000 = 35900 -> ¥359.00)
        composeRule.onNodeWithTag(STATS_GRANULARITY_YEAR_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("2024年").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(STATS_SUMMARY_EXPENSE_TAG).assertTextEquals("¥359.00")

        // Open YEAR picker -> jump to 2022 via quick historical year chip
        composeRule.onNodeWithTag(STATS_PERIOD_LABEL_TAG).performClick()
        composeRule.onNodeWithTag(STATS_PICKER_DIALOG_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(statsPickerQuickYearTag(2022)).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("2022年").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(STATS_SUMMARY_EXPENSE_TAG).assertTextEquals("¥800.00")
        composeRule.onNodeWithTag(STATS_SUMMARY_INCOME_TAG).assertTextEquals("¥2,000.00")
        composeRule.onNodeWithTag(STATS_SUMMARY_NET_TAG).assertTextEquals("+¥1,200.00")

        // Switch to WEEK -> open picker and select cross-year week 2024.12.30 - 2025.01.05
        composeRule.onNodeWithTag(STATS_GRANULARITY_WEEK_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("第", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(STATS_PERIOD_LABEL_TAG).performClick()
        composeRule.onNodeWithTag(STATS_PICKER_DIALOG_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(statsPickerQuickYearTag(2024)).performScrollTo().performClick()
        composeRule.onNodeWithTag(statsPickerWeekMonthTag(12)).performScrollTo().performClick()
        val crossYearStartEpochDay = LocalDate.of(2024, 12, 30).toEpochDay()
        composeRule.onNodeWithTag(statsPickerWeekOptionTag(crossYearStartEpochDay))
            .performScrollTo()
            .performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("2024.12.30 - 2025.01.05").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(STATS_SUMMARY_EXPENSE_TAG).assertTextEquals("¥100.00")

        // Tap "回到本周" quick chip -> returns to 2026-05-11..2026-05-17
        composeRule.onNodeWithTag(STATS_PERIOD_TODAY_CHIP_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(STATS_PERIOD_TODAY_CHIP_TAG).fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag(STATS_SUMMARY_EXPENSE_TAG).assertTextEquals("¥125.00")
    }

    @Test
    fun privacyEyeToggleMasksAllSummaryAndBreakdownAmountsWithZeroLeakage() {
        runBlocking {
            database.transactionDao().insertAll(
                listOf(
                    txEntity(TransactionType.EXPENSE, 45_678L, LocalDate.of(2026, 5, 10).toEpochDay()),
                    txEntity(TransactionType.INCOME, 123_456L, LocalDate.of(2026, 5, 10).toEpochDay()),
                ),
            )
        }

        mountStatsRoute(initialHidden = false)

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(STATS_SUMMARY_CARD_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(STATS_SUMMARY_EXPENSE_TAG).assertTextEquals("¥456.78")
        composeRule.onNodeWithTag(STATS_SUMMARY_INCOME_TAG).assertTextEquals("¥1,234.56")
        composeRule.onNodeWithTag(STATS_SUMMARY_NET_TAG).assertTextEquals("+¥777.78")

        composeRule.onNodeWithTag(STATS_LIST_TAG)
            .performScrollToNode(hasTestTag(statsBucketRowTag("2026-05-10")))
        composeRule.onNodeWithTag(statsBucketExpenseTag("2026-05-10")).assertTextEquals("¥456.78")
        composeRule.onNodeWithTag(statsBucketIncomeTag("2026-05-10")).assertTextEquals("¥1,234.56")
        composeRule.onNodeWithTag(statsBucketNetTag("2026-05-10")).assertTextEquals("+¥777.78")

        // Toggle privacy eye button ON -> every monetary value must become "****"
        composeRule.onNodeWithTag(PRIVACY_EYE_TOGGLE_TAG).performClick()

        val masked = MoneyMaskFormatter.MASKED_PLACEHOLDER
        composeRule.onNodeWithTag(statsBucketExpenseTag("2026-05-10")).assertTextEquals(masked)
        composeRule.onNodeWithTag(statsBucketIncomeTag("2026-05-10")).assertTextEquals(masked)
        composeRule.onNodeWithTag(statsBucketNetTag("2026-05-10")).assertTextEquals(masked)
        composeRule.onNodeWithTag(STATS_LIST_TAG)
            .performScrollToNode(hasTestTag(STATS_SUMMARY_CARD_TAG))
        composeRule.onNodeWithTag(STATS_SUMMARY_EXPENSE_TAG).assertTextEquals(masked)
        composeRule.onNodeWithTag(STATS_SUMMARY_INCOME_TAG).assertTextEquals(masked)
        composeRule.onNodeWithTag(STATS_SUMMARY_NET_TAG).assertTextEquals(masked)

        assertTrue(composeRule.onAllNodesWithText("456.78", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("1,234.56", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("777.78", substring = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun periodStepperButtonsAndEmptyBucketToggleWorkInUi() {
        runBlocking {
            database.transactionDao().insertAll(
                listOf(
                    txEntity(TransactionType.EXPENSE, 3_000L, LocalDate.of(2026, 4, 10).toEpochDay()),
                    txEntity(TransactionType.EXPENSE, 5_000L, LocalDate.of(2026, 5, 10).toEpochDay()),
                ),
            )
        }

        mountStatsRoute()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(STATS_SUMMARY_CARD_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(STATS_SUMMARY_EXPENSE_TAG).assertTextEquals("¥50.00")

        // By default only active buckets show; toggling reveals zero-activity days in May 2026
        composeRule.onNodeWithTag(STATS_LIST_TAG)
            .performScrollToNode(hasTestTag(STATS_BUCKET_TOGGLE_EMPTY_TAG))
        assertTrue(
            composeRule.onAllNodesWithTag(statsBucketRowTag("2026-05-01")).fetchSemanticsNodes().isEmpty(),
        )
        composeRule.onNodeWithTag(STATS_BUCKET_TOGGLE_EMPTY_TAG).performClick()
        composeRule.onNodeWithTag(STATS_LIST_TAG)
            .performScrollToNode(hasTestTag(statsBucketRowTag("2026-05-01")))
        composeRule.onNodeWithTag(statsBucketExpenseTag("2026-05-01")).assertTextEquals("¥0.00")

        // Step previous month via "<" button -> 2026年4月
        composeRule.onNodeWithTag(STATS_LIST_TAG)
            .performScrollToNode(hasTestTag(STATS_PERIOD_PREV_TAG))
        composeRule.onNodeWithTag(STATS_PERIOD_PREV_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("2026年4月").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(STATS_SUMMARY_EXPENSE_TAG).assertTextEquals("¥30.00")

        // Step next month via ">" button -> back to 2026年5月
        composeRule.onNodeWithTag(STATS_PERIOD_NEXT_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("2026年5月").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(STATS_SUMMARY_EXPENSE_TAG).assertTextEquals("¥50.00")
    }

    @Test
    fun trendChartSwitchingNodeTapAndPrivacyMaskWorkCleanly() {
        seedTrendComparisonDataset()
        mountStatsRoute(initialHidden = false)

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(STATS_SUMMARY_CARD_TAG).fetchSemanticsNodes().isNotEmpty()
        }

        // Scroll to 31-day trend chart card, toggle BAR <-> LINE and series filters
        composeRule.onNodeWithTag(STATS_LIST_TAG)
            .performScrollToNode(hasTestTag(STATS_TREND_CHART_CARD_TAG))
        composeRule.onNodeWithTag(STATS_TREND_CHART_CANVAS_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(STATS_CHART_TYPE_BAR_TAG).performClick()
        composeRule.onNodeWithTag(STATS_CHART_SERIES_EXPENSE_TAG).performClick()
        composeRule.onNodeWithTag(STATS_CHART_SERIES_BOTH_TAG).performClick()
        composeRule.onNodeWithTag(STATS_CHART_TYPE_LINE_TAG).performClick()

        // Tap left edge of Canvas -> selects first day of month (5月1日: expense ¥50.00, 1 笔)
        composeRule.onNodeWithTag(STATS_TREND_CHART_CANVAS_TAG).performTouchInput {
            click(Offset(x = 1f, y = height / 2f))
        }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(STATS_CHART_SELECTED_NODE_CARD_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(STATS_CHART_SELECTED_NODE_LABEL_TAG).assertTextEquals("5月1日")
        composeRule.onNodeWithTag(STATS_CHART_SELECTED_NODE_EXPENSE_TAG).assertTextEquals("¥50.00")
        composeRule.onNodeWithTag(STATS_CHART_SELECTED_NODE_COUNT_TAG).assertTextEquals("· 1 笔")

        // Step next node via ">" button -> 5月2日 (¥0.00)
        composeRule.onNodeWithTag(STATS_CHART_NODE_NEXT_TAG).performClick()
        composeRule.onNodeWithTag(STATS_CHART_SELECTED_NODE_LABEL_TAG).assertTextEquals("5月2日")

        // Toggle privacy eye ON -> Y-axis ticks, selected node card, and comparison cards ALL mask to ****
        composeRule.onNodeWithTag(PRIVACY_EYE_TOGGLE_TAG).performClick()
        val masked = MoneyMaskFormatter.MASKED_PLACEHOLDER
        composeRule.onNodeWithTag(STATS_CHART_SELECTED_NODE_EXPENSE_TAG).assertTextEquals(masked)
        composeRule.onNodeWithTag(STATS_CHART_SELECTED_NODE_INCOME_TAG).assertTextEquals(masked)
        composeRule.onNodeWithTag(STATS_CHART_SELECTED_NODE_NET_TAG).assertTextEquals(masked)
        composeRule.onNodeWithTag(statsChartYTickTag(0)).assertTextEquals(masked)

        composeRule.onNodeWithTag(STATS_LIST_TAG)
            .performScrollToNode(hasTestTag(STATS_COMPARISON_SECTION_TAG))
        assertComparisonScopeMasked("sequential", masked)
        assertComparisonScopeMasked("yoy", masked)
        assertTrue(composeRule.onAllNodesWithText("%", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("¥", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("+", substring = true).fetchSemanticsNodes().isEmpty())
    }

    private fun assertComparisonScopeMasked(scope: String, masked: String) {
        StatsComparisonMetricType.entries.forEach { metric ->
            composeRule.onNodeWithTag(statsComparisonBadgeTag(scope, metric)).assertTextEquals(masked)
            composeRule.onNodeWithTag(statsComparisonDeltaTag(scope, metric)).assertTextEquals(masked)
        }
    }

    @Test
    fun comparisonCardsAndMultiPointChartsRenderAcrossMonthYearAndWeek() {
        seedTrendComparisonDataset()
        mountStatsRoute(initialHidden = false)

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(STATS_SUMMARY_CARD_TAG).fetchSemanticsNodes().isNotEmpty()
        }

        // Verify MoM & YoY comparison cards render exact values for MONTH (2026-05: exp ¥300 vs Apr ¥200 -> +50.0%)
        composeRule.onNodeWithTag(STATS_LIST_TAG)
            .performScrollToNode(hasTestTag(STATS_COMPARISON_SECTION_TAG))
        composeRule.onNodeWithTag(
            statsComparisonBadgeTag("sequential", StatsComparisonMetricType.EXPENSE),
        ).assertTextEquals("+50.0%")
        composeRule.onNodeWithTag(
            statsComparisonDeltaTag("sequential", StatsComparisonMetricType.EXPENSE),
        ).assertTextEquals("+¥100.00")
        composeRule.onNodeWithTag(
            statsComparisonBadgeTag("yoy", StatsComparisonMetricType.EXPENSE),
        ).assertTextEquals("+200.0%")

        // Select a node before switching granularity -> verify stale node clears on switch to YEAR
        composeRule.onNodeWithTag(STATS_LIST_TAG)
            .performScrollToNode(hasTestTag(STATS_TREND_CHART_CARD_TAG))
        composeRule.onNodeWithTag(STATS_TREND_CHART_CANVAS_TAG).performTouchInput {
            click(Offset(x = 1f, y = height / 2f))
        }
        composeRule.onNodeWithTag(STATS_CHART_SELECTED_NODE_CARD_TAG).assertIsDisplayed()

        composeRule.onNodeWithTag(STATS_LIST_TAG)
            .performScrollToNode(hasTestTag(STATS_GRANULARITY_YEAR_TAG))
        composeRule.onNodeWithTag(STATS_GRANULARITY_YEAR_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("2026年").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(
            composeRule.onAllNodesWithTag(STATS_CHART_SELECTED_NODE_CARD_TAG).fetchSemanticsNodes().isEmpty(),
        )
        composeRule.onNodeWithTag(STATS_LIST_TAG)
            .performScrollToNode(hasTestTag(STATS_COMPARISON_SECTION_TAG))
        assertTrue(
            composeRule.onAllNodesWithTag(STATS_COMPARISON_SEQUENTIAL_TAG).fetchSemanticsNodes().isEmpty(),
        )
        composeRule.onNodeWithTag(STATS_COMPARISON_YOY_TAG).assertIsDisplayed()

        // 12-month YEAR bar chart & 7-day WEEK line chart render cleanly without crash
        composeRule.onNodeWithTag(STATS_LIST_TAG)
            .performScrollToNode(hasTestTag(STATS_TREND_CHART_CARD_TAG))
        composeRule.onNodeWithTag(STATS_CHART_TYPE_BAR_TAG).performClick()
        composeRule.onNodeWithTag(STATS_TREND_CHART_CANVAS_TAG).assertIsDisplayed()

        composeRule.onNodeWithTag(STATS_LIST_TAG)
            .performScrollToNode(hasTestTag(STATS_GRANULARITY_WEEK_TAG))
        composeRule.onNodeWithTag(STATS_GRANULARITY_WEEK_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("第", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(STATS_LIST_TAG)
            .performScrollToNode(hasTestTag(STATS_TREND_CHART_CARD_TAG))
        composeRule.onNodeWithText("按天 · 7天").assertIsDisplayed()
        composeRule.onNodeWithTag(STATS_TREND_CHART_CANVAS_TAG).assertIsDisplayed()
    }

    private fun seedTrendComparisonDataset() = runBlocking {
        database.transactionDao().insertAll(
            listOf(
                // 2025-05 (YoY baseline): expense ¥100, income ¥500
                txEntity(TransactionType.EXPENSE, 10_000L, LocalDate.of(2025, 5, 10).toEpochDay()),
                txEntity(TransactionType.INCOME, 50_000L, LocalDate.of(2025, 5, 10).toEpochDay()),
                // 2026-04 (MoM baseline): expense ¥200, income ¥400
                txEntity(TransactionType.EXPENSE, 20_000L, LocalDate.of(2026, 4, 15).toEpochDay()),
                txEntity(TransactionType.INCOME, 40_000L, LocalDate.of(2026, 4, 15).toEpochDay()),
                // 2026-05 (31-day month): day 1, day 15, day 31 populated
                txEntity(TransactionType.EXPENSE, 5_000L, LocalDate.of(2026, 5, 1).toEpochDay()),
                txEntity(TransactionType.EXPENSE, 10_000L, LocalDate.of(2026, 5, 15).toEpochDay()),
                txEntity(TransactionType.INCOME, 60_000L, LocalDate.of(2026, 5, 15).toEpochDay()),
                txEntity(TransactionType.EXPENSE, 15_000L, LocalDate.of(2026, 5, 31).toEpochDay()),
            ),
        )
    }

    @Test
    fun categoryPieRankingDrillDownAndMonthlyHeatmapBarRespectPrivacyMask() {
        val ids = seedCategoryAndHeatmapDataset()
        mountStatsRoute(initialHidden = false)

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(STATS_SUMMARY_CARD_TAG).fetchSemanticsNodes().isNotEmpty()
        }

        // Verify Category Share Pie Chart & descending ranking (餐饮 75.0% ¥150.00, 未分类 25.0% ¥50.00)
        composeRule.onNodeWithTag(STATS_LIST_TAG)
            .performScrollToNode(hasTestTag(STATS_CATEGORY_BREAKDOWN_CARD_TAG))
        composeRule.onNodeWithTag(STATS_CATEGORY_PIE_CANVAS_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(STATS_CATEGORY_PIE_CENTER_AMOUNT_TAG).assertTextEquals("¥200.00")
        composeRule.onNodeWithTag(statsCategoryShareTag(ids.foodCatId), useUnmergedTree = true)
            .assertTextEquals("75.0%")
        composeRule.onNodeWithTag(statsCategoryAmountTag(ids.foodCatId), useUnmergedTree = true)
            .assertTextEquals("¥150.00")
        composeRule.onNodeWithTag(statsCategoryShareTag(null), useUnmergedTree = true)
            .assertTextEquals("25.0%")

        // Tap 餐饮 row -> opens drill-down detail dialog with refund offset & account name
        composeRule.onNodeWithTag(statsCategoryRowTag(ids.foodCatId)).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(STATS_CATEGORY_DETAIL_DIALOG_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(STATS_CATEGORY_DETAIL_NET_AMOUNT_TAG).assertTextEquals("¥150.00")
        composeRule.onNodeWithTag(STATS_CATEGORY_DETAIL_COUNT_TAG).assertTextEquals("共 2 笔")
        composeRule.onNodeWithText("退款冲抵").assertIsDisplayed()
        composeRule.onNodeWithText("家庭聚餐").assertIsDisplayed()
        composeRule.onNodeWithText("拼单退回").assertIsDisplayed()
        composeRule.onAllNodesWithText("2026-05-15 · 招行卡").assertCountEquals(2)
        composeRule.onNodeWithTag(STATS_CATEGORY_DETAIL_CLOSE_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(STATS_CATEGORY_DETAIL_DIALOG_TAG).fetchSemanticsNodes().isEmpty()
        }

        // Switch category direction to INCOME -> shows 工资 100.0% ¥500.00
        composeRule.onNodeWithTag(STATS_CATEGORY_DIR_INCOME_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(statsCategoryRowTag(ids.salaryCatId)).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(STATS_CATEGORY_PIE_CENTER_AMOUNT_TAG).assertTextEquals("¥500.00")
        composeRule.onNodeWithTag(statsCategoryShareTag(ids.salaryCatId), useUnmergedTree = true)
            .assertTextEquals("100.0%")

        // Scroll to Monthly Daily Distribution card: tap day 15 in heatmap -> verify inline readout
        composeRule.onNodeWithTag(STATS_LIST_TAG)
            .performScrollToNode(hasTestTag(STATS_MONTHLY_DIST_CARD_TAG))
        composeRule.onNodeWithTag(STATS_MONTHLY_DIST_HEATMAP_GRID_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(statsHeatmapDayTag(15)).performClick()
        composeRule.onNodeWithTag(STATS_MONTHLY_DIST_SELECTED_CARD_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(STATS_MONTHLY_DIST_SELECTED_DATE_TAG).assertTextEquals("2026年5月15日 周五")
        composeRule.onNodeWithTag(STATS_MONTHLY_DIST_SELECTED_EXPENSE_TAG).assertTextEquals("¥150.00")
        composeRule.onNodeWithTag(STATS_MONTHLY_DIST_SELECTED_INCOME_TAG).assertTextEquals("¥500.00")
        composeRule.onNodeWithTag(STATS_MONTHLY_DIST_SELECTED_NET_TAG).assertTextEquals("+¥350.00")

        // Switch metric to 净结余 and mode to 柱状图 -> renders bar canvas and verifies bar-canvas tap end-to-end
        composeRule.onNodeWithTag(STATS_MONTHLY_DIST_METRIC_NET_TAG).performClick()
        composeRule.onNodeWithTag(STATS_MONTHLY_DIST_MODE_BAR_TAG).performClick()
        composeRule.onNodeWithTag(STATS_MONTHLY_DIST_BAR_CANVAS_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(STATS_MONTHLY_DIST_BAR_CANVAS_TAG).performTouchInput {
            click(Offset(x = 1f, y = height / 2f))
        }
        composeRule.onNodeWithTag(STATS_MONTHLY_DIST_SELECTED_DATE_TAG).assertTextEquals("2026年5月1日 周五")
        composeRule.onNodeWithTag(STATS_MONTHLY_DIST_SELECTED_EXPENSE_TAG).assertTextEquals("¥0.00")

        // Toggle privacy eye ON -> ALL amounts across bar Y-axis, selected day readout, pie & detail dialog mask to ****
        composeRule.onNodeWithTag(PRIVACY_EYE_TOGGLE_TAG).performClick()
        val masked = MoneyMaskFormatter.MASKED_PLACEHOLDER
        composeRule.onNodeWithTag(STATS_MONTHLY_DIST_SELECTED_EXPENSE_TAG).assertTextEquals(masked)
        composeRule.onNodeWithTag(STATS_MONTHLY_DIST_SELECTED_INCOME_TAG).assertTextEquals(masked)
        composeRule.onNodeWithTag(STATS_MONTHLY_DIST_SELECTED_NET_TAG).assertTextEquals(masked)
        composeRule.onNodeWithTag(statsDistBarYTickTag(0)).assertTextEquals(masked)

        composeRule.onNodeWithTag(STATS_LIST_TAG)
            .performScrollToNode(hasTestTag(STATS_CATEGORY_BREAKDOWN_CARD_TAG))
        composeRule.onNodeWithTag(STATS_CATEGORY_PIE_CENTER_AMOUNT_TAG).assertTextEquals(masked)
        composeRule.onNodeWithTag(statsCategoryAmountTag(ids.salaryCatId), useUnmergedTree = true)
            .assertTextEquals(masked)

        // Open category detail while hidden -> net total & item amounts mask to ****
        composeRule.onNodeWithTag(statsCategoryRowTag(ids.salaryCatId)).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(STATS_CATEGORY_DETAIL_DIALOG_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(STATS_CATEGORY_DETAIL_NET_AMOUNT_TAG).assertTextEquals(masked)
        composeRule.onNodeWithTag(statsCategoryDetailItemAmountTag(ids.salaryTxId)).assertTextEquals(masked)
        composeRule.onNodeWithTag(STATS_CATEGORY_DETAIL_CLOSE_TAG).performClick()
    }

    private data class SeededF015Ids(
        val foodCatId: Long,
        val salaryCatId: Long,
        val salaryTxId: Long,
    )

    private fun seedCategoryAndHeatmapDataset(): SeededF015Ids = runBlocking {
        val foodCatId = database.categoryDao().insert(
            CategoryEntity(name = "餐饮", type = CategoryType.EXPENSE, iconKey = "food", colorArgb = 0xFFE57373L),
        )
        val salaryCatId = database.categoryDao().insert(
            CategoryEntity(name = "工资", type = CategoryType.INCOME, iconKey = "salary", colorArgb = 0xFF4DB6ACL),
        )
        val bankId = database.accountDao().insert(
            AccountEntity(name = "招行卡", type = AccountType.BANK_CARD),
        )
        val day10 = LocalDate.of(2026, 5, 10).toEpochDay()
        val day15 = LocalDate.of(2026, 5, 15).toEpochDay()
        val foodExpId = database.transactionDao().insert(
            txEntity(
                type = TransactionType.EXPENSE,
                amountCents = 20_000L,
                epochDay = day15,
                categoryId = foodCatId,
                accountId = bankId,
                note = "家庭聚餐",
            ),
        )
        database.transactionDao().insertAll(
            listOf(
                txEntity(
                    type = TransactionType.REFUND,
                    amountCents = 5_000L,
                    epochDay = day15,
                    categoryId = foodCatId,
                    accountId = bankId,
                    refundOfId = foodExpId,
                    note = "拼单退回",
                ),
                txEntity(
                    type = TransactionType.EXPENSE,
                    amountCents = 5_000L,
                    epochDay = day10,
                    categoryId = null,
                    note = "杂项",
                ),
            ),
        )
        val salaryTxId = database.transactionDao().insert(
            txEntity(
                type = TransactionType.INCOME,
                amountCents = 50_000L,
                epochDay = day15,
                categoryId = salaryCatId,
                accountId = bankId,
                note = "工资入账",
            ),
        )
        SeededF015Ids(foodCatId = foodCatId, salaryCatId = salaryCatId, salaryTxId = salaryTxId)
    }

    @Test
    fun negativeNetCategoryMasksPolarityCenterLabelAndHintWhenAmountsHidden() {
        val catId = runBlocking {
            val id = database.categoryDao().insert(
                CategoryEntity(name = "购物", type = CategoryType.EXPENSE, iconKey = "shopping", colorArgb = 0xFFFFB74DL),
            )
            val day15 = LocalDate.of(2026, 5, 15).toEpochDay()
            database.transactionDao().insertAll(
                listOf(
                    txEntity(TransactionType.EXPENSE, 5_000L, day15, categoryId = id, note = "买衣服"),
                    txEntity(TransactionType.REFUND, 12_000L, day15, categoryId = id, note = "退货退款"),
                ),
            )
            id
        }

        mountStatsRoute(initialHidden = false)

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(STATS_SUMMARY_CARD_TAG).fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag(STATS_LIST_TAG)
            .performScrollToNode(hasTestTag(STATS_CATEGORY_BREAKDOWN_CARD_TAG))
        composeRule.onNodeWithTag(STATS_CATEGORY_PIE_CENTER_LABEL_TAG).assertTextEquals("净退款")
        composeRule.onNodeWithTag(STATS_CATEGORY_NEGATIVE_HINT_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(statsCategoryShareTag(catId), useUnmergedTree = true).assertTextEquals("净退款")

        // Toggle privacy eye ON -> center label falls back to 净支出, negative hint & 净退款 share hide/mask
        composeRule.onNodeWithTag(PRIVACY_EYE_TOGGLE_TAG).performClick()
        val masked = MoneyMaskFormatter.MASKED_PLACEHOLDER
        composeRule.onNodeWithTag(STATS_CATEGORY_PIE_CENTER_LABEL_TAG).assertTextEquals("净支出")
        composeRule.onNodeWithTag(STATS_CATEGORY_PIE_CENTER_AMOUNT_TAG).assertTextEquals(masked)
        assertTrue(
            composeRule.onAllNodesWithTag(STATS_CATEGORY_NEGATIVE_HINT_TAG).fetchSemanticsNodes().isEmpty(),
        )
        composeRule.onNodeWithTag(statsCategoryShareTag(catId), useUnmergedTree = true).assertTextEquals(masked)
        composeRule.onNodeWithTag(statsCategoryAmountTag(catId), useUnmergedTree = true).assertTextEquals(masked)
        assertTrue(composeRule.onAllNodesWithText("净退款", substring = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun zeroArgumentStatsRouteRendersFallbackCleanly() {
        composeRule.setContent {
            NullCostTheme {
                StatsRoute()
            }
        }
        composeRule.onNodeWithTag(STATS_SCREEN_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("nullCost · 统计").assertIsDisplayed()
    }

    private fun txEntity(
        type: TransactionType,
        amountCents: Long,
        epochDay: Long,
        categoryId: Long? = null,
        accountId: Long? = null,
        targetAccountId: Long? = null,
        excludeFromStats: Boolean = false,
        refundOfId: Long? = null,
        note: String = "",
    ): TransactionEntity = TransactionEntity(
        type = type,
        amountCents = amountCents,
        occurredAtEpochMillis = epochDay * 86_400_000L + 43_200_000L,
        localDateEpochDay = epochDay,
        categoryId = categoryId,
        accountId = accountId,
        targetAccountId = targetAccountId,
        excludeFromStats = excludeFromStats,
        refundOfId = refundOfId,
        note = note,
    )
}

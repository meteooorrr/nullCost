package com.nullcost.feature.stats

import android.content.Context
import android.graphics.BitmapFactory
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.database.entity.CategoryEntity
import com.nullcost.core.database.entity.TransactionEntity
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.TransactionType
import com.nullcost.core.storage.ReceiptImageFormat
import com.nullcost.core.storage.SafArtifactExporter
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.ProvidePrivacyMask
import com.nullcost.core.ui.rememberPrivacyMaskController
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class StatsReportExportUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val fixedToday = LocalDate.of(2026, 5, 15)
    private val fixedGeneratedAt = LocalDateTime.of(2026, 5, 15, 20, 0)
    private lateinit var database: NullCostDatabase
    private lateinit var repository: StatsRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        repository = StatsRepository(database = database)
        runBlocking {
            val catId = database.categoryDao().insert(
                CategoryEntity(name = "餐饮", type = CategoryType.EXPENSE, iconKey = "food", colorArgb = 0xFFE57373L),
            )
            database.transactionDao().insertAll(
                listOf(
                    TransactionEntity(
                        type = TransactionType.EXPENSE,
                        amountCents = 12_345L,
                        occurredAtEpochMillis = fixedToday.toEpochDay() * 86_400_000L + 43_200_000L,
                        localDateEpochDay = fixedToday.toEpochDay(),
                        categoryId = catId,
                        note = "午餐",
                    ),
                    TransactionEntity(
                        type = TransactionType.INCOME,
                        amountCents = 80_000L,
                        occurredAtEpochMillis = fixedToday.toEpochDay() * 86_400_000L + 50_000_000L,
                        localDateEpochDay = fixedToday.toEpochDay(),
                        note = "兼职",
                    ),
                ),
            )
        }
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun mountRoute(
        initialHidden: Boolean = false,
        safArtifactExporter: SafArtifactExporter? = null,
        onSystemSavePng: StatsReportSystemSaveSink? = null,
    ) {
        composeRule.setContent {
            NullCostTheme {
                val privacyController = rememberPrivacyMaskController(initialHidden = initialHidden)
                ProvidePrivacyMask(controller = privacyController) {
                    StatsRoute(
                        repository = repository,
                        todayProvider = { fixedToday },
                        safArtifactExporter = safArtifactExporter,
                        onSystemSavePng = onSystemSavePng,
                        generatedAtProvider = { fixedGeneratedAt },
                    )
                }
            }
        }
    }

    @Test
    fun opensExportDialogTogglesPrivacyMaskAndExportsToSafChartsWithSnackbar() {
        val safFixture = StatsTestSafFixture(bound = true)
        mountRoute(initialHidden = false, safArtifactExporter = safFixture.artifactExporter)

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(STATS_SUMMARY_CARD_TAG).fetchSemanticsNodes().isNotEmpty()
        }

        // Open export dialog from TopAppBar
        composeRule.onNodeWithTag(STATS_EXPORT_BUTTON_TAG).performClick()
        composeRule.onNodeWithTag(STATS_EXPORT_DIALOG_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(STATS_EXPORT_PERIOD_TAG).assertTextContains("2026年5月")
        composeRule.onNodeWithTag(STATS_EXPORT_FILENAME_TAG)
            .assertTextContains("stats_2026_05.png", substring = true)
        composeRule.onNodeWithTag(STATS_EXPORT_PRIVACY_SWITCH_TAG).assertIsOff()

        // Toggle privacy mask ON and export to SAF charts/
        composeRule.onNodeWithTag(STATS_EXPORT_PRIVACY_SWITCH_TAG).performClick()
        composeRule.onNodeWithTag(STATS_EXPORT_PRIVACY_SWITCH_TAG).assertIsOn()
        composeRule.onNodeWithTag(STATS_EXPORT_SAF_BUTTON_TAG).performClick()

        // Dialog closes and Snackbar reports canonical relative path with privacy confirmation
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(STATS_EXPORT_DIALOG_TAG).fetchSemanticsNodes().isEmpty() &&
                composeRule.onAllNodesWithText(
                    "已导出报表（已隐藏金额）：charts/stats_2026_05.png",
                ).fetchSemanticsNodes().isNotEmpty()
        }

        // Verify valid PNG bytes landed in SAF charts/
        val pngBytes = safFixture.readChartsFile("stats_2026_05.png")
        assertNotNull(pngBytes)
        assertEquals(ReceiptImageFormat.PNG, ReceiptImageFormat.detectFromBytes(pngBytes!!))
        val decoded = BitmapFactory.decodeByteArray(pngBytes, 0, pngBytes.size)
        assertNotNull(decoded)
        assertEquals(StatsReportPngRenderer.DEFAULT_REPORT_WIDTH_PX, decoded.width)
        decoded.recycle()
    }

    @Test
    fun showsActionableErrorSnackbarAndSafHintWhenSafDirectoryIsNotBound() {
        val safFixture = StatsTestSafFixture(bound = false)
        mountRoute(initialHidden = false, safArtifactExporter = safFixture.artifactExporter)

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(STATS_SUMMARY_CARD_TAG).fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag(STATS_EXPORT_BUTTON_TAG).performClick()
        composeRule.onNodeWithTag(STATS_EXPORT_SAF_BUTTON_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("尚未绑定公开存储目录", substring = true)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        // Re-opening dialog displays the diagnostic SAF health guidance
        composeRule.onNodeWithTag(STATS_EXPORT_BUTTON_TAG).performClick()
        composeRule.onNodeWithTag(STATS_EXPORT_SAF_HINT_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(STATS_EXPORT_CANCEL_BUTTON_TAG).performClick()
    }

    @Test
    fun systemSaveFallbackDefaultsPrivacyFromLocalHideAmountsAndExportsValidPng() {
        var savedSpec: StatsReportExportSpec? = null
        var savedBytes: ByteArray? = null
        mountRoute(
            initialHidden = true,
            safArtifactExporter = null,
            onSystemSavePng = StatsReportSystemSaveSink { spec, bytes ->
                savedSpec = spec
                savedBytes = bytes
                Result.success(spec.fileName)
            },
        )

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(STATS_SUMMARY_CARD_TAG).fetchSemanticsNodes().isNotEmpty()
        }

        // Switch to YEAR granularity -> canonical filename becomes stats_2026.png
        composeRule.onNodeWithTag(STATS_GRANULARITY_YEAR_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(STATS_PERIOD_LABEL_TAG).fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithText("2026年").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag(STATS_EXPORT_BUTTON_TAG).performClick()
        composeRule.onNodeWithTag(STATS_EXPORT_DIALOG_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(STATS_EXPORT_FILENAME_TAG)
            .assertTextContains("stats_2026.png", substring = true)
        // Privacy toggle defaults ON because LocalHideAmounts is true
        composeRule.onNodeWithTag(STATS_EXPORT_PRIVACY_SWITCH_TAG).assertIsOn()
        // SAF button hidden when safArtifactExporter is null
        assertTrue(composeRule.onAllNodesWithTag(STATS_EXPORT_SAF_BUTTON_TAG).fetchSemanticsNodes().isEmpty())

        composeRule.onNodeWithTag(STATS_EXPORT_SYSTEM_SAVE_BUTTON_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("已保存报表（已隐藏金额）：stats_2026.png")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        assertEquals("stats_2026.png", savedSpec?.fileName)
        assertNotNull(savedBytes)
        assertEquals(ReceiptImageFormat.PNG, ReceiptImageFormat.detectFromBytes(savedBytes!!))
        assertTrue(composeRule.onAllNodesWithText("123.45", substring = true).fetchSemanticsNodes().isEmpty())
    }
}

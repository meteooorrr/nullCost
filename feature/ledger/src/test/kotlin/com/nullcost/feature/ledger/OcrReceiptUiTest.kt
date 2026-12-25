package com.nullcost.feature.ledger

import android.content.ActivityNotFoundException
import android.content.Context
import android.net.Uri
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.database.entity.AccountEntity
import com.nullcost.core.database.entity.CategoryEntity
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.Money
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.ProvidePrivacyMask
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class OcrReceiptUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var database: NullCostDatabase
    private lateinit var repository: LedgerRepository
    private val hideAmountsState = mutableStateOf(false)
    private val fixedZone: ZoneId = ZoneId.of("Asia/Shanghai")

    private var drinksCategoryId: Long = 0L
    private var shoppingCategoryId: Long = 0L
    private var foodCategoryId: Long = 0L
    private var wechatId: Long = 0L
    private var huabeiId: Long = 0L

    @Before
    fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        repository = LedgerRepository(database = database)
        hideAmountsState.value = false

        foodCategoryId = database.categoryDao().insert(
            CategoryEntity(name = "餐饮", type = CategoryType.EXPENSE, iconKey = "food", colorArgb = 0xFFE57373L),
        )
        database.categoryDao().insert(
            CategoryEntity(
                name = "买菜",
                type = CategoryType.EXPENSE,
                iconKey = "grocery",
                colorArgb = 0xFF81C784L,
                sortOrder = 1,
            ),
        )
        drinksCategoryId = database.categoryDao().insert(
            CategoryEntity(
                name = "饮品",
                type = CategoryType.EXPENSE,
                iconKey = "drink",
                colorArgb = 0xFFFFB74DL,
                sortOrder = 2,
            ),
        )
        shoppingCategoryId = database.categoryDao().insert(
            CategoryEntity(
                name = "购物",
                type = CategoryType.EXPENSE,
                iconKey = "shopping",
                colorArgb = 0xFFAB47BCL,
                sortOrder = 3,
            ),
        )
        wechatId = database.accountDao().insert(
            AccountEntity(name = "微信零钱", type = AccountType.WECHAT, balanceCents = 20_000L),
        )
        huabeiId = database.accountDao().insert(
            AccountEntity(
                name = "花呗",
                type = AccountType.HUABEI,
                balanceCents = 10_000L,
                isLiability = true,
            ),
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun launchQuickEntry(
        recognizer: ReceiptOcrRecognizer,
        archiver: ReceiptScreenshotArchiver? = null,
        onBeforeLaunchPhotoPicker: () -> Unit = {},
        onPickOcrImage: (PickVisualMediaRequest, (Uri?) -> Unit) -> Unit,
    ) {
        composeRule.setContent {
            NullCostTheme {
                ProvidePrivacyMask(
                    hideAmounts = hideAmountsState.value,
                    onToggle = { hideAmountsState.value = !hideAmountsState.value },
                ) {
                    LedgerRoute(
                        repository = repository,
                        zoneId = fixedZone,
                        receiptOcrRecognizer = recognizer,
                        receiptArchiver = archiver,
                        onBeforeLaunchPhotoPicker = onBeforeLaunchPhotoPicker,
                        onPickOcrImage = onPickOcrImage,
                    )
                }
            }
        }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(LEDGER_HOME_ADD_FAB_TAG)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithTag(LEDGER_HOME_ADD_FAB_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(OCR_ENTRY_BUTTON_TAG)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
    }

    @Test
    fun photoPickerUsesImageOnlyAndWeChatOcrLearnsRuleAndMasksPrivacy() {
        var capturedRequest: PickVisualMediaRequest? = null
        val launchEvents = mutableListOf<String>()
        val wechatOcr = """
            微信支付
            支付成功
            瑞幸咖啡
            ¥18.50
            支付方式 微信零钱
            完成
        """.trimIndent()
        launchQuickEntry(
            recognizer = object : ReceiptOcrRecognizer {
                override suspend fun recognizeText(imageUri: Uri): Result<String> = Result.success(wechatOcr)
            },
            onBeforeLaunchPhotoPicker = { launchEvents.add("before_launch") },
            onPickOcrImage = { request, onPicked ->
                launchEvents.add("pick_image")
                capturedRequest = request
                onPicked(Uri.parse("content://picker/wechat_receipt.png"))
            },
        )

        composeRule.onNodeWithTag(OCR_ENTRY_BUTTON_TAG).assertIsDisplayed().performClick()

        assertEquals(listOf("before_launch", "pick_image"), launchEvents)
        assertEquals(ActivityResultContracts.PickVisualMedia.ImageOnly, capturedRequest?.mediaType)

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(CHAT_CONFIRM_DIALOG_TAG)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        composeRule.onNodeWithTag(chatConfirmOcrBadgeTag(1L)).assertIsDisplayed()
        composeRule.onNodeWithText("微信支付截图识别").assertIsDisplayed()
        composeRule.onNodeWithText("¥18.50").assertIsDisplayed()

        // Edit category -> auto-learns rule & shows feedback banner.
        composeRule.onNodeWithTag(chatConfirmCategoryChipTag(1L, shoppingCategoryId)).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(CHAT_CONFIRM_LEARNING_BANNER_TAG)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithTag(CHAT_CONFIRM_LEARNING_BANNER_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(chatConfirmLearnedBadgeTag(1L)).assertExists()
        assertTrue(
            composeRule.onAllNodesWithText("已记住偏好", substring = true)
                .fetchSemanticsNodes()
                .isNotEmpty(),
        )

        // Privacy mask hides summary total.
        composeRule.runOnIdle { hideAmountsState.value = true }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("****").fetchSemanticsNodes().isNotEmpty()
        }

        // Confirm persists transaction & learned rule.
        composeRule.onNodeWithTag(CHAT_CONFIRM_SUBMIT_BUTTON_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(CHAT_CONFIRM_DIALOG_TAG)
                .fetchSemanticsNodes()
                .isEmpty()
        }

        val savedTx = runBlocking { repository.observeRecentTransactions(limit = 5).first().single() }
        assertEquals(Money.ofCents(1_850L), savedTx.amount)
        assertEquals(shoppingCategoryId, savedTx.categoryId)
        assertEquals("瑞幸咖啡", savedTx.merchant)
        val savedRules = runBlocking { repository.getCorrectionRules() }
        assertTrue(savedRules.any { it.pattern == "瑞幸咖啡" && it.targetCategoryId == shoppingCategoryId })
    }

    @Test
    fun alipayBillDetailShowsArchiveToggleAndPersistsArchivedReceiptPath() {
        val alipayOcr = """
            账单详情
            盒马鲜生
            -89.90
            交易成功
            付款方式  花呗
            商品说明  盒马鲜生订单
            创建时间  2026-05-12 18:22:00
            订单号    2026051222001488990011223344
        """.trimIndent()
        val archiver = object : ReceiptScreenshotArchiver {
            override suspend fun isAvailable(): Boolean = true
            override suspend fun archive(imageUri: Uri, date: LocalDate, fileName: String): String =
                "receipts/2026/05/ocr_20260512_hema.jpg"
        }
        launchQuickEntry(
            recognizer = object : ReceiptOcrRecognizer {
                override suspend fun recognizeText(imageUri: Uri): Result<String> = Result.success(alipayOcr)
            },
            archiver = archiver,
            onPickOcrImage = { _, onPicked ->
                onPicked(Uri.parse("content://picker/alipay_bill.jpg"))
            },
        )

        composeRule.onNodeWithTag(OCR_ENTRY_BUTTON_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(CHAT_CONFIRM_ARCHIVE_RECEIPT_TOGGLE_TAG)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        composeRule.onNodeWithText("支付宝截图识别").assertIsDisplayed()
        composeRule.onNodeWithTag(CHAT_CONFIRM_ARCHIVE_RECEIPT_TOGGLE_TAG).performClick()
        composeRule.onNodeWithTag(CHAT_CONFIRM_SUBMIT_BUTTON_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(CHAT_CONFIRM_DIALOG_TAG)
                .fetchSemanticsNodes()
                .isEmpty()
        }

        val savedTx = runBlocking { repository.observeRecentTransactions(limit = 5).first().single() }
        assertEquals(Money.ofCents(8_990L), savedTx.amount)
        assertEquals(huabeiId, savedTx.accountId)
        assertEquals("receipts/2026/05/ocr_20260512_hema.jpg", savedTx.receiptRelativePath)
    }

    @Test
    fun failedOcrAndMissingPhotoPickerShowChineseErrorFeedback() {
        var throwPickerMissing = false
        launchQuickEntry(
            recognizer = object : ReceiptOcrRecognizer {
                override suspend fun recognizeText(imageUri: Uri): Result<String> =
                    Result.failure(IllegalStateException("decode error"))
            },
            onPickOcrImage = { _, onPicked ->
                if (throwPickerMissing) {
                    throw ActivityNotFoundException("no photo picker")
                }
                onPicked(Uri.parse("content://picker/corrupt.png"))
            },
        )

        composeRule.onNodeWithTag(OCR_ENTRY_BUTTON_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(OCR_ENTRY_ERROR_TEXT_TAG)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithText("失败", substring = true).assertIsDisplayed()

        throwPickerMissing = true
        composeRule.onNodeWithTag(OCR_ENTRY_BUTTON_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("图片选择器", substring = true)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
    }
}

package com.nullcost.feature.ledger

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.database.entity.AccountEntity
import com.nullcost.core.database.entity.CategoryEntity
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.CorrectionMatchType
import com.nullcost.core.model.Money
import com.nullcost.core.storage.AndroidSafTreeGateway
import com.nullcost.core.storage.SafArtifactExporter
import com.nullcost.core.storage.SafStorageManager
import com.nullcost.core.storage.SharedPreferencesSafTreeUriStore
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class OcrReceiptViewModelTest {
    private val mainDispatcher = UnconfinedTestDispatcher()
    private val fixedZone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val today: LocalDate = LocalDate.of(2026, 5, 18)
    private val fixedNowMillis: Long = today
        .atTime(12, 30)
        .atZone(fixedZone)
        .toInstant()
        .toEpochMilli()

    private lateinit var database: NullCostDatabase
    private lateinit var repository: LedgerRepository

    private var foodCategoryId: Long = 0L
    private var groceriesCategoryId: Long = 0L
    private var drinksCategoryId: Long = 0L
    private var shoppingCategoryId: Long = 0L
    private var otherIncomeCategoryId: Long = 0L
    private var wechatId: Long = 0L
    private var huabeiId: Long = 0L

    @Before
    fun setUp() = runBlocking {
        Dispatchers.setMain(mainDispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        repository = LedgerRepository(database = database, clock = { fixedNowMillis })

        foodCategoryId = database.categoryDao().insert(
            CategoryEntity(name = "餐饮", type = CategoryType.EXPENSE, iconKey = "food", colorArgb = 0xFFE57373L),
        )
        groceriesCategoryId = database.categoryDao().insert(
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
        otherIncomeCategoryId = database.categoryDao().insert(
            CategoryEntity(name = "其他收入", type = CategoryType.INCOME, iconKey = "other", colorArgb = 0xFF66BB6AL),
        )
        wechatId = database.accountDao().insert(
            AccountEntity(name = "微信零钱", type = AccountType.WECHAT, balanceCents = 20_000L),
        )
        huabeiId = database.accountDao().insert(
            AccountEntity(
                name = "花呗",
                type = AccountType.HUABEI,
                balanceCents = 50_000L,
                isLiability = true,
            ),
        )
    }

    @After
    fun tearDown() {
        database.close()
        Dispatchers.resetMain()
    }

    private fun createViewModel(
        recognizer: ReceiptOcrRecognizer,
        archiver: ReceiptScreenshotArchiver? = null,
    ): QuickEntryViewModel = QuickEntryViewModel(
        repository = repository,
        clock = { fixedNowMillis },
        zoneId = fixedZone,
        receiptOcrRecognizer = recognizer,
        receiptArchiver = archiver,
    )

    private suspend fun QuickEntryViewModel.awaitState(
        predicate: (QuickEntryUiState) -> Boolean,
    ): QuickEntryUiState = withTimeout(5_000L) {
        uiState.first(predicate)
    }

    @Test
    fun weChatPaymentSuccessLearnsCategoryOverrideAndPersistsTransaction() = runBlocking {
        val wechatOcr = """
            微信支付
            支付成功
            瑞幸咖啡
            ¥18.50
            支付方式 微信零钱
            完成
        """.trimIndent()
        val viewModel = createViewModel(recognizer = FakeReceiptOcrRecognizer(Result.success(wechatOcr)))
        viewModel.awaitState { it.expenseCategories.size == 4 && it.activeAccounts.size == 2 }

        viewModel.onOcrPhotoPicked(Uri.parse("content://test/wechat_pay.png"))
        val opened = viewModel.awaitState { it.chat.isConfirmationOpen && it.chat.draftItems.size == 1 }
        val card = opened.chat.draftItems.single()

        assertEquals(QuickEntryType.EXPENSE, card.entryType)
        assertEquals("18.50", card.amountInput)
        assertEquals(drinksCategoryId, card.categoryId)
        assertEquals(wechatId, card.accountId)
        assertEquals("微信支付截图识别", card.ocrSourceBadge)
        assertTrue(card.ocrSourceDetail.orEmpty().contains("瑞幸咖啡"))

        // Change category -> auto-learns merchant rule.
        viewModel.onChatItemCategoryChange(card.draftId, shoppingCategoryId)
        val learned = viewModel.awaitState {
            it.chat.draftItems.singleOrNull()?.learnedFeedback != null
        }
        assertTrue(learned.chat.learningBannerMessage.orEmpty().contains("已记住偏好"))
        val rules = repository.getCorrectionRules()
        assertTrue(
            rules.any {
                it.matchType == CorrectionMatchType.MERCHANT &&
                    it.pattern == "瑞幸咖啡" &&
                    it.targetCategoryId == shoppingCategoryId
            },
        )

        // Confirm persists transaction & adjusts WeChat balance.
        viewModel.confirmChatItems()
        viewModel.awaitState { !it.chat.isConfirmationOpen && it.recentTransactions.size == 1 }
        val savedTx = repository.observeRecentTransactions(limit = 5).first().single()
        assertEquals(Money.ofCents(1_850L), savedTx.amount)
        assertEquals(shoppingCategoryId, savedTx.categoryId)
        assertEquals("瑞幸咖啡", savedTx.merchant)
        assertEquals(wechatId, savedTx.accountId)
        val updatedWechat = repository.observeAllAccounts().first().first { it.id == wechatId }
        assertEquals(Money.ofCents(18_150L), updatedWechat.balance)

        // Subsequent scan of the same merchant automatically applies learned user rule.
        viewModel.onOcrPhotoPicked(Uri.parse("content://test/wechat_pay_2.png"))
        val secondOpened = viewModel.awaitState { it.chat.isConfirmationOpen }
        val secondCard = secondOpened.chat.draftItems.single()
        assertEquals(shoppingCategoryId, secondCard.categoryId)
        assertTrue(secondCard.isUserCorrectedMatch)
    }

    @Test
    fun alipayBillDetailPreservesExactTimestampAndLinksHuabei() = runBlocking {
        val alipayOcr = """
            账单详情
            盒马鲜生
            -89.90
            交易成功
            付款方式  花呗
            商品说明  生鲜订单
            创建时间  2026/05/12 18:22
            订单号    2026051222001488990011223344
        """.trimIndent()
        val viewModel = createViewModel(recognizer = FakeReceiptOcrRecognizer(Result.success(alipayOcr)))
        viewModel.awaitState { it.expenseCategories.size == 4 && it.activeAccounts.size == 2 }

        viewModel.onOcrPhotoPicked(Uri.parse("content://test/alipay_bill.png"))
        val opened = viewModel.awaitState { it.chat.isConfirmationOpen }
        val card = opened.chat.draftItems.single()
        val expectedMillis = LocalDateTime.of(2026, 5, 12, 18, 22, 0)
            .atZone(fixedZone)
            .toInstant()
            .toEpochMilli()

        assertEquals("支付宝截图识别", card.ocrSourceBadge)
        assertEquals("89.90", card.amountInput)
        assertEquals(groceriesCategoryId, card.categoryId)
        assertEquals(huabeiId, card.accountId)
        assertEquals(expectedMillis, card.exactOccurredAtEpochMillis)
        assertEquals(LocalDate.of(2026, 5, 12).toEpochDay(), card.localDateEpochDay)

        viewModel.confirmChatItems()
        viewModel.awaitState { !it.chat.isConfirmationOpen && it.recentTransactions.size == 1 }
        val savedTx = repository.observeRecentTransactions(limit = 5).first().single()
        assertEquals(expectedMillis, savedTx.occurredAtEpochMillis)
        assertEquals(LocalDate.of(2026, 5, 12).toEpochDay(), savedTx.localDateEpochDay)
        assertEquals("盒马鲜生", savedTx.merchant)
    }

    @Test
    fun alipayRefundOpensAsIncomeWithRefundFlag() = runBlocking {
        val refundOcr = """
            账单详情
            淘宝天猫商家
            +159.00
            退款成功
            商品说明 退货退款
            退款去向 花呗
            创建时间 2026-05-14 11:30:00
        """.trimIndent()
        val viewModel = createViewModel(recognizer = FakeReceiptOcrRecognizer(Result.success(refundOcr)))
        viewModel.awaitState { it.incomeCategories.size == 1 }

        viewModel.onOcrPhotoPicked(Uri.parse("content://test/alipay_refund.png"))
        val opened = viewModel.awaitState { it.chat.isConfirmationOpen }
        val card = opened.chat.draftItems.single()

        assertEquals(QuickEntryType.INCOME, card.entryType)
        assertEquals("159.00", card.amountInput)
        assertTrue(card.wasDetectedAsRefund)
        assertEquals(otherIncomeCategoryId, card.categoryId)
        assertEquals(huabeiId, card.accountId)
    }

    @Test
    fun handlesErrorStatesCancellationAndPreventsConcurrentOcrLaunches() = runBlocking {
        val gate = CompletableDeferred<Result<String>>()
        var invocations = 0
        val gatedRecognizer = object : ReceiptOcrRecognizer {
            override suspend fun recognizeText(imageUri: Uri): Result<String> {
                invocations++
                return gate.await()
            }
        }
        val viewModel = createViewModel(recognizer = gatedRecognizer)
        viewModel.awaitState { it.expenseCategories.isNotEmpty() }

        // Cancellation (null URI) should be silent.
        viewModel.onOcrPhotoPicked(null)
        assertFalse(viewModel.uiState.value.chat.isOcrRecognizing)
        assertNull(viewModel.uiState.value.chat.ocrError)
        assertEquals(0, invocations)

        // Launch OCR twice concurrently -> second launch ignored.
        viewModel.onOcrPhotoPicked(Uri.parse("content://test/first.png"))
        viewModel.awaitState { it.chat.isOcrRecognizing }
        viewModel.onOcrPhotoPicked(Uri.parse("content://test/second.png"))
        assertEquals(1, invocations)

        // Complete with non-receipt text -> clear Chinese error.
        gate.complete(Result.success("今天天气真好 25度"))
        val errState = viewModel.awaitState { !it.chat.isOcrRecognizing && it.chat.ocrError != null }
        assertFalse(errState.chat.isConfirmationOpen)
        assertTrue(errState.chat.ocrError.orEmpty().contains("微信或支付宝"))

        // Recognizer failure -> clear Chinese error.
        val failingVm = createViewModel(recognizer = FakeReceiptOcrRecognizer(Result.failure(RuntimeException("boom"))))
        failingVm.awaitState { it.expenseCategories.isNotEmpty() }
        failingVm.onOcrPhotoPicked(Uri.parse("content://test/bad.png"))
        val failState = failingVm.awaitState { !it.chat.isOcrRecognizing && it.chat.ocrError != null }
        assertTrue(failState.chat.ocrError.orEmpty().contains("失败"))

        // Picker unavailable -> clear Chinese error.
        failingVm.onOcrPickerUnavailable()
        val unavailable = failingVm.awaitState { it.chat.ocrError.orEmpty().contains("图片选择器") }
        assertNotNull(unavailable.chat.ocrError)
    }

    @Test
    fun optionalReceiptArchivingSavesPathAndNeverBlocksTransactionOnFailure() = runBlocking {
        val wechatOcr = """
            微信支付
            支付成功
            星巴克
            ¥36.00
            支付方式 零钱
        """.trimIndent()
        val successArchiver = FakeReceiptArchiver(
            available = true,
            archivedRelativePath = "receipts/2026/05/ocr_20260518_starbucks.jpg",
        )
        val viewModel = createViewModel(
            recognizer = FakeReceiptOcrRecognizer(Result.success(wechatOcr)),
            archiver = successArchiver,
        )
        viewModel.awaitState { it.expenseCategories.size == 4 }

        viewModel.onOcrPhotoPicked(Uri.parse("content://test/starbucks.jpg"))
        val opened = viewModel.awaitState { it.chat.isConfirmationOpen }
        assertTrue(opened.chat.canArchiveReceipt)
        assertFalse(opened.chat.archiveReceiptOnConfirm)

        viewModel.onToggleArchiveReceipt(true)
        viewModel.confirmChatItems()
        val afterSuccess = viewModel.awaitState { !it.chat.isConfirmationOpen && it.recentTransactions.size == 1 }
        val archivedTx = repository.observeRecentTransactions(limit = 5).first().single()
        assertEquals("receipts/2026/05/ocr_20260518_starbucks.jpg", archivedTx.receiptRelativePath)
        assertTrue(afterSuccess.statusMessage.orEmpty().contains("已归档截图"))

        // Archive failure (returns null) must NOT block transaction saving.
        val failingArchiver = FakeReceiptArchiver(available = true, archivedRelativePath = null)
        val vmWithFailingArchiver = createViewModel(
            recognizer = FakeReceiptOcrRecognizer(Result.success(wechatOcr)),
            archiver = failingArchiver,
        )
        vmWithFailingArchiver.awaitState { it.expenseCategories.size == 4 }
        vmWithFailingArchiver.onOcrPhotoPicked(Uri.parse("content://test/starbucks2.jpg"))
        vmWithFailingArchiver.awaitState { it.chat.isConfirmationOpen }
        vmWithFailingArchiver.onToggleArchiveReceipt(true)
        vmWithFailingArchiver.confirmChatItems()
        vmWithFailingArchiver.awaitState { !it.chat.isConfirmationOpen && it.recentTransactions.size == 2 }
        val latest = repository.observeRecentTransactions(limit = 5).first().first()
        assertNull(latest.receiptRelativePath)
    }

    @Test
    fun spatialLineReconstructorReunitesTwoColumnBillDetailLines() {
        val positioned = listOf(
            MlKitChineseReceiptOcrRecognizer.PositionedLine("支付方式", left = 40, centerY = 300, height = 30),
            MlKitChineseReceiptOcrRecognizer.PositionedLine(
                text = "招商银行信用卡(1234)",
                left = 420,
                centerY = 302,
                height = 30,
            ),
            MlKitChineseReceiptOcrRecognizer.PositionedLine("支付时间", left = 40, centerY = 240, height = 30),
            MlKitChineseReceiptOcrRecognizer.PositionedLine(
                text = "2026-05-12 09:15:30",
                left = 420,
                centerY = 238,
                height = 30,
            ),
        )
        val reconstructed = MlKitChineseReceiptOcrRecognizer.joinPositionedLines(positioned)
        assertEquals(
            "支付时间  2026-05-12 09:15:30\n支付方式  招商银行信用卡(1234)",
            reconstructed,
        )
    }

    @Test
    fun boundedDimensionsAndSampleSizeCapUltraTallScreenshots() {
        assertEquals(
            1080 to 1920,
            MlKitChineseReceiptOcrRecognizer.computeBoundedDimensions(1080, 1920, 2048),
        )
        assertEquals(
            276 to 2048,
            MlKitChineseReceiptOcrRecognizer.computeBoundedDimensions(1080, 8000, 2048),
        )
        assertEquals(
            1,
            MlKitChineseReceiptOcrRecognizer.computeInSampleSize(1080, 1920, 2048),
        )
        assertEquals(
            4,
            MlKitChineseReceiptOcrRecognizer.computeInSampleSize(1080, 9000, 2048),
        )
        val context = ApplicationProvider.getApplicationContext<Context>()
        val recognizer = MlKitChineseReceiptOcrRecognizer(context)
        recognizer.close()
    }

    @Test
    fun safReceiptArchiverWithoutStorageManagerReportsUnavailable() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val storageManager = SafStorageManager(
            treeUriStore = SharedPreferencesSafTreeUriStore(context),
            gateway = AndroidSafTreeGateway(context),
        )
        val archiver = SafReceiptScreenshotArchiver(
            context = context,
            safArtifactExporter = SafArtifactExporter(storageManager),
            safStorageManager = null,
        )
        assertFalse(archiver.isAvailable())
    }

    private class FakeReceiptOcrRecognizer(
        private val result: Result<String>,
    ) : ReceiptOcrRecognizer {
        override suspend fun recognizeText(imageUri: Uri): Result<String> = result
    }

    private class FakeReceiptArchiver(
        private val available: Boolean,
        private val archivedRelativePath: String?,
    ) : ReceiptScreenshotArchiver {
        override suspend fun isAvailable(): Boolean = available

        override suspend fun archive(
            imageUri: Uri,
            date: LocalDate,
            fileName: String,
        ): String? = archivedRelativePath
    }
}

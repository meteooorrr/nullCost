package com.nullcost.feature.ledger

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.database.entity.AccountEntity
import com.nullcost.core.database.entity.CategoryEntity
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.CorrectionMatchType
import com.nullcost.core.model.CorrectionRule
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import java.time.LocalDate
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
class ChatQuickEntryViewModelTest {
    private val mainDispatcher = UnconfinedTestDispatcher()
    private val fixedZone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val today: LocalDate = LocalDate.of(2026, 12, 25)
    private var currentNowMillis: Long = today
        .atTime(12, 30)
        .atZone(fixedZone)
        .toInstant()
        .toEpochMilli()

    private lateinit var database: NullCostDatabase
    private lateinit var repository: LedgerRepository
    private lateinit var viewModel: QuickEntryViewModel

    private var foodCategoryId: Long = 0L
    private var drinksCategoryId: Long = 0L
    private var transportCategoryId: Long = 0L
    private var shoppingCategoryId: Long = 0L
    private var salaryCategoryId: Long = 0L
    private var otherIncomeCategoryId: Long = 0L
    private var bankId: Long = 0L
    private var wechatId: Long = 0L

    @Before
    fun setUp() = runBlocking {
        Dispatchers.setMain(mainDispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        repository = LedgerRepository(database = database, clock = { currentNowMillis })

        foodCategoryId = database.categoryDao().insert(
            CategoryEntity(name = "餐饮", type = CategoryType.EXPENSE, iconKey = "food", colorArgb = 0xFFE57373L),
        )
        drinksCategoryId = database.categoryDao().insert(
            CategoryEntity(
                name = "饮品",
                type = CategoryType.EXPENSE,
                iconKey = "drink",
                colorArgb = 0xFFFFB74DL,
                sortOrder = 1,
            ),
        )
        transportCategoryId = database.categoryDao().insert(
            CategoryEntity(
                name = "交通",
                type = CategoryType.EXPENSE,
                iconKey = "transport",
                colorArgb = 0xFF42A5F5L,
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
        salaryCategoryId = database.categoryDao().insert(
            CategoryEntity(name = "工资", type = CategoryType.INCOME, iconKey = "salary", colorArgb = 0xFF2E7D32L),
        )
        otherIncomeCategoryId = database.categoryDao().insert(
            CategoryEntity(
                name = "其他收入",
                type = CategoryType.INCOME,
                iconKey = "other",
                colorArgb = 0xFF66BB6AL,
                sortOrder = 1,
            ),
        )
        bankId = database.accountDao().insert(
            AccountEntity(name = "招商银行", type = AccountType.BANK_CARD, balanceCents = 100_000L),
        )
        wechatId = database.accountDao().insert(
            AccountEntity(name = "微信零钱", type = AccountType.WECHAT, balanceCents = 20_000L),
        )

        viewModel = QuickEntryViewModel(
            repository = repository,
            clock = { currentNowMillis },
            zoneId = fixedZone,
        )
    }

    @After
    fun tearDown() {
        database.close()
        Dispatchers.resetMain()
    }

    private suspend fun awaitState(
        predicate: (QuickEntryUiState) -> Boolean,
    ): QuickEntryUiState = withTimeout(5_000L) {
        viewModel.uiState.first(predicate)
    }

    @Test
    fun parsesMultiItemInputResolvesCategoriesAccountsAndConfirmsBatchAtomically() = runBlocking {
        awaitState { it.expenseCategories.size == 4 && it.activeAccounts.size == 2 }

        viewModel.onChatInputChange("午饭28 奶茶15 微信")
        viewModel.parseChatInput()

        val parsed = awaitState { it.chat.isConfirmationOpen && it.chat.draftItems.size == 2 }
        val first = parsed.chat.draftItems[0]
        val second = parsed.chat.draftItems[1]

        assertEquals(QuickEntryType.EXPENSE, first.entryType)
        assertEquals("28.00", first.amountInput)
        assertEquals(foodCategoryId, first.categoryId)
        assertEquals(today.toEpochDay(), first.localDateEpochDay)

        assertEquals(QuickEntryType.EXPENSE, second.entryType)
        assertEquals("15.00", second.amountInput)
        assertEquals(drinksCategoryId, second.categoryId)
        assertEquals(wechatId, second.accountId)
        assertEquals(Money.ofCents(4_300L), parsed.chat.selectedExpenseTotal)

        viewModel.confirmChatItems()
        val afterConfirm = awaitState { !it.chat.isConfirmationOpen && it.recentTransactions.size == 2 }

        assertEquals("", afterConfirm.chat.input)
        assertTrue(afterConfirm.statusMessage?.contains("已批量入账 2 笔") == true)
        assertTrue(afterConfirm.statusMessage?.contains("¥43.00") == true)
        // WeChat balance decreased by 15.00 (1500 cents) -> 18500 cents; bank untouched.
        assertEquals(18_500L, database.accountDao().getById(wechatId)!!.balanceCents)
        assertEquals(100_000L, database.accountDao().getById(bankId)!!.balanceCents)
    }

    @Test
    fun parsesSingleItemWithRelativeDateAndHandlesRefundAndIncomeGracefully() = runBlocking {
        awaitState { it.expenseCategories.size == 4 && it.incomeCategories.size == 2 }

        viewModel.onChatInputChange("昨天打车18，工资 8000 招商，淘宝退款 35")
        viewModel.parseChatInput()

        val state = awaitState { it.chat.isConfirmationOpen && it.chat.draftItems.size == 3 }
        val taxi = state.chat.draftItems[0]
        val salary = state.chat.draftItems[1]
        val refund = state.chat.draftItems[2]

        assertEquals(today.minusDays(1).toEpochDay(), taxi.localDateEpochDay)
        assertEquals("昨天", taxi.dateDisplayLabel(today.toEpochDay()))
        assertEquals(transportCategoryId, taxi.categoryId)
        assertEquals(Money.ofCents(1_800L), taxi.parsedAmount)

        assertEquals(QuickEntryType.INCOME, salary.entryType)
        assertEquals(salaryCategoryId, salary.categoryId)
        assertEquals(bankId, salary.accountId)
        assertEquals(Money.ofCents(800_000L), salary.parsedAmount)

        assertTrue(refund.wasDetectedAsRefund)
        assertEquals(QuickEntryType.INCOME, refund.entryType)
        assertEquals(otherIncomeCategoryId, refund.categoryId)
        assertEquals(Money.ofCents(3_500L), refund.parsedAmount)
        assertNull(refund.matchReason)
        assertFalse(refund.isUserCorrectedMatch)
        assertNull(refund.matchedUserRuleId)

        viewModel.confirmChatItems()
        awaitState { !it.chat.isConfirmationOpen && it.recentTransactions.size == 3 }
        assertEquals(900_000L, database.accountDao().getById(bankId)!!.balanceCents)
    }

    @Test
    fun categoryChangeAutoLearnsCorrectionRuleShowsFeedbackAndAppliesImmediatelyOnNextParse() = runBlocking {
        awaitState { it.expenseCategories.size == 4 }

        // First parse: "星巴克买咖啡 32" initially maps to "饮品" via built-in dictionary.
        viewModel.onChatInputChange("星巴克买咖啡 32")
        viewModel.parseChatInput()
        val firstParse = awaitState { it.chat.isConfirmationOpen && it.chat.draftItems.size == 1 }
        val item = firstParse.chat.draftItems.single()
        assertEquals(drinksCategoryId, item.categoryId)
        assertFalse(item.isUserCorrectedMatch)

        // User overrides category to "购物" -> immediately persists rule & shows "已记住偏好".
        viewModel.onChatItemCategoryChange(item.draftId, shoppingCategoryId)
        val learned = awaitState {
            it.chat.learningBannerMessage?.contains("已记住偏好") == true &&
                it.chat.draftItems.singleOrNull()?.learnedFeedback?.contains("购物") == true
        }
        assertTrue(learned.chat.learningBannerMessage!!.contains("自动归类为「购物」"))

        val storedRules = repository.getCorrectionRules()
        assertEquals(1, storedRules.size)
        assertEquals(shoppingCategoryId, storedRules.single().targetCategoryId)
        val learnedRuleId = storedRules.single().id

        // Re-tapping the same category does NOT duplicate or mutate rules.
        viewModel.onChatItemCategoryChange(item.draftId, shoppingCategoryId)
        assertEquals(1, repository.getCorrectionRules().size)
        assertEquals(1, repository.getCorrectionRules().single().hitCount)

        // Dismiss and parse a similar text -> newly learned rule MUST apply immediately!
        viewModel.dismissChatConfirmation()
        awaitState { !it.chat.isConfirmationOpen }

        currentNowMillis += 10_000L
        viewModel.onChatInputChange("星巴克拿铁 28")
        viewModel.parseChatInput()
        val secondParse = awaitState { it.chat.isConfirmationOpen && it.chat.draftItems.size == 1 }
        val secondItem = secondParse.chat.draftItems.single()
        assertEquals(shoppingCategoryId, secondItem.categoryId)
        assertTrue(secondItem.isUserCorrectedMatch)
        assertEquals(learnedRuleId, secondItem.matchedUserRuleId)

        // Confirming the second parse increments the matched user rule hitCount from 1 -> 2.
        viewModel.confirmChatItems()
        awaitState { !it.chat.isConfirmationOpen && it.recentTransactions.size == 1 }
        assertEquals(2, repository.getCorrectionRules().single().hitCount)
    }

    @Test
    fun handlesUnrecognizedInputCardEditsSelectionToggleAndItemRemoval(): Unit = runBlocking {
        awaitState { it.expenseCategories.size == 4 }

        // Blank input error
        viewModel.parseChatInput()
        assertNotNull(awaitState { it.chat.inputError != null }.chat.inputError)

        // Pure text without valid amount
        viewModel.onChatInputChange("今天天气真不错")
        viewModel.parseChatInput()
        val invalid = awaitState { it.chat.inputError?.contains("未能识别有效金额") == true }
        assertFalse(invalid.chat.isConfirmationOpen)

        // Mixed valid + unrecognized segment
        viewModel.onChatInputChange("午饭28，奶茶15，随便聊聊")
        viewModel.parseChatInput()
        val mixed = awaitState { it.chat.isConfirmationOpen && it.chat.draftItems.size == 2 }
        assertEquals(listOf("随便聊聊"), mixed.chat.unrecognizedSegments)

        val item1 = mixed.chat.draftItems[0]
        val item2 = mixed.chat.draftItems[1]

        // Deselect item 2, edit item 1 amount/note/excludeFromStats/account, then confirm only item 1.
        viewModel.onChatItemSelectedToggle(item2.draftId, false)
        viewModel.onChatItemAmountChange(item1.draftId, "30.50")
        viewModel.onChatItemNoteChange(item1.draftId, "加班工作餐")
        viewModel.onChatItemAccountChange(item1.draftId, wechatId)
        viewModel.onChatItemExcludeFromStatsChange(item1.draftId, true)

        val edited = awaitState {
            it.chat.selectedCount == 1 &&
                it.chat.draftItems.first().amountInput == "30.50" &&
                it.chat.draftItems.first().excludeFromStats
        }
        assertEquals(Money.ofCents(3_050L), edited.chat.selectedExpenseTotal)

        viewModel.confirmChatItems()
        awaitState { !it.chat.isConfirmationOpen && it.recentTransactions.size == 1 }

        val saved = repository.observeRecentTransactions().first().single()
        assertEquals(TransactionType.EXPENSE, saved.type)
        assertEquals(Money.ofCents(3_050L), saved.amount)
        assertEquals("加班工作餐", saved.note)
        assertEquals(wechatId, saved.accountId)
        assertTrue(saved.excludeFromStats)
        assertEquals(16_950L, database.accountDao().getById(wechatId)!!.balanceCents)

        // Removing the only card closes confirmation dialog cleanly.
        viewModel.onChatInputChange("打车 20")
        viewModel.parseChatInput()
        val singleState = awaitState { it.chat.isConfirmationOpen && it.chat.draftItems.size == 1 }
        val onlyId = singleState.chat.draftItems.single().draftId
        viewModel.onChatItemTypeChange(onlyId, QuickEntryType.INCOME)
        val switched = awaitState { it.chat.draftItems.single().entryType == QuickEntryType.INCOME }
        assertNull(switched.chat.draftItems.single().categoryId)
        assertNull(switched.chat.draftItems.single().matchReason)
        assertFalse(switched.chat.draftItems.single().isUserCorrectedMatch)
        viewModel.onChatItemRemove(onlyId)
        awaitState { !it.chat.isConfirmationOpen && it.chat.draftItems.isEmpty() }
    }

    @Test
    fun refundFallbackOmitsExpenseMatchReasonAndPreservesExistingUserExpenseRule(): Unit = runBlocking {
        awaitState { it.expenseCategories.size == 4 && it.incomeCategories.size == 2 }

        val existingRule = repository.upsertCorrectionRules(
            listOf(
                CorrectionRule(
                    pattern = "星巴克",
                    matchType = CorrectionMatchType.MERCHANT,
                    targetCategoryId = shoppingCategoryId,
                    targetTransactionType = TransactionType.EXPENSE,
                    isUserDefined = true,
                    hitCount = 2,
                    createdAtEpochMillis = currentNowMillis,
                    updatedAtEpochMillis = currentNowMillis,
                ),
            ),
        ).single()

        viewModel.onChatInputChange("星巴克退款 35")
        viewModel.parseChatInput()

        val parsed = awaitState { it.chat.isConfirmationOpen && it.chat.draftItems.size == 1 }
        val refundItem = parsed.chat.draftItems.single()
        assertTrue(refundItem.wasDetectedAsRefund)
        assertEquals(QuickEntryType.INCOME, refundItem.entryType)
        assertEquals(otherIncomeCategoryId, refundItem.categoryId)
        assertNull(refundItem.matchReason)
        assertFalse(refundItem.isUserCorrectedMatch)
        assertNull(refundItem.matchedUserRuleId)

        // Changing category on a REFUND->INCOME card must NOT overwrite the user's EXPENSE rule.
        viewModel.onChatItemCategoryChange(refundItem.draftId, salaryCategoryId)
        val afterEdit = awaitState { it.chat.draftItems.single().categoryId == salaryCategoryId }
        assertNull(afterEdit.chat.draftItems.single().learnedFeedback)
        assertNull(afterEdit.chat.learningBannerMessage)

        val storedRules = repository.getCorrectionRules()
        assertEquals(1, storedRules.size)
        assertEquals(existingRule.id, storedRules.single().id)
        assertEquals(shoppingCategoryId, storedRules.single().targetCategoryId)
        assertEquals(TransactionType.EXPENSE, storedRules.single().targetTransactionType)
        assertEquals(2, storedRules.single().hitCount)
    }

    @Test
    fun confirmationValidationErrorsAndDoubleTapConfirmGuardAreEnforced(): Unit = runBlocking {
        awaitState { it.expenseCategories.size == 4 && it.incomeCategories.size == 2 }

        viewModel.onChatInputChange("午饭28")
        viewModel.parseChatInput()
        val parsed = awaitState { it.chat.isConfirmationOpen && it.chat.draftItems.size == 1 }
        val draftId = parsed.chat.draftItems.single().draftId

        // Blank/zero amount blocks submission with inline confirmation error.
        viewModel.onChatItemAmountChange(draftId, "0")
        viewModel.confirmChatItems()
        val zeroAmountError = awaitState { it.chat.confirmationError != null }
        assertTrue(zeroAmountError.chat.confirmationError!!.contains("金额须大于 0"))
        assertTrue(zeroAmountError.chat.isConfirmationOpen)
        assertTrue(repository.observeRecentTransactions().first().isEmpty())

        // Restore amount, switch to INCOME (clears category) -> missing category blocks submission.
        viewModel.onChatItemAmountChange(draftId, "28")
        viewModel.onChatItemTypeChange(draftId, QuickEntryType.INCOME)
        viewModel.confirmChatItems()
        val missingCatError = awaitState { it.chat.confirmationError?.contains("选择分类") == true }
        assertTrue(missingCatError.chat.isConfirmationOpen)
        assertTrue(repository.observeRecentTransactions().first().isEmpty())

        // Double-tap guard: in-flight confirm blocks duplicate confirmChatItems & dismissChatConfirmation.
        val batchGate = CompletableDeferred<List<Long>>()
        var batchCalls = 0
        var capturedDrafts: List<QuickTransactionDraft> = emptyList()
        var capturedRuleIds: List<Long> = emptyList()
        val guardedVm = QuickEntryViewModel(
            repository = repository,
            clock = { currentNowMillis },
            zoneId = fixedZone,
            batchRecorder = { drafts, ruleIds ->
                batchCalls++
                capturedDrafts = drafts
                capturedRuleIds = ruleIds
                batchGate.await()
            },
        )
        withTimeout(5_000L) { guardedVm.uiState.first { it.expenseCategories.size == 4 } }
        guardedVm.onChatInputChange("午饭28")
        guardedVm.parseChatInput()
        withTimeout(5_000L) { guardedVm.uiState.first { it.chat.isConfirmationOpen } }

        guardedVm.confirmChatItems()
        withTimeout(5_000L) { guardedVm.uiState.first { it.chat.isConfirming } }
        guardedVm.confirmChatItems()
        guardedVm.dismissChatConfirmation()
        assertEquals(1, batchCalls)
        assertTrue(guardedVm.uiState.value.chat.isConfirmationOpen)

        val persistedIds = repository.recordTransactionsBatch(capturedDrafts, capturedRuleIds)
        batchGate.complete(persistedIds)
        val completed = withTimeout(5_000L) {
            guardedVm.uiState.first { !it.chat.isConfirmationOpen && it.recentTransactions.size == 1 }
        }
        assertFalse(completed.chat.isConfirming)
        assertEquals(1, repository.observeRecentTransactions().first().size)
    }
}

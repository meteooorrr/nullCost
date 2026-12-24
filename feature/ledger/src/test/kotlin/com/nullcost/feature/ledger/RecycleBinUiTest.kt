package com.nullcost.feature.ledger

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.database.entity.AccountEntity
import com.nullcost.core.database.entity.CategoryEntity
import com.nullcost.core.database.entity.TagEntity
import com.nullcost.core.database.entity.TransactionEntity
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.PRIVACY_EYE_TOGGLE_TAG
import com.nullcost.core.ui.ProvidePrivacyMask
import com.nullcost.core.ui.components.CONFIRM_ACTION_CONFIRM_TAG
import com.nullcost.core.ui.components.CONFIRM_ACTION_DIALOG_TAG
import com.nullcost.core.ui.components.CONFIRM_ACTION_DISMISS_TAG
import com.nullcost.core.ui.components.DAILY_SUMMARY_EXPENSE_TAG
import com.nullcost.core.ui.components.EMPTY_STATE_VIEW_TAG
import com.nullcost.core.ui.rememberPrivacyMaskController
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RecycleBinUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val fixedZone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val dec24: LocalDate = LocalDate.of(2026, 12, 24)
    private val fixedNowMillis: Long = dec24.atTime(14, 30).atZone(fixedZone).toInstant().toEpochMilli()

    private lateinit var database: NullCostDatabase
    private lateinit var repository: LedgerRepository

    private var foodCategoryId: Long = 0L
    private var workTagId: Long = 0L
    private var bankId: Long = 0L

    @Before
    fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        repository = LedgerRepository(database = database, clock = { fixedNowMillis })

        foodCategoryId = database.categoryDao().insert(
            CategoryEntity(name = "餐饮", type = CategoryType.EXPENSE, iconKey = "food", colorArgb = 0xFFE57373L),
        )
        workTagId = database.tagDao().insert(TagEntity(name = "工作日", sortOrder = 0))
        bankId = database.accountDao().insert(
            AccountEntity(name = "招商银行", type = AccountType.BANK_CARD, balanceCents = 100_000L),
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun mountLedgerRoute() {
        composeRule.setContent {
            NullCostTheme {
                val privacyController = rememberPrivacyMaskController()
                ProvidePrivacyMask(controller = privacyController) {
                    LedgerRoute(
                        repository = repository,
                        clock = { fixedNowMillis },
                        zoneId = fixedZone,
                    )
                }
            }
        }
    }

    private fun epochMillisOf(hour: Int, minute: Int): Long =
        dec24.atTime(hour, minute).atZone(fixedZone).toInstant().toEpochMilli()

    @Test
    fun softDeletesFromDetailRestoresFromRecycleBinAndRestoresHomeSummaryAndBalance() {
        val txId = runBlocking {
            repository.recordTransaction(
                QuickTransactionDraft(
                    type = TransactionType.EXPENSE,
                    amount = Money.ofCents(4_850L),
                    occurredAtEpochMillis = epochMillisOf(10, 15),
                    localDateEpochDay = dec24.toEpochDay(),
                    categoryId = foodCategoryId,
                    accountId = bankId,
                    note = "商务午餐",
                    tagIds = listOf(workTagId),
                ),
            )
        }
        assertEquals(95_150L, runBlocking { database.accountDao().getById(bankId)!!.balanceCents })

        mountLedgerRoute()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(ledgerTransactionRowTag(txId)).fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(
            composeRule.onAllNodesWithTag(LEDGER_HOME_RECYCLE_BIN_BADGE_TAG, useUnmergedTree = true)
                .fetchSemanticsNodes()
                .isEmpty(),
        )

        // Open detail dialog and tap "移入回收站"
        composeRule.onNodeWithTag(ledgerTransactionRowTag(txId)).performClick()
        composeRule.onNodeWithTag(LEDGER_TRANSACTION_DETAIL_DIALOG_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(LEDGER_DETAIL_DELETE_BUTTON_TAG).performScrollTo().performClick()

        // Home list becomes empty, monthly expense drops to ¥0.00, bank balance rolls back, badge shows 1
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(EMPTY_STATE_VIEW_TAG).fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithTag(LEDGER_HOME_RECYCLE_BIN_BADGE_TAG, useUnmergedTree = true)
                    .fetchSemanticsNodes()
                    .isNotEmpty()
        }
        composeRule.onNodeWithTag(LEDGER_MONTHLY_EXPENSE_TAG).assertTextEquals("¥0.00")
        composeRule.onNodeWithTag(LEDGER_HOME_RECYCLE_BIN_BADGE_TAG, useUnmergedTree = true)
            .assertTextEquals("1")
        assertEquals(100_000L, runBlocking { database.accountDao().getById(bankId)!!.balanceCents })

        // Open Recycle Bin -> shows retention banner and deleted card
        composeRule.onNodeWithTag(LEDGER_HOME_RECYCLE_BIN_BUTTON_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(recycleBinItemTag(txId)).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(RECYCLE_BIN_INFO_BANNER_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(recycleBinAmountTag(txId), useUnmergedTree = true)
            .assertTextEquals("-¥48.50")

        // Tap one-tap Restore -> recycle bin becomes empty and balance is re-applied
        composeRule.onNodeWithTag(recycleBinRestoreButtonTag(txId)).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(EMPTY_STATE_VIEW_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("回收站为空").assertIsDisplayed()
        assertEquals(95_150L, runBlocking { database.accountDao().getById(bankId)!!.balanceCents })

        // Android system Back returns to Home -> restored row, daily summary, and monthly total match
        composeRule.runOnUiThread {
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(ledgerTransactionRowTag(txId)).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(LEDGER_MONTHLY_EXPENSE_TAG).assertTextEquals("¥48.50")
        composeRule.onNode(
            hasAnyAncestor(hasTestTag(ledgerDayHeaderTag(dec24.toEpochDay()))) and
                hasTestTag(DAILY_SUMMARY_EXPENSE_TAG),
        ).assertTextEquals("¥48.50")
        assertTrue(
            composeRule.onAllNodesWithTag(LEDGER_HOME_RECYCLE_BIN_BADGE_TAG, useUnmergedTree = true)
                .fetchSemanticsNodes()
                .isEmpty(),
        )
    }

    @Test
    fun permanentDeleteRequiresTwoStepConfirmationAndMasksAmountsUnderPrivacyMode() {
        val txId = runBlocking {
            val id = repository.recordTransaction(
                QuickTransactionDraft(
                    type = TransactionType.EXPENSE,
                    amount = Money.ofCents(7_250L),
                    occurredAtEpochMillis = epochMillisOf(11, 0),
                    localDateEpochDay = dec24.toEpochDay(),
                    categoryId = foodCategoryId,
                    accountId = bankId,
                    note = "隐私测试餐费",
                    tagIds = listOf(workTagId),
                ),
            )
            repository.softDeleteTransaction(id)
            id
        }
        assertEquals(100_000L, runBlocking { database.accountDao().getById(bankId)!!.balanceCents })

        mountLedgerRoute()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(LEDGER_HOME_RECYCLE_BIN_BUTTON_TAG)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithTag(LEDGER_HOME_RECYCLE_BIN_BUTTON_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(recycleBinItemTag(txId)).fetchSemanticsNodes().isNotEmpty()
        }

        // Toggle privacy eye ON -> recycle bin card amount masks to ****
        composeRule.onNodeWithTag(PRIVACY_EYE_TOGGLE_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("****", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(recycleBinAmountTag(txId), useUnmergedTree = true)
            .assertTextEquals("****")
        assertTrue(composeRule.onAllNodesWithText("72.50", substring = true).fetchSemanticsNodes().isEmpty())

        // Tap "彻底删除" -> shows ConfirmActionDialog with masked amount (no plaintext leak!)
        composeRule.onNodeWithTag(recycleBinPurgeButtonTag(txId)).performClick()
        composeRule.onNodeWithTag(CONFIRM_ACTION_DIALOG_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("确认彻底删除？").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("72.50", substring = true).fetchSemanticsNodes().isEmpty())
        composeRule.onNode(
            hasAnyAncestor(hasTestTag(CONFIRM_ACTION_DIALOG_TAG)) and
                hasText("****", substring = true),
        ).assertIsDisplayed()

        // Tap "取消" -> closes dialog and preserves record
        composeRule.onNodeWithTag(CONFIRM_ACTION_DISMISS_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(CONFIRM_ACTION_DIALOG_TAG).fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag(recycleBinItemTag(txId)).assertIsDisplayed()
        assertNotNull(runBlocking { repository.getTransactionById(txId) })

        // Tap "彻底删除" again and confirm -> physically deletes row, cascades tags, preserves balance
        composeRule.onNodeWithTag(recycleBinPurgeButtonTag(txId)).performClick()
        composeRule.onNodeWithTag(CONFIRM_ACTION_CONFIRM_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(EMPTY_STATE_VIEW_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("回收站为空").assertIsDisplayed()
        assertNull(runBlocking { repository.getTransactionById(txId) })
        assertTrue(runBlocking { database.tagDao().getTagIdsForTransaction(txId).isEmpty() })
        assertEquals(100_000L, runBlocking { database.accountDao().getById(bankId)!!.balanceCents })
    }

    @Test
    fun softDeletingExpenseWithActiveRefundShowsGuardrailErrorWithoutDeleting() {
        val expenseId = runBlocking {
            val expId = repository.recordTransaction(
                QuickTransactionDraft(
                    type = TransactionType.EXPENSE,
                    amount = Money.ofCents(10_000L),
                    occurredAtEpochMillis = epochMillisOf(9, 0),
                    localDateEpochDay = dec24.toEpochDay(),
                    categoryId = foodCategoryId,
                    accountId = bankId,
                    note = "有退款的支出",
                ),
            )
            repository.recordRefund(
                RefundDraft(
                    originalTransactionId = expId,
                    amount = Money.ofCents(2_000L),
                    occurredAtEpochMillis = epochMillisOf(10, 0),
                    localDateEpochDay = dec24.toEpochDay(),
                    accountId = bankId,
                ),
            )
            expId
        }
        assertEquals(92_000L, runBlocking { database.accountDao().getById(bankId)!!.balanceCents })

        mountLedgerRoute()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(ledgerTransactionRowTag(expenseId))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        composeRule.onNodeWithTag(LEDGER_HOME_LIST_TAG).performScrollToIndex(2)
        composeRule.onNodeWithTag(ledgerTransactionRowTag(expenseId)).performClick()
        composeRule.onNodeWithTag(LEDGER_TRANSACTION_DETAIL_DIALOG_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(LEDGER_DETAIL_DELETE_BUTTON_TAG).performScrollTo().performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText(
                "该笔支出存在关联退款记录，请先删除关联退款后再删除原支出",
            ).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(LEDGER_HOME_LIST_TAG).performScrollToIndex(2)
        composeRule.onNodeWithTag(ledgerTransactionRowTag(expenseId)).assertIsDisplayed()
        assertFalse(runBlocking { repository.getTransactionById(expenseId)!!.isDeleted })
        assertEquals(92_000L, runBlocking { database.accountDao().getById(bankId)!!.balanceCents })
    }

    @Test
    fun navigatingHomeToRecycleBinAndBackDoesNotReplayStaleSnackbarAndAllowsConsecutiveSoftDeletes() {
        val tx1Id = runBlocking {
            repository.recordTransaction(
                QuickTransactionDraft(
                    type = TransactionType.EXPENSE,
                    amount = Money.ofCents(2_000L),
                    occurredAtEpochMillis = epochMillisOf(9, 0),
                    localDateEpochDay = dec24.toEpochDay(),
                    categoryId = foodCategoryId,
                    accountId = bankId,
                    note = "第一笔",
                ),
            )
        }
        val tx2Id = runBlocking {
            repository.recordTransaction(
                QuickTransactionDraft(
                    type = TransactionType.EXPENSE,
                    amount = Money.ofCents(3_000L),
                    occurredAtEpochMillis = epochMillisOf(10, 0),
                    localDateEpochDay = dec24.toEpochDay(),
                    categoryId = foodCategoryId,
                    accountId = bankId,
                    note = "第二笔",
                ),
            )
        }
        val snackbarMessage = "已移入回收站，可在回收站随时恢复"

        mountLedgerRoute()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(ledgerTransactionRowTag(tx2Id)).fetchSemanticsNodes().isNotEmpty()
        }

        // 1. Soft-delete tx2 -> snackbar displays -> immediately open Recycle Bin
        composeRule.onNodeWithTag(ledgerTransactionRowTag(tx2Id)).performClick()
        composeRule.onNodeWithTag(LEDGER_DETAIL_DELETE_BUTTON_TAG).performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText(snackbarMessage).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(LEDGER_HOME_RECYCLE_BIN_BUTTON_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(recycleBinItemTag(tx2Id)).fetchSemanticsNodes().isNotEmpty()
        }

        // 2. Return to Home -> stale snackbar MUST NOT be replayed
        composeRule.onNodeWithTag(RECYCLE_BIN_BACK_BUTTON_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(LEDGER_HOME_SCREEN_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodesWithText(snackbarMessage).fetchSemanticsNodes().isEmpty())

        // 3. Second soft-delete (tx1) shows fresh snackbar cleanly and updates badge to 2
        composeRule.onNodeWithTag(ledgerTransactionRowTag(tx1Id)).performClick()
        composeRule.onNodeWithTag(LEDGER_DETAIL_DELETE_BUTTON_TAG).performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText(snackbarMessage).fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithTag(EMPTY_STATE_VIEW_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(snackbarMessage).assertIsDisplayed()
        composeRule.onNodeWithTag(LEDGER_HOME_RECYCLE_BIN_BADGE_TAG, useUnmergedTree = true)
            .assertTextEquals("2")
    }

    @Test
    fun recycleBinBadgeCapsAtNinetyNinePlusAndAnnouncesExactCount() {
        runBlocking {
            val entities = (1..100).map { index ->
                TransactionEntity(
                    type = TransactionType.EXPENSE,
                    amountCents = 100L * index,
                    occurredAtEpochMillis = fixedNowMillis - index * 1_000L,
                    localDateEpochDay = dec24.toEpochDay(),
                    categoryId = foodCategoryId,
                    createdAtEpochMillis = fixedNowMillis,
                    updatedAtEpochMillis = fixedNowMillis,
                    deletedAtEpochMillis = fixedNowMillis,
                )
            }
            database.transactionDao().insertAll(entities)
        }

        mountLedgerRoute()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(LEDGER_HOME_RECYCLE_BIN_BADGE_TAG, useUnmergedTree = true)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithTag(LEDGER_HOME_RECYCLE_BIN_BADGE_TAG, useUnmergedTree = true)
            .assertTextEquals("99+")
        composeRule.onNode(
            hasAnyAncestor(hasTestTag(LEDGER_HOME_RECYCLE_BIN_BUTTON_TAG)) and
                hasContentDescription("回收站（100 条）"),
            useUnmergedTree = true,
        ).assertContentDescriptionEquals("回收站（100 条）")
    }
}

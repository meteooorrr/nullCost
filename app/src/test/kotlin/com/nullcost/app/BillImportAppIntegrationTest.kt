package com.nullcost.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.Money
import com.nullcost.feature.assets.AccountCreateDraft
import com.nullcost.feature.ledger.QuickTransactionDraft
import com.nullcost.feature.ledger.RefundDraft
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BillImportAppIntegrationTest {
    @Test
    fun billImportRevertSafelyRollsBackManuallyLinkedAccountAndBlocksWhenActiveManualRefundExists() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val inMemoryDb = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        try {
            val container = AppContainer(appContext = context, databaseOverride = inMemoryDb)
            container.categoryTagRepository.ensureDefaultCategoriesSeeded()

            val bankId = container.assetsRepository.createAccount(
                AccountCreateDraft(
                    name = "招商银行储蓄卡",
                    type = AccountType.BANK_CARD,
                    initialBalance = Money.ofYuan(10_000L),
                ),
            )

            val weChatBillCsv = """
                交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注
                2026-05-10 08:30:00,商户消费,瑞幸咖啡,生椰拿铁,支出,¥18.50,招商银行储蓄卡,支付成功,wx201,m201,/
                2026-05-10 12:15:00,商户消费,美团外卖,午饭,支出,¥31.50,招商银行储蓄卡,支付成功,wx202,m202,/
            """.trimIndent()

            val preview = container.billImportRepository.prepareWeChatPreview(
                bytes = weChatBillCsv.toByteArray(Charsets.UTF_8),
                fileName = "wechat_edited_link.csv",
            ).getOrThrow()
            val commit = container.billImportRepository.commitImport(preview).getOrThrow()
            assertEquals(Money.ofYuan(10_000L), container.assetsRepository.getAccountById(bankId)!!.balance)

            val day = LocalDate.of(2026, 5, 10).toEpochDay()
            val importedRows = container.ledgerRepository.observeTransactionsByDateRange(day, day).first()
            val coffeeTx = importedRows.single { it.merchant == "瑞幸咖啡" }
            val mealTx = importedRows.single { it.merchant == "美团外卖" }

            // User edits coffeeTx in Ledger to link bankId -> bank balance decreases by ¥18.50
            container.ledgerRepository.updateTransaction(
                transactionId = coffeeTx.id,
                draft = QuickTransactionDraft(
                    type = coffeeTx.type,
                    amount = coffeeTx.amount,
                    occurredAtEpochMillis = coffeeTx.occurredAtEpochMillis,
                    localDateEpochDay = coffeeTx.localDateEpochDay,
                    categoryId = coffeeTx.categoryId,
                    accountId = bankId,
                    note = coffeeTx.note,
                ),
            )
            assertEquals(Money.ofCents(998_150L), container.assetsRepository.getAccountById(bankId)!!.balance)

            // User records a manual refund against mealTx -> batch revert MUST be rejected cleanly
            val manualRefundId = container.ledgerRepository.recordRefund(
                RefundDraft(
                    originalTransactionId = mealTx.id,
                    amount = Money.ofCents(1_000L),
                    occurredAtEpochMillis = mealTx.occurredAtEpochMillis + 3_600_000L,
                    localDateEpochDay = mealTx.localDateEpochDay,
                    note = "部分退款",
                ),
            )
            val blockedRevert = container.billImportRepository.revertImportBatch(commit.batchId)
            assertTrue(blockedRevert.isFailure)
            assertEquals(Money.ofCents(998_150L), container.assetsRepository.getAccountById(bankId)!!.balance)

            // After soft-deleting the manual refund, batch revert succeeds and rolls back bankId to ¥10,000.00
            container.ledgerRepository.softDeleteTransaction(manualRefundId)
            val revert = container.billImportRepository.revertImportBatch(commit.batchId).getOrThrow()
            assertEquals(2, revert.softDeletedCount)
            assertEquals(Money.ofYuan(10_000L), container.assetsRepository.getAccountById(bankId)!!.balance)

            // Restoring the edited coffeeTx from Recycle Bin re-applies ¥18.50 ONCE (zero double-deduction)
            container.ledgerRepository.restoreTransaction(coffeeTx.id)
            assertEquals(Money.ofCents(998_150L), container.assetsRepository.getAccountById(bankId)!!.balance)
        } finally {
            inMemoryDb.close()
        }
    }
}

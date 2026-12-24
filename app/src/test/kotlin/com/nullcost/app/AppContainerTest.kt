package com.nullcost.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import com.nullcost.feature.assets.AccountCreateDraft
import com.nullcost.feature.ledger.QuickTransactionDraft
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppContainerTest {
    @Test
    fun appContainerWiresCoreContracts() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val container = AppContainer(context)
        assertEquals("nullcost.db", container.databaseName)
        assertEquals(5, container.storageSubdirectories.size)
    }

    @Test
    fun appContainerWiresCategoryTagAndLedgerRepositoriesWithInMemoryDatabase() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val inMemoryDb = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        try {
            val container = AppContainer(appContext = context, databaseOverride = inMemoryDb)
            assertTrue(container.categoryTagRepository.ensureDefaultCategoriesSeeded())
            assertFalse(container.categoryTagRepository.ensureDefaultCategoriesSeeded())
            assertTrue(inMemoryDb.categoryDao().count() > 0)

            val expenseCategory = container.ledgerRepository
                .observeActiveCategories(CategoryType.EXPENSE)
                .first()
                .first()
            val txId = container.ledgerRepository.recordTransaction(
                QuickTransactionDraft(
                    type = TransactionType.EXPENSE,
                    amount = Money.ofCents(2550L),
                    occurredAtEpochMillis = 1_700_000_000_000L,
                    localDateEpochDay = 19_675L,
                    categoryId = expenseCategory.id,
                    note = "咖啡",
                ),
            )
            assertTrue(txId > 0L)
            val recent = container.ledgerRepository.observeRecentTransactions().first()
            assertEquals(1, recent.size)
            assertEquals(Money.ofCents(2550L), recent.single().amount)

            val accountId = container.assetsRepository.createAccount(
                AccountCreateDraft(
                    name = "招行信用卡",
                    type = AccountType.CREDIT_CARD,
                    initialBalance = Money.ofCents(120_000L),
                    creditLimit = Money.ofCents(2_000_000L),
                    billingDay = 5,
                    dueDay = 25,
                ),
            )
            assertTrue(accountId > 0L)
            val activeAccounts = container.assetsRepository.observeActiveAccounts().first()
            assertEquals(1, activeAccounts.size)
            assertEquals("招行信用卡", activeAccounts.single().name)
            assertEquals(Money.ofCents(1_880_000L), activeAccounts.single().availableCredit)

            container.assetsRepository.archiveAccount(accountId)
            assertTrue(container.assetsRepository.observeActiveAccounts().first().isEmpty())
            assertTrue(container.assetsRepository.observeAllAccounts().first().single().archived)
        } finally {
            inMemoryDb.close()
        }
    }

    @Test
    fun assetsAndLedgerRepositoriesStaySynchronizedOnSharedDatabase() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val inMemoryDb = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        try {
            val container = AppContainer(appContext = context, databaseOverride = inMemoryDb)
            container.categoryTagRepository.ensureDefaultCategoriesSeeded()
            val expenseCategory = container.ledgerRepository
                .observeActiveCategories(CategoryType.EXPENSE)
                .first()
                .first()

            val bankId = container.assetsRepository.createAccount(
                AccountCreateDraft(
                    name = "招商储蓄卡",
                    type = AccountType.BANK_CARD,
                    initialBalance = Money.ofCents(100_000L),
                ),
            )
            val ledgerActive = container.ledgerRepository.observeActiveAccounts().first()
            assertEquals(listOf(bankId), ledgerActive.map { it.id })

            container.ledgerRepository.recordTransaction(
                QuickTransactionDraft(
                    type = TransactionType.EXPENSE,
                    amount = Money.ofCents(12_345L),
                    occurredAtEpochMillis = 1_700_000_000_000L,
                    localDateEpochDay = 19_675L,
                    categoryId = expenseCategory.id,
                    accountId = bankId,
                    note = "晚餐",
                ),
            )
            val updatedInAssets = container.assetsRepository.observeAllAccounts().first().single()
            assertEquals(Money.ofCents(87_655L), updatedInAssets.balance)

            container.assetsRepository.archiveAccount(bankId)
            assertTrue(container.ledgerRepository.observeActiveAccounts().first().isEmpty())
            val archivedInLedger = container.ledgerRepository.observeAllAccounts().first().single()
            assertTrue(archivedInLedger.archived)
            assertEquals(Money.ofCents(87_655L), archivedInLedger.balance)
        } finally {
            inMemoryDb.close()
        }
    }
}

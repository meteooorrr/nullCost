package com.nullcost.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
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
        } finally {
            inMemoryDb.close()
        }
    }
}

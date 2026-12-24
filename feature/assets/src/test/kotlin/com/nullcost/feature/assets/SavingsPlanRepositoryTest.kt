package com.nullcost.feature.assets

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.Money
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SavingsPlanRepositoryTest {
    private lateinit var database: NullCostDatabase
    private lateinit var assetsRepository: AssetsRepository
    private lateinit var repository: SavingsPlanRepository
    private var currentTimeMillis: Long = 1_700_000_000_000L

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        assetsRepository = AssetsRepository(
            database = database,
            clock = { currentTimeMillis },
        )
        repository = SavingsPlanRepository(
            database = database,
            clock = { currentTimeMillis },
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun createsMultiplePlansWithDisjointAndOverlappingAccountsAndOrderedObservation() = runBlocking {
        val bankId = assetsRepository.createAccount(
            AccountCreateDraft(name = "招商储蓄卡", type = AccountType.BANK_CARD, initialBalance = Money.ofYuan(20_000L)),
        )
        val alipayId = assetsRepository.createAccount(
            AccountCreateDraft(name = "支付宝", type = AccountType.ALIPAY, initialBalance = Money.ofYuan(5_000L)),
        )
        val cashId = assetsRepository.createAccount(
            AccountCreateDraft(name = "现金", type = AccountType.CASH, initialBalance = Money.ofYuan(2_000L)),
        )

        val undatedId = repository.createPlan(
            SavingsPlanCreateDraft(
                name = "应急储备",
                targetAmount = Money.ofYuan(30_000L),
                targetDateEpochDay = null,
                linkedAccountIds = listOf(bankId, alipayId, bankId),
                note = "随时可用",
            ),
        )
        val laterId = repository.createPlan(
            SavingsPlanCreateDraft(
                name = "买车基金",
                targetAmount = Money.ofYuan(100_000L),
                targetDateEpochDay = LocalDate.of(2028, 1, 1).toEpochDay(),
                linkedAccountIds = listOf(bankId),
            ),
        )
        val earlierId = repository.createPlan(
            SavingsPlanCreateDraft(
                name = "旅行基金",
                targetAmount = Money.ofYuan(10_000L),
                targetDateEpochDay = LocalDate.of(2027, 5, 1).toEpochDay(),
                linkedAccountIds = listOf(alipayId, cashId),
            ),
        )

        val active = repository.observeActivePlans().first()
        assertEquals(listOf(earlierId, laterId, undatedId), active.map { it.id })
        assertEquals(listOf(bankId, alipayId).sorted(), repository.getPlanById(undatedId)?.linkedAccountIds)
        assertEquals(listOf(alipayId, cashId).sorted(), repository.getPlanById(earlierId)?.linkedAccountIds)
        assertNull(repository.getPlanById(99_999L))
    }

    @Test
    fun updatesPlanMetadataAndLinkedAccountsWhilePreservingTimestampsAndArchiveFlag() = runBlocking {
        val acc1 = assetsRepository.createAccount(
            AccountCreateDraft(name = "工行卡", type = AccountType.BANK_CARD, initialBalance = Money.ofYuan(10_000L)),
        )
        val acc2 = assetsRepository.createAccount(
            AccountCreateDraft(name = "微信零钱", type = AccountType.WECHAT, initialBalance = Money.ofYuan(3_000L)),
        )

        val createdAt = currentTimeMillis
        val planId = repository.createPlan(
            SavingsPlanCreateDraft(
                name = "装修基金",
                targetAmount = Money.ofYuan(50_000L),
                targetDateEpochDay = LocalDate.of(2027, 6, 1).toEpochDay(),
                linkedAccountIds = listOf(acc1),
                note = "初版预算",
            ),
        )

        currentTimeMillis += 10_000L
        repository.updatePlan(
            SavingsPlanUpdateDraft(
                id = planId,
                name = "软装升级",
                targetAmount = Money.ofYuan(65_000L),
                targetDateEpochDay = LocalDate.of(2027, 12, 1).toEpochDay(),
                linkedAccountIds = listOf(acc2),
                note = "含家电",
            ),
        )

        val updated = repository.getPlanById(planId)
        assertNotNull(updated)
        assertEquals("软装升级", updated!!.name)
        assertEquals(Money.ofYuan(65_000L), updated.targetAmount)
        assertEquals(LocalDate.of(2027, 12, 1).toEpochDay(), updated.targetDateEpochDay)
        assertEquals(listOf(acc2), updated.linkedAccountIds)
        assertEquals("含家电", updated.note)
        assertFalse(updated.archived)
        assertEquals(createdAt, updated.createdAtEpochMillis)
        assertEquals(createdAt + 10_000L, updated.updatedAtEpochMillis)
    }

    @Test
    fun rejectsMissingLinkedAccountWithoutLeavingPartialPlanRows() = runBlocking {
        try {
            repository.createPlan(
                SavingsPlanCreateDraft(
                    name = "无效关联",
                    targetAmount = Money.ofYuan(5_000L),
                    linkedAccountIds = listOf(999_999L),
                ),
            )
            fail("Expected missing linked account ID to fail cleanly")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.contains("关联账户"))
        }

        assertTrue(repository.observeAllPlans().first().isEmpty())
    }

    @Test
    fun archivesAndRestoresPlansWithoutPhysicalDeletion() = runBlocking {
        val planId = repository.createPlan(
            SavingsPlanCreateDraft(
                name = "备用计划",
                targetAmount = Money.ofYuan(8_000L),
                targetDateEpochDay = LocalDate.of(2027, 3, 1).toEpochDay(),
            ),
        )

        currentTimeMillis += 5_000L
        repository.archivePlan(planId)
        assertTrue(repository.observeActivePlans().first().isEmpty())
        val allAfterArchive = repository.observeAllPlans().first()
        assertEquals(1, allAfterArchive.size)
        assertTrue(allAfterArchive.single().archived)

        currentTimeMillis += 5_000L
        repository.restorePlan(planId)
        val activeAfterRestore = repository.observeActivePlans().first()
        assertEquals(1, activeAfterRestore.size)
        assertFalse(activeAfterRestore.single().archived)
    }
}

package com.nullcost.feature.assets

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.Money
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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

@RunWith(RobolectricTestRunner::class)
class AssetsRepositoryTest {
    private lateinit var database: NullCostDatabase
    private lateinit var repository: AssetsRepository
    private var currentTimeMillis: Long = 1_700_000_000_000L

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        repository = AssetsRepository(
            database = database,
            clock = { currentTimeMillis },
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun createsAllNineAccountTypesWithExpectedPolaritySortOrderAndBalances() = runBlocking {
        val ids = AccountType.entries.mapIndexed { index, type ->
            currentTimeMillis += 1_000L
            repository.createAccount(
                AccountCreateDraft(
                    name = "账户-${type.name}",
                    type = type,
                    initialBalance = Money.ofCents((index + 1) * 10_000L),
                    creditLimit = if (type.defaultIsLiability) Money.ofCents(500_000L) else Money.ofCents(999L),
                    billingDay = if (type.defaultIsLiability) 5 else 9,
                    dueDay = if (type.defaultIsLiability) 25 else 18,
                    note = "备注-$index",
                ),
            )
        }

        assertEquals(9, ids.size)
        val active = repository.observeActiveAccounts().first()
        assertEquals(9, active.size)

        val assets = active.filterNot { it.isLiability }
        val liabilities = active.filter { it.isLiability }
        assertEquals(6, assets.size)
        assertEquals(3, liabilities.size)

        assertEquals(listOf(0, 1, 2, 3, 4, 5), assets.map { it.sortOrder })
        assets.forEach { asset ->
            assertNull(asset.creditLimit)
            assertNull(asset.billingDay)
            assertNull(asset.dueDay)
        }

        assertEquals(listOf(0, 1, 2), liabilities.map { it.sortOrder })
        liabilities.forEach { liability ->
            assertEquals(Money.ofCents(500_000L), liability.creditLimit)
            assertEquals(5, liability.billingDay)
            assertEquals(25, liability.dueDay)
            assertEquals(Money.ofCents(500_000L) - liability.balance, liability.availableCredit)
        }
    }

    @Test
    fun updateAccountPreservesBalanceArchivedAndCreatedAtWhileAllowingSamePolaritySwitch() = runBlocking {
        val createdAt = currentTimeMillis
        val cardId = repository.createAccount(
            AccountCreateDraft(
                name = "招行信用卡",
                type = AccountType.CREDIT_CARD,
                initialBalance = Money.ofCents(125_000L),
                creditLimit = Money.ofCents(2_000_000L),
                billingDay = 5,
                dueDay = 25,
                includeInNetWorth = true,
                note = "旧备注",
            ),
        )

        currentTimeMillis += 60_000L
        repository.updateAccount(
            AccountUpdateDraft(
                id = cardId,
                name = "蚂蚁花呗",
                type = AccountType.HUABEI,
                creditLimit = Money.ofCents(1_500_000L),
                billingDay = 1,
                dueDay = 9,
                includeInNetWorth = false,
                colorArgb = 0xFF7B1FA2L,
                note = "新备注",
            ),
        )

        val updated = repository.getAccountById(cardId)
        assertNotNull(updated)
        assertEquals("蚂蚁花呗", updated!!.name)
        assertEquals(AccountType.HUABEI, updated.type)
        assertTrue(updated.isLiability)
        assertEquals(Money.ofCents(125_000L), updated.balance)
        assertEquals(Money.ofCents(1_500_000L), updated.creditLimit)
        assertEquals(Money.ofCents(1_375_000L), updated.availableCredit)
        assertEquals(1, updated.billingDay)
        assertEquals(9, updated.dueDay)
        assertFalse(updated.includeInNetWorth)
        assertEquals("新备注", updated.note)
        assertEquals(createdAt, updated.createdAtEpochMillis)
        assertEquals(currentTimeMillis, updated.updatedAtEpochMillis)
    }

    @Test
    fun updateAccountRejectsPolarityFlipBetweenAssetAndLiability() = runBlocking {
        val bankId = repository.createAccount(
            AccountCreateDraft(
                name = "工商银行",
                type = AccountType.BANK_CARD,
                initialBalance = Money.ofCents(500_000L),
            ),
        )

        val failure = runCatching {
            repository.updateAccount(
                AccountUpdateDraft(
                    id = bankId,
                    name = "工商信用卡",
                    type = AccountType.CREDIT_CARD,
                ),
            )
        }.exceptionOrNull()
        assertTrue(
            "Expected polarity switch to throw IllegalArgumentException",
            failure is IllegalArgumentException,
        )

        val unchanged = repository.getAccountById(bankId)!!
        assertEquals(AccountType.BANK_CARD, unchanged.type)
        assertFalse(unchanged.isLiability)
        assertEquals(Money.ofCents(500_000L), unchanged.balance)
    }

    @Test
    fun archiveAndRestoreToggleActiveVisibilityWithoutLosingBalanceOrCollidingSortOrder() = runBlocking {
        val wechatId = repository.createAccount(
            AccountCreateDraft(
                name = "微信零钱",
                type = AccountType.WECHAT,
                initialBalance = Money.ofCents(88_850L),
            ),
        )

        currentTimeMillis += 10_000L
        repository.archiveAccount(wechatId)
        assertTrue(repository.observeActiveAccounts().first().isEmpty())

        // Creating a new asset while an archived asset exists must not reuse sortOrder = 0
        val alipayId = repository.createAccount(
            AccountCreateDraft(
                name = "支付宝",
                type = AccountType.ALIPAY,
                initialBalance = Money.ofCents(20_000L),
            ),
        )
        assertEquals(0, repository.getAccountById(wechatId)!!.sortOrder)
        assertEquals(1, repository.getAccountById(alipayId)!!.sortOrder)

        currentTimeMillis += 10_000L
        repository.restoreAccount(wechatId)
        val restored = repository.observeActiveAccounts().first()
        assertEquals(2, restored.size)
        assertEquals(listOf(wechatId, alipayId), restored.map { it.id })
        assertEquals(Money.ofCents(88_850L), restored.first().balance)
        assertEquals(currentTimeMillis, restored.first().updatedAtEpochMillis)
    }

    @Test
    fun createAndUpdateRejectInvalidInputsOverCeilingValuesAndLongName() = runBlocking {
        val overCeiling = Money.ofCents(AccountFormValidator.MAX_ABS_ACCOUNT_MONEY_CENTS + 1L)
        val overLongName = "名".repeat(AccountFormValidator.MAX_NAME_LENGTH + 1)

        assertThrowsIllegalArgument {
            repository.createAccount(AccountCreateDraft(name = "  ", type = AccountType.CASH))
        }
        assertThrowsIllegalArgument {
            repository.createAccount(AccountCreateDraft(name = overLongName, type = AccountType.CASH))
        }
        assertThrowsIllegalArgument {
            repository.createAccount(
                AccountCreateDraft(name = "超限正额", type = AccountType.BANK_CARD, initialBalance = overCeiling),
            )
        }
        assertThrowsIllegalArgument {
            repository.createAccount(
                AccountCreateDraft(
                    name = "Long最小值",
                    type = AccountType.BANK_CARD,
                    initialBalance = Money.ofCents(Long.MIN_VALUE),
                ),
            )
        }
        assertThrowsIllegalArgument {
            repository.createAccount(
                AccountCreateDraft(
                    name = "Long最大值",
                    type = AccountType.CREDIT_CARD,
                    creditLimit = Money.ofCents(Long.MAX_VALUE),
                ),
            )
        }
        assertThrowsIllegalArgument {
            repository.createAccount(
                AccountCreateDraft(
                    name = "非法额度卡",
                    type = AccountType.CREDIT_CARD,
                    creditLimit = Money.ofCents(-1L),
                ),
            )
        }
        assertThrowsIllegalArgument {
            repository.createAccount(
                AccountCreateDraft(
                    name = "非法账单日",
                    type = AccountType.CREDIT_CARD,
                    billingDay = 32,
                ),
            )
        }
        assertThrowsIllegalArgument {
            repository.archiveAccount(999_999L)
        }

        val cardId = repository.createAccount(
            AccountCreateDraft(name = "正常信用卡", type = AccountType.CREDIT_CARD),
        )
        assertThrowsIllegalArgument {
            repository.updateAccount(
                AccountUpdateDraft(id = cardId, name = overLongName, type = AccountType.CREDIT_CARD),
            )
        }
        assertThrowsIllegalArgument {
            repository.updateAccount(
                AccountUpdateDraft(
                    id = cardId,
                    name = "正常信用卡",
                    type = AccountType.CREDIT_CARD,
                    creditLimit = overCeiling,
                ),
            )
        }
    }

    private suspend fun assertThrowsIllegalArgument(block: suspend () -> Unit) {
        val failure = runCatching { block() }.exceptionOrNull()
        assertTrue("Expected IllegalArgumentException", failure is IllegalArgumentException)
    }
}

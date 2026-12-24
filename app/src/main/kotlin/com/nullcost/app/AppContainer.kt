package com.nullcost.app

import android.content.Context
import com.nullcost.core.database.DatabaseContract
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.storage.StorageDirectorySpec
import com.nullcost.feature.assets.AssetsRepository
import com.nullcost.feature.assets.LoanRepository
import com.nullcost.feature.assets.SavingsPlanRepository
import com.nullcost.feature.ledger.LedgerRepository
import com.nullcost.feature.settings.CategoryTagRepository
import com.nullcost.feature.stats.StatsRepository

/**
 * Pure-Kotlin dependency injection container wired via constructor injection.
 * Keeps multi-module fast-gate compilation fast with zero annotation-processor DI overhead.
 */
class AppContainer(
    private val appContext: Context,
    private val databaseOverride: NullCostDatabase? = null,
) {
    val databaseName: String = DatabaseContract.DATABASE_NAME
    val storageSubdirectories: List<String> = StorageDirectorySpec.REQUIRED_SUBDIRECTORIES

    val database: NullCostDatabase by lazy {
        databaseOverride ?: NullCostDatabaseFactory.create(
            context = appContext,
            databaseName = databaseName,
        )
    }

    val ledgerRepository: LedgerRepository by lazy {
        LedgerRepository(database = database)
    }

    val statsRepository: StatsRepository by lazy {
        StatsRepository(database = database)
    }

    val assetsRepository: AssetsRepository by lazy {
        AssetsRepository(database = database)
    }

    val savingsPlanRepository: SavingsPlanRepository by lazy {
        SavingsPlanRepository(database = database)
    }

    val loanRepository: LoanRepository by lazy {
        LoanRepository(database = database)
    }

    val categoryTagRepository: CategoryTagRepository by lazy {
        CategoryTagRepository(
            categoryDao = database.categoryDao(),
            tagDao = database.tagDao(),
        )
    }
}

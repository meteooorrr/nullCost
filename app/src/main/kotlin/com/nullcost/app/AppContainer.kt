package com.nullcost.app

import android.content.Context
import com.nullcost.core.database.DatabaseContract
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.storage.AndroidSafTreeGateway
import com.nullcost.core.storage.MigrationBackupExporter
import com.nullcost.core.storage.SafArtifactExporter
import com.nullcost.core.storage.SafStorageManager
import com.nullcost.core.storage.SafTreeGateway
import com.nullcost.core.storage.SafTreeUriStore
import com.nullcost.core.storage.SharedPreferencesSafTreeUriStore
import com.nullcost.core.storage.StorageDirectorySpec
import com.nullcost.core.storage.YearlyCsvExporter
import com.nullcost.core.ui.SharedPreferencesThemePreferenceStore
import com.nullcost.core.ui.ThemeController
import com.nullcost.core.ui.ThemePreferenceStore
import com.nullcost.feature.assets.AssetsRepository
import com.nullcost.feature.assets.LoanRepository
import com.nullcost.feature.assets.SavingsPlanRepository
import com.nullcost.feature.ledger.LedgerRepository
import com.nullcost.feature.ledger.MlKitChineseReceiptOcrRecognizer
import com.nullcost.feature.ledger.ReceiptOcrRecognizer
import com.nullcost.feature.ledger.ReceiptScreenshotArchiver
import com.nullcost.feature.ledger.SafReceiptScreenshotArchiver
import com.nullcost.feature.settings.BillImportRepository
import com.nullcost.feature.settings.CategoryTagRepository
import com.nullcost.feature.settings.MigrationBackupRepository
import com.nullcost.feature.settings.PrivacyLockController
import com.nullcost.feature.settings.PrivacyLockStore
import com.nullcost.feature.settings.SharedPreferencesPrivacyLockStore
import com.nullcost.feature.stats.StatsRepository
import java.io.File

/**
 * Pure-Kotlin dependency injection container wired via constructor injection.
 * Keeps multi-module fast-gate compilation fast with zero annotation-processor DI overhead.
 */
class AppContainer(
    private val appContext: Context,
    private val databaseOverride: NullCostDatabase? = null,
    private val privacyLockStoreOverride: PrivacyLockStore? = null,
    private val themePreferenceStoreOverride: ThemePreferenceStore? = null,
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

    val receiptOcrRecognizer: ReceiptOcrRecognizer by lazy {
        MlKitChineseReceiptOcrRecognizer(context = appContext)
    }

    val receiptScreenshotArchiver: ReceiptScreenshotArchiver by lazy {
        SafReceiptScreenshotArchiver(
            context = appContext,
            safArtifactExporter = safArtifactExporter,
            safStorageManager = safStorageManager,
        )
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

    val billImportRepository: BillImportRepository by lazy {
        BillImportRepository(database = database)
    }

    val safTreeUriStore: SafTreeUriStore by lazy {
        SharedPreferencesSafTreeUriStore(context = appContext)
    }

    val safTreeGateway: SafTreeGateway by lazy {
        AndroidSafTreeGateway(context = appContext)
    }

    val safStorageManager: SafStorageManager by lazy {
        SafStorageManager(
            treeUriStore = safTreeUriStore,
            gateway = safTreeGateway,
        )
    }

    val yearlyCsvExporter: YearlyCsvExporter by lazy {
        YearlyCsvExporter(storageManager = safStorageManager)
    }

    val safArtifactExporter: SafArtifactExporter by lazy {
        SafArtifactExporter(storageManager = safStorageManager)
    }

    val migrationBackupExporter: MigrationBackupExporter by lazy {
        MigrationBackupExporter(storageManager = safStorageManager)
    }

    val migrationBackupRepository: MigrationBackupRepository by lazy {
        MigrationBackupRepository(
            database = database,
            backupExporter = migrationBackupExporter,
            yearlyCsvExporter = yearlyCsvExporter,
            safStorageManager = safStorageManager,
            internalSnapshotDirProvider = { File(appContext.filesDir, "pre_restore_snapshots") },
        )
    }

    val privacyLockStore: PrivacyLockStore by lazy {
        privacyLockStoreOverride ?: SharedPreferencesPrivacyLockStore(context = appContext)
    }

    val privacyLockController: PrivacyLockController by lazy {
        PrivacyLockController(store = privacyLockStore)
    }

    val themePreferenceStore: ThemePreferenceStore by lazy {
        themePreferenceStoreOverride ?: SharedPreferencesThemePreferenceStore(context = appContext)
    }

    val themeController: ThemeController by lazy {
        ThemeController(store = themePreferenceStore)
    }
}

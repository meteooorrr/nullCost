package com.nullcost.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.nullcost.core.database.converter.NullCostTypeConverters
import com.nullcost.core.database.dao.AccountDao
import com.nullcost.core.database.dao.BackupRestoreDao
import com.nullcost.core.database.dao.CategoryDao
import com.nullcost.core.database.dao.CorrectionRuleDao
import com.nullcost.core.database.dao.ImportBatchDao
import com.nullcost.core.database.dao.LoanDao
import com.nullcost.core.database.dao.SavingsPlanDao
import com.nullcost.core.database.dao.TagDao
import com.nullcost.core.database.dao.TransactionDao
import com.nullcost.core.database.dao.TransactionSummaryDao
import com.nullcost.core.database.entity.AccountEntity
import com.nullcost.core.database.entity.CategoryEntity
import com.nullcost.core.database.entity.CorrectionRuleEntity
import com.nullcost.core.database.entity.ImportBatchEntity
import com.nullcost.core.database.entity.LoanEntity
import com.nullcost.core.database.entity.LoanRepaymentEntity
import com.nullcost.core.database.entity.SavingsPlanAccountCrossRef
import com.nullcost.core.database.entity.SavingsPlanEntity
import com.nullcost.core.database.entity.TagEntity
import com.nullcost.core.database.entity.TransactionEntity
import com.nullcost.core.database.entity.TransactionTagCrossRef

/**
 * Primary offline Room database for nullCost.
 * Schema export is permanently enabled and every version bump requires an explicit [NullCostMigrations] entry.
 */
@Database(
    entities = [
        TransactionEntity::class,
        CategoryEntity::class,
        TagEntity::class,
        TransactionTagCrossRef::class,
        AccountEntity::class,
        SavingsPlanEntity::class,
        SavingsPlanAccountCrossRef::class,
        LoanEntity::class,
        LoanRepaymentEntity::class,
        CorrectionRuleEntity::class,
        ImportBatchEntity::class,
    ],
    version = DatabaseContract.CURRENT_SCHEMA_VERSION,
    exportSchema = true,
)
@TypeConverters(NullCostTypeConverters::class)
abstract class NullCostDatabase : RoomDatabase() {
    abstract fun transactionDao(): TransactionDao

    abstract fun transactionSummaryDao(): TransactionSummaryDao

    abstract fun categoryDao(): CategoryDao

    abstract fun tagDao(): TagDao

    abstract fun accountDao(): AccountDao

    abstract fun savingsPlanDao(): SavingsPlanDao

    abstract fun loanDao(): LoanDao

    abstract fun correctionRuleDao(): CorrectionRuleDao

    abstract fun importBatchDao(): ImportBatchDao

    abstract fun backupRestoreDao(): BackupRestoreDao
}

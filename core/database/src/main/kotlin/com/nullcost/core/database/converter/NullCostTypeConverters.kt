package com.nullcost.core.database.converter

import androidx.room.TypeConverter
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.CorrectionMatchType
import com.nullcost.core.model.ImportSource
import com.nullcost.core.model.LoanDirection
import com.nullcost.core.model.TransactionType

/**
 * Room type converters storing enum values as stable SQLite TEXT names.
 */
class NullCostTypeConverters {
    @TypeConverter
    fun fromTransactionType(value: TransactionType?): String? = value?.name

    @TypeConverter
    fun toTransactionType(value: String?): TransactionType? = value?.let(TransactionType::valueOf)

    @TypeConverter
    fun fromCategoryType(value: CategoryType): String = value.name

    @TypeConverter
    fun toCategoryType(value: String): CategoryType = CategoryType.valueOf(value)

    @TypeConverter
    fun fromAccountType(value: AccountType): String = value.name

    @TypeConverter
    fun toAccountType(value: String): AccountType = AccountType.valueOf(value)

    @TypeConverter
    fun fromLoanDirection(value: LoanDirection): String = value.name

    @TypeConverter
    fun toLoanDirection(value: String): LoanDirection = LoanDirection.valueOf(value)

    @TypeConverter
    fun fromCorrectionMatchType(value: CorrectionMatchType): String = value.name

    @TypeConverter
    fun toCorrectionMatchType(value: String): CorrectionMatchType = CorrectionMatchType.valueOf(value)

    @TypeConverter
    fun fromImportSource(value: ImportSource): String = value.name

    @TypeConverter
    fun toImportSource(value: String): ImportSource = ImportSource.valueOf(value)
}

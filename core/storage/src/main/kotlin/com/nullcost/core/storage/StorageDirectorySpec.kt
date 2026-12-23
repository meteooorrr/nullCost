package com.nullcost.core.storage

/**
 * Canonical subdirectories under the user-authorized SAF root (recommended: Documents/NullCost/).
 * All directories are append-only: nullCost never auto-deletes historical records or backups.
 */
object StorageDirectorySpec {
    const val RECOMMENDED_ROOT_NAME: String = "NullCost"
    const val RECORDS_DIR: String = "records"
    const val BACKUPS_DIR: String = "backups"
    const val CHARTS_DIR: String = "charts"
    const val IMPORTS_DIR: String = "imports"
    const val RECEIPTS_DIR: String = "receipts"

    val REQUIRED_SUBDIRECTORIES: List<String> = listOf(
        RECORDS_DIR,
        BACKUPS_DIR,
        CHARTS_DIR,
        IMPORTS_DIR,
        RECEIPTS_DIR,
    )

    fun yearlyCsvFileName(year: Int): String = "$year.csv"
}

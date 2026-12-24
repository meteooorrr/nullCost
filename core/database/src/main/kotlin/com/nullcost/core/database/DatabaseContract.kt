package com.nullcost.core.database

/**
 * Immutable Room database contract constants.
 * Schema upgrades MUST append explicit migrations to [NullCostMigrations] and commit exported schema JSONs.
 */
object DatabaseContract {
    const val DATABASE_NAME: String = "nullcost.db"
    const val CURRENT_SCHEMA_VERSION: Int = 1
    const val DESTRUCTIVE_MIGRATION_ALLOWED: Boolean = false
}

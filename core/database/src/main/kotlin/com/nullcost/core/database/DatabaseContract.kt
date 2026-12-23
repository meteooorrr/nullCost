package com.nullcost.core.database

/**
 * Immutable Room database contract constants.
 * Entities, DAOs, and explicit Migrations will be implemented in F-002.
 */
object DatabaseContract {
    const val DATABASE_NAME: String = "nullcost.db"
    const val CURRENT_SCHEMA_VERSION: Int = 1
    const val DESTRUCTIVE_MIGRATION_ALLOWED: Boolean = false
}

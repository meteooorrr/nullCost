package com.nullcost.core.database

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration

/**
 * Factory for constructing [NullCostDatabase] instances with explicit migrations only.
 */
object NullCostDatabaseFactory {
    /**
     * Builds the persistent on-device Room database using explicit migrations only.
     * Destructive schema drops are strictly forbidden.
     */
    fun create(
        context: Context,
        databaseName: String = DatabaseContract.DATABASE_NAME,
        migrations: Array<Migration> = NullCostMigrations.ALL,
    ): NullCostDatabase {
        val builder = Room.databaseBuilder(
            context.applicationContext,
            NullCostDatabase::class.java,
            databaseName,
        )
        for (migration in migrations) {
            builder.addMigrations(migration)
        }
        return builder.build()
    }

    /**
     * Builds an isolated in-memory Room database for Robolectric and unit tests.
     */
    fun createInMemory(
        context: Context,
        allowMainThreadQueries: Boolean = false,
    ): NullCostDatabase {
        val builder = Room.inMemoryDatabaseBuilder(
            context.applicationContext,
            NullCostDatabase::class.java,
        )
        if (allowMainThreadQueries) {
            builder.allowMainThreadQueries()
        }
        return builder.build()
    }
}

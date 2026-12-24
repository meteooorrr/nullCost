package com.nullcost.core.database

import android.content.Context
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DatabaseContractTest {
    @Test
    fun databaseContractForbidsDestructiveMigration() {
        assertEquals("nullcost.db", DatabaseContract.DATABASE_NAME)
        assertEquals(1, DatabaseContract.CURRENT_SCHEMA_VERSION)
        assertFalse(DatabaseContract.DESTRUCTIVE_MIGRATION_ALLOWED)
    }

    @Test
    fun migrationRegistryValidatesContiguousUpgradePaths() {
        assertTrue(NullCostMigrations.hasContiguousPath(1, 1))
        assertFalse(NullCostMigrations.hasContiguousPath(2, 1))
        assertFalse(NullCostMigrations.hasContiguousPath(1, 2, emptyArray()))

        val v1ToV2 = noopMigration(1, 2)
        val v2ToV3 = noopMigration(2, 3)
        assertTrue(NullCostMigrations.hasContiguousPath(1, 3, arrayOf(v1ToV2, v2ToV3)))
        assertFalse(NullCostMigrations.hasContiguousPath(1, 3, arrayOf(v1ToV2)))
    }

    @Test
    fun exportedV1SchemaExistsAndDeclaresAllTables() {
        val schemaFile = File(
            "schemas/com.nullcost.core.database.NullCostDatabase/" +
                "${DatabaseContract.CURRENT_SCHEMA_VERSION}.json",
        )
        assertTrue(
            "Expected exported Room schema JSON at ${schemaFile.absolutePath}",
            schemaFile.exists(),
        )
        val content = schemaFile.readText()
        val expectedTables = listOf(
            "transactions",
            "categories",
            "tags",
            "transaction_tags",
            "accounts",
            "savings_plans",
            "plan_accounts",
            "loans",
            "loan_repayments",
            "correction_rules",
            "import_batches",
        )
        for (table in expectedTables) {
            assertTrue("Missing table $table in exported schema", content.contains("\"tableName\": \"$table\""))
        }
    }

    @Test
    fun databaseFactoryBuildsPersistentAndInMemoryInstances() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val inMemory = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        try {
            assertEquals(1, inMemory.openHelper.readableDatabase.version)
        } finally {
            inMemory.close()
        }

        val persistent = NullCostDatabaseFactory.create(context, databaseName = "test_factory_open.db")
        try {
            assertEquals(1, persistent.openHelper.readableDatabase.version)
        } finally {
            persistent.close()
        }
    }

    private fun noopMigration(start: Int, end: Int): Migration = object : Migration(start, end) {
        override fun migrate(db: SupportSQLiteDatabase) = Unit
    }
}

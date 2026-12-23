package com.nullcost.core.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class DatabaseContractTest {
    @Test
    fun databaseContractForbidsDestructiveMigration() {
        assertEquals("nullcost.db", DatabaseContract.DATABASE_NAME)
        assertEquals(1, DatabaseContract.CURRENT_SCHEMA_VERSION)
        assertFalse(DatabaseContract.DESTRUCTIVE_MIGRATION_ALLOWED)
    }
}

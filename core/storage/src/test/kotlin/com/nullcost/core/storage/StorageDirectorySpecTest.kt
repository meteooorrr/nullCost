package com.nullcost.core.storage

import org.junit.Assert.assertEquals
import org.junit.Test

class StorageDirectorySpecTest {
    @Test
    fun requiredSubdirectoriesMatchCanonicalLayout() {
        assertEquals(
            listOf("records", "backups", "charts", "imports", "receipts"),
            StorageDirectorySpec.REQUIRED_SUBDIRECTORIES,
        )
        assertEquals("2026.csv", StorageDirectorySpec.yearlyCsvFileName(2026))
    }
}

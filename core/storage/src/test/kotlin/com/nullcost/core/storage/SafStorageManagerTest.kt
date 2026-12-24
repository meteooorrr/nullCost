package com.nullcost.core.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SafStorageManagerTest {
    private val sampleTreeUri = "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FNullCost"

    @Test
    fun bindDirectoryCreatesAllFiveCanonicalSubdirectoriesAndIsIdempotent() {
        val store = InMemorySafTreeUriStore()
        val gateway = FakeSafTreeGateway().apply {
            registerRoot(sampleTreeUri, displayName = "NullCost")
        }
        val manager = SafStorageManager(store, gateway, clockMillis = { 1_700_000_000_000L })

        val firstBind = manager.bindDirectory(sampleTreeUri)
        assertTrue(firstBind.succeeded)
        assertEquals(StorageSubdirectory.entries, firstBind.createdSubdirectories)
        assertEquals(SafHealthStatus.HEALTHY, firstBind.health.status)
        assertTrue(firstBind.health.isHealthy)
        assertEquals("NullCost", firstBind.health.rootDisplayName)
        assertEquals(sampleTreeUri, store.readBinding()?.treeUriString)
        assertEquals(1_700_000_000_000L, store.readBinding()?.boundAtEpochMillis)

        // Seed existing historical files under records/ and backups/
        gateway.seedExistingFile(sampleTreeUri, listOf("records"), "2025.csv", "2025-data")
        gateway.seedExistingFile(sampleTreeUri, listOf("backups"), "nullcost_backup_20251231_235959.zip", "zip-bytes")

        // Re-bind: zero subdirectories newly created, historical files untouched
        val secondBind = manager.bindDirectory(sampleTreeUri)
        assertTrue(secondBind.succeeded)
        assertTrue(secondBind.createdSubdirectories.isEmpty())
        assertEquals(SafHealthStatus.HEALTHY, secondBind.health.status)
        assertEquals("2025-data", gateway.readFileContent(sampleTreeUri, listOf("records"), "2025.csv"))
        assertEquals(
            "zip-bytes",
            gateway.readFileContent(sampleTreeUri, listOf("backups"), "nullcost_backup_20251231_235959.zip"),
        )
    }

    @Test
    fun bindDirectoryFailsGracefullyOnInvalidOrConflictingInputsWithoutDeletingFiles() {
        val store = InMemorySafTreeUriStore()
        val gateway = FakeSafTreeGateway().apply {
            registerRoot(sampleTreeUri, displayName = "NullCost")
            seedExistingFile(sampleTreeUri, emptyList(), "records", "existing-user-file")
        }
        val manager = SafStorageManager(store, gateway)

        val blankResult = manager.bindDirectory("   ")
        assertFalse(blankResult.succeeded)
        assertEquals(SafHealthStatus.NOT_BOUND, blankResult.health.status)

        val conflictResult = manager.bindDirectory(sampleTreeUri)
        assertFalse(conflictResult.succeeded)
        assertEquals(SafHealthStatus.SUBDIRECTORIES_MISSING, conflictResult.health.status)
        assertEquals(listOf(StorageSubdirectory.RECORDS), conflictResult.health.missingSubdirectories)
        assertTrue(conflictResult.health.guidance.reason.contains("路径冲突"))
        assertNull(store.readBinding())
        // Existing file named "records" was NOT deleted or overwritten
        assertEquals("existing-user-file", gateway.readFileContent(sampleTreeUri, emptyList(), "records"))
    }

    @Test
    fun checkHealthCoversAllSixStatusesAndChineseReauthorizationGuidance() {
        val store = InMemorySafTreeUriStore()
        val gateway = FakeSafTreeGateway()
        val manager = SafStorageManager(store, gateway)

        // 1. NOT_BOUND
        val notBound = manager.checkHealth()
        assertEquals(SafHealthStatus.NOT_BOUND, notBound.status)
        assertTrue(notBound.guidance.requiresReauthorization)
        assertFalse(notBound.guidance.canAutoRepairSubdirectories)
        assertTrue(notBound.guidance.title.contains("尚未绑定"))

        // Bind a healthy tree first
        gateway.registerRoot(sampleTreeUri, displayName = "NullCost")
        assertTrue(manager.bindDirectory(sampleTreeUri).succeeded)

        // 6. HEALTHY
        val healthy = manager.checkHealth()
        assertEquals(SafHealthStatus.HEALTHY, healthy.status)
        assertTrue(healthy.isHealthy)
        assertFalse(healthy.guidance.requiresReauthorization)
        assertFalse(healthy.guidance.canAutoRepairSubdirectories)
        assertEquals(StorageSubdirectory.entries, healthy.existingSubdirectories)
        assertTrue(healthy.missingSubdirectories.isEmpty())

        // 5. SUBDIRECTORIES_MISSING (simulating external removal of charts/ & receipts/)
        gateway.simulateExternalSubdirectoryRemoval(sampleTreeUri, "charts")
        gateway.simulateExternalSubdirectoryRemoval(sampleTreeUri, "receipts")
        val missingSubdirs = manager.checkHealth()
        assertEquals(SafHealthStatus.SUBDIRECTORIES_MISSING, missingSubdirs.status)
        assertFalse(missingSubdirs.isHealthy)
        assertTrue(missingSubdirs.isWritableRootAvailable)
        assertFalse(missingSubdirs.guidance.requiresReauthorization)
        assertTrue(missingSubdirs.guidance.canAutoRepairSubdirectories)
        assertEquals(
            listOf(StorageSubdirectory.CHARTS, StorageSubdirectory.RECEIPTS),
            missingSubdirs.missingSubdirectories,
        )
        assertTrue(missingSubdirs.guidance.reason.contains("charts/"))
        assertTrue(missingSubdirs.guidance.reason.contains("receipts/"))

        // 4. DIRECTORY_UNAVAILABLE (root moved/removed externally)
        gateway.setRootAvailable(sampleTreeUri, available = false)
        val unavailable = manager.checkHealth()
        assertEquals(SafHealthStatus.DIRECTORY_UNAVAILABLE, unavailable.status)
        assertTrue(unavailable.guidance.requiresReauthorization)
        assertFalse(unavailable.guidance.canAutoRepairSubdirectories)
        assertTrue(unavailable.guidance.title.contains("不可访问"))

        // 3. READ_ONLY_PERMISSION
        gateway.setRootAvailable(sampleTreeUri, available = true)
        gateway.updatePersistedPermission(sampleTreeUri, read = true, write = false)
        val readOnly = manager.checkHealth()
        assertEquals(SafHealthStatus.READ_ONLY_PERMISSION, readOnly.status)
        assertTrue(readOnly.guidance.requiresReauthorization)
        assertFalse(readOnly.guidance.canAutoRepairSubdirectories)
        assertTrue(readOnly.guidance.title.contains("写入权限"))

        // 2. PERMISSION_REVOKED
        gateway.updatePersistedPermission(sampleTreeUri, read = false, write = false)
        val revoked = manager.checkHealth()
        assertEquals(SafHealthStatus.PERMISSION_REVOKED, revoked.status)
        assertTrue(revoked.guidance.requiresReauthorization)
        assertFalse(revoked.guidance.canAutoRepairSubdirectories)
        assertTrue(revoked.guidance.title.contains("失效"))
    }

    @Test
    fun repairMissingSubdirectoriesRestoresOnlyMissingFoldersWithoutTouchingExistingFiles() {
        val store = InMemorySafTreeUriStore()
        val gateway = FakeSafTreeGateway().apply {
            registerRoot(sampleTreeUri, displayName = "NullCost")
        }
        val manager = SafStorageManager(store, gateway)
        assertTrue(manager.bindDirectory(sampleTreeUri).succeeded)

        gateway.seedExistingFile(sampleTreeUri, listOf("records"), "2026.csv", "original-csv-row")
        gateway.simulateExternalSubdirectoryRemoval(sampleTreeUri, "backups")
        gateway.simulateExternalSubdirectoryRemoval(sampleTreeUri, "imports")

        val beforeRepair = manager.checkHealth()
        assertEquals(SafHealthStatus.SUBDIRECTORIES_MISSING, beforeRepair.status)
        assertEquals(
            listOf(StorageSubdirectory.BACKUPS, StorageSubdirectory.IMPORTS),
            beforeRepair.missingSubdirectories,
        )

        val afterRepair = manager.repairMissingSubdirectories()
        assertEquals(SafHealthStatus.HEALTHY, afterRepair.status)
        assertTrue(afterRepair.missingSubdirectories.isEmpty())
        assertEquals("original-csv-row", gateway.readFileContent(sampleTreeUri, listOf("records"), "2026.csv"))

        // Repair when permission is revoked does not throw or fabricate health
        gateway.updatePersistedPermission(sampleTreeUri, read = false, write = false)
        assertEquals(SafHealthStatus.PERMISSION_REVOKED, manager.repairMissingSubdirectories().status)
    }

    @Test
    fun repairMissingSubdirectoriesSurfacesFileConflictReasonWithoutDeletingFile() {
        val store = InMemorySafTreeUriStore()
        val gateway = FakeSafTreeGateway().apply {
            registerRoot(sampleTreeUri, displayName = "NullCost")
        }
        val manager = SafStorageManager(store, gateway)
        assertTrue(manager.bindDirectory(sampleTreeUri).succeeded)

        // Externally remove records/ and charts/, then place a regular file named "records"
        gateway.simulateExternalSubdirectoryRemoval(sampleTreeUri, "records")
        gateway.simulateExternalSubdirectoryRemoval(sampleTreeUri, "charts")
        gateway.seedExistingFile(sampleTreeUri, emptyList(), "records", "user-important-file")

        val repaired = manager.repairMissingSubdirectories()
        assertEquals(SafHealthStatus.SUBDIRECTORIES_MISSING, repaired.status)
        assertEquals(listOf(StorageSubdirectory.RECORDS), repaired.missingSubdirectories)
        assertTrue(repaired.existingSubdirectories.contains(StorageSubdirectory.CHARTS))
        assertEquals("user-important-file", gateway.readFileContent(sampleTreeUri, emptyList(), "records"))
        assertTrue(repaired.guidance.title.contains("修复失败"))
        assertTrue(repaired.guidance.reason.contains("路径冲突"))
        assertTrue(repaired.guidance.reason.contains("records"))
        assertFalse(repaired.guidance.canAutoRepairSubdirectories)
    }

    @Test
    fun caseInsensitiveSubdirectoriesBindRepairAndAppendWithoutDuplicates() {
        val store = InMemorySafTreeUriStore()
        val gateway = FakeSafTreeGateway().apply {
            registerRoot(sampleTreeUri, displayName = "NullCost")
            seedExistingDirectory(sampleTreeUri, "Records")
            seedExistingDirectory(sampleTreeUri, "Charts")
            seedExistingFile(sampleTreeUri, listOf("Records"), "2025.csv", "2025-existing")
        }
        val manager = SafStorageManager(store, gateway)

        val bindResult = manager.bindDirectory(sampleTreeUri)
        assertTrue(bindResult.succeeded)
        assertEquals(SafHealthStatus.HEALTHY, bindResult.health.status)
        assertEquals(
            listOf(
                StorageSubdirectory.BACKUPS,
                StorageSubdirectory.IMPORTS,
                StorageSubdirectory.RECEIPTS,
            ),
            bindResult.createdSubdirectories,
        )
        assertEquals(
            setOf("Records", "Charts", "backups", "imports", "receipts"),
            gateway.listChildNames(sampleTreeUri),
        )
        assertEquals("2025-existing", gateway.readFileContent(sampleTreeUri, listOf("Records"), "2025.csv"))

        val appended = manager.createAppendOnlyFile(
            subdirectory = StorageSubdirectory.RECORDS,
            desiredFileName = "2025.csv",
            mimeType = "text/csv",
        )
        assertTrue(appended.succeeded)
        assertEquals("2025_1.csv", appended.document?.displayName)
        assertEquals(
            setOf("2025.csv", "2025_1.csv"),
            gateway.listChildNames(sampleTreeUri, listOf("Records")),
        )
        assertEquals(5, gateway.listChildNames(sampleTreeUri).size)
    }

    @Test
    fun healthCheckBindAndAppendMinimizeRootDirectoryListingIpcPasses() {
        val store = InMemorySafTreeUriStore()
        val gateway = FakeSafTreeGateway().apply {
            registerRoot(sampleTreeUri, displayName = "NullCost")
        }
        val manager = SafStorageManager(store, gateway)

        fun resetCounters() {
            gateway.inspectDirectChildrenCount = 0
            gateway.findDirectoryCount = 0
            gateway.ensureDirectoryPathCount = 0
        }

        // Unbound append fails fast with zero root child listing passes
        resetCounters()
        assertFalse(
            manager.createAppendOnlyFile(
                subdirectory = StorageSubdirectory.RECORDS,
                desiredFileName = "2026.csv",
                mimeType = "text/csv",
            ).succeeded,
        )
        assertEquals(0, gateway.inspectDirectChildrenCount)
        assertEquals(0, gateway.findDirectoryCount)

        assertTrue(manager.bindDirectory(sampleTreeUri).succeeded)

        // Single checkHealth() uses 1 single-pass inspectDirectChildren call and 0 findDirectory calls
        resetCounters()
        assertEquals(SafHealthStatus.HEALTHY, manager.checkHealth().status)
        assertEquals(1, gateway.inspectDirectChildrenCount)
        assertEquals(0, gateway.findDirectoryCount)

        // Idempotent re-bind uses 1 inspectDirectChildren pass and 0 ensureDirectoryPath calls
        resetCounters()
        assertTrue(manager.bindDirectory(sampleTreeUri).succeeded)
        assertEquals(1, gateway.inspectDirectChildrenCount)
        assertEquals(0, gateway.ensureDirectoryPathCount)
        assertEquals(0, gateway.findDirectoryCount)

        // createAppendOnlyFile avoids pre-write full health listing, doing only 1 post-write pass
        resetCounters()
        assertTrue(
            manager.createAppendOnlyFile(
                subdirectory = StorageSubdirectory.CHARTS,
                desiredFileName = "stats_2026_05.png",
                mimeType = "image/png",
            ).succeeded,
        )
        assertEquals(1, gateway.inspectDirectChildrenCount)
        assertEquals(0, gateway.findDirectoryCount)
    }

    @Test
    fun createAppendOnlyFileNeverClobbersExistingFilesAndSupportsNestedReceipts() {
        val store = InMemorySafTreeUriStore()
        val gateway = FakeSafTreeGateway().apply {
            registerRoot(sampleTreeUri, displayName = "NullCost")
        }
        val manager = SafStorageManager(store, gateway)
        assertTrue(manager.bindDirectory(sampleTreeUri).succeeded)

        val chart1 = manager.createAppendOnlyFile(
            subdirectory = StorageSubdirectory.CHARTS,
            desiredFileName = StorageDirectorySpec.monthlyChartFileName(2026, 5),
            mimeType = "image/png",
        )
        assertTrue(chart1.succeeded)
        val doc1 = requireNotNull(chart1.document)
        assertEquals("stats_2026_05.png", doc1.displayName)
        assertEquals("charts/stats_2026_05.png", doc1.relativePath)
        manager.openOutputStream(doc1.uriString)!!.use { it.write("png-v1".toByteArray()) }

        // Creating same chart name again appends _1 instead of overwriting v1
        val chart2 = manager.createAppendOnlyFile(
            subdirectory = StorageSubdirectory.CHARTS,
            desiredFileName = StorageDirectorySpec.monthlyChartFileName(2026, 5),
            mimeType = "image/png",
        )
        assertTrue(chart2.succeeded)
        val doc2 = requireNotNull(chart2.document)
        assertEquals("stats_2026_05_1.png", doc2.displayName)
        manager.openOutputStream(doc2.uriString)!!.use { it.write("png-v2".toByteArray()) }

        // Verify original v1 file is completely preserved alongside v2
        assertEquals("png-v1", manager.openInputStream(doc1.uriString)!!.readBytes().decodeToString())
        assertEquals("png-v2", manager.openInputStream(doc2.uriString)!!.readBytes().decodeToString())
        assertEquals(
            setOf("stats_2026_05.png", "stats_2026_05_1.png"),
            manager.listFileNames(StorageSubdirectory.CHARTS),
        )

        // Nested receipts/2026/05/ path
        val receipt = manager.createAppendOnlyFile(
            subdirectory = StorageSubdirectory.RECEIPTS,
            nestedSegments = StorageDirectorySpec.receiptNestedSegments(2026, 5),
            desiredFileName = "wechat_pay.png",
            mimeType = "image/png",
        )
        assertTrue(receipt.succeeded)
        assertEquals("receipts/2026/05/wechat_pay.png", receipt.document?.relativePath)
        assertEquals(
            setOf("wechat_pay.png"),
            manager.listFileNames(StorageSubdirectory.RECEIPTS, listOf("2026", "05")),
        )

        // Reject unsafe traversal nested segment
        val traversal = manager.createAppendOnlyFile(
            subdirectory = StorageSubdirectory.RECEIPTS,
            nestedSegments = listOf("..", "2026"),
            desiredFileName = "evil.png",
            mimeType = "image/png",
        )
        assertFalse(traversal.succeeded)
        assertNull(traversal.document)
    }

    @Test
    fun createAppendOnlyFileRespectsHealthGuardsAndAutoEnsuresMissingTargetSubdir() {
        val store = InMemorySafTreeUriStore()
        val gateway = FakeSafTreeGateway()
        val manager = SafStorageManager(store, gateway)

        // Fails cleanly when NOT_BOUND
        val notBoundAttempt = manager.createAppendOnlyFile(
            subdirectory = StorageSubdirectory.BACKUPS,
            desiredFileName = "nullcost_backup_20260501_120000.zip",
            mimeType = "application/zip",
        )
        assertFalse(notBoundAttempt.succeeded)
        assertEquals(SafHealthStatus.NOT_BOUND, notBoundAttempt.health.status)
        assertNull(notBoundAttempt.document)

        // Bind and then simulate external removal of backups/ while root remains writable
        gateway.registerRoot(sampleTreeUri, displayName = "NullCost")
        assertTrue(manager.bindDirectory(sampleTreeUri).succeeded)
        gateway.simulateExternalSubdirectoryRemoval(sampleTreeUri, "backups")
        assertEquals(SafHealthStatus.SUBDIRECTORIES_MISSING, manager.checkHealth().status)

        // Appending into backups/ ensures the missing directory and writes the file safely
        val recoveredAttempt = manager.createAppendOnlyFile(
            subdirectory = StorageSubdirectory.BACKUPS,
            desiredFileName = "nullcost_backup_20260501_120000.zip",
            mimeType = "application/zip",
        )
        assertTrue(recoveredAttempt.succeeded)
        assertEquals(SafHealthStatus.HEALTHY, recoveredAttempt.health.status)
        assertEquals(
            "backups/nullcost_backup_20260501_120000.zip",
            recoveredAttempt.document?.relativePath,
        )

        // Fails cleanly on READ_ONLY_PERMISSION and PERMISSION_REVOKED
        gateway.updatePersistedPermission(sampleTreeUri, read = true, write = false)
        val readOnlyAttempt = manager.createAppendOnlyFile(
            subdirectory = StorageSubdirectory.RECORDS,
            desiredFileName = "2026.csv",
            mimeType = "text/csv",
        )
        assertFalse(readOnlyAttempt.succeeded)
        assertEquals(SafHealthStatus.READ_ONLY_PERMISSION, readOnlyAttempt.health.status)

        gateway.updatePersistedPermission(sampleTreeUri, read = false, write = false)
        val revokedAttempt = manager.createAppendOnlyFile(
            subdirectory = StorageSubdirectory.RECORDS,
            desiredFileName = "2026.csv",
            mimeType = "text/csv",
        )
        assertFalse(revokedAttempt.succeeded)
        assertEquals(SafHealthStatus.PERMISSION_REVOKED, revokedAttempt.health.status)
    }

    @Test
    fun clearLocalBindingDoesNotDeleteAnySafFiles() {
        val store = InMemorySafTreeUriStore()
        val gateway = FakeSafTreeGateway().apply {
            registerRoot(sampleTreeUri, displayName = "NullCost")
        }
        val manager = SafStorageManager(store, gateway)
        assertTrue(manager.bindDirectory(sampleTreeUri).succeeded)
        gateway.seedExistingFile(sampleTreeUri, listOf("records"), "2026.csv", "keep-forever")

        manager.clearLocalBinding()
        assertNull(manager.currentBinding())
        assertEquals(SafHealthStatus.NOT_BOUND, manager.checkHealth().status)
        assertNotNull(gateway.readFileContent(sampleTreeUri, listOf("records"), "2026.csv"))
        assertEquals("keep-forever", gateway.readFileContent(sampleTreeUri, listOf("records"), "2026.csv"))
    }
}

private class InMemorySafTreeUriStore : SafTreeUriStore {
    private var binding: SafDirectoryBinding? = null

    override fun readBinding(): SafDirectoryBinding? = binding

    override fun saveBinding(binding: SafDirectoryBinding) {
        this.binding = binding
    }

    override fun clearBinding() {
        binding = null
    }
}

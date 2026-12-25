package com.nullcost.core.storage

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.model.Category
import com.nullcost.core.model.CategoryType
import java.io.ByteArrayInputStream
import java.io.File
import java.time.LocalDateTime
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MigrationBackupExporterTest {
    @get:Rule
    val tempFolder: TemporaryFolder = TemporaryFolder()

    private val sampleTreeUri = "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FNullCost"

    @Test
    fun exportBackupWritesAppendOnlyTimestampedZipsWithCollisionSuffixesAndPreservesExisting() {
        val gateway = FakeSafTreeGateway().apply {
            registerRoot(sampleTreeUri, displayName = "NullCost")
        }
        val manager = SafStorageManager(TestInMemorySafTreeUriStore(), gateway)
        assertTrue(manager.bindDirectory(sampleTreeUri).succeeded)
        val exporter = MigrationBackupExporter(manager)

        val ts = LocalDateTime.of(2026, 12, 25, 16, 30, 45)
        val firstSnapshot = MigrationBackupSnapshot(
            exportedAtEpochMillis = 1_766_651_445_000L,
            categories = listOf(
                Category(id = 1L, name = "餐饮", type = CategoryType.EXPENSE, iconKey = "food", colorArgb = 0xFF112233L),
            ),
        )
        val first = exporter.exportBackup(firstSnapshot, ts)
        assertTrue(first.succeeded)
        assertEquals("nullcost_backup_20261225_163045.zip", first.actualFileName)
        assertEquals("backups/nullcost_backup_20261225_163045.zip", first.relativePath)

        val firstPersisted = requireNotNull(
            gateway.readFileBytes(sampleTreeUri, listOf("backups"), "nullcost_backup_20261225_163045.zip"),
        )

        val secondSnapshot = firstSnapshot.copy(
            exportedAtEpochMillis = 1_766_651_446_000L,
            categories = firstSnapshot.categories + Category(
                id = 2L,
                name = "交通",
                type = CategoryType.EXPENSE,
                iconKey = "bus",
                colorArgb = 0xFF334455L,
            ),
        )
        val second = exporter.exportBackup(secondSnapshot, ts)
        assertTrue(second.succeeded)
        assertEquals("nullcost_backup_20261225_163045_1.zip", second.actualFileName)

        // First backup file is 100% untouched byte-for-byte
        val firstAfterSecond = requireNotNull(
            gateway.readFileBytes(sampleTreeUri, listOf("backups"), "nullcost_backup_20261225_163045.zip"),
        )
        assertArrayEquals(firstPersisted, firstAfterSecond)

        // Pre-restore safety snapshot uses dedicated _pre_restore naming
        val safety = exporter.writePreRestoreSafetySnapshot(secondSnapshot, ts)
        assertTrue(safety.succeeded)
        assertEquals("nullcost_backup_20261225_163045_pre_restore.zip", safety.actualFileName)

        // Verify listBackupFileNames returns descending order and ignores non-zip files
        gateway.seedExistingFile(sampleTreeUri, listOf("backups"), "README.txt", "keep")
        assertEquals(
            listOf(
                "nullcost_backup_20261225_163045_pre_restore.zip",
                "nullcost_backup_20261225_163045_1.zip",
                "nullcost_backup_20261225_163045.zip",
            ),
            exporter.listBackupFileNames(),
        )

        // Read and verify directly via SAF URI
        val readBack = exporter.readAndVerifyBackupFromUri(requireNotNull(second.document).uriString)
        assertTrue(readBack is MigrationBackupReadResult.Valid)
        assertEquals(secondSnapshot.canonicalized(), (readBack as MigrationBackupReadResult.Valid).snapshot)
    }

    @Test
    fun exportBackupFailsGracefullyWhenSafUnboundOrReadOnlyWhilePreservingEncodedBytes() {
        val gateway = FakeSafTreeGateway()
        val manager = SafStorageManager(TestInMemorySafTreeUriStore(), gateway)
        val exporter = MigrationBackupExporter(manager)
        val snapshot = MigrationBackupSnapshot(exportedAtEpochMillis = 1_766_651_445_000L)
        val ts = LocalDateTime.of(2026, 12, 25, 16, 30, 45)

        val unbound = exporter.exportBackup(snapshot, ts)
        assertFalse(unbound.succeeded)
        assertEquals(SafHealthStatus.NOT_BOUND, unbound.health.status)
        assertNotNull(unbound.zipBytes)
        assertNotNull(unbound.manifest)
        assertTrue(exporter.readAndVerifyBackup(requireNotNull(unbound.zipBytes)) is MigrationBackupReadResult.Valid)

        // Bind root then revoke write permission
        gateway.registerRoot(sampleTreeUri, displayName = "NullCost")
        assertTrue(manager.bindDirectory(sampleTreeUri).succeeded)
        gateway.updatePersistedPermission(sampleTreeUri, read = true, write = false)

        val readOnly = exporter.exportBackup(snapshot, ts)
        assertFalse(readOnly.succeeded)
        assertEquals(SafHealthStatus.READ_ONLY_PERMISSION, readOnly.health.status)

        // Out-of-range timestamp in writePreRestoreSafetySnapshot returns structured failure instead of throwing
        val outOfRangeSafety = exporter.writePreRestoreSafetySnapshot(
            snapshot = snapshot,
            timestamp = LocalDateTime.of(1969, 12, 31, 23, 59, 59),
        )
        assertFalse(outOfRangeSafety.succeeded)
        assertTrue(outOfRangeSafety.errorMessage.orEmpty().contains("时间戳"))

        // Stream reader enforces maxZipBytes cap
        val tinyCodec = MigrationBackupCodec(MigrationBackupSecurityLimits(maxZipBytes = 32))
        val tinyExporter = MigrationBackupExporter(manager, tinyCodec)
        val oversized = tinyExporter.readAndVerifyBackupFromStream(
            ByteArrayInputStream(ByteArray(64) { 1 }),
        ) as MigrationBackupReadResult.Invalid
        assertEquals(MigrationBackupErrorCode.SECURITY_LIMIT_EXCEEDED, oversized.errorCode)
    }

    @Test
    fun androidSafTreeGatewayEndToEndWritesAndVerifiesBackupZip() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val rootDir = tempFolder.newFolder("NullCostBackupE2E")
        val treeUri = Uri.parse(sampleTreeUri)
        val gateway = TestFileUriAndroidSafGateway(
            rootDir = rootDir,
            delegate = AndroidSafTreeGateway(
                context = context,
                documentFileResolver = { _, uri ->
                    if (uri == treeUri) DocumentFile.fromFile(rootDir) else null
                },
            ),
        )
        val manager = SafStorageManager(
            SharedPreferencesSafTreeUriStore(context, "test_backup_exporter_e2e"),
            gateway,
        )
        assertTrue(manager.bindDirectory(treeUri.toString()).succeeded)
        val exporter = MigrationBackupExporter(manager)

        val snapshot = MigrationBackupSnapshot(
            exportedAtEpochMillis = 1_766_651_445_000L,
            categories = listOf(
                Category(id = 5L, name = "购物", type = CategoryType.EXPENSE, iconKey = "bag", colorArgb = 0xFF998877L),
            ),
        )
        val writeResult = exporter.exportBackup(snapshot, LocalDateTime.of(2026, 5, 1, 9, 0, 0))
        assertTrue(writeResult.succeeded)

        val diskFile = File(rootDir, "backups/nullcost_backup_20260501_090000.zip")
        assertTrue(diskFile.exists())
        val verified = exporter.readAndVerifyBackup(diskFile.readBytes()) as MigrationBackupReadResult.Valid
        assertEquals(snapshot.canonicalized(), verified.snapshot)
    }
}

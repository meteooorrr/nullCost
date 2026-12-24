package com.nullcost.core.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SafAndroidComponentsTest {
    @get:Rule
    val tempFolder: TemporaryFolder = TemporaryFolder()

    @Test
    fun sharedPreferencesSafTreeUriStorePersistsRebindsAndClearsMetadata() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsName = "test_saf_store_prefs"
        val store = SharedPreferencesSafTreeUriStore(context, prefsName)

        assertNull(store.readBinding())

        val initialBinding = SafDirectoryBinding(
            treeUriString = "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FNullCost",
            displayName = "NullCost",
            boundAtEpochMillis = 1_710_000_000_000L,
        )
        store.saveBinding(initialBinding)

        val reloadedStore = SharedPreferencesSafTreeUriStore(context, prefsName)
        assertEquals(initialBinding, reloadedStore.readBinding())

        // Re-bind with blank displayName normalized to null
        val updatedBinding = SafDirectoryBinding(
            treeUriString = "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FNullCost2",
            displayName = "   ",
            boundAtEpochMillis = 1_720_000_000_000L,
        )
        reloadedStore.saveBinding(updatedBinding)
        val reloadedUpdated = store.readBinding()
        assertNotNull(reloadedUpdated)
        assertEquals(updatedBinding.treeUriString, reloadedUpdated?.treeUriString)
        assertNull(reloadedUpdated?.displayName)
        assertEquals(1_720_000_000_000L, reloadedUpdated?.boundAtEpochMillis)

        reloadedStore.clearBinding()
        assertNull(store.readBinding())
    }

    @Test
    fun openDocumentTreeIntentIncludesPersistableReadWriteFlagsAndOptionalInitialUri() {
        val withoutInitial = AndroidSafTreeGateway.buildOpenDocumentTreeIntent()
        assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE, withoutInitial.action)
        val expectedFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
            Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
            Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
        assertEquals(expectedFlags, withoutInitial.flags and expectedFlags)
        assertFalse(withoutInitial.hasExtra(DocumentsContract.EXTRA_INITIAL_URI))

        val recommendedUri = AndroidSafTreeGateway.buildRecommendedInitialTreeUri()
        assertEquals(AndroidSafTreeGateway.EXTERNAL_STORAGE_AUTHORITY, recommendedUri.authority)
        assertTrue(recommendedUri.toString().contains("Documents%2FNullCost"))

        val withInitial = AndroidSafTreeGateway.buildOpenDocumentTreeIntent(recommendedUri)
        assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE, withInitial.action)
        assertEquals(expectedFlags, withInitial.flags and expectedFlags)
        @Suppress("DEPRECATION")
        val extraUri = withInitial.getParcelableExtra<Uri>(DocumentsContract.EXTRA_INITIAL_URI)
        assertEquals(recommendedUri, extraUri)
    }

    @Test
    fun resolveDocumentCreationArgsAvoidsDuplicateExtensionsAcrossApiLevels() {
        // Matching MIME/extension preserves exact MIME and filename
        val pngArgs = AndroidSafTreeGateway.resolveDocumentCreationArgs(
            uniqueFileName = "stats_2026_05.png",
            requestedMimeType = "image/png",
            extensionForMime = { if (it == "image/png") "png" else null },
            mimeForExtension = { if (it == "png") "image/png" else null },
        )
        assertEquals("image/png", pngArgs.mimeType)
        assertEquals("stats_2026_05.png", pngArgs.displayName)

        // API 26-28 pitfall: "text/csv" vs "text/comma-separated-values" would create ".csv.csv"
        val csvArgs = AndroidSafTreeGateway.resolveDocumentCreationArgs(
            uniqueFileName = "2026.csv",
            requestedMimeType = "text/csv",
            extensionForMime = { if (it == "text/csv") "csv" else null },
            mimeForExtension = { if (it == "csv") "text/comma-separated-values" else null },
        )
        assertEquals(AndroidSafTreeGateway.MIME_OCTET_STREAM, csvArgs.mimeType)
        assertEquals("2026.csv", csvArgs.displayName)

        // Mismatched MIME/extension falls back to octet-stream instead of producing ".png.jpg"
        val mismatchedArgs = AndroidSafTreeGateway.resolveDocumentCreationArgs(
            uniqueFileName = "receipt.png",
            requestedMimeType = "image/jpeg",
            extensionForMime = { if (it == "image/jpeg") "jpg" else null },
            mimeForExtension = { if (it == "png") "image/png" else null },
        )
        assertEquals(AndroidSafTreeGateway.MIME_OCTET_STREAM, mismatchedArgs.mimeType)
        assertEquals("receipt.png", mismatchedArgs.displayName)

        // Unknown MIME passes through cleanly without appending extra suffix
        val unknownMimeArgs = AndroidSafTreeGateway.resolveDocumentCreationArgs(
            uniqueFileName = "archive.ncbak",
            requestedMimeType = "application/x-nullcost-backup",
            extensionForMime = { null },
            mimeForExtension = { null },
        )
        assertEquals("application/x-nullcost-backup", unknownMimeArgs.mimeType)
        assertEquals("archive.ncbak", unknownMimeArgs.displayName)
    }

    @Test
    fun androidSafTreeGatewayCreatesCanonicalSubdirsAndAppendOnlyFilesUsingDocumentFile() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val rootDir = tempFolder.newFolder("NullCost")
        val treeUri = Uri.parse(
            "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FNullCost",
        )
        val gateway = AndroidSafTreeGateway(
            context = context,
            documentFileResolver = { _, uri ->
                if (uri == treeUri) DocumentFile.fromFile(rootDir) else null
            },
        )
        val store = SharedPreferencesSafTreeUriStore(context, "test_android_gateway_e2e")
        val manager = SafStorageManager(store, gateway)

        val bindResult = manager.bindDirectory(treeUri.toString())
        assertTrue(bindResult.succeeded)
        assertEquals(SafHealthStatus.HEALTHY, bindResult.health.status)
        StorageDirectorySpec.REQUIRED_SUBDIRECTORIES.forEach { dirName ->
            val child = File(rootDir, dirName)
            assertTrue("Expected subdir $dirName to exist", child.exists() && child.isDirectory)
        }

        // Seed an existing CSV file and verify append-only creation produces _1 without clobbering
        val recordsDir = File(rootDir, StorageDirectorySpec.RECORDS_DIR)
        File(recordsDir, "2026.csv").writeText("existing-2026-csv")

        val appendResult = manager.createAppendOnlyFile(
            subdirectory = StorageSubdirectory.RECORDS,
            desiredFileName = StorageDirectorySpec.yearlyCsvFileName(2026),
            mimeType = "text/csv",
        )
        assertTrue(appendResult.succeeded)
        val doc = requireNotNull(appendResult.document)
        assertEquals("2026_1.csv", doc.displayName)
        assertEquals("records/2026_1.csv", doc.relativePath)
        assertEquals("existing-2026-csv", File(recordsDir, "2026.csv").readText())

        // Nested receipts/2026/05/ directory creation via DocumentFile
        val receiptResult = manager.createAppendOnlyFile(
            subdirectory = StorageSubdirectory.RECEIPTS,
            nestedSegments = StorageDirectorySpec.receiptNestedSegments(2026, 5),
            desiredFileName = "alipay_shot.png",
            mimeType = "image/png",
        )
        assertTrue(receiptResult.succeeded)
        assertEquals("receipts/2026/05/alipay_shot.png", receiptResult.document?.relativePath)
        assertTrue(File(rootDir, "receipts/2026/05/alipay_shot.png").exists())
    }

    @Test
    fun androidSafTreeGatewayHandlesCaseInsensitiveExistingSubdirectoriesWithoutDuplicates() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val rootDir = tempFolder.newFolder("NullCostCaseInsensitive")
        val capitalizedRecords = File(rootDir, "Records").apply { mkdirs() }
        val capitalizedCharts = File(rootDir, "Charts").apply { mkdirs() }
        File(capitalizedRecords, "2025.csv").writeText("historical-2025")

        val treeUri = Uri.parse(
            "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FNullCostCase",
        )
        val gateway = AndroidSafTreeGateway(
            context = context,
            documentFileResolver = { _, uri ->
                if (uri == treeUri) DocumentFile.fromFile(rootDir) else null
            },
        )
        val store = SharedPreferencesSafTreeUriStore(context, "test_android_gateway_case")
        val manager = SafStorageManager(store, gateway)

        val bindResult = manager.bindDirectory(treeUri.toString())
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

        // Exactly 5 directories exist; no duplicate "records" or "records (1)" created
        val rootChildren = rootDir.listFiles().orEmpty().map { it.name }.toSet()
        assertEquals(5, rootChildren.size)
        assertTrue(rootChildren.contains("Records"))
        assertTrue(rootChildren.contains("Charts"))
        assertTrue(capitalizedCharts.exists())

        // Health check recognizes capitalized subdirectories cleanly
        assertEquals(SafHealthStatus.HEALTHY, manager.checkHealth().status)

        // Append-only write into RECORDS resolves existing "Records/" without clobbering 2025.csv
        val appendResult = manager.createAppendOnlyFile(
            subdirectory = StorageSubdirectory.RECORDS,
            desiredFileName = StorageDirectorySpec.yearlyCsvFileName(2025),
            mimeType = "text/csv",
        )
        assertTrue(appendResult.succeeded)
        assertEquals("2025_1.csv", appendResult.document?.displayName)
        assertEquals("historical-2025", File(capitalizedRecords, "2025.csv").readText())
        assertTrue(File(capitalizedRecords, "2025_1.csv").exists())

        // findDirectory also resolves case-insensitively
        val foundRecords = gateway.findDirectory(treeUri.toString(), listOf("records"))
        assertNotNull(foundRecords)
        assertEquals("Records", foundRecords?.displayName)
    }
}

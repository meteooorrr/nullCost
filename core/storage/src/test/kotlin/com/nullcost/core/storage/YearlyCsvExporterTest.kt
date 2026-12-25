package com.nullcost.core.storage

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.model.Account
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.Category
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.Money
import com.nullcost.core.model.Transaction
import com.nullcost.core.model.TransactionType
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertArrayEquals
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
class YearlyCsvExporterTest {
    @get:Rule
    val tempFolder: TemporaryFolder = TemporaryFolder()

    private val sampleTreeUri = "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FNullCost"
    private val shanghaiZone: ZoneId = ZoneId.of("Asia/Shanghai")

    @Test
    fun exportTransactionsSplitsMultiYearHistoryIntoIndependentUtf8BomCsvFiles() {
        val gateway = FakeSafTreeGateway().apply {
            registerRoot(sampleTreeUri, displayName = "NullCost")
        }
        val manager = SafStorageManager(TestInMemorySafTreeUriStore(), gateway)
        assertTrue(manager.bindDirectory(sampleTreeUri).succeeded)

        val exporter = YearlyCsvExporter(manager)
        val references = CsvReferenceNames.fromModels(
            categories = listOf(
                Category(id = 1L, name = "餐饮", type = CategoryType.EXPENSE, iconKey = "food", colorArgb = 0L),
                Category(id = 2L, name = "工资", type = CategoryType.INCOME, iconKey = "salary", colorArgb = 0L),
            ),
            accounts = listOf(
                Account(id = 10L, name = "微信零钱", type = AccountType.WECHAT),
                Account(id = 11L, name = "招行借记卡", type = AccountType.BANK_CARD),
            ),
        )
        val transactions = sampleMultiYearTransactions()

        val result = exporter.exportTransactions(
            transactions = transactions,
            references = references,
            options = YearlyCsvExportOptions(zoneId = shanghaiZone),
        )

        assertTrue(result.succeeded)
        assertNull(result.errorMessage)
        assertEquals(SafHealthStatus.HEALTHY, result.health.status)
        assertEquals(5, result.totalRecordCount)
        assertEquals(1, result.skippedDeletedCount)
        assertEquals(listOf(2022, 2024, 2025, 2026), result.exportedYears)
        assertEquals(
            listOf("2022.csv", "2024.csv", "2025.csv", "2026.csv"),
            result.files.map { it.actualFileName },
        )
        assertEquals(listOf(1, 1, 2, 1), result.files.map { it.recordCount })
        assertTrue(result.files.all { it.succeeded && it.bytesWritten > 3L })

        // Verify raw BOM bytes and parsed contents for 2025.csv
        val bytes2025 = requireNotNull(gateway.readFileBytes(sampleTreeUri, listOf("records"), "2025.csv"))
        assertTrue(YearlyCsvFormatter.hasUtf8Bom(bytes2025))
        val parsed2025 = YearlyCsvFormatter.parseCsvBytes(bytes2025)
        assertEquals(3, parsed2025.size)
        assertEquals("2025-01-10", parsed2025[1][0])
        assertEquals("收入", parsed2025[1][2])
        assertEquals("12000.00", parsed2025[1][3])
        assertEquals("2025-12-31", parsed2025[2][0])
        assertEquals("19.90", parsed2025[2][3])

        // 2023.csv was NOT created because the only 2023 transaction was soft-deleted
        assertNull(gateway.readFileBytes(sampleTreeUri, listOf("records"), "2023.csv"))
    }

    @Test
    fun repeatedYearlyExportUsesAppendOnlyCollisionSuffixAndPreservesOldFile() {
        val gateway = FakeSafTreeGateway().apply {
            registerRoot(sampleTreeUri, displayName = "NullCost")
        }
        val manager = SafStorageManager(TestInMemorySafTreeUriStore(), gateway)
        assertTrue(manager.bindDirectory(sampleTreeUri).succeeded)
        val exporter = YearlyCsvExporter(manager)

        val firstBatch = listOf(
            tx(id = 1L, date = LocalDate.of(2025, 4, 1), amount = Money.ofYuan(10L), note = "第一次导出"),
        )
        val firstResult = exporter.exportTransactions(
            transactions = firstBatch,
            options = YearlyCsvExportOptions(zoneId = shanghaiZone),
        )
        assertTrue(firstResult.succeeded)
        assertEquals("2025.csv", firstResult.files.single().actualFileName)
        val originalBytes = requireNotNull(gateway.readFileBytes(sampleTreeUri, listOf("records"), "2025.csv"))

        val secondBatch = listOf(
            tx(id = 1L, date = LocalDate.of(2025, 4, 1), amount = Money.ofYuan(10L), note = "第一次导出"),
            tx(id = 2L, date = LocalDate.of(2025, 4, 2), amount = Money.ofYuan(25L), note = "第二次新增"),
        )
        val secondResult = exporter.exportTransactions(
            transactions = secondBatch,
            options = YearlyCsvExportOptions(zoneId = shanghaiZone),
        )
        assertTrue(secondResult.succeeded)
        val secondFile = secondResult.files.single()
        assertEquals("2025_1.csv", secondFile.actualFileName)
        assertEquals("records/2025_1.csv", secondFile.relativePath)
        assertEquals(2, secondFile.recordCount)

        // Original 2025.csv is 100% untouched byte-for-byte
        val persistedOriginal = requireNotNull(gateway.readFileBytes(sampleTreeUri, listOf("records"), "2025.csv"))
        assertArrayEquals(originalBytes, persistedOriginal)

        val persistedSecond = requireNotNull(gateway.readFileBytes(sampleTreeUri, listOf("records"), "2025_1.csv"))
        assertEquals(3, YearlyCsvFormatter.parseCsvBytes(persistedSecond).size)
    }

    @Test
    fun exportHandlesEmptyInputUnhealthySafInvalidYearsAndWriteStreamErrorsGracefully() {
        val gateway = FakeSafTreeGateway()
        val manager = SafStorageManager(TestInMemorySafTreeUriStore(), gateway)
        val exporter = YearlyCsvExporter(manager)

        // 1. Unbound SAF directory
        val notBound = exporter.exportTransactions(
            listOf(tx(id = 1L, date = LocalDate.of(2026, 1, 1), amount = Money.ofYuan(5L))),
        )
        assertFalse(notBound.succeeded)
        assertEquals(SafHealthStatus.NOT_BOUND, notBound.health.status)
        assertNotNull(notBound.errorMessage)
        assertTrue(notBound.files.isEmpty())

        // Bind healthy root
        gateway.registerRoot(sampleTreeUri, displayName = "NullCost")
        assertTrue(manager.bindDirectory(sampleTreeUri).succeeded)

        // 2. Empty record list succeeds with zero files created
        val emptyResult = exporter.exportTransactions(emptyList())
        assertTrue(emptyResult.succeeded)
        assertTrue(emptyResult.files.isEmpty())
        assertEquals(0, emptyResult.totalRecordCount)
        assertTrue(manager.listFileNames(StorageSubdirectory.RECORDS).isEmpty())

        // 3. Invalid year outside 1970..2100 returns structured failure with zero partial writes
        val invalidYearResult = exporter.exportTransactions(
            listOf(
                tx(id = 1L, date = LocalDate.of(2026, 1, 1), amount = Money.ofYuan(5L)),
                tx(id = 2L, date = LocalDate.of(1969, 12, 31), amount = Money.ofYuan(5L)),
            ),
        )
        assertFalse(invalidYearResult.succeeded)
        assertTrue(invalidYearResult.errorMessage.orEmpty().contains("1969"))
        assertTrue(manager.listFileNames(StorageSubdirectory.RECORDS).isEmpty())

        // 4. Invalid targetYears returns structured failure
        val invalidTargetYear = exporter.exportTransactions(
            transactions = listOf(tx(id = 1L, date = LocalDate.of(2026, 1, 1), amount = Money.ofYuan(5L))),
            options = YearlyCsvExportOptions(targetYears = setOf(2101)),
        )
        assertFalse(invalidTargetYear.succeeded)
        assertTrue(invalidTargetYear.errorMessage.orEmpty().contains("2101"))

        // 5. Read-only permission fails gracefully
        gateway.updatePersistedPermission(sampleTreeUri, read = true, write = false)
        val readOnly = exporter.exportTransactions(
            listOf(tx(id = 1L, date = LocalDate.of(2026, 1, 1), amount = Money.ofYuan(5L))),
        )
        assertFalse(readOnly.succeeded)
        assertEquals(SafHealthStatus.READ_ONLY_PERMISSION, readOnly.health.status)

        // Restore write permission; test null OutputStream
        gateway.updatePersistedPermission(sampleTreeUri, read = true, write = true)
        gateway.failOpenOutputStream = true
        val nullStream = exporter.exportTransactions(
            listOf(tx(id = 1L, date = LocalDate.of(2026, 1, 1), amount = Money.ofYuan(5L))),
        )
        assertFalse(nullStream.succeeded)
        assertTrue(nullStream.errorMessage.orEmpty().contains("写入流"))
        assertEquals(0, nullStream.totalRecordCount)

        // Test IOException during stream write
        gateway.failOpenOutputStream = false
        gateway.failWriteIoExceptionMessage = "磁盘空间不足"
        val ioFailure = exporter.exportTransactions(
            listOf(tx(id = 2L, date = LocalDate.of(2026, 1, 2), amount = Money.ofYuan(5L))),
        )
        assertFalse(ioFailure.succeeded)
        assertTrue(ioFailure.errorMessage.orEmpty().contains("磁盘空间不足"))
    }

    @Test
    fun androidSafTreeGatewayEndToEndWritesValidBomCsvAndAvoidsDuplicateExtensions() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val rootDir = tempFolder.newFolder("NullCostCsvE2E")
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
            SharedPreferencesSafTreeUriStore(context, "test_yearly_csv_e2e"),
            gateway,
        )
        assertTrue(manager.bindDirectory(treeUri.toString()).succeeded)

        val exporter = YearlyCsvExporter(manager)
        val first = exporter.exportTransactions(
            transactions = listOf(
                tx(id = 10L, date = LocalDate.of(2024, 2, 29), amount = Money.ofCents(6666L), note = "闰年测试"),
                tx(id = 11L, date = LocalDate.of(2026, 5, 1), amount = Money.ofCents(1234L), note = "今年测试"),
            ),
            options = YearlyCsvExportOptions(zoneId = shanghaiZone),
        )
        assertTrue(first.succeeded)

        val file2024 = File(rootDir, "records/2024.csv")
        val file2026 = File(rootDir, "records/2026.csv")
        assertTrue(file2024.exists())
        assertTrue(file2026.exists())
        assertTrue(YearlyCsvFormatter.hasUtf8Bom(file2024.readBytes()))
        assertEquals("闰年测试", YearlyCsvFormatter.parseCsvBytes(file2024.readBytes())[1][9])

        // Re-export 2024 appends 2024_1.csv without clobbering 2024.csv
        val second = exporter.exportTransactions(
            transactions = listOf(
                tx(id = 12L, date = LocalDate.of(2024, 3, 1), amount = Money.ofCents(8888L), note = "第二次导出"),
            ),
            options = YearlyCsvExportOptions(zoneId = shanghaiZone),
        )
        assertTrue(second.succeeded)
        assertEquals("2024_1.csv", second.files.single().actualFileName)
        assertTrue(File(rootDir, "records/2024_1.csv").exists())
        assertEquals("闰年测试", YearlyCsvFormatter.parseCsvBytes(file2024.readBytes())[1][9])
    }

    @Test
    fun exportAutoEnsuresMissingRecordsSubdirectoryAndSupportsIncludeDeletedOption() {
        val gateway = FakeSafTreeGateway().apply {
            registerRoot(sampleTreeUri, displayName = "NullCost")
        }
        val manager = SafStorageManager(TestInMemorySafTreeUriStore(), gateway)
        assertTrue(manager.bindDirectory(sampleTreeUri).succeeded)
        gateway.simulateExternalSubdirectoryRemoval(sampleTreeUri, "records")
        assertEquals(SafHealthStatus.SUBDIRECTORIES_MISSING, manager.checkHealth().status)

        val exporter = YearlyCsvExporter(manager)
        val result = exporter.exportTransactions(
            transactions = sampleMultiYearTransactions(),
            options = YearlyCsvExportOptions(includeDeleted = true, zoneId = shanghaiZone),
        )
        assertTrue(result.succeeded)
        assertEquals(SafHealthStatus.HEALTHY, result.health.status)
        assertEquals(0, result.skippedDeletedCount)
        assertEquals(6, result.totalRecordCount)
        assertEquals(listOf(2022, 2023, 2024, 2025, 2026), result.exportedYears)
        assertNotNull(gateway.readFileBytes(sampleTreeUri, listOf("records"), "2023.csv"))
    }

    private fun sampleMultiYearTransactions(): List<Transaction> = listOf(
        tx(
            id = 1L,
            date = LocalDate.of(2022, 3, 15),
            amount = Money.ofCents(2550L),
            categoryId = 1L,
            accountId = 10L,
        ),
        tx(
            id = 2L,
            date = LocalDate.of(2024, 7, 1),
            amount = Money.ofCents(8800L),
            categoryId = 1L,
            accountId = 10L,
        ),
        tx(
            id = 3L,
            date = LocalDate.of(2025, 1, 10),
            type = TransactionType.INCOME,
            amount = Money.ofYuan(12000L),
            categoryId = 2L,
            accountId = 11L,
        ),
        tx(
            id = 4L,
            date = LocalDate.of(2025, 12, 31),
            amount = Money.ofCents(1990L),
            categoryId = 1L,
            accountId = 10L,
        ),
        tx(
            id = 5L,
            date = LocalDate.of(2026, 5, 1),
            amount = Money.ofCents(4500L),
            categoryId = 1L,
            accountId = 10L,
        ),
        // Soft-deleted record in 2023 must be skipped by default
        tx(
            id = 6L,
            date = LocalDate.of(2023, 6, 6),
            amount = Money.ofCents(999L),
            deletedAtEpochMillis = 1_700_000_000_000L,
        ),
    )

    private fun tx(
        id: Long,
        date: LocalDate,
        type: TransactionType = TransactionType.EXPENSE,
        amount: Money = Money.ofYuan(10L),
        categoryId: Long? = null,
        accountId: Long? = null,
        note: String = "",
        deletedAtEpochMillis: Long? = null,
    ): Transaction = Transaction(
        id = id,
        type = type,
        amount = amount,
        occurredAtEpochMillis = LocalDateTime.of(date.year, date.monthValue, date.dayOfMonth, 12, 0, 0)
            .atZone(shanghaiZone)
            .toInstant()
            .toEpochMilli(),
        localDateEpochDay = date.toEpochDay(),
        categoryId = categoryId,
        accountId = accountId,
        note = note,
        deletedAtEpochMillis = deletedAtEpochMillis,
    )
}

internal class TestInMemorySafTreeUriStore : SafTreeUriStore {
    private var binding: SafDirectoryBinding? = null

    override fun readBinding(): SafDirectoryBinding? = binding

    override fun saveBinding(binding: SafDirectoryBinding) {
        this.binding = binding
    }

    override fun clearBinding() {
        binding = null
    }
}

/**
 * Robolectric's ShadowContentResolver does not open streams for `file://` URIs produced by
 * `DocumentFile.fromFile`. This test-only delegate routes `file://` URIs directly to disk while
 * exercising the real [AndroidSafTreeGateway] for directory/permission/createFile behavior.
 */
internal class TestFileUriAndroidSafGateway(
    private val rootDir: File,
    private val delegate: AndroidSafTreeGateway,
) : SafTreeGateway by delegate {
    private val filesByUri: MutableMap<String, File> = LinkedHashMap()

    override fun createAppendOnlyFile(
        treeUriString: String,
        directorySegments: List<String>,
        desiredFileName: String,
        mimeType: String,
    ): SafDocumentHandle? {
        val handle = delegate.createAppendOnlyFile(
            treeUriString = treeUriString,
            directorySegments = directorySegments,
            desiredFileName = desiredFileName,
            mimeType = mimeType,
        ) ?: return null
        filesByUri[handle.uriString] = File(rootDir, handle.relativePath)
        return handle
    }

    override fun openInputStream(documentUriString: String): InputStream? =
        filesByUri[documentUriString]?.let(::FileInputStream)
            ?: delegate.openInputStream(documentUriString)

    override fun openOutputStream(documentUriString: String): OutputStream? =
        filesByUri[documentUriString]?.let(::FileOutputStream)
            ?: delegate.openOutputStream(documentUriString)
}

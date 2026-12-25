package com.nullcost.feature.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.database.dao.FullDatabaseEntities
import com.nullcost.core.database.entity.AccountEntity
import com.nullcost.core.database.entity.CategoryEntity
import com.nullcost.core.database.entity.CorrectionRuleEntity
import com.nullcost.core.database.entity.ImportBatchEntity
import com.nullcost.core.database.entity.LoanEntity
import com.nullcost.core.database.entity.LoanRepaymentEntity
import com.nullcost.core.database.entity.SavingsPlanAccountCrossRef
import com.nullcost.core.database.entity.SavingsPlanEntity
import com.nullcost.core.database.entity.TagEntity
import com.nullcost.core.database.entity.TransactionEntity
import com.nullcost.core.database.entity.TransactionTagCrossRef
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.CorrectionMatchType
import com.nullcost.core.model.ImportSource
import com.nullcost.core.model.LoanDirection
import com.nullcost.core.model.TransactionType
import com.nullcost.core.storage.AndroidSafTreeGateway
import com.nullcost.core.storage.MigrationBackupCodec
import com.nullcost.core.storage.MigrationBackupErrorCode
import com.nullcost.core.storage.MigrationBackupExporter
import com.nullcost.core.storage.MigrationBackupReadResult
import com.nullcost.core.storage.SafDirectoryBinding
import com.nullcost.core.storage.SafDirectoryInfo
import com.nullcost.core.storage.SafDocumentHandle
import com.nullcost.core.storage.SafEnsureDirectoryResult
import com.nullcost.core.storage.SafPersistedPermission
import com.nullcost.core.storage.SafStorageManager
import com.nullcost.core.storage.SafTreeGateway
import com.nullcost.core.storage.SafTreeUriStore
import com.nullcost.core.storage.StorageDirectorySpec
import com.nullcost.core.storage.YearlyCsvExporter
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MigrationBackupRepositoryTest {
    @get:Rule
    val tempFolder: TemporaryFolder = TemporaryFolder()

    private val sampleTreeUri = "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FNullCost"
    private val shanghaiZone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val fixedClockMillis: Long = 1_766_651_445_000L

    private lateinit var database: NullCostDatabase
    private lateinit var gateway: TestSettingsSafGateway
    private lateinit var safManager: SafStorageManager
    private lateinit var backupExporter: MigrationBackupExporter
    private lateinit var csvExporter: YearlyCsvExporter
    private lateinit var localSnapshotDir: File
    private lateinit var repository: MigrationBackupRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        gateway = TestSettingsSafGateway().apply {
            registerRoot(sampleTreeUri, displayName = "NullCost")
        }
        safManager = SafStorageManager(TestSettingsSafUriStore(), gateway)
        assertTrue(safManager.bindDirectory(sampleTreeUri).succeeded)
        backupExporter = MigrationBackupExporter(safManager)
        csvExporter = YearlyCsvExporter(safManager)
        localSnapshotDir = File(tempFolder.root, "pre_restore_snapshots")
        repository = MigrationBackupRepository(
            database = database,
            backupExporter = backupExporter,
            yearlyCsvExporter = csvExporter,
            safStorageManager = safManager,
            internalSnapshotDirProvider = { localSnapshotDir },
            clockMillis = { fixedClockMillis },
            zoneId = shanghaiZone,
            ioDispatcher = Dispatchers.Unconfined,
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun exportClearRestoreAchieves100PercentDataAndByteEquivalenceAcrossAllElevenTables() = runBlocking {
        val originalEntities = seedCompleteElevenTableDatabase()
        val originalSnapshot = repository.captureCurrentSnapshot()

        val exportTimestamp = LocalDateTime.of(2026, 12, 25, 16, 30, 45)
        val createResult = repository.createMigrationBackup(timestamp = exportTimestamp)
        assertTrue(createResult.succeeded)
        val createdManifest = requireNotNull(createResult.manifest)
        val createdZipBytes = requireNotNull(createResult.zipBytes)
        assertEquals("nullcost_backup_20261225_163045.zip", createResult.suggestedFileName)
        assertEquals(3, createdManifest.recordCounts.transactions)
        assertEquals(1, createdManifest.recordCounts.deletedTransactions)
        assertEquals(2, createdManifest.recordCounts.loans)
        assertEquals(1, createdManifest.recordCounts.deletedLoans)

        val persistedZipBytes = requireNotNull(
            gateway.readFileBytes(sampleTreeUri, listOf("backups"), "nullcost_backup_20261225_163045.zip"),
        )
        assertArrayEquals(createdZipBytes, persistedZipBytes)

        // Inspect backup before restore
        val inspect = repository.inspectBackup(persistedZipBytes)
        assertTrue(inspect is MigrationBackupInspectResult.Verified)
        val preview = (inspect as MigrationBackupInspectResult.Verified).preview
        assertEquals(createdManifest, preview.manifest)

        // Completely clear DB (simulating fresh phone / reinstalled empty DB)
        database.backupRestoreDao().replaceAllForConfirmedMigrationRestore(FullDatabaseEntities())
        assertEquals(FullDatabaseEntities(), database.backupRestoreDao().readAllForBackup())

        // Restore from exported ZIP
        val restoreResult = repository.restoreMigrationBackup(
            zipBytes = persistedZipBytes,
            timestamp = LocalDateTime.of(2026, 12, 25, 17, 0, 0),
        )
        assertTrue(restoreResult.succeeded)
        assertEquals(createdManifest.recordCounts, restoreResult.restoredCounts)

        // Verify 100% row-level equivalence across all 11 Room tables
        val restoredEntities = database.backupRestoreDao().readAllForBackup()
        assertEquals(originalEntities, restoredEntities)

        // Verify 100% snapshot-level & byte-level equivalence on re-export
        val restoredSnapshot = repository.captureCurrentSnapshot()
        assertEquals(originalSnapshot, restoredSnapshot)
        val reEncodedBytes = MigrationBackupCodec().encode(restoredSnapshot)
        assertArrayEquals(persistedZipBytes, reEncodedBytes)
    }

    @Test
    fun restoreWritesAutomaticPreRestoreSafetySnapshotsToBothSafAndLocalDirBeforeOverwriting() = runBlocking {
        // Seed initial state A and export backup A
        val stateA = seedCompleteElevenTableDatabase()
        val backupA = repository.createMigrationBackup(LocalDateTime.of(2026, 12, 25, 10, 0, 0))
        assertTrue(backupA.succeeded)

        // Replace DB with distinct live state B (the user's current phone data before restore)
        database.backupRestoreDao().replaceAllForConfirmedMigrationRestore(sampleStateBEntities())

        // Restore backup A over non-empty state B
        val restoreTs = LocalDateTime.of(2026, 12, 25, 18, 0, 0)
        val restoreResult = repository.restoreMigrationBackup(
            zipBytes = requireNotNull(backupA.zipBytes),
            timestamp = restoreTs,
        )
        assertTrue(restoreResult.succeeded)
        assertEquals(stateA, database.backupRestoreDao().readAllForBackup())

        // Both SAF safety snapshot and local app-private safety snapshot MUST exist and contain state B!
        val safety = requireNotNull(restoreResult.safetySnapshot)
        assertTrue(safety.created)
        assertNotNull(safety.safDocument)
        assertNotNull(safety.localFilePath)

        val safSafetyBytes = requireNotNull(
            gateway.readFileBytes(
                sampleTreeUri,
                listOf("backups"),
                "nullcost_backup_20261225_180000_pre_restore.zip",
            ),
        )
        val safVerified = MigrationBackupCodec().decodeAndVerify(safSafetyBytes) as MigrationBackupReadResult.Valid
        assertEquals(1, safVerified.snapshot.transactions.size)
        assertEquals("恢复前的珍贵记录", safVerified.snapshot.transactions.single().note)
        assertEquals(777_777L, safVerified.snapshot.accounts.single().balance.cents)

        val localSafetyFile = File(requireNotNull(safety.localFilePath))
        assertTrue(localSafetyFile.exists())
        val localVerified = MigrationBackupCodec().decodeAndVerify(localSafetyFile.readBytes())
        assertTrue(localVerified is MigrationBackupReadResult.Valid)
        assertEquals(safVerified.snapshot, (localVerified as MigrationBackupReadResult.Valid).snapshot)
    }

    @Test
    fun restoreAbortsWithoutTouchingDbWhenBackupCorruptedOrWhenSafetySnapshotCannotBeWritten() = runBlocking {
        val originalEntities = seedCompleteElevenTableDatabase()
        val validBackup = repository.createMigrationBackup(LocalDateTime.of(2026, 12, 25, 11, 0, 0))
        assertTrue(validBackup.succeeded)

        // 1. Corrupted backup payload MUST abort before modifying DB
        val validZipBytes = requireNotNull(validBackup.zipBytes)
        val corrupted = validZipBytes.copyOf().also { bytes ->
            val mid = bytes.size / 2
            bytes[mid] = (bytes[mid].toInt() xor 0xFF).toByte()
        }
        val corruptResult = repository.restoreMigrationBackup(corrupted)
        assertFalse(corruptResult.succeeded)
        assertNotNull(corruptResult.errorCode)
        assertEquals(originalEntities, database.backupRestoreDao().readAllForBackup())

        // 2. Non-empty DB with NEITHER SAF nor local snapshot dir available MUST abort safely
        val unboundSaf = SafStorageManager(TestSettingsSafUriStore(), TestSettingsSafGateway())
        val noSnapshotRepo = MigrationBackupRepository(
            database = database,
            backupExporter = MigrationBackupExporter(unboundSaf),
            yearlyCsvExporter = YearlyCsvExporter(unboundSaf),
            safStorageManager = unboundSaf,
            internalSnapshotDirProvider = { null },
            ioDispatcher = Dispatchers.Unconfined,
        )
        val abortedResult = noSnapshotRepo.restoreMigrationBackup(validZipBytes)
        assertFalse(abortedResult.succeeded)
        assertTrue(abortedResult.errorMessage.orEmpty().contains("安全快照"))
        assertEquals(originalEntities, database.backupRestoreDao().readAllForBackup())

        // 3. Out-of-range timestamp on createMigrationBackup returns structured failure (never crashes)
        val invalidTsCreate = repository.createMigrationBackup(LocalDateTime.of(1969, 1, 1, 0, 0, 0))
        assertFalse(invalidTsCreate.succeeded)
        assertTrue(invalidTsCreate.errorMessage.orEmpty().contains("时间戳"))

        // 4. Out-of-range timestamp on restore aborts safely without crashing or modifying DB
        val invalidTsRestore = repository.restoreMigrationBackup(
            zipBytes = validZipBytes,
            timestamp = LocalDateTime.of(1969, 1, 1, 0, 0, 0),
        )
        assertFalse(invalidTsRestore.succeeded)
        assertTrue(invalidTsRestore.errorMessage.orEmpty().contains("安全快照"))
        assertEquals(originalEntities, database.backupRestoreDao().readAllForBackup())

        // 5. Invalid non-ZIP returns INVALID_ZIP
        val invalidZip = repository.inspectBackup("garbage".toByteArray()) as MigrationBackupInspectResult.Invalid
        assertEquals(MigrationBackupErrorCode.INVALID_ZIP, invalidZip.errorCode)
    }

    @Test
    fun exportClearRestorePreservesPurgedRecycleBinSoftReferencesLosslessly() = runBlocking {
        val seeded = seedCompleteElevenTableDatabase()
        val withPurgedRefs = seeded.copy(
            transactions = seeded.transactions.map { tx ->
                // Simulate original expense #9999 legally purged from the recycle bin
                if (tx.id == 101L) tx.copy(refundOfId = 9999L) else tx
            },
            loanRepayments = seeded.loanRepayments.map { rep ->
                // Simulate loan-linked transaction #8888 legally purged from the recycle bin
                rep.copy(linkedTransactionId = 8888L)
            },
        )
        database.backupRestoreDao().replaceAllForConfirmedMigrationRestore(withPurgedRefs)
        val originalSnapshot = repository.captureCurrentSnapshot()

        val created = repository.createMigrationBackup(LocalDateTime.of(2026, 12, 25, 19, 0, 0))
        assertTrue(
            "Backup with purged recycle-bin soft-refs must succeed: ${created.errorMessage}",
            created.succeeded,
        )
        val zipBytes = requireNotNull(created.zipBytes)

        // Clear DB completely, then restore
        database.backupRestoreDao().replaceAllForConfirmedMigrationRestore(FullDatabaseEntities())
        val restored = repository.restoreMigrationBackup(
            zipBytes = zipBytes,
            timestamp = LocalDateTime.of(2026, 12, 25, 19, 5, 0),
        )
        assertTrue(
            "Restore with purged soft-refs must succeed: ${restored.errorMessage}",
            restored.succeeded,
        )

        val restoredEntities = database.backupRestoreDao().readAllForBackup()
        assertEquals(withPurgedRefs, restoredEntities)
        assertEquals(originalSnapshot, repository.captureCurrentSnapshot())
        assertArrayEquals(zipBytes, MigrationBackupCodec().encode(repository.captureCurrentSnapshot()))
    }

    @Test
    fun exportYearlyCsvsWritesAllActiveYearsToSafRecordsDirectory() = runBlocking {
        seedCompleteElevenTableDatabase()
        val csvResult = repository.exportYearlyCsvs()
        assertTrue(csvResult.succeeded)
        assertEquals(listOf(2025, 2026), csvResult.exportedYears)
        assertEquals(2, csvResult.totalRecordCount)
        assertEquals(1, csvResult.skippedDeletedCount)
        assertNotNull(gateway.readFileBytes(sampleTreeUri, listOf("records"), "2025.csv"))
        assertNotNull(gateway.readFileBytes(sampleTreeUri, listOf("records"), "2026.csv"))
    }

    private fun sampleStateBEntities(): FullDatabaseEntities = FullDatabaseEntities(
        categories = listOf(
            CategoryEntity(
                id = 50L,
                name = "现有分类B",
                type = CategoryType.EXPENSE,
                iconKey = "coffee",
                colorArgb = 0xFF795548L,
            ),
        ),
        accounts = listOf(
            AccountEntity(
                id = 60L,
                name = "现有账户B",
                type = AccountType.CASH,
                balanceCents = 777_777L,
            ),
        ),
        transactions = listOf(
            TransactionEntity(
                id = 700L,
                type = TransactionType.EXPENSE,
                amountCents = 8888L,
                occurredAtEpochMillis = 1_766_000_000_000L,
                localDateEpochDay = LocalDate.of(2026, 12, 1).toEpochDay(),
                categoryId = 50L,
                accountId = 60L,
                note = "恢复前的珍贵记录",
            ),
        ),
    )

    private suspend fun seedCompleteElevenTableDatabase(): FullDatabaseEntities {
        val entities = FullDatabaseEntities(
            categories = sampleRepoCategories(),
            tags = listOf(
                TagEntity(id = 10L, name = "出差报销", colorArgb = 0xFF1E88E5L, sortOrder = 0, archived = false),
                TagEntity(id = 11L, name = "已停用标签", colorArgb = 0xFF8E24AAL, sortOrder = 1, archived = true),
            ),
            accounts = sampleRepoAccounts(),
            importBatches = listOf(
                ImportBatchEntity(
                    id = 30L,
                    source = ImportSource.WECHAT,
                    fileName = "wechat_2025.csv",
                    importedCount = 18,
                    skippedDuplicateCount = 2,
                    createdAtEpochMillis = 1_740_000_000_000L,
                    revertedAtEpochMillis = null,
                ),
            ),
            transactions = sampleRepoTransactions(),
            transactionTagRefs = listOf(
                TransactionTagCrossRef(transactionId = 100L, tagId = 10L),
                TransactionTagCrossRef(transactionId = 102L, tagId = 11L),
            ),
            savingsPlans = listOf(
                SavingsPlanEntity(
                    id = 1L,
                    name = "应急储蓄",
                    targetCents = 5_000_000L,
                    targetDateEpochDay = LocalDate.of(2027, 12, 31).toEpochDay(),
                    note = "专项计划",
                    archived = false,
                ),
            ),
            savingsPlanAccountRefs = listOf(SavingsPlanAccountCrossRef(planId = 1L, accountId = 20L)),
            loans = sampleRepoLoans(),
            loanRepayments = listOf(
                LoanRepaymentEntity(
                    id = 1L,
                    loanId = 1L,
                    amountCents = 30_000L,
                    repaidDateEpochDay = LocalDate.of(2025, 10, 1).toEpochDay(),
                    accountId = 20L,
                    linkedTransactionId = 100L,
                    note = "首期归还",
                ),
            ),
            correctionRules = listOf(
                CorrectionRuleEntity(
                    id = 1L,
                    pattern = "盒马鲜生",
                    matchType = CorrectionMatchType.MERCHANT,
                    targetCategoryId = 1L,
                    targetTransactionType = TransactionType.EXPENSE,
                    isUserDefined = true,
                    hitCount = 5,
                ),
            ),
        )
        database.backupRestoreDao().replaceAllForConfirmedMigrationRestore(entities)
        return entities
    }

    private fun sampleRepoCategories(): List<CategoryEntity> = listOf(
        CategoryEntity(
            id = 1L,
            name = "餐饮",
            type = CategoryType.EXPENSE,
            iconKey = "restaurant",
            colorArgb = 0xFFE53935L,
            sortOrder = 0,
            isBuiltIn = true,
            archived = false,
            createdAtEpochMillis = 1_700_000_000_000L,
        ),
        CategoryEntity(
            id = 2L,
            name = "停用分类",
            type = CategoryType.INCOME,
            iconKey = "salary",
            colorArgb = 0xFF43A047L,
            sortOrder = 1,
            isBuiltIn = false,
            archived = true,
            createdAtEpochMillis = 1_700_000_001_000L,
        ),
    )

    private fun sampleRepoAccounts(): List<AccountEntity> = listOf(
        AccountEntity(
            id = 20L,
            name = "微信零钱",
            type = AccountType.WECHAT,
            balanceCents = 123_456L,
            isLiability = false,
            sortOrder = 0,
        ),
        AccountEntity(
            id = 21L,
            name = "招行信用卡",
            type = AccountType.CREDIT_CARD,
            balanceCents = 45_678L,
            isLiability = true,
            creditLimitCents = 5_000_000L,
            billingDay = 5,
            dueDay = 23,
            sortOrder = 1,
        ),
    )

    private fun sampleRepoTransactions(): List<TransactionEntity> = listOf(
        TransactionEntity(
            id = 100L,
            type = TransactionType.EXPENSE,
            amountCents = 3550L,
            occurredAtEpochMillis = 1_745_000_000_000L,
            localDateEpochDay = LocalDate.of(2025, 4, 18).toEpochDay(),
            categoryId = 1L,
            accountId = 20L,
            note = "买菜和午饭",
            merchant = "盒马鲜生",
            importBatchId = 30L,
            receiptRelativePath = "receipts/2025/04/hema.jpg",
        ),
        TransactionEntity(
            id = 101L,
            type = TransactionType.REFUND,
            amountCents = 1050L,
            occurredAtEpochMillis = 1_770_000_000_000L,
            localDateEpochDay = LocalDate.of(2026, 2, 2).toEpochDay(),
            categoryId = 1L,
            accountId = 20L,
            refundOfId = 100L,
            note = "部分退款冲抵",
        ),
        TransactionEntity(
            id = 102L,
            type = TransactionType.BALANCE_ADJUSTMENT,
            amountCents = -250L,
            occurredAtEpochMillis = 1_771_000_000_000L,
            localDateEpochDay = LocalDate.of(2026, 2, 14).toEpochDay(),
            accountId = 20L,
            note = "回收站软删除记录",
            excludeFromStats = true,
            deletedAtEpochMillis = 1_771_100_000_000L,
        ),
    )

    private fun sampleRepoLoans(): List<LoanEntity> = listOf(
        LoanEntity(
            id = 1L,
            direction = LoanDirection.LEND,
            counterparty = "张三",
            principalCents = 100_000L,
            repaidCents = 30_000L,
            occurredDateEpochDay = LocalDate.of(2025, 8, 1).toEpochDay(),
            accountId = 20L,
            settled = false,
        ),
        LoanEntity(
            id = 2L,
            direction = LoanDirection.BORROW,
            counterparty = "李四",
            principalCents = 50_000L,
            repaidCents = 50_000L,
            occurredDateEpochDay = LocalDate.of(2025, 9, 1).toEpochDay(),
            settled = true,
            deletedAtEpochMillis = 1_760_000_000_000L,
        ),
    )
}

internal class TestSettingsSafUriStore : SafTreeUriStore {
    private var binding: SafDirectoryBinding? = null

    override fun readBinding(): SafDirectoryBinding? = binding

    override fun saveBinding(binding: SafDirectoryBinding) {
        this.binding = binding
    }

    override fun clearBinding() {
        binding = null
    }
}

internal class TestSettingsSafGateway : SafTreeGateway {
    private data class Node(
        val name: String,
        val uriString: String,
        val isDirectory: Boolean,
        var exists: Boolean = true,
        var canRead: Boolean = true,
        var canWrite: Boolean = true,
        var mimeType: String? = null,
        var content: ByteArray = ByteArray(0),
        val children: LinkedHashMap<String, Node> = LinkedHashMap(),
    ) {
        val info: SafDirectoryInfo
            get() = SafDirectoryInfo(uriString, name, exists, isDirectory, canRead, canWrite)
    }

    private val roots = LinkedHashMap<String, Node>()
    private val permissions = LinkedHashMap<String, SafPersistedPermission>()
    private val nodesByUri = LinkedHashMap<String, Node>()

    fun registerRoot(
        treeUriString: String,
        displayName: String,
        canRead: Boolean = true,
        canWrite: Boolean = true,
    ) {
        val node = Node(displayName, treeUriString, isDirectory = true, canRead = canRead, canWrite = canWrite)
        roots[treeUriString] = node
        nodesByUri[treeUriString] = node
    }

    fun removeSubdirectoryExternally(treeUriString: String, subdirName: String) {
        roots[treeUriString]?.children?.remove(subdirName)
    }

    fun readFileBytes(treeUriString: String, segments: List<String>, fileName: String): ByteArray? =
        resolve(treeUriString, segments)?.children?.get(fileName)?.content?.copyOf()

    override fun buildOpenDocumentTreeIntent(initialTreeUri: Uri?): Intent =
        AndroidSafTreeGateway.buildOpenDocumentTreeIntent(initialTreeUri)

    override fun takePersistableReadWritePermission(treeUriString: String): Boolean {
        val root = roots[treeUriString] ?: return false
        permissions[treeUriString] = SafPersistedPermission(treeUriString, root.canRead, root.canWrite)
        return true
    }

    override fun getPersistedPermissions(): List<SafPersistedPermission> = permissions.values.toList()

    override fun inspectRootDirectory(treeUriString: String): SafDirectoryInfo? = roots[treeUriString]?.info

    override fun inspectDirectChildren(treeUriString: String): List<SafDirectoryInfo> =
        roots[treeUriString]?.children?.values?.map { it.info }.orEmpty()

    override fun findDirectory(treeUriString: String, pathSegments: List<String>): SafDirectoryInfo? =
        resolve(treeUriString, pathSegments)?.info

    override fun ensureDirectoryPath(treeUriString: String, pathSegments: List<String>): SafEnsureDirectoryResult {
        var current = roots[treeUriString]?.takeIf { it.exists && it.isDirectory && it.canWrite }
            ?: return SafEnsureDirectoryResult(null, emptyList(), "根目录不可写")
        val created = mutableListOf<String>()
        for (segment in pathSegments) {
            val existing = current.children[segment]
            if (existing != null) {
                if (!existing.isDirectory) {
                    return SafEnsureDirectoryResult(null, created, "路径冲突：$segment")
                }
                current = existing
            } else {
                val uri = "${current.uriString}/$segment"
                val child = Node(segment, uri, isDirectory = true)
                current.children[segment] = child
                nodesByUri[uri] = child
                created.add(segment)
                current = child
            }
        }
        return SafEnsureDirectoryResult(current.info, created)
    }

    override fun listChildNames(treeUriString: String, pathSegments: List<String>): Set<String> =
        resolve(treeUriString, pathSegments)?.children?.keys?.toSet().orEmpty()

    override fun createAppendOnlyFile(
        treeUriString: String,
        directorySegments: List<String>,
        desiredFileName: String,
        mimeType: String,
    ): SafDocumentHandle? {
        val ensured = ensureDirectoryPath(treeUriString, directorySegments)
        if (!ensured.succeeded) return null
        val dir = resolve(treeUriString, directorySegments) ?: return null
        val uniqueName = StorageDirectorySpec.resolveUniqueAppendOnlyFileName(desiredFileName, dir.children.keys)
        val uri = "${dir.uriString}/$uniqueName"
        val fileNode = Node(uniqueName, uri, isDirectory = false, mimeType = mimeType)
        dir.children[uniqueName] = fileNode
        nodesByUri[uri] = fileNode
        return SafDocumentHandle(
            uriString = uri,
            displayName = uniqueName,
            mimeType = mimeType,
            relativePath = (directorySegments + uniqueName).joinToString("/"),
        )
    }

    override fun openInputStream(documentUriString: String): InputStream? =
        nodesByUri[documentUriString]?.let { ByteArrayInputStream(it.content) }

    override fun openOutputStream(documentUriString: String): OutputStream? {
        val node = nodesByUri[documentUriString] ?: return null
        return object : ByteArrayOutputStream() {
            override fun close() {
                super.close()
                node.content = toByteArray()
            }
        }
    }

    private fun resolve(treeUriString: String, segments: List<String>): Node? {
        var current = roots[treeUriString] ?: return null
        for (segment in segments) {
            current = current.children[segment] ?: return null
        }
        return current
    }
}

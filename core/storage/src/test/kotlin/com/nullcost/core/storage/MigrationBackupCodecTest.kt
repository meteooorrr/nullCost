package com.nullcost.core.storage

import com.nullcost.core.model.Account
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.Category
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.CorrectionMatchType
import com.nullcost.core.model.CorrectionRule
import com.nullcost.core.model.ImportBatch
import com.nullcost.core.model.ImportSource
import com.nullcost.core.model.LoanDirection
import com.nullcost.core.model.LoanRecord
import com.nullcost.core.model.LoanRepayment
import com.nullcost.core.model.Money
import com.nullcost.core.model.SavingsPlan
import com.nullcost.core.model.Tag
import com.nullcost.core.model.Transaction
import com.nullcost.core.model.TransactionType
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MigrationBackupCodecTest {
    private val codec = MigrationBackupCodec()

    @Test
    fun encodeAndDecodeRoundTripIsDeterministicAndPreservesAllElevenTables() {
        val snapshot = sampleFullSnapshot()
        val firstBytes = codec.encode(snapshot)
        val secondBytes = codec.encode(snapshot.copy(transactions = snapshot.transactions.reversed()))

        // Canonicalization guarantees byte-for-byte deterministic ZIP regardless of input list order.
        assertArrayEquals(firstBytes, secondBytes)

        // Verify API 1+ ZipEntry.setTime wrote valid deterministic timestamps on every entry.
        java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(firstBytes)).use { zis ->
            var seenEntries = 0
            while (true) {
                val entry = zis.nextEntry ?: break
                assertTrue("Expected positive deterministic ZipEntry time for ${entry.name}", entry.time > 0L)
                seenEntries++
            }
            assertEquals(2, seenEntries)
        }

        val result = codec.decodeAndVerify(firstBytes)
        assertTrue("Expected Valid result, got $result", result is MigrationBackupReadResult.Valid)
        val valid = result as MigrationBackupReadResult.Valid
        assertEquals(snapshot.canonicalized(), valid.snapshot)
        assertEquals(firstBytes.size.toLong(), valid.zipByteSize)
        assertEquals(MigrationBackupContract.CURRENT_FORMAT_VERSION, valid.manifest.formatVersion)
        assertEquals(MigrationBackupContract.CURRENT_DATABASE_SCHEMA_VERSION, valid.manifest.databaseSchemaVersion)
        assertEquals(3, valid.manifest.recordCounts.transactions)
        assertEquals(2, valid.manifest.recordCounts.activeTransactions)
        assertEquals(1, valid.manifest.recordCounts.deletedTransactions)
        assertEquals(2, valid.manifest.recordCounts.loans)
        assertEquals(1, valid.manifest.recordCounts.deletedLoans)
    }

    @Test
    fun decodeRejectsTamperedSnapshotSha256AndByteSizeMismatch() {
        val snapshot = sampleFullSnapshot()
        val encoded = codec.encodeWithManifest(snapshot)
        val entries = unzipAll(encoded.zipBytes)
        val originalSnapshotText = requireNotNull(entries[MigrationBackupContract.SNAPSHOT_ENTRY_NAME])
            .toString(Charsets.UTF_8)

        // Same byte length tamper (change 1 digit in amountCents/note -> SHA-256 mismatch)
        val sameLengthTampered = originalSnapshotText.replace("午饭面条", "午饭米线")
        assertEquals(
            originalSnapshotText.toByteArray(Charsets.UTF_8).size,
            sameLengthTampered.toByteArray(Charsets.UTF_8).size,
        )
        val tamperedZip = buildRawZip(
            MigrationBackupContract.MANIFEST_ENTRY_NAME to requireNotNull(
                entries[MigrationBackupContract.MANIFEST_ENTRY_NAME],
            ),
            MigrationBackupContract.SNAPSHOT_ENTRY_NAME to sameLengthTampered.toByteArray(Charsets.UTF_8),
        )
        val hashFailure = codec.decodeAndVerify(tamperedZip) as MigrationBackupReadResult.Invalid
        assertEquals(MigrationBackupErrorCode.CHECKSUM_MISMATCH, hashFailure.errorCode)

        // Different byte length tamper
        val shorterTampered = "$originalSnapshotText "
        val sizeMismatchZip = buildRawZip(
            MigrationBackupContract.MANIFEST_ENTRY_NAME to requireNotNull(
                entries[MigrationBackupContract.MANIFEST_ENTRY_NAME],
            ),
            MigrationBackupContract.SNAPSHOT_ENTRY_NAME to shorterTampered.toByteArray(Charsets.UTF_8),
        )
        val sizeFailure = codec.decodeAndVerify(sizeMismatchZip) as MigrationBackupReadResult.Invalid
        assertEquals(MigrationBackupErrorCode.CHECKSUM_MISMATCH, sizeFailure.errorCode)
    }

    @Test
    fun decodeRejectsEmptyCorruptTruncatedAndMissingEntryZips() {
        val emptyResult = codec.decodeAndVerify(ByteArray(0)) as MigrationBackupReadResult.Invalid
        assertEquals(MigrationBackupErrorCode.EMPTY_INPUT, emptyResult.errorCode)

        val nonZip = codec.decodeAndVerify("not a zip".toByteArray()) as MigrationBackupReadResult.Invalid
        assertEquals(MigrationBackupErrorCode.INVALID_ZIP, nonZip.errorCode)

        val validZip = codec.encode(sampleFullSnapshot())
        val truncated = validZip.copyOf(validZip.size / 2)
        val truncatedResult = codec.decodeAndVerify(truncated) as MigrationBackupReadResult.Invalid
        assertEquals(MigrationBackupErrorCode.INVALID_ZIP, truncatedResult.errorCode)

        val missingSnapshot = buildRawZip(
            MigrationBackupContract.MANIFEST_ENTRY_NAME to "{}".toByteArray(Charsets.UTF_8),
        )
        val missingSnapshotResult = codec.decodeAndVerify(missingSnapshot) as MigrationBackupReadResult.Invalid
        assertEquals(MigrationBackupErrorCode.MISSING_REQUIRED_ENTRY, missingSnapshotResult.errorCode)

        val missingManifest = buildRawZip(
            MigrationBackupContract.SNAPSHOT_ENTRY_NAME to "{}".toByteArray(Charsets.UTF_8),
        )
        val missingManifestResult = codec.decodeAndVerify(missingManifest) as MigrationBackupReadResult.Invalid
        assertEquals(MigrationBackupErrorCode.MISSING_REQUIRED_ENTRY, missingManifestResult.errorCode)

        val extraEntryZip = buildRawZip(
            MigrationBackupContract.MANIFEST_ENTRY_NAME to "{}".toByteArray(Charsets.UTF_8),
            MigrationBackupContract.SNAPSHOT_ENTRY_NAME to "{}".toByteArray(Charsets.UTF_8),
            "rogue.txt" to "unexpected".toByteArray(Charsets.UTF_8),
        )
        val extraEntryResult = codec.decodeAndVerify(extraEntryZip) as MigrationBackupReadResult.Invalid
        assertEquals(MigrationBackupErrorCode.INVALID_ZIP, extraEntryResult.errorCode)
    }

    @Test
    fun decodeRejectsUnsupportedFormatAndDatabaseSchemaVersions() {
        val snapshotBytes = "{}".toByteArray(Charsets.UTF_8)
        val sha = MigrationBackupCodec.sha256Hex(snapshotBytes)

        val futureFormatManifest =
            """{"formatVersion":2,"databaseSchemaVersion":1,"appId":"com.nullcost.app",""" +
                """"exportedAtEpochMillis":1700000000000,"payloadFileName":"snapshot.json",""" +
                """"payloadSha256":"$sha","payloadByteSize":${snapshotBytes.size},""" +
                """"recordCounts":{},"futureExtraField":"ignored"}"""
        val formatZip = buildRawZip(
            MigrationBackupContract.MANIFEST_ENTRY_NAME to futureFormatManifest.toByteArray(Charsets.UTF_8),
            MigrationBackupContract.SNAPSHOT_ENTRY_NAME to snapshotBytes,
        )
        val formatResult = codec.decodeAndVerify(formatZip) as MigrationBackupReadResult.Invalid
        assertEquals(MigrationBackupErrorCode.UNSUPPORTED_VERSION, formatResult.errorCode)

        val futureSchemaManifest =
            """{"formatVersion":1,"databaseSchemaVersion":99,"appId":"com.nullcost.app",""" +
                """"exportedAtEpochMillis":1700000000000,"payloadFileName":"snapshot.json",""" +
                """"payloadSha256":"$sha","payloadByteSize":${snapshotBytes.size},"recordCounts":{}}"""
        val schemaZip = buildRawZip(
            MigrationBackupContract.MANIFEST_ENTRY_NAME to futureSchemaManifest.toByteArray(Charsets.UTF_8),
            MigrationBackupContract.SNAPSHOT_ENTRY_NAME to snapshotBytes,
        )
        val schemaResult = codec.decodeAndVerify(schemaZip) as MigrationBackupReadResult.Invalid
        assertEquals(MigrationBackupErrorCode.UNSUPPORTED_VERSION, schemaResult.errorCode)
    }

    @Test
    fun decodeEnforcesSecurityLimitsAgainstPathTraversalEntryFloodAndZipBombs() {
        // 1. Path traversal entry
        val traversalZip = buildRawZip(
            "../manifest.json" to "{}".toByteArray(Charsets.UTF_8),
            MigrationBackupContract.SNAPSHOT_ENTRY_NAME to "{}".toByteArray(Charsets.UTF_8),
        )
        val traversalResult = codec.decodeAndVerify(traversalZip) as MigrationBackupReadResult.Invalid
        assertEquals(MigrationBackupErrorCode.SECURITY_LIMIT_EXCEEDED, traversalResult.errorCode)

        // 2. Zip bomb: 512 KB of repeated zeros compresses to < 1 KB (> 500:1 ratio)
        val bombPayload = ByteArray(512 * 1024) { 0x30 }
        val bombZip = buildRawZip(
            MigrationBackupContract.MANIFEST_ENTRY_NAME to "{}".toByteArray(Charsets.UTF_8),
            MigrationBackupContract.SNAPSHOT_ENTRY_NAME to bombPayload,
        )
        val bombResult = codec.decodeAndVerify(bombZip) as MigrationBackupReadResult.Invalid
        assertEquals(MigrationBackupErrorCode.SECURITY_LIMIT_EXCEEDED, bombResult.errorCode)

        // 3. Uncompressed byte cap enforced via tight limits
        val tightCodec = MigrationBackupCodec(
            limits = MigrationBackupSecurityLimits(
                maxSingleEntryUncompressedBytes = 128L,
                maxTotalUncompressedBytes = 128L,
            ),
        )
        val normalZip = codec.encode(sampleFullSnapshot())
        val tightResult = tightCodec.decodeAndVerify(normalZip) as MigrationBackupReadResult.Invalid
        assertEquals(MigrationBackupErrorCode.SECURITY_LIMIT_EXCEEDED, tightResult.errorCode)

        // 4. Entry count limit & total ZIP size cap
        val entryCapCodec = MigrationBackupCodec(
            limits = MigrationBackupSecurityLimits(maxEntryCount = 2),
        )
        val threeEntryZip = buildRawZip(
            MigrationBackupContract.MANIFEST_ENTRY_NAME to "{}".toByteArray(Charsets.UTF_8),
            MigrationBackupContract.SNAPSHOT_ENTRY_NAME to "{}".toByteArray(Charsets.UTF_8),
            "extra.json" to "{}".toByteArray(Charsets.UTF_8),
        )
        val entryCapResult = entryCapCodec.decodeAndVerify(threeEntryZip) as MigrationBackupReadResult.Invalid
        assertEquals(MigrationBackupErrorCode.SECURITY_LIMIT_EXCEEDED, entryCapResult.errorCode)

        val zipSizeCapCodec = MigrationBackupCodec(
            limits = MigrationBackupSecurityLimits(maxZipBytes = 64),
        )
        val zipSizeCapResult = zipSizeCapCodec.decodeAndVerify(normalZip) as MigrationBackupReadResult.Invalid
        assertEquals(MigrationBackupErrorCode.SECURITY_LIMIT_EXCEEDED, zipSizeCapResult.errorCode)
    }

    @Test
    fun decodeRejectsDuplicatePrimaryKeysBrokenForeignKeysAndUniqueIndexConflicts() {
        val base = sampleFullSnapshot()

        // Duplicate category PK
        val dupCategory = base.copy(categories = base.categories + base.categories.first())
        assertIntegrityViolation(dupCategory)

        // Broken transaction -> category FK
        val brokenCategoryFk = base.copy(
            transactions = base.transactions.map {
                if (it.id == 100L) it.copy(categoryId = 9999L) else it
            },
        )
        assertIntegrityViolation(brokenCategoryFk)

        // Refund cycle (100 -> 101 -> 100) MUST be rejected
        val refundCycle = base.copy(
            transactions = base.transactions.map {
                when (it.id) {
                    100L -> it.copy(refundOfId = 101L)
                    101L -> it.copy(refundOfId = 100L)
                    else -> it
                }
            },
        )
        assertIntegrityViolation(refundCycle)

        // Embedded Transaction.tagIds inconsistent with transactionTagLinks MUST be rejected
        val mismatchedTxTags = base.copy(
            transactions = base.transactions.map {
                if (it.id == 100L) it.copy(tagIds = emptyList()) else it
            },
        )
        assertIntegrityViolation(mismatchedTxTags)

        // Embedded SavingsPlan.linkedAccountIds inconsistent with savingsPlanAccountLinks MUST be rejected
        val mismatchedPlanAccounts = base.copy(
            savingsPlans = base.savingsPlans.map {
                if (it.id == 1L) it.copy(linkedAccountIds = emptyList()) else it
            },
        )
        assertIntegrityViolation(mismatchedPlanAccounts)

        // Broken transactionTagLinks FK
        val brokenTagLink = base.copy(
            transactionTagLinks = base.transactionTagLinks + TransactionTagLink(transactionId = 100L, tagId = 9999L),
        )
        assertIntegrityViolation(brokenTagLink)

        // Broken savingsPlanAccountLinks FK
        val brokenPlanLink = base.copy(
            savingsPlanAccountLinks = base.savingsPlanAccountLinks +
                SavingsPlanAccountLink(planId = 1L, accountId = 9999L),
        )
        assertIntegrityViolation(brokenPlanLink)

        // Broken loanRepayments -> loanId FK
        val brokenLoanFk = base.copy(
            loanRepayments = base.loanRepayments.map { it.copy(loanId = 9999L) },
        )
        assertIntegrityViolation(brokenLoanFk)

        // Duplicate correction rule unique key (matchType, pattern, isUserDefined)
        val duplicateRuleKey = base.copy(
            correctionRules = base.correctionRules + base.correctionRules.first().copy(id = 99L),
        )
        assertIntegrityViolation(duplicateRuleKey)
    }

    @Test
    fun codecAllowsLegallyPurgedRecycleBinReferencesInRefundOfIdAndLoanRepaymentLinkedTx() {
        val base = sampleFullSnapshot()
        val withPurgedSoftRefs = base.copy(
            transactions = base.transactions.map { tx ->
                // Parent expense 8888 was legally purged from the recycle bin
                if (tx.id == 101L) tx.copy(refundOfId = 8888L) else tx
            },
            loanRepayments = base.loanRepayments.map { repayment ->
                // Linked transaction 7777 was legally purged from the recycle bin
                repayment.copy(linkedTransactionId = 7777L)
            },
        )
        val zipBytes = codec.encode(withPurgedSoftRefs)
        val decoded = codec.decodeAndVerify(zipBytes)
        assertTrue(
            "Expected Valid result for purged soft-refs, got $decoded",
            decoded is MigrationBackupReadResult.Valid,
        )
        val valid = decoded as MigrationBackupReadResult.Valid
        assertEquals(withPurgedSoftRefs.canonicalized(), valid.snapshot)
    }

    private fun assertIntegrityViolation(invalidSnapshot: MigrationBackupSnapshot) {
        val json = kotlinx.serialization.json.Json {
            encodeDefaults = true
            explicitNulls = true
        }
        val snapshotBytes = json.encodeToString(MigrationBackupSnapshot.serializer(), invalidSnapshot)
            .toByteArray(Charsets.UTF_8)
        val manifest = MigrationBackupManifest(
            formatVersion = invalidSnapshot.formatVersion,
            databaseSchemaVersion = invalidSnapshot.databaseSchemaVersion,
            exportedAtEpochMillis = invalidSnapshot.exportedAtEpochMillis,
            payloadSha256 = MigrationBackupCodec.sha256Hex(snapshotBytes),
            payloadByteSize = snapshotBytes.size.toLong(),
            recordCounts = invalidSnapshot.computeRecordCounts(),
        )
        val manifestBytes = json.encodeToString(MigrationBackupManifest.serializer(), manifest)
            .toByteArray(Charsets.UTF_8)
        val zipBytes = buildRawZip(
            MigrationBackupContract.MANIFEST_ENTRY_NAME to manifestBytes,
            MigrationBackupContract.SNAPSHOT_ENTRY_NAME to snapshotBytes,
        )
        val result = codec.decodeAndVerify(zipBytes)
        assertTrue("Expected Invalid result, got $result", result is MigrationBackupReadResult.Invalid)
        assertEquals(
            MigrationBackupErrorCode.INTEGRITY_VIOLATION,
            (result as MigrationBackupReadResult.Invalid).errorCode,
        )
    }

    private fun buildRawZip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            for ((name, bytes) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun unzipAll(zipBytes: ByteArray): Map<String, ByteArray> {
        val map = LinkedHashMap<String, ByteArray>()
        java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(zipBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                map[entry.name] = zis.readBytes()
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return map
    }

    private fun sampleFullSnapshot(): MigrationBackupSnapshot = MigrationBackupSnapshot(
        exportedAtEpochMillis = 1_766_650_000_000L,
        categories = sampleCategories(),
        tags = listOf(
            Tag(id = 10L, name = "出差", colorArgb = 0xFF1E88E5L, sortOrder = 0, archived = false),
            Tag(id = 11L, name = "已归档标签", colorArgb = 0xFF8E24AAL, sortOrder = 1, archived = true),
        ),
        accounts = sampleAccounts(),
        importBatches = listOf(
            ImportBatch(
                id = 30L,
                source = ImportSource.WECHAT,
                fileName = "wechat_2025.csv",
                importedCount = 12,
                skippedDuplicateCount = 2,
                createdAtEpochMillis = 1_750_000_000_000L,
                revertedAtEpochMillis = null,
            ),
        ),
        transactions = sampleTransactions(),
        transactionTagLinks = listOf(TransactionTagLink(transactionId = 100L, tagId = 10L)),
        savingsPlans = listOf(
            SavingsPlan(
                id = 1L,
                name = "应急金",
                targetAmount = Money.ofYuan(50_000L),
                targetDateEpochDay = 20_800L,
                linkedAccountIds = listOf(20L),
                note = "6个月生活费",
            ),
        ),
        savingsPlanAccountLinks = listOf(SavingsPlanAccountLink(planId = 1L, accountId = 20L)),
        loans = sampleLoans(),
        loanRepayments = listOf(
            LoanRepayment(
                id = 1L,
                loanId = 1L,
                amount = Money.ofYuan(400L),
                repaidDateEpochDay = 20_320L,
                accountId = 20L,
                linkedTransactionId = 100L,
                note = "第一笔归还",
            ),
        ),
        correctionRules = listOf(
            CorrectionRule(
                id = 1L,
                pattern = "兰州拉面",
                matchType = CorrectionMatchType.MERCHANT,
                targetCategoryId = 1L,
                targetTransactionType = TransactionType.EXPENSE,
                isUserDefined = true,
                hitCount = 3,
            ),
        ),
    )

    private fun sampleCategories(): List<Category> = listOf(
        Category(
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
        Category(
            id = 2L,
            name = "旧分类",
            type = CategoryType.INCOME,
            iconKey = "salary",
            colorArgb = 0xFF43A047L,
            sortOrder = 1,
            isBuiltIn = false,
            archived = true,
            createdAtEpochMillis = 1_700_000_001_000L,
        ),
    )

    private fun sampleAccounts(): List<Account> = listOf(
        Account(
            id = 20L,
            name = "微信零钱",
            type = AccountType.WECHAT,
            balance = Money.ofCents(125_050L),
            isLiability = false,
            sortOrder = 0,
        ),
        Account(
            id = 21L,
            name = "招行信用卡",
            type = AccountType.CREDIT_CARD,
            balance = Money.ofCents(30_000L),
            isLiability = true,
            creditLimit = Money.ofYuan(50_000L),
            billingDay = 5,
            dueDay = 23,
            sortOrder = 1,
        ),
    )

    private fun sampleTransactions(): List<Transaction> = listOf(
        Transaction(
            id = 100L,
            type = TransactionType.EXPENSE,
            amount = Money.ofCents(3550L),
            occurredAtEpochMillis = 1_760_000_000_000L,
            localDateEpochDay = 20_370L,
            categoryId = 1L,
            accountId = 20L,
            note = "午饭面条",
            merchant = "兰州拉面",
            tagIds = listOf(10L),
            importBatchId = 30L,
        ),
        Transaction(
            id = 101L,
            type = TransactionType.REFUND,
            amount = Money.ofCents(1000L),
            occurredAtEpochMillis = 1_760_010_000_000L,
            localDateEpochDay = 20_370L,
            categoryId = 1L,
            accountId = 20L,
            note = "部分退款",
            refundOfId = 100L,
        ),
        Transaction(
            id = 102L,
            type = TransactionType.BALANCE_ADJUSTMENT,
            amount = Money.ofCents(-1205L),
            occurredAtEpochMillis = 1_760_020_000_000L,
            localDateEpochDay = 20_371L,
            accountId = 20L,
            note = "回收站中的余额校准",
            excludeFromStats = true,
            deletedAtEpochMillis = 1_760_030_000_000L,
        ),
    )

    private fun sampleLoans(): List<LoanRecord> = listOf(
        LoanRecord(
            id = 1L,
            direction = LoanDirection.LEND,
            counterparty = "张三",
            principal = Money.ofYuan(1000L),
            repaidAmount = Money.ofYuan(400L),
            occurredDateEpochDay = 20_300L,
            accountId = 20L,
            settled = false,
        ),
        LoanRecord(
            id = 2L,
            direction = LoanDirection.BORROW,
            counterparty = "李四",
            principal = Money.ofYuan(500L),
            repaidAmount = Money.ZERO,
            occurredDateEpochDay = 20_310L,
            settled = false,
            deletedAtEpochMillis = 1_760_050_000_000L,
        ),
    )
}

package com.nullcost.core.parser

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import javax.xml.parsers.ParserConfigurationException
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.SAXException

/**
 * Security and resource limits protecting OOXML `.xlsx` parsing against zip bombs and OOM.
 */
data class XlsxLimits(
    val maxArchiveBytes: Int = DEFAULT_MAX_ARCHIVE_BYTES,
    val maxEntryBytes: Long = DEFAULT_MAX_ENTRY_BYTES,
    val maxTotalUncompressedBytes: Long = DEFAULT_MAX_TOTAL_UNCOMPRESSED_BYTES,
    val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    val maxRows: Int = DEFAULT_MAX_ROWS,
    val maxColumns: Int = DEFAULT_MAX_COLUMNS,
    val maxSharedStrings: Int = DEFAULT_MAX_SHARED_STRINGS,
    val maxDecompressionRatio: Long = DEFAULT_MAX_DECOMPRESSION_RATIO,
    val minBytesForRatioCheck: Long = DEFAULT_MIN_BYTES_FOR_RATIO_CHECK,
) {
    init {
        require(maxArchiveBytes > 0) { "maxArchiveBytes must be positive" }
        require(maxEntryBytes > 0L) { "maxEntryBytes must be positive" }
        require(maxTotalUncompressedBytes > 0L) { "maxTotalUncompressedBytes must be positive" }
        require(maxEntries > 0) { "maxEntries must be positive" }
        require(maxRows > 0) { "maxRows must be positive" }
        require(maxColumns > 0) { "maxColumns must be positive" }
        require(maxSharedStrings > 0) { "maxSharedStrings must be positive" }
        require(maxDecompressionRatio > 0L) { "maxDecompressionRatio must be positive" }
        require(minBytesForRatioCheck > 0L) { "minBytesForRatioCheck must be positive" }
    }

    companion object {
        const val DEFAULT_MAX_ARCHIVE_BYTES: Int = 32 * 1024 * 1024
        const val DEFAULT_MAX_ENTRY_BYTES: Long = 32L * 1024L * 1024L
        const val DEFAULT_MAX_TOTAL_UNCOMPRESSED_BYTES: Long = 64L * 1024L * 1024L
        const val DEFAULT_MAX_ENTRIES: Int = 512
        const val DEFAULT_MAX_ROWS: Int = 200_000
        const val DEFAULT_MAX_COLUMNS: Int = 256
        const val DEFAULT_MAX_SHARED_STRINGS: Int = 500_000
        const val DEFAULT_MAX_DECOMPRESSION_RATIO: Long = 100L
        const val DEFAULT_MIN_BYTES_FOR_RATIO_CHECK: Long = 1L * 1024L * 1024L
    }
}

/**
 * Pure JDK 17 security-hardened OOXML `.xlsx` worksheet reader.
 *
 * Features:
 * - Zero external dependencies (standard `java.util.zip.ZipInputStream` + portable XXE-hardened SAX).
 * - Bounded zip decompression across BOTH relevant and skipped entries (plus decompression ratio guards)
 *   protecting against zip bombs and path traversal.
 * - Full support for `sharedStrings.xml` (including rich-text `<r><t>` concatenation),
 *   `workbook.xml` + `workbook.xml.rels` sheet resolution, inline strings (`t="inlineStr"`),
 *   formula string results (`t="str"`), sparse column indices (`r="C17"`), and 1900/1904 date mode.
 *
 * Reusable across WeChat (F-021), Alipay (F-022), and custom XLSX (F-023) parsers.
 */
object XlsxSheetReader {
    private const val WORKBOOK_PATH = "xl/workbook.xml"
    private const val WORKBOOK_RELS_PATH = "xl/_rels/workbook.xml.rels"
    private const val SHARED_STRINGS_PATH = "xl/sharedStrings.xml"
    private const val DEFAULT_SHEET_PATH = "xl/worksheets/sheet1.xml"
    private const val READ_BUFFER_SIZE = 8192

    /**
     * Returns true when [bytes] starts with a standard ZIP local-file or empty-archive header (`PK\x03\x04` / `PK\x05\x06`).
     */
    fun isZipContainer(bytes: ByteArray): Boolean =
        bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte() &&
            (
                (bytes[2] == 0x03.toByte() && bytes[3] == 0x04.toByte()) ||
                    (bytes[2] == 0x05.toByte() && bytes[3] == 0x06.toByte())
                )

    fun readFirstSheet(
        bytes: ByteArray,
        limits: XlsxLimits = XlsxLimits(),
    ): BillTableReadOutcome = readSheet(bytes = bytes, sheetIndex = 0, limits = limits)

    fun readSheet(
        bytes: ByteArray,
        sheetIndex: Int = 0,
        limits: XlsxLimits = XlsxLimits(),
    ): BillTableReadOutcome = readFirstSheetInternal(
        bytes = bytes,
        limits = limits,
        factoryProvider = SAXParserFactory::newInstance,
        sheetIndex = sheetIndex,
    )

    internal fun readFirstSheetInternal(
        bytes: ByteArray,
        limits: XlsxLimits = XlsxLimits(),
        factoryProvider: () -> SAXParserFactory = SAXParserFactory::newInstance,
        sheetIndex: Int = 0,
    ): BillTableReadOutcome {
        val preflightFailure = validateArchiveInput(bytes, sheetIndex, limits)
        if (preflightFailure != null) return preflightFailure

        return try {
            val entries = extractRelevantEntries(bytes, limits)
            parseWorkbookEntries(entries, sheetIndex, limits, factoryProvider)
        } catch (ex: XlsxSecurityLimitException) {
            BillTableReadOutcome.Failure(
                reason = BillReadFailureReason.SECURITY_LIMIT_EXCEEDED,
                message = ex.message ?: "XLSX security limit exceeded",
            )
        } catch (ex: XlsxUnsafeXmlException) {
            BillTableReadOutcome.Failure(
                reason = BillReadFailureReason.UNSAFE_XML_CONTENT,
                message = ex.message ?: "Unsafe XML content rejected",
            )
        } catch (ex: ParserConfigurationException) {
            BillTableReadOutcome.Failure(
                reason = BillReadFailureReason.MALFORMED_XML,
                message = "XML parser configuration error: ${ex.message ?: "unsupported configuration"}",
            )
        } catch (ex: SAXException) {
            BillTableReadOutcome.Failure(
                reason = BillReadFailureReason.MALFORMED_XML,
                message = "Malformed XLSX XML: ${ex.message ?: "parse error"}",
            )
        } catch (ex: ZipException) {
            BillTableReadOutcome.Failure(
                reason = BillReadFailureReason.CORRUPT_ARCHIVE,
                message = "Corrupted XLSX ZIP archive: ${ex.message ?: "zip error"}",
            )
        } catch (ex: IOException) {
            BillTableReadOutcome.Failure(
                reason = BillReadFailureReason.CORRUPT_ARCHIVE,
                message = "Unable to read XLSX archive: ${ex.message ?: "I/O error"}",
            )
        }
    }

    private fun validateArchiveInput(
        bytes: ByteArray,
        sheetIndex: Int,
        limits: XlsxLimits,
    ): BillTableReadOutcome.Failure? = when {
        sheetIndex < 0 -> BillTableReadOutcome.Failure(
            reason = BillReadFailureReason.MISSING_WORKSHEET,
            message = "Worksheet index must be >= 0, got $sheetIndex",
        )
        bytes.isEmpty() -> BillTableReadOutcome.Failure(
            reason = BillReadFailureReason.EMPTY_INPUT,
            message = "XLSX input is empty",
        )
        bytes.size > limits.maxArchiveBytes -> BillTableReadOutcome.Failure(
            reason = BillReadFailureReason.SECURITY_LIMIT_EXCEEDED,
            message = "XLSX archive size ${bytes.size} exceeds limit ${limits.maxArchiveBytes}",
        )
        !isZipContainer(bytes) -> BillTableReadOutcome.Failure(
            reason = BillReadFailureReason.CORRUPT_ARCHIVE,
            message = "Input is not a valid XLSX ZIP archive",
        )
        else -> null
    }

    private fun extractRelevantEntries(
        bytes: ByteArray,
        limits: XlsxLimits,
    ): Map<String, ByteArray> {
        val entries = linkedMapOf<String, ByteArray>()
        val archiveSize = bytes.size.toLong()
        var entryCount = 0
        var totalUncompressed = 0L

        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry: ZipEntry? = zis.nextEntry
            while (entry != null) {
                entryCount++
                if (entryCount > limits.maxEntries) {
                    throw XlsxSecurityLimitException("XLSX entry count exceeds limit ${limits.maxEntries}")
                }
                val normalizedName = normalizeEntryPath(entry.name)
                if (!entry.isDirectory) {
                    totalUncompressed += processZipEntry(
                        zis = zis,
                        entry = entry,
                        normalizedName = normalizedName,
                        limits = limits,
                        archiveSize = archiveSize,
                        priorTotalBytes = totalUncompressed,
                        entries = entries,
                    )
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        if (entryCount == 0) {
            throw ZipException("ZIP archive contains no entries")
        }
        return entries
    }

    private fun parseWorkbookEntries(
        entries: Map<String, ByteArray>,
        sheetIndex: Int,
        limits: XlsxLimits,
        factoryProvider: () -> SAXParserFactory,
    ): BillTableReadOutcome {
        val workbookMeta = findEntry(entries, WORKBOOK_PATH)?.let {
            XlsxXmlParsers.parseWorkbook(it, factoryProvider)
        }
        val relationships = findEntry(entries, WORKBOOK_RELS_PATH)?.let {
            XlsxXmlParsers.parseRelationships(it, factoryProvider)
        }.orEmpty()
        val resolvedSheet = XlsxSheetResolver.resolveSheet(workbookMeta, relationships, entries, sheetIndex)
            ?: return BillTableReadOutcome.Failure(
                reason = BillReadFailureReason.MISSING_WORKSHEET,
                message = "XLSX workbook does not contain worksheet at index $sheetIndex",
            )

        val sharedStrings = findEntry(entries, SHARED_STRINGS_PATH)?.let {
            XlsxXmlParsers.parseSharedStrings(it, limits.maxSharedStrings, factoryProvider)
        }.orEmpty()

        val rows = XlsxXmlParsers.parseWorksheet(
            xmlBytes = resolvedSheet.bytes,
            sharedStrings = sharedStrings,
            limits = limits,
            factoryProvider = factoryProvider,
        )
        return BillTableReadOutcome.Success(
            BillTableReadResult(
                format = BillImportFormat.XLSX,
                rows = rows,
                sheetName = resolvedSheet.name,
                usesDate1904 = workbookMeta?.usesDate1904 ?: false,
                sheetIndex = sheetIndex,
                sheetNames = resolvedSheet.allSheetNames,
            ),
        )
    }

    private fun normalizeEntryPath(rawName: String): String =
        XlsxSheetResolver.normalizeEntryPath(rawName)

    private fun findEntry(entries: Map<String, ByteArray>, path: String): ByteArray? =
        entries[path] ?: entries.entries.firstOrNull { it.key.equals(path, ignoreCase = true) }?.value

    private fun isRelevantXmlEntry(path: String): Boolean =
        path.equals(WORKBOOK_PATH, ignoreCase = true) ||
            path.equals(WORKBOOK_RELS_PATH, ignoreCase = true) ||
            path.equals(SHARED_STRINGS_PATH, ignoreCase = true) ||
            (path.startsWith("xl/worksheets/", ignoreCase = true) && path.endsWith(".xml", ignoreCase = true))

    private fun processZipEntry(
        zis: ZipInputStream,
        entry: ZipEntry,
        normalizedName: String,
        limits: XlsxLimits,
        archiveSize: Long,
        priorTotalBytes: Long,
        entries: MutableMap<String, ByteArray>,
    ): Long {
        val sink = if (isRelevantXmlEntry(normalizedName)) ByteArrayOutputStream() else null
        val entryBytes = streamBoundedEntry(
            zis = zis,
            entry = entry,
            entryName = normalizedName,
            limits = limits,
            archiveSize = archiveSize,
            priorTotalBytes = priorTotalBytes,
            sink = sink,
        )
        if (sink != null) {
            entries[normalizedName] = sink.toByteArray()
        }
        return entryBytes
    }

    /**
     * Streams a ZIP entry (storing into [sink] if relevant or discarding safely otherwise) while
     * enforcing entry size, total uncompressed size, and decompression ratio limits.
     */
    private fun streamBoundedEntry(
        zis: ZipInputStream,
        entry: ZipEntry,
        entryName: String,
        limits: XlsxLimits,
        archiveSize: Long,
        priorTotalBytes: Long,
        sink: ByteArrayOutputStream?,
    ): Long {
        if (entry.size > limits.maxEntryBytes) {
            throw XlsxSecurityLimitException(
                "XLSX entry '$entryName' declared size ${entry.size} exceeds limit ${limits.maxEntryBytes}",
            )
        }
        val buffer = ByteArray(READ_BUFFER_SIZE)
        var entryTotal = 0L
        while (true) {
            val read = zis.read(buffer)
            if (read == -1) break
            entryTotal += read.toLong()
            val cumulativeTotal = priorTotalBytes + entryTotal
            checkDecompressionBounds(
                entryName = entryName,
                entryTotal = entryTotal,
                cumulativeTotal = cumulativeTotal,
                entryCompressedSize = entry.compressedSize,
                archiveSize = archiveSize,
                limits = limits,
            )
            sink?.write(buffer, 0, read)
        }
        return entryTotal
    }

    private fun checkDecompressionBounds(
        entryName: String,
        entryTotal: Long,
        cumulativeTotal: Long,
        entryCompressedSize: Long,
        archiveSize: Long,
        limits: XlsxLimits,
    ) {
        val entryRatioExceeded = entryTotal > limits.minBytesForRatioCheck &&
            entryCompressedSize > 0L &&
            entryTotal / entryCompressedSize > limits.maxDecompressionRatio
        val archiveRatioExceeded = cumulativeTotal > limits.minBytesForRatioCheck &&
            archiveSize > 0L &&
            cumulativeTotal / archiveSize > limits.maxDecompressionRatio
        val violation = when {
            entryTotal > limits.maxEntryBytes ->
                "XLSX entry '$entryName' exceeds max uncompressed size ${limits.maxEntryBytes}"
            cumulativeTotal > limits.maxTotalUncompressedBytes ->
                "XLSX total uncompressed size exceeds limit ${limits.maxTotalUncompressedBytes}"
            entryRatioExceeded || archiveRatioExceeded ->
                "XLSX entry '$entryName' exceeds max decompression ratio ${limits.maxDecompressionRatio}:1"
            else -> null
        }
        if (violation != null) {
            throw XlsxSecurityLimitException(violation)
        }
    }
}

private data class ResolvedXlsxSheet(
    val name: String?,
    val bytes: ByteArray,
    val allSheetNames: List<String>,
)

private object XlsxSheetResolver {
    private const val DEFAULT_SHEET_PATH = "xl/worksheets/sheet1.xml"

    fun resolveSheet(
        workbookMeta: WorkbookMetadata?,
        relationships: Map<String, String>,
        entries: Map<String, ByteArray>,
        sheetIndex: Int,
    ): ResolvedXlsxSheet? {
        val declaredSheets = workbookMeta?.sheets.orEmpty()
        return if (declaredSheets.isNotEmpty()) {
            resolveDeclaredSheet(declaredSheets, relationships, entries, sheetIndex)
        } else {
            resolveFallbackSheet(entries, sheetIndex)
        }
    }

    fun normalizeEntryPath(rawName: String): String {
        val parts = rawName.replace('\\', '/').trimStart('/').split('/')
        val resolved = ArrayDeque<String>()
        for (part in parts) {
            when (part) {
                "", "." -> Unit
                ".." -> {
                    if (resolved.isEmpty()) {
                        throw XlsxSecurityLimitException("Illegal path traversal entry in XLSX archive: $rawName")
                    }
                    resolved.removeLast()
                }
                else -> resolved.addLast(part)
            }
        }
        return resolved.joinToString("/")
    }

    private fun resolveDeclaredSheet(
        declaredSheets: List<WorkbookSheetDescriptor>,
        relationships: Map<String, String>,
        entries: Map<String, ByteArray>,
        sheetIndex: Int,
    ): ResolvedXlsxSheet? {
        val descriptor = declaredSheets.getOrNull(sheetIndex) ?: return null
        val relTarget = descriptor.relId?.let(relationships::get)
        val resolvedFromRel = relTarget?.let(::resolveWorkbookRelativePath)
        val fallbackCandidates = if (sheetIndex == 0) {
            listOfNotNull(resolvedFromRel, DEFAULT_SHEET_PATH, firstWorksheetEntry(entries))
        } else {
            listOfNotNull(resolvedFromRel)
        }
        val matchedKey = fallbackCandidates.firstNotNullOfOrNull { candidate ->
            entries.keys.firstOrNull { it.equals(candidate, ignoreCase = true) }
        }
        val bytes = matchedKey?.let(entries::get) ?: return null
        return ResolvedXlsxSheet(
            name = descriptor.name.ifEmpty { null },
            bytes = bytes,
            allSheetNames = declaredSheets.map { it.name },
        )
    }

    private fun resolveFallbackSheet(
        entries: Map<String, ByteArray>,
        sheetIndex: Int,
    ): ResolvedXlsxSheet? {
        val worksheetKeys = entries.keys
            .filter { it.startsWith("xl/worksheets/", ignoreCase = true) && it.endsWith(".xml", ignoreCase = true) }
            .sortedWith(compareBy<String>({ !it.equals(DEFAULT_SHEET_PATH, ignoreCase = true) }, { it.lowercase() }))
        val matchedKey = worksheetKeys.getOrNull(sheetIndex) ?: return null
        val bytes = entries[matchedKey] ?: return null
        return ResolvedXlsxSheet(
            name = null,
            bytes = bytes,
            allSheetNames = emptyList(),
        )
    }

    private fun firstWorksheetEntry(entries: Map<String, ByteArray>): String? =
        entries.keys.firstOrNull {
            it.startsWith("xl/worksheets/", ignoreCase = true) && it.endsWith(".xml", ignoreCase = true)
        }

    private fun resolveWorkbookRelativePath(target: String): String {
        val cleaned = target.replace('\\', '/').trim()
        val combined = if (cleaned.startsWith("/")) cleaned.removePrefix("/") else "xl/$cleaned"
        return normalizeEntryPath(combined)
    }
}

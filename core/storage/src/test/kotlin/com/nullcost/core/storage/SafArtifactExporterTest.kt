package com.nullcost.core.storage

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SafArtifactExporterTest {
    @get:Rule
    val tempFolder: TemporaryFolder = TemporaryFolder()

    private val sampleTreeUri = "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FNullCost"

    private val samplePngV1: ByteArray = hexBytes("89 50 4E 47 0D 0A 1A 0A 00 00 00 0D 49 48 44 52 01")
    private val samplePngV2: ByteArray = hexBytes("89 50 4E 47 0D 0A 1A 0A 00 00 00 0D 49 48 44 52 02")
    private val sampleJpeg: ByteArray = hexBytes("FF D8 FF E0 00 10 4A 46")
    private val sampleWebp: ByteArray = hexBytes("52 49 46 46 24 00 00 00 57 45 42 50 56 50 38 20")

    private fun hexBytes(hex: String): ByteArray =
        hex.trim().split(' ').map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun exportChartPngSupportsWeeklyMonthlyYearlyAndStatsExportSlugWithAppendOnlyCollisions() {
        val gateway = FakeSafTreeGateway().apply {
            registerRoot(sampleTreeUri, displayName = "NullCost")
        }
        val manager = SafStorageManager(TestInMemorySafTreeUriStore(), gateway)
        assertTrue(manager.bindDirectory(sampleTreeUri).succeeded)
        val exporter = SafArtifactExporter(manager)

        // Weekly
        val weekly = exporter.exportChartPng(ChartExportPeriod.Weekly(2026, 1), samplePngV1)
        assertTrue(weekly.succeeded)
        assertEquals("stats_2026_W01.png", weekly.actualFileName)
        assertEquals("charts/stats_2026_W01.png", weekly.relativePath)
        assertEquals(samplePngV1.size.toLong(), weekly.bytesWritten)

        // Monthly
        val monthly = exporter.exportChartPng(ChartExportPeriod.Monthly(2026, 5), samplePngV1)
        assertTrue(monthly.succeeded)
        assertEquals("stats_2026_05.png", monthly.actualFileName)
        assertEquals("charts/stats_2026_05.png", monthly.relativePath)

        // Repeated monthly export appends _1 without overwriting first PNG
        val monthlyRepeat = exporter.exportChartPngBySlug("stats_2026_05", samplePngV2)
        assertTrue(monthlyRepeat.succeeded)
        assertEquals("stats_2026_05_1.png", monthlyRepeat.actualFileName)
        assertEquals("charts/stats_2026_05_1.png", monthlyRepeat.relativePath)
        assertArrayEquals(samplePngV1, gateway.readFileBytes(sampleTreeUri, listOf("charts"), "stats_2026_05.png"))
        assertArrayEquals(samplePngV2, gateway.readFileBytes(sampleTreeUri, listOf("charts"), "stats_2026_05_1.png"))

        // Yearly via slug (including optional .PNG suffix)
        val yearly = exporter.exportChartPngBySlug("stats_2025.PNG", samplePngV1)
        assertTrue(yearly.succeeded)
        assertEquals("stats_2025.png", yearly.actualFileName)

        // Weekly via lowercase slug normalized to canonical uppercase W
        val weeklySlug = exporter.exportChartPngBySlug("stats_2025_w53", samplePngV1)
        assertTrue(weeklySlug.succeeded)
        assertEquals("stats_2025_W53.png", weeklySlug.actualFileName)
    }

    @Test
    fun exportChartPngRejectsEmptyInvalidPngBytesAndOutOfRangePeriodsGracefully() {
        val gateway = FakeSafTreeGateway().apply {
            registerRoot(sampleTreeUri, displayName = "NullCost")
        }
        val manager = SafStorageManager(TestInMemorySafTreeUriStore(), gateway)
        assertTrue(manager.bindDirectory(sampleTreeUri).succeeded)
        val exporter = SafArtifactExporter(manager)

        val emptyBytes = exporter.exportChartPng(ChartExportPeriod.Monthly(2026, 5), ByteArray(0))
        assertFalse(emptyBytes.succeeded)
        assertEquals(SafHealthStatus.HEALTHY, emptyBytes.health.status)
        assertTrue(emptyBytes.errorMessage.orEmpty().contains("不能为空"))

        // JPEG bytes are not valid PNG
        val jpegAsPng = exporter.exportChartPng(ChartExportPeriod.Monthly(2026, 5), sampleJpeg)
        assertFalse(jpegAsPng.succeeded)
        assertTrue(jpegAsPng.errorMessage.orEmpty().contains("PNG"))

        // Truncated 8-byte PNG header with zero payload
        val truncatedPng = exporter.exportChartPng(
            ChartExportPeriod.Monthly(2026, 5),
            samplePngV1.copyOfRange(0, 8),
        )
        assertFalse(truncatedPng.succeeded)

        // Invalid month / year / ISO week / slug
        assertFalse(exporter.exportChartPng(ChartExportPeriod.Monthly(2026, 13), samplePngV1).succeeded)
        assertFalse(exporter.exportChartPng(ChartExportPeriod.Yearly(1969), samplePngV1).succeeded)
        assertFalse(exporter.exportChartPng(ChartExportPeriod.Weekly(2026, 0), samplePngV1).succeeded)
        assertFalse(exporter.exportChartPng(ChartExportPeriod.Weekly(2026, 54), samplePngV1).succeeded)
        assertFalse(exporter.exportChartPngBySlug("../stats_2026_05", samplePngV1).succeeded)
        assertFalse(exporter.exportChartPngBySlug("stats_2026_13", samplePngV1).succeeded)

        assertTrue(manager.listFileNames(StorageSubdirectory.CHARTS).isEmpty())
    }

    @Test
    fun exportReceiptStoresUnderReceiptsYearMonthSanitizesFileNamesAndHandlesCollisions() {
        val gateway = FakeSafTreeGateway().apply {
            registerRoot(sampleTreeUri, displayName = "NullCost")
        }
        val manager = SafStorageManager(TestInMemorySafTreeUriStore(), gateway)
        assertTrue(manager.bindDirectory(sampleTreeUri).succeeded)
        val exporter = SafArtifactExporter(manager)

        // JPEG with path traversal and uppercase .JPEG extension -> sanitized + normalized to .jpg
        val jpegResult = exporter.exportReceipt(
            ReceiptExportRequest(
                year = 2026,
                month = 5,
                fileName = "../../secret/wechat_pay.JPEG",
                imageBytes = sampleJpeg,
                mimeType = "image/jpeg",
            ),
        )
        assertTrue(jpegResult.succeeded)
        assertEquals("secret_wechat_pay.jpg", jpegResult.actualFileName)
        assertEquals("receipts/2026/05/secret_wechat_pay.jpg", jpegResult.relativePath)
        assertEquals(sampleJpeg.size.toLong(), jpegResult.bytesWritten)
        assertArrayEquals(
            sampleJpeg,
            gateway.readFileBytes(sampleTreeUri, listOf("receipts", "2026", "05"), "secret_wechat_pay.jpg"),
        )

        // Duplicate name gets append-only _1 suffix and preserves original
        val duplicateResult = exporter.exportReceipt(
            ReceiptExportRequest(
                year = 2026,
                month = 5,
                fileName = "../../secret/wechat_pay.jpg",
                imageBytes = sampleJpeg + byteArrayOf(0x01),
            ),
        )
        assertTrue(duplicateResult.succeeded)
        assertEquals("secret_wechat_pay_1.jpg", duplicateResult.actualFileName)
        assertEquals("receipts/2026/05/secret_wechat_pay_1.jpg", duplicateResult.relativePath)
        assertArrayEquals(
            sampleJpeg,
            gateway.readFileBytes(sampleTreeUri, listOf("receipts", "2026", "05"), "secret_wechat_pay.jpg"),
        )

        // WebP auto-detected from bytes, blank filename falls back to receipt.webp
        val webpResult = exporter.exportReceipt(
            date = LocalDate.of(2024, 12, 3),
            fileName = "   ...///   ",
            imageBytes = sampleWebp,
        )
        assertTrue(webpResult.succeeded)
        assertEquals("receipt.webp", webpResult.actualFileName)
        assertEquals("receipts/2024/12/receipt.webp", webpResult.relativePath)

        // Dot-containing stem without image extension preserves stem and appends .png
        val dottedStem = exporter.exportReceipt(
            date = LocalDate.of(2026, 5, 20),
            fileName = "receipt_2026.05.20",
            imageBytes = samplePngV1,
        )
        assertTrue(dottedStem.succeeded)
        assertEquals("receipt_2026.05.20.png", dottedStem.actualFileName)
        assertEquals("receipts/2026/05/receipt_2026.05.20.png", dottedStem.relativePath)

        // Overly long file name is capped to <= 120 chars while keeping .jpg extension
        val longName = SafArtifactExporter.normalizeReceiptFileName(
            rawFileName = "a".repeat(200) + ".jpeg",
            format = ReceiptImageFormat.JPEG,
        )
        assertTrue(longName.length <= 120)
        assertTrue(longName.endsWith(".jpg"))
    }

    @Test
    fun exportReceiptAndChartHandleUnboundReadOnlyUnsupportedMimeAndStreamFailures() {
        val gateway = FakeSafTreeGateway()
        val manager = SafStorageManager(TestInMemorySafTreeUriStore(), gateway)
        val exporter = SafArtifactExporter(manager)

        // NOT_BOUND
        val unboundChart = exporter.exportChartPng(ChartExportPeriod.Yearly(2026), samplePngV1)
        assertFalse(unboundChart.succeeded)
        assertEquals(SafHealthStatus.NOT_BOUND, unboundChart.health.status)
        assertNull(unboundChart.relativePath)

        val unboundReceipt = exporter.exportReceipt(
            date = LocalDate.of(2026, 5, 1),
            fileName = "shot.jpg",
            imageBytes = sampleJpeg,
        )
        assertFalse(unboundReceipt.succeeded)
        assertEquals(SafHealthStatus.NOT_BOUND, unboundReceipt.health.status)

        // Bind healthy root
        gateway.registerRoot(sampleTreeUri, displayName = "NullCost")
        assertTrue(manager.bindDirectory(sampleTreeUri).succeeded)

        // Empty receipt bytes, invalid year/month, unsupported MIME, unknown binary without format
        assertFalse(
            exporter.exportReceipt(
                ReceiptExportRequest(2026, 5, "empty.jpg", ByteArray(0)),
            ).succeeded,
        )
        assertFalse(
            exporter.exportReceipt(
                ReceiptExportRequest(2026, 0, "bad_month.jpg", sampleJpeg),
            ).succeeded,
        )
        assertFalse(
            exporter.exportReceipt(
                ReceiptExportRequest(2101, 5, "bad_year.jpg", sampleJpeg),
            ).succeeded,
        )
        val badMime = exporter.exportReceipt(
            ReceiptExportRequest(2026, 5, "doc.pdf", sampleJpeg, mimeType = "application/pdf"),
        )
        assertFalse(badMime.succeeded)
        assertTrue(badMime.errorMessage.orEmpty().contains("application/pdf"))

        val unknownBytes = exporter.exportReceipt(
            ReceiptExportRequest(2026, 5, "mystery", byteArrayOf(1, 2, 3, 4)),
        )
        assertFalse(unknownBytes.succeeded)

        // Read-only permission
        gateway.updatePersistedPermission(sampleTreeUri, read = true, write = false)
        val readOnlyReceipt = exporter.exportReceipt(
            date = LocalDate.of(2026, 5, 1),
            fileName = "shot.jpg",
            imageBytes = sampleJpeg,
        )
        assertFalse(readOnlyReceipt.succeeded)
        assertEquals(SafHealthStatus.READ_ONLY_PERMISSION, readOnlyReceipt.health.status)

        // Restore write permission; test null OutputStream & IOException
        gateway.updatePersistedPermission(sampleTreeUri, read = true, write = true)
        gateway.failOpenOutputStream = true
        val nullStream = exporter.exportChartPng(ChartExportPeriod.Yearly(2026), samplePngV1)
        assertFalse(nullStream.succeeded)
        assertNull(nullStream.relativePath)
        assertTrue(nullStream.errorMessage.orEmpty().contains("写入流"))

        gateway.failOpenOutputStream = false
        gateway.failWriteIoExceptionMessage = "写入中断"
        val ioFailure = exporter.exportReceipt(
            date = LocalDate.of(2026, 5, 1),
            fileName = "shot.png",
            imageBytes = samplePngV1,
        )
        assertFalse(ioFailure.succeeded)
        assertNull(ioFailure.relativePath)
        assertTrue(ioFailure.errorMessage.orEmpty().contains("写入中断"))
    }

    @Test
    fun androidSafTreeGatewayEndToEndPersistsChartsAndNestedReceiptsOnDisk() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val rootDir = tempFolder.newFolder("NullCostArtifactE2E")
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
            SharedPreferencesSafTreeUriStore(context, "test_artifact_e2e"),
            gateway,
        )
        assertTrue(manager.bindDirectory(treeUri.toString()).succeeded)
        val exporter = SafArtifactExporter(manager)

        val chartRes = exporter.exportChartPngBySlug("stats_2026_05", samplePngV1)
        assertTrue(chartRes.succeeded)
        val chartFile = File(rootDir, "charts/stats_2026_05.png")
        assertTrue(chartFile.exists())
        assertArrayEquals(samplePngV1, chartFile.readBytes())

        val receiptRes = exporter.exportReceipt(
            date = LocalDate.of(2026, 5, 18),
            fileName = "alipay_receipt.jpeg",
            imageBytes = sampleJpeg,
        )
        assertTrue(receiptRes.succeeded)
        assertEquals("receipts/2026/05/alipay_receipt.jpg", receiptRes.relativePath)
        val receiptFile = File(rootDir, "receipts/2026/05/alipay_receipt.jpg")
        assertTrue(receiptFile.exists())
        assertArrayEquals(sampleJpeg, receiptFile.readBytes())
    }

    @Test
    fun artifactRequestValueEqualityAndMissingSubdirAutoRecoveryWorkCleanly() {
        val reqA = ChartExportRequest(ChartExportPeriod.Monthly(2026, 5), samplePngV1.copyOf())
        val reqB = ChartExportRequest(ChartExportPeriod.Monthly(2026, 5), samplePngV1.copyOf())
        assertEquals(reqA, reqB)
        assertEquals(reqA.hashCode(), reqB.hashCode())

        val recA = ReceiptExportRequest(2026, 5, "shot.jpg", sampleJpeg.copyOf(), ReceiptImageFormat.JPEG)
        val recB = ReceiptExportRequest(2026, 5, "shot.jpg", sampleJpeg.copyOf(), ReceiptImageFormat.JPEG)
        assertEquals(recA, recB)
        assertEquals(recA.hashCode(), recB.hashCode())

        val gateway = FakeSafTreeGateway().apply {
            registerRoot(sampleTreeUri, displayName = "NullCost")
        }
        val manager = SafStorageManager(TestInMemorySafTreeUriStore(), gateway)
        assertTrue(manager.bindDirectory(sampleTreeUri).succeeded)
        gateway.simulateExternalSubdirectoryRemoval(sampleTreeUri, "charts")
        gateway.simulateExternalSubdirectoryRemoval(sampleTreeUri, "receipts")

        val exporter = SafArtifactExporter(manager)
        assertTrue(exporter.exportChartPng(reqA).succeeded)
        val receiptOut = exporter.exportReceipt(recA)
        assertTrue(receiptOut.succeeded)
        assertEquals(SafHealthStatus.HEALTHY, receiptOut.health.status)
        assertEquals("receipts/2026/05/shot.jpg", receiptOut.relativePath)
    }
}

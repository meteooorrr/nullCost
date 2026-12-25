package com.nullcost.feature.stats

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.model.Money
import com.nullcost.core.model.PeriodSummary
import com.nullcost.core.storage.ChartExportPeriod
import com.nullcost.core.storage.ReceiptImageFormat
import com.nullcost.core.storage.SafArtifactExporter
import com.nullcost.core.storage.SafDirectoryBinding
import com.nullcost.core.storage.SafDirectoryInfo
import com.nullcost.core.storage.SafDocumentHandle
import com.nullcost.core.storage.SafEnsureDirectoryResult
import com.nullcost.core.storage.SafHealthStatus
import com.nullcost.core.storage.SafPersistedPermission
import com.nullcost.core.storage.SafStorageManager
import com.nullcost.core.storage.SafTreeGateway
import com.nullcost.core.storage.SafTreeUriStore
import com.nullcost.core.storage.StorageDirectorySpec
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class StatsReportExportCoordinatorTest {
    private val fixedGeneratedAt = LocalDateTime.of(2026, 5, 18, 10, 15)

    @Test
    fun canonicalSpecAlignsAcrossWeekMonthYearAndCrossYearIsoWeek() {
        val monthSpec = StatsReportExportSpec.fromPeriod(StatsPeriodEngine.monthOf(2026, 5))
        assertEquals("stats_2026_05", monthSpec.exportSlug)
        assertEquals("stats_2026_05.png", monthSpec.fileName)
        assertEquals("charts/stats_2026_05.png", monthSpec.safRelativePath)
        assertEquals(ChartExportPeriod.Monthly(2026, 5), monthSpec.toChartExportPeriod())
        assertEquals(monthSpec.toChartExportPeriod(), ChartExportPeriod.fromExportSlug(monthSpec.exportSlug))

        val weekSpec = StatsReportExportSpec.fromPeriod(StatsPeriodEngine.isoWeekOf(2026, 18))
        assertEquals("stats_2026_W18", weekSpec.exportSlug)
        assertEquals("stats_2026_W18.png", weekSpec.fileName)
        assertEquals("charts/stats_2026_W18.png", weekSpec.safRelativePath)
        assertEquals(ChartExportPeriod.Weekly(2026, 18), weekSpec.toChartExportPeriod())
        assertEquals(weekSpec.toChartExportPeriod(), ChartExportPeriod.fromExportSlug(weekSpec.exportSlug))

        val yearSpec = StatsReportExportSpec.fromPeriod(StatsPeriodEngine.yearOf(2026))
        assertEquals("stats_2026", yearSpec.exportSlug)
        assertEquals("stats_2026.png", yearSpec.fileName)
        assertEquals("charts/stats_2026.png", yearSpec.safRelativePath)
        assertEquals(ChartExportPeriod.Yearly(2026), yearSpec.toChartExportPeriod())
        assertEquals(yearSpec.toChartExportPeriod(), ChartExportPeriod.fromExportSlug(yearSpec.exportSlug))

        // Cross-year ISO week 2024-12-30..2025-01-05 belongs to ISO week year 2025 W01
        val crossYearWeek = StatsPeriodEngine.weekOf(LocalDate.of(2024, 12, 31))
        val crossSpec = StatsReportExportSpec.fromPeriod(crossYearWeek)
        assertEquals("stats_2025_W01.png", crossSpec.fileName)
        assertEquals(ChartExportPeriod.Weekly(2025, 1), ChartExportPeriod.fromExportSlug(crossSpec.exportSlug))
    }

    @Test
    fun safChartsExportWritesValidAppendOnlyPngAndAppendsSuffixOnCollision() = runBlocking {
        val fixture = StatsTestSafFixture(bound = true)
        val coordinator = StatsReportExportCoordinator(
            safArtifactExporter = fixture.artifactExporter,
            renderDispatcher = Dispatchers.Unconfined,
            ioDispatcher = Dispatchers.Unconfined,
        )
        val request = sampleRequest(StatsPeriodEngine.monthOf(2026, 5))

        val first = coordinator.exportToSafCharts(request)
        assertTrue(first.succeeded)
        assertEquals(StatsReportExportTarget.SAF_CHARTS, first.target)
        assertEquals("stats_2026_05.png", first.fileName)
        assertEquals("charts/stats_2026_05.png", first.relativePath)
        assertEquals("已导出报表：charts/stats_2026_05.png", first.message)
        assertEquals(SafHealthStatus.HEALTHY, first.safHealth?.status)
        assertTrue(first.bytesWritten > 128L)

        val storedBytes = fixture.readChartsFile("stats_2026_05.png")
        assertNotNull(storedBytes)
        assertEquals(ReceiptImageFormat.PNG, ReceiptImageFormat.detectFromBytes(storedBytes!!))
        val decoded = BitmapFactory.decodeByteArray(storedBytes, 0, storedBytes.size)
        assertNotNull(decoded)
        decoded.recycle()

        // Second export for same period is strictly append-only (creates _1, preserves original)
        val second = coordinator.exportToSafCharts(request.copy(hideAmounts = true))
        assertTrue(second.succeeded)
        assertEquals("stats_2026_05_1.png", second.fileName)
        assertEquals("charts/stats_2026_05_1.png", second.relativePath)
        assertEquals("已导出报表（已隐藏金额）：charts/stats_2026_05_1.png", second.message)
        assertNotNull(fixture.readChartsFile("stats_2026_05.png"))
        assertNotNull(fixture.readChartsFile("stats_2026_05_1.png"))
    }

    @Test
    fun safChartsExportReturnsActionableErrorWhenNotBoundOrPermissionRevoked() = runBlocking {
        val unboundFixture = StatsTestSafFixture(bound = false)
        val unboundCoordinator = StatsReportExportCoordinator(
            safArtifactExporter = unboundFixture.artifactExporter,
            renderDispatcher = Dispatchers.Unconfined,
            ioDispatcher = Dispatchers.Unconfined,
        )

        val unboundOutcome = unboundCoordinator.exportToSafCharts(sampleRequest(StatsPeriodEngine.yearOf(2026)))
        assertFalse(unboundOutcome.succeeded)
        assertNull(unboundOutcome.relativePath)
        assertEquals(SafHealthStatus.NOT_BOUND, unboundOutcome.safHealth?.status)
        assertTrue(unboundOutcome.message.contains("尚未绑定公开存储目录"))

        val revokedFixture = StatsTestSafFixture(bound = true)
        revokedFixture.revokePermissions()
        val revokedCoordinator = StatsReportExportCoordinator(
            safArtifactExporter = revokedFixture.artifactExporter,
            renderDispatcher = Dispatchers.Unconfined,
            ioDispatcher = Dispatchers.Unconfined,
        )
        val revokedOutcome = revokedCoordinator.exportToSafCharts(
            sampleRequest(StatsPeriodEngine.isoWeekOf(2026, 18)),
        )
        assertFalse(revokedOutcome.succeeded)
        assertEquals(SafHealthStatus.PERMISSION_REVOKED, revokedOutcome.safHealth?.status)
        assertTrue(revokedOutcome.message.contains("目录授权已失效"))

        // Null SAF exporter returns clear fallback hint
        val noSafCoordinator = StatsReportExportCoordinator(
            safArtifactExporter = null,
            renderDispatcher = Dispatchers.Unconfined,
            ioDispatcher = Dispatchers.Unconfined,
        )
        val noSafOutcome = noSafCoordinator.exportToSafCharts(sampleRequest(StatsPeriodEngine.monthOf(2026, 5)))
        assertFalse(noSafOutcome.succeeded)
        assertTrue(noSafOutcome.message.contains("另存为 PNG"))
    }

    @Test
    fun systemSaveSinkHandlesSuccessAndFailureGracefully() = runBlocking {
        val coordinator = StatsReportExportCoordinator(
            renderDispatcher = Dispatchers.Unconfined,
            ioDispatcher = Dispatchers.Unconfined,
        )
        val request = sampleRequest(StatsPeriodEngine.isoWeekOf(2026, 18), hideAmounts = true)
        var capturedSpec: StatsReportExportSpec? = null
        var capturedBytes: ByteArray? = null

        val success = coordinator.exportToSystemSave(
            request = request,
            sink = StatsReportSystemSaveSink { spec, bytes ->
                capturedSpec = spec
                capturedBytes = bytes
                Result.success(spec.fileName)
            },
        )
        assertTrue(success.succeeded)
        assertEquals(StatsReportExportTarget.SYSTEM_SAVE, success.target)
        assertEquals("stats_2026_W18.png", capturedSpec?.fileName)
        assertEquals(ReceiptImageFormat.PNG, ReceiptImageFormat.detectFromBytes(capturedBytes!!))
        assertEquals("已保存报表（已隐藏金额）：stats_2026_W18.png", success.message)

        val failure = coordinator.exportToSystemSave(
            request = request,
            sink = StatsReportSystemSaveSink { _, _ ->
                Result.failure(IOException("磁盘空间不足"))
            },
        )
        assertFalse(failure.succeeded)
        assertEquals(0L, failure.bytesWritten)
        assertTrue(failure.message.contains("保存报表失败"))
        assertTrue(failure.message.contains("磁盘空间不足"))
    }

    @Test
    fun exportControllerGuardsAgainstDoubleTapsWhileExportIsInFlight() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val sinkCalls = AtomicInteger(0)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val coordinator = StatsReportExportCoordinator(
                renderDispatcher = Dispatchers.Default,
                ioDispatcher = Dispatchers.Default,
            )
            val controller = StatsReportExportController(
                scope = scope,
                coordinator = coordinator,
                generatedAtProvider = { fixedGeneratedAt },
            )
            val uiState = sampleUiState(StatsPeriodEngine.monthOf(2026, 5))
            val blockingSink = StatsReportSystemSaveSink { spec, _ ->
                sinkCalls.incrementAndGet()
                started.complete(Unit)
                gate.await()
                Result.success(spec.fileName)
            }

            controller.handle(StatsExportAction.OpenDialog(defaultMaskAmounts = false), uiState)
            assertTrue(controller.state.value.isDialogOpen)

            // Rapid double-tap on export
            controller.handle(StatsExportAction.ExportToSystemSave(sink = blockingSink), uiState)
            controller.handle(StatsExportAction.ExportToSystemSave(sink = blockingSink), uiState)

            withTimeout(5_000L) { started.await() }
            assertTrue(controller.state.value.isExporting)
            // Dismissing while exporting is ignored
            controller.handle(StatsExportAction.DismissDialog, uiState)
            assertTrue(controller.state.value.isDialogOpen)

            gate.complete(Unit)
            val settled = withTimeout(5_000L) {
                controller.state.first { !it.isExporting && it.statusMessage != null }
            }
            assertEquals(1, sinkCalls.get())
            assertFalse(settled.isDialogOpen)
            assertEquals(true, settled.lastExportSucceeded)
            assertEquals("已保存报表：stats_2026_05.png", settled.statusMessage)

            // Consuming status message clears it cleanly
            controller.handle(StatsExportAction.ConsumeStatusMessage(settled.statusMessageId), uiState)
            assertNull(controller.state.value.statusMessage)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun controllerPreservesPendingSystemSaveSnapshotAcrossUiChangesAndClearsOnCancelOrError() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val coordinator = StatsReportExportCoordinator(
                renderDispatcher = Dispatchers.Unconfined,
                ioDispatcher = Dispatchers.Unconfined,
            )
            val controller = StatsReportExportController(
                scope = scope,
                coordinator = coordinator,
                generatedAtProvider = { fixedGeneratedAt },
            )
            val mayUiState = sampleUiState(StatsPeriodEngine.monthOf(2026, 5))
            val juneUiState = sampleUiState(StatsPeriodEngine.monthOf(2026, 6))

            controller.handle(StatsExportAction.OpenDialog(defaultMaskAmounts = true), mayUiState)
            val launchedSpecs = mutableListOf<StatsReportExportSpec>()
            controller.handle(
                StatsExportAction.BeginSystemSavePicker { spec -> launchedSpecs.add(spec) },
                mayUiState,
            )
            // Duplicate launch while picker is awaiting result is ignored
            controller.handle(
                StatsExportAction.BeginSystemSavePicker { spec -> launchedSpecs.add(spec) },
                juneUiState,
            )
            assertEquals(1, launchedSpecs.size)
            assertEquals("stats_2026_05.png", launchedSpecs.single().fileName)
            assertTrue(controller.state.value.isAwaitingSystemSavePicker)

            // Complete picker after UI period changed -> preserved May + masked snapshot is still exported
            var exportedSpec: StatsReportExportSpec? = null
            controller.handle(
                StatsExportAction.CompleteSystemSavePicker(
                    sink = StatsReportSystemSaveSink { spec, _ ->
                        exportedSpec = spec
                        Result.success(spec.fileName)
                    },
                ),
                juneUiState,
            )
            val completed = withTimeout(5_000L) {
                controller.state.first { !it.isExporting && it.statusMessage != null }
            }
            assertEquals("stats_2026_05.png", exportedSpec?.fileName)
            assertFalse(completed.isAwaitingSystemSavePicker)
            assertEquals("已保存报表（已隐藏金额）：stats_2026_05.png", completed.statusMessage)

            // Cancel picker silently clears pending state with no error snackbar
            controller.handle(StatsExportAction.ConsumeStatusMessage(completed.statusMessageId), juneUiState)
            controller.handle(StatsExportAction.OpenDialog(defaultMaskAmounts = false), juneUiState)
            controller.handle(StatsExportAction.BeginSystemSavePicker {}, juneUiState)
            assertTrue(controller.state.value.isAwaitingSystemSavePicker)
            controller.handle(StatsExportAction.CancelSystemSavePicker(), juneUiState)
            assertFalse(controller.state.value.isAwaitingSystemSavePicker)
            assertNull(controller.state.value.statusMessage)

            // Cancel picker with error message (ActivityNotFoundException path) surfaces snackbar
            controller.handle(StatsExportAction.BeginSystemSavePicker {}, juneUiState)
            controller.handle(
                StatsExportAction.CancelSystemSavePicker(errorMessage = "当前设备未找到系统文件保存应用"),
                juneUiState,
            )
            assertFalse(controller.state.value.isAwaitingSystemSavePicker)
            assertFalse(controller.state.value.isDialogOpen)
            assertEquals("当前设备未找到系统文件保存应用", controller.state.value.statusMessage)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun writePngBytesToUriPrefersTruncatingWtModeAndFallsBackToWWhenUnsupported() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val wtFile = File.createTempFile("nullcost_wt_test_", ".png", context.cacheDir)
        val fallbackFile = File.createTempFile("nullcost_w_fallback_", ".png", context.cacheDir)
        try {
            // Pre-fill larger content to verify "wt" truncates without leaving trailing bytes
            wtFile.writeBytes(ByteArray(256) { 0x5A })
            fallbackFile.writeBytes(ByteArray(256) { 0x5A })

            val authority = "com.nullcost.feature.stats.test.export"
            TestWritableUriContentProvider.targetFiles = mapOf(
                "/wt" to wtFile,
                "/fallback" to fallbackFile,
            )
            TestWritableUriContentProvider.rejectWtPaths = setOf("/fallback")
            TestWritableUriContentProvider.requestedModes.clear()
            Robolectric.setupContentProvider(TestWritableUriContentProvider::class.java, authority)

            val payload = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4)
            val spec = StatsReportExportSpec.fromPeriod(StatsPeriodEngine.monthOf(2026, 5))

            val wtResult = StatsReportExportCoordinator.writePngBytesToUri(
                context = context,
                uri = Uri.parse("content://$authority/wt"),
                spec = spec,
                pngBytes = payload,
            )
            assertTrue(wtResult.isSuccess)
            assertEquals(listOf("wt"), TestWritableUriContentProvider.requestedModes)
            assertArrayEquals(payload, wtFile.readBytes())

            TestWritableUriContentProvider.requestedModes.clear()
            val fallbackResult = StatsReportExportCoordinator.writePngBytesToUri(
                context = context,
                uri = Uri.parse("content://$authority/fallback"),
                spec = spec,
                pngBytes = payload,
            )
            assertTrue(fallbackResult.isSuccess)
            assertEquals(listOf("wt", "w"), TestWritableUriContentProvider.requestedModes)
            assertArrayEquals(payload, fallbackFile.readBytes())
        } finally {
            wtFile.delete()
            fallbackFile.delete()
        }
    }

    private fun sampleRequest(
        period: StatsPeriod,
        hideAmounts: Boolean = false,
    ): StatsReportRenderRequest = StatsReportRenderRequest(
        period = period,
        summary = PeriodSummary(
            totalIncome = Money.ofCents(100_000L),
            totalExpense = Money.ofCents(45_000L),
            netBalance = Money.ofCents(55_000L),
            transactionCount = 4,
        ),
        hideAmounts = hideAmounts,
        generatedAt = fixedGeneratedAt,
    )

    private fun sampleUiState(period: StatsPeriod): StatsUiState = StatsUiState(
        isLoading = false,
        granularity = period.granularity,
        selectedPeriod = period,
        today = LocalDate.of(2026, 5, 18),
        summary = PeriodSummary(
            totalIncome = Money.ofCents(100_000L),
            totalExpense = Money.ofCents(45_000L),
            netBalance = Money.ofCents(55_000L),
            transactionCount = 4,
        ),
    )
}

/**
 * Lightweight in-memory SAF fixture wiring real [SafStorageManager] + [SafArtifactExporter]
 * for `:feature:stats` tests without crossing module test source boundaries.
 */
internal class StatsTestSafFixture(bound: Boolean) {
    private val rootUri = "content://com.nullcost.test/tree/NullCost"
    private val store = object : SafTreeUriStore {
        private var current: SafDirectoryBinding? = null
        override fun readBinding(): SafDirectoryBinding? = current
        override fun saveBinding(binding: SafDirectoryBinding) {
            current = binding
        }

        override fun clearBinding() {
            current = null
        }
    }

    private val filesByName = LinkedHashMap<String, ByteArray>()
    private val filesByUri = LinkedHashMap<String, String>()
    private var hasReadPermission = bound
    private var hasWritePermission = bound

    private val gateway = object : SafTreeGateway {
        override fun buildOpenDocumentTreeIntent(initialTreeUri: Uri?): Intent =
            Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)

        override fun takePersistableReadWritePermission(treeUriString: String): Boolean {
            hasReadPermission = true
            hasWritePermission = true
            return true
        }

        override fun getPersistedPermissions(): List<SafPersistedPermission> =
            if (hasReadPermission || hasWritePermission) {
                listOf(SafPersistedPermission(rootUri, hasReadPermission, hasWritePermission))
            } else {
                emptyList()
            }

        override fun inspectRootDirectory(treeUriString: String): SafDirectoryInfo =
            SafDirectoryInfo(
                uriString = treeUriString,
                displayName = "NullCost",
                exists = true,
                isDirectory = true,
                canRead = hasReadPermission,
                canWrite = hasWritePermission,
            )

        override fun inspectDirectChildren(treeUriString: String): List<SafDirectoryInfo> =
            StorageDirectorySpec.REQUIRED_SUBDIRECTORIES.map { dir ->
                SafDirectoryInfo(
                    uriString = "$treeUriString/$dir",
                    displayName = dir,
                    exists = true,
                    isDirectory = true,
                    canRead = hasReadPermission,
                    canWrite = hasWritePermission,
                )
            }

        override fun findDirectory(treeUriString: String, pathSegments: List<String>): SafDirectoryInfo =
            SafDirectoryInfo(
                uriString = "$treeUriString/${pathSegments.joinToString("/")}",
                displayName = pathSegments.lastOrNull() ?: "NullCost",
                exists = true,
                isDirectory = true,
                canRead = hasReadPermission,
                canWrite = hasWritePermission,
            )

        override fun ensureDirectoryPath(
            treeUriString: String,
            pathSegments: List<String>,
        ): SafEnsureDirectoryResult = SafEnsureDirectoryResult(
            directory = findDirectory(treeUriString, pathSegments),
            createdSegments = emptyList(),
        )

        override fun listChildNames(treeUriString: String, pathSegments: List<String>): Set<String> =
            filesByName.keys.toSet()

        override fun createAppendOnlyFile(
            treeUriString: String,
            directorySegments: List<String>,
            desiredFileName: String,
            mimeType: String,
        ): SafDocumentHandle {
            val unique = StorageDirectorySpec.resolveUniqueAppendOnlyFileName(
                desiredFileName = desiredFileName,
                existingFileNames = filesByName.keys,
            )
            val uri = "$treeUriString/${directorySegments.joinToString("/")}/$unique"
            filesByName[unique] = ByteArray(0)
            filesByUri[uri] = unique
            return SafDocumentHandle(
                uriString = uri,
                displayName = unique,
                mimeType = mimeType,
                relativePath = (directorySegments + unique).joinToString("/"),
            )
        }

        override fun openInputStream(documentUriString: String): InputStream? {
            val name = filesByUri[documentUriString] ?: return null
            return filesByName[name]?.let { ByteArrayInputStream(it) }
        }

        override fun openOutputStream(documentUriString: String): OutputStream? {
            val name = filesByUri[documentUriString] ?: return null
            return object : ByteArrayOutputStream() {
                override fun close() {
                    super.close()
                    filesByName[name] = toByteArray()
                }
            }
        }
    }

    val storageManager: SafStorageManager = SafStorageManager(
        treeUriStore = store,
        gateway = gateway,
        clockMillis = { 1_750_000_000_000L },
    )

    val artifactExporter: SafArtifactExporter = SafArtifactExporter(storageManager = storageManager)

    init {
        if (bound) {
            storageManager.bindDirectory(rootUri)
        }
    }

    fun revokePermissions() {
        hasReadPermission = false
        hasWritePermission = false
    }

    fun readChartsFile(fileName: String): ByteArray? = filesByName[fileName]?.copyOf()
}

internal class TestWritableUriContentProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String = StatsReportExportSpec.PNG_MIME_TYPE

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        requestedModes.add(mode)
        val path = requireNotNull(uri.path) { "Missing path" }
        require(!(mode == "wt" && path in rejectWtPaths)) { "Unsupported mode: wt" }
        val file = requireNotNull(targetFiles[path]) { "Unknown path: $path" }
        val pfdMode = ParcelFileDescriptor.MODE_WRITE_ONLY or
            ParcelFileDescriptor.MODE_CREATE or
            ParcelFileDescriptor.MODE_TRUNCATE
        return ParcelFileDescriptor.open(file, pfdMode)
    }

    companion object {
        var targetFiles: Map<String, File> = emptyMap()
        var rejectWtPaths: Set<String> = emptySet()
        val requestedModes: MutableList<String> = mutableListOf()
    }
}

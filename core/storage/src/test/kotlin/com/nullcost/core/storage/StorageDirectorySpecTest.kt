package com.nullcost.core.storage

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageDirectorySpecTest {
    @Test
    fun requiredSubdirectoriesAndEnumMatchCanonicalLayout() {
        assertEquals("NullCost", StorageDirectorySpec.RECOMMENDED_ROOT_NAME)
        assertEquals("Documents/NullCost", StorageDirectorySpec.RECOMMENDED_ROOT_RELATIVE_PATH)
        assertEquals(
            listOf("records", "backups", "charts", "imports", "receipts"),
            StorageDirectorySpec.REQUIRED_SUBDIRECTORIES,
        )
        assertEquals(
            StorageDirectorySpec.REQUIRED_SUBDIRECTORIES,
            StorageSubdirectory.entries.map { it.directoryName },
        )
        StorageSubdirectory.entries.forEach { subdir ->
            assertTrue(subdir.displayLabel.isNotBlank())
            assertTrue(subdir.purposeDescription.isNotBlank())
            assertEquals(subdir, StorageSubdirectory.fromDirectoryName(subdir.directoryName))
        }
        assertNull(StorageSubdirectory.fromDirectoryName("unknown"))
    }

    @Test
    fun yearlyCsvFileNameValidatesSupportedYearRange() {
        assertEquals("1970.csv", StorageDirectorySpec.yearlyCsvFileName(1970))
        assertEquals("2026.csv", StorageDirectorySpec.yearlyCsvFileName(2026))
        assertEquals("2100.csv", StorageDirectorySpec.yearlyCsvFileName(2100))

        assertThrowsIllegalArgument { StorageDirectorySpec.yearlyCsvFileName(1969) }
        assertThrowsIllegalArgument { StorageDirectorySpec.yearlyCsvFileName(2101) }
    }

    @Test
    fun backupBundleFileNameFormatsTimestampZeroPadded() {
        val timestamp = LocalDateTime.of(2026, 5, 7, 8, 9, 4)
        assertEquals(
            "nullcost_backup_20260507_080904.zip",
            StorageDirectorySpec.backupBundleFileName(timestamp),
        )
        assertThrowsIllegalArgument {
            StorageDirectorySpec.backupBundleFileName(LocalDateTime.of(1960, 1, 1, 0, 0, 0))
        }
    }

    @Test
    fun chartFileNamesFollowCanonicalWeeklyMonthlyYearlyConventions() {
        assertEquals("stats_2026_05.png", StorageDirectorySpec.monthlyChartFileName(2026, 5))
        assertEquals("stats_2026_12.png", StorageDirectorySpec.monthlyChartFileName(2026, 12))
        assertEquals("stats_2026.png", StorageDirectorySpec.yearlyChartFileName(2026))
        assertEquals("stats_2026_W01.png", StorageDirectorySpec.weeklyChartFileName(2026, 1))
        assertEquals("stats_2026_W53.png", StorageDirectorySpec.weeklyChartFileName(2026, 53))

        assertThrowsIllegalArgument { StorageDirectorySpec.monthlyChartFileName(2026, 0) }
        assertThrowsIllegalArgument { StorageDirectorySpec.monthlyChartFileName(2026, 13) }
        assertThrowsIllegalArgument { StorageDirectorySpec.yearlyChartFileName(1800) }
        assertThrowsIllegalArgument { StorageDirectorySpec.weeklyChartFileName(2026, 0) }
        assertThrowsIllegalArgument { StorageDirectorySpec.weeklyChartFileName(2026, 54) }
    }

    @Test
    fun receiptDirectorySegmentsAndRelativePathsNormalizeAndSanitize() {
        assertEquals(
            listOf("receipts", "2026", "05"),
            StorageDirectorySpec.receiptDirectorySegments(2026, 5),
        )
        assertEquals(
            listOf("2026", "05"),
            StorageDirectorySpec.receiptNestedSegments(2026, 5),
        )
        assertEquals(
            "receipts/2026/05/wechat_pay.png",
            StorageDirectorySpec.receiptRelativePath(2026, 5, "wechat_pay.png"),
        )
        assertEquals(
            "receipts/2026/05/secret_receipt.png",
            StorageDirectorySpec.receiptRelativePath(2026, 5, "../../secret/receipt.png"),
        )
        assertEquals(
            "receipts/2026/05/receipt",
            StorageDirectorySpec.receiptRelativePath(2026, 5, "   ...   "),
        )
        assertThrowsIllegalArgument { StorageDirectorySpec.receiptDirectorySegments(2026, 13) }
    }

    @Test
    fun sanitizeFileNameRemovesTraversalIllegalAndControlChars() {
        assertEquals(
            "etc_passwd.png",
            StorageDirectorySpec.sanitizeFileName("../../etc/passwd.png"),
        )
        assertEquals(
            "a_b_c.jpg",
            StorageDirectorySpec.sanitizeFileName("""..\a\b\c.jpg"""),
        )
        assertEquals(
            "a_b_c_d_e_f_g_h.txt",
            StorageDirectorySpec.sanitizeFileName("""a:b*c?d"e<f>g|h.txt"""),
        )
        assertEquals(
            "cleanname.png",
            StorageDirectorySpec.sanitizeFileName("clean\u0000\n\r\tname.png"),
        )
        assertEquals(
            "微信支付_2026年5月.png",
            StorageDirectorySpec.sanitizeFileName("  .微信支付_2026年5月.png.  "),
        )
        assertEquals(
            "fallback",
            StorageDirectorySpec.sanitizeFileName("  ....///\\\\  ", fallbackBaseName = "fallback"),
        )
        assertEquals(
            "file",
            StorageDirectorySpec.sanitizeFileName("...", fallbackBaseName = "..."),
        )

        val longName = "a".repeat(200) + ".png"
        val sanitizedLong = StorageDirectorySpec.sanitizeFileName(longName)
        assertTrue(sanitizedLong.length <= 120)
        assertTrue(sanitizedLong.endsWith(".png"))
        assertFalse(sanitizedLong.contains(".."))

        // Extension >= 120 chars must still obey max length cap (F-025-N3)
        val hugeExtensionName = "a." + "x".repeat(150)
        val sanitizedHugeExt = StorageDirectorySpec.sanitizeFileName(hugeExtensionName)
        assertEquals(120, sanitizedHugeExt.length)
        assertTrue(sanitizedHugeExt.startsWith("a.xxx"))

        val boundaryExtensionName = "a." + "x".repeat(119)
        val sanitizedBoundaryExt = StorageDirectorySpec.sanitizeFileName(boundaryExtensionName)
        assertEquals(120, sanitizedBoundaryExt.length)

        val justUnderMaxExtensionName = "abc." + "x".repeat(118)
        val sanitizedJustUnder = StorageDirectorySpec.sanitizeFileName(justUnderMaxExtensionName)
        assertEquals(120, sanitizedJustUnder.length)
        assertTrue(sanitizedJustUnder.endsWith("." + "x".repeat(118)))
    }

    @Test
    fun resolveUniqueAppendOnlyFileNameAvoidsCollisionsCaseInsensitively() {
        assertEquals(
            "stats_2026_05.png",
            StorageDirectorySpec.resolveUniqueAppendOnlyFileName("stats_2026_05.png", emptySet()),
        )
        assertEquals(
            "stats_2026_05_1.png",
            StorageDirectorySpec.resolveUniqueAppendOnlyFileName(
                desiredFileName = "stats_2026_05.png",
                existingFileNames = setOf("stats_2026_05.png"),
            ),
        )
        assertEquals(
            "stats_2026_05_3.png",
            StorageDirectorySpec.resolveUniqueAppendOnlyFileName(
                desiredFileName = "stats_2026_05.png",
                existingFileNames = setOf(
                    "STATS_2026_05.PNG",
                    "stats_2026_05_1.png",
                    "Stats_2026_05_2.png",
                ),
            ),
        )
        assertEquals(
            "archive_2",
            StorageDirectorySpec.resolveUniqueAppendOnlyFileName(
                desiredFileName = "archive",
                existingFileNames = setOf("archive", "archive_1"),
            ),
        )
    }

    private fun assertThrowsIllegalArgument(block: () -> Unit) {
        var threw = false
        try {
            block()
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue("Expected IllegalArgumentException to be thrown", threw)
    }
}

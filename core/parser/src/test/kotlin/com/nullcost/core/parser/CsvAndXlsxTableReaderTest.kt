package com.nullcost.core.parser

import com.nullcost.core.model.Money
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.time.LocalDateTime
import java.util.zip.ZipInputStream
import javax.xml.parsers.ParserConfigurationException
import javax.xml.parsers.SAXParser
import javax.xml.parsers.SAXParserFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.xml.sax.SAXNotRecognizedException
import org.xml.sax.SAXNotSupportedException
import org.xml.sax.XMLReader
import org.xml.sax.helpers.DefaultHandler

class CsvAndXlsxTableReaderTest {
    @Test
    fun `csv reader strips utf8 bom handles rfc4180 quotes multiline cells and accurate line numbers`() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        val content = "col1,col2,col3\r\n" +
            "\"hello, world\",\"line1\r\nline2\",\"quote \"\"ok\"\"\"\r\n" +
            "plain,27\"显示器,4200001234\t\n"
        val bytes = bom + content.toByteArray(Charsets.UTF_8)

        val outcome = CsvTableReader.read(bytes)
        assertTrue(outcome is BillTableReadOutcome.Success)
        val table = (outcome as BillTableReadOutcome.Success).table
        assertEquals(BillImportFormat.CSV, table.format)
        assertEquals(3, table.rows.size)

        assertEquals(1, table.rows[0].rowNumber)
        assertEquals(listOf("col1", "col2", "col3"), table.rows[0].cells)

        assertEquals(2, table.rows[1].rowNumber)
        assertEquals(listOf("hello, world", "line1\nline2", "quote \"ok\""), table.rows[1].cells)

        // Line 2 spanned lines 2..3, so the next logical row starts at physical line 4.
        assertEquals(4, table.rows[2].rowNumber)
        assertEquals(listOf("plain", "27\"显示器", "4200001234\t"), table.rows[2].cells)
    }

    @Test
    fun `csv reader rejects empty input unclosed quotes and exceeded limits`() {
        val empty = CsvTableReader.read(ByteArray(0))
        assertEquals(BillReadFailureReason.EMPTY_INPUT, (empty as BillTableReadOutcome.Failure).reason)

        val unclosed = CsvTableReader.read("a,b\n\"unterminated,field")
        assertEquals(BillReadFailureReason.MALFORMED_CSV, (unclosed as BillTableReadOutcome.Failure).reason)

        val tooManyRows = CsvTableReader.read("a\nb\nc\n", CsvLimits(maxRows = 2))
        assertEquals(
            BillReadFailureReason.SECURITY_LIMIT_EXCEEDED,
            (tooManyRows as BillTableReadOutcome.Failure).reason,
        )

        val asciiTooLong = CsvTableReader.read("a,b,c,d,e", CsvLimits(maxBytes = 5))
        assertEquals(
            BillReadFailureReason.SECURITY_LIMIT_EXCEEDED,
            (asciiTooLong as BillTableReadOutcome.Failure).reason,
        )

        // 4 CJK chars = 12 UTF-8 bytes > maxBytes = 10
        val utf8TooLong = CsvTableReader.read("微信账单", CsvLimits(maxBytes = 10))
        assertEquals(
            BillReadFailureReason.SECURITY_LIMIT_EXCEEDED,
            (utf8TooLong as BillTableReadOutcome.Failure).reason,
        )
    }

    @Test
    fun `xlsx reader supports rich sharedStrings inlineStr formula booleans sparse columns and custom path`() {
        val bytes = XlsxTestWorkbookBuilder.buildWorkbook(
            sheetName = "账单页",
            sheetTarget = "worksheets/sheet2.xml",
            usesDate1904 = true,
            rows = listOf(
                XlsxTestWorkbookBuilder.TestRow(
                    rowNumber = 1,
                    cellsByColumn = mapOf(
                        "A" to XlsxTestWorkbookBuilder.TestCell.RichShared(
                            runs = listOf("微信", "支付", "账单"),
                            phoneticRuns = listOf("IGNORED_FURIGANA"),
                        ),
                        "C" to XlsxTestWorkbookBuilder.TestCell.Inline("内联文本"),
                        "F" to XlsxTestWorkbookBuilder.TestCell.FormulaString("公式结果"),
                        "AA" to XlsxTestWorkbookBuilder.TestCell.Bool(true),
                    ),
                ),
                XlsxTestWorkbookBuilder.TestRow(
                    rowNumber = 5,
                    cellsByColumn = mapOf(
                        "B" to XlsxTestWorkbookBuilder.TestCell.Numeric("1280.5"),
                    ),
                ),
            ),
        )

        val outcome = XlsxSheetReader.readFirstSheet(bytes)
        assertTrue(outcome is BillTableReadOutcome.Success)
        val table = (outcome as BillTableReadOutcome.Success).table
        assertEquals(BillImportFormat.XLSX, table.format)
        assertEquals("账单页", table.sheetName)
        assertTrue(table.usesDate1904)
        assertEquals(2, table.rows.size)

        val row1 = table.rows[0]
        assertEquals(1, row1.rowNumber)
        assertEquals("微信支付账单", row1.cells[0])
        assertEquals("", row1.cells[1])
        assertEquals("内联文本", row1.cells[2])
        assertEquals("", row1.cells[3])
        assertEquals("", row1.cells[4])
        assertEquals("公式结果", row1.cells[5])
        assertEquals("TRUE", row1.cells[26])

        val row5 = table.rows[1]
        assertEquals(5, row5.rowNumber)
        assertEquals("", row5.cells[0])
        assertEquals("1280.5", row5.cells[1])
    }

    @Test
    fun `xlsx reader falls back to sheet1 xml when workbook metadata is absent`() {
        val bytes = XlsxTestWorkbookBuilder.buildWorkbook(
            includeWorkbookAndRels = false,
            rows = listOf(
                XlsxTestWorkbookBuilder.TestRow(
                    rowNumber = 1,
                    cellsByColumn = mapOf("A" to XlsxTestWorkbookBuilder.TestCell.Inline("hello")),
                ),
            ),
        )
        val outcome = XlsxSheetReader.readFirstSheet(bytes)
        assertTrue(outcome is BillTableReadOutcome.Success)
        assertEquals("hello", (outcome as BillTableReadOutcome.Success).table.rows[0].cells[0])
    }

    @Test
    fun `xlsx reader rejects xxe doctype payloads zip bomb limits path traversal and corrupt archives`() {
        val xxeWorksheet = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE foo [ <!ENTITY xxe SYSTEM "file:///etc/passwd"> ]>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData><row r="1"><c r="A1" t="inlineStr"><is><t>&xxe;</t></is></c></row></sheetData>
            </worksheet>
        """.trimIndent()
        val xxeBytes = XlsxTestWorkbookBuilder.zipEntries(
            mapOf("xl/worksheets/sheet1.xml" to xxeWorksheet.toByteArray(Charsets.UTF_8)),
        )
        val xxeOutcome = XlsxSheetReader.readFirstSheet(xxeBytes)
        assertEquals(BillReadFailureReason.UNSAFE_XML_CONTENT, (xxeOutcome as BillTableReadOutcome.Failure).reason)

        val largeSheet = XlsxTestWorkbookBuilder.zipEntries(
            mapOf("xl/worksheets/sheet1.xml" to ("A".repeat(4096)).toByteArray(Charsets.UTF_8)),
        )
        val limitOutcome = XlsxSheetReader.readFirstSheet(largeSheet, XlsxLimits(maxEntryBytes = 512L))
        assertEquals(
            BillReadFailureReason.SECURITY_LIMIT_EXCEEDED,
            (limitOutcome as BillTableReadOutcome.Failure).reason,
        )

        val traversalBytes = XlsxTestWorkbookBuilder.zipEntries(
            mapOf("../evil.xml" to "<root/>".toByteArray(Charsets.UTF_8)),
        )
        val traversalOutcome = XlsxSheetReader.readFirstSheet(traversalBytes)
        assertEquals(
            BillReadFailureReason.SECURITY_LIMIT_EXCEEDED,
            (traversalOutcome as BillTableReadOutcome.Failure).reason,
        )

        val corruptOutcome = XlsxSheetReader.readFirstSheet("not-a-zip".toByteArray(Charsets.UTF_8))
        assertEquals(BillReadFailureReason.CORRUPT_ARCHIVE, (corruptOutcome as BillTableReadOutcome.Failure).reason)

        val missingSheetZip = XlsxTestWorkbookBuilder.zipEntries(
            mapOf("xl/workbook.xml" to "<workbook/>".toByteArray(Charsets.UTF_8)),
        )
        val missingSheetOutcome = XlsxSheetReader.readFirstSheet(missingSheetZip)
        assertEquals(
            BillReadFailureReason.MISSING_WORKSHEET,
            (missingSheetOutcome as BillTableReadOutcome.Failure).reason,
        )
    }

    @Test
    fun `bill value parsers parse exact integer cents without float drift and handle excel serial dates`() {
        assertEquals(Money.ofCents(3550L), BillValueParsers.parseSignedAmount("¥35.50"))
        assertEquals(Money.ofCents(128000L), BillValueParsers.parseSignedAmount("¥1,280.00"))
        assertEquals(Money.ofCents(1L), BillValueParsers.parseSignedAmount("￥0.01"))
        assertEquals(Money.ofCents(3550L), BillValueParsers.parseSignedAmount("35.5"))
        assertEquals(Money.ofCents(-1200L), BillValueParsers.parseSignedAmount("-¥12.00"))
        assertEquals(Money.ofCents(-1200L), BillValueParsers.parseSignedAmount("¥-12.00"))
        assertEquals(Money.ZERO, BillValueParsers.parseSignedAmount("¥0.00"))
        assertEquals(Money.ofCents(3550L), BillValueParsers.parseSignedAmount("35.5000"))

        // XLSX scientific notation and IEEE-754 float artifact snapping
        assertEquals(Money.ofCents(1L), BillValueParsers.parseSignedAmount("1E-2", allowScientificOrFloatNoise = true))
        assertEquals(
            Money.ofCents(1_250_000L),
            BillValueParsers.parseSignedAmount("1.25E+4", allowScientificOrFloatNoise = true),
        )
        assertEquals(
            Money.ofCents(1990L),
            BillValueParsers.parseSignedAmount("19.900000000000002", allowScientificOrFloatNoise = true),
        )
        assertEquals(
            Money.ofCents(3550L),
            BillValueParsers.parseSignedAmount("35.49999999999999", allowScientificOrFloatNoise = true),
        )

        // Genuine sub-cent precision, malformed commas, and exponent DoS must be rejected
        assertNull(BillValueParsers.parseSignedAmount("35.505", allowScientificOrFloatNoise = false))
        assertNull(BillValueParsers.parseSignedAmount("35.505", allowScientificOrFloatNoise = true))
        assertNull(BillValueParsers.parseSignedAmount("1E99999999", allowScientificOrFloatNoise = true))
        assertNull(BillValueParsers.parseSignedAmount("¥1,,200.00"))
        assertNull(BillValueParsers.parseSignedAmount("1,2.00"))
        assertNull(BillValueParsers.parseSignedAmount("¥1,2.00"))
        assertNull(BillValueParsers.parseSignedAmount("12,34.50"))
        assertNull(BillValueParsers.parseSignedAmount("1234,567.00"))
        assertNull(BillValueParsers.parseSignedAmount(",100.00"))
        assertNull(BillValueParsers.parseSignedAmount("--12.00"))
        assertNull(BillValueParsers.parseSignedAmount("99999999999999999.99"))

        // Excel 1900 serial date (with Lotus 1-2-3 leap-year bug at serial 60)
        assertEquals(LocalDateTime.of(1900, 1, 1, 0, 0, 0), BillValueParsers.parseExcelSerialDateTime("1"))
        assertEquals(LocalDateTime.of(1900, 2, 28, 0, 0, 0), BillValueParsers.parseExcelSerialDateTime("59"))
        assertNull(BillValueParsers.parseExcelSerialDateTime("60"))
        assertEquals(LocalDateTime.of(1900, 3, 1, 0, 0, 0), BillValueParsers.parseExcelSerialDateTime("61"))
        assertEquals(LocalDateTime.of(1970, 1, 1, 0, 0, 0), BillValueParsers.parseExcelSerialDateTime("25569"))
        assertEquals(
            LocalDateTime.of(2025, 5, 18, 12, 30, 15),
            BillValueParsers.parseExcelSerialDateTime("45795.521006944444"),
        )
        // Excel 1904 date system
        assertEquals(
            LocalDateTime.of(2025, 5, 18, 8, 0, 0),
            BillValueParsers.parseExcelSerialDateTime("44333.333333333336", usesDate1904 = true),
        )
        // Strict calendar validation rejects invalid leap day
        assertNull(BillValueParsers.parseDateTime("2025-02-29 10:00:00"))
    }

    @Test
    fun `xlsx reader streams unknown size entries and blocks non-relevant zip bombs and ratio bombs`() {
        val validBytes = XlsxTestWorkbookBuilder.buildWorkbook(
            rows = listOf(
                XlsxTestWorkbookBuilder.TestRow(
                    rowNumber = 1,
                    cellsByColumn = mapOf("A" to XlsxTestWorkbookBuilder.TestCell.Inline("streaming-ok")),
                ),
            ),
        )
        // Verify ZipInputStream observes streaming entry.size == -1L
        var sawUnknownSize = false
        ZipInputStream(ByteArrayInputStream(validBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.size == -1L) sawUnknownSize = true
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        assertTrue("Expected DEFLATED ZIP entries with streaming size == -1", sawUnknownSize)

        val validOutcome = XlsxSheetReader.readFirstSheet(validBytes)
        assertTrue(validOutcome is BillTableReadOutcome.Success)
        assertEquals("streaming-ok", (validOutcome as BillTableReadOutcome.Success).table.rows[0].cells[0])

        // Non-relevant entry zip bomb (xl/media/bomb.bin) must be drained with bounds, never bypassed
        val bombBytes = XlsxTestWorkbookBuilder.buildWorkbook(
            rows = listOf(
                XlsxTestWorkbookBuilder.TestRow(
                    rowNumber = 1,
                    cellsByColumn = mapOf("A" to XlsxTestWorkbookBuilder.TestCell.Inline("ok")),
                ),
            ),
            extraEntries = mapOf("xl/media/bomb.bin" to ByteArray(64 * 1024)),
        )
        val entryLimitOutcome = XlsxSheetReader.readFirstSheet(
            bombBytes,
            XlsxLimits(maxEntryBytes = 4096L),
        )
        assertEquals(
            BillReadFailureReason.SECURITY_LIMIT_EXCEEDED,
            (entryLimitOutcome as BillTableReadOutcome.Failure).reason,
        )

        val ratioLimitOutcome = XlsxSheetReader.readFirstSheet(
            bombBytes,
            XlsxLimits(
                maxEntryBytes = 10L * 1024L * 1024L,
                maxTotalUncompressedBytes = 10L * 1024L * 1024L,
                minBytesForRatioCheck = 16L * 1024L,
                maxDecompressionRatio = 20L,
            ),
        )
        assertEquals(
            BillReadFailureReason.SECURITY_LIMIT_EXCEEDED,
            (ratioLimitOutcome as BillTableReadOutcome.Failure).reason,
        )
    }

    @Test
    fun `xlsx parser works with Android-like restricted SAXParserFactory and enforces portable XXE defense`() {
        val validBytes = XlsxTestWorkbookBuilder.buildWorkbook(
            rows = listOf(
                XlsxTestWorkbookBuilder.TestRow(
                    rowNumber = 1,
                    cellsByColumn = mapOf("A" to XlsxTestWorkbookBuilder.TestCell.Shared("Android Expat OK")),
                ),
            ),
        )
        val okOutcome = XlsxSheetReader.readFirstSheetInternal(
            bytes = validBytes,
            factoryProvider = { AndroidRestrictedSaxParserFactory(SAXParserFactory.newInstance()) },
        )
        assertTrue("Expected success on restricted factory, got $okOutcome", okOutcome is BillTableReadOutcome.Success)
        assertEquals("Android Expat OK", (okOutcome as BillTableReadOutcome.Success).table.rows[0].cells[0])

        // Even when all Xerces features/properties throw, portable pre-scan rejects UTF-8 and UTF-16 DOCTYPE/ENTITY
        val xxeXml = """
            <?xml version="1.0" encoding="UTF-16"?>
            <!DOCTYPE foo [ <!ENTITY xxe SYSTEM "file:///etc/passwd"> ]>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData/></worksheet>
        """.trimIndent()
        val utf16Bom = byteArrayOf(0xFF.toByte(), 0xFE.toByte())
        val utf16XxeBytes = XlsxTestWorkbookBuilder.zipEntries(
            mapOf("xl/worksheets/sheet1.xml" to (utf16Bom + xxeXml.toByteArray(Charsets.UTF_16LE))),
        )
        val xxeOutcome = XlsxSheetReader.readFirstSheetInternal(
            bytes = utf16XxeBytes,
            factoryProvider = { AndroidRestrictedSaxParserFactory(SAXParserFactory.newInstance()) },
        )
        assertEquals(BillReadFailureReason.UNSAFE_XML_CONTENT, (xxeOutcome as BillTableReadOutcome.Failure).reason)

        // SafeXmlHandler.resolveEntity always refuses external entity resolution
        try {
            XlsxXmlParsers.SafeXmlHandler().resolveEntity(null, "file:///etc/passwd")
            fail("Expected XlsxUnsafeXmlException from SafeXmlHandler.resolveEntity")
        } catch (_: XlsxUnsafeXmlException) {
            // expected
        }

        // ParserConfigurationException from newSAXParser() returns structured MALFORMED_XML instead of crashing
        val brokenOutcome = XlsxSheetReader.readFirstSheetInternal(
            bytes = validBytes,
            factoryProvider = { BrokenConfigSaxParserFactory() },
        )
        assertEquals(BillReadFailureReason.MALFORMED_XML, (brokenOutcome as BillTableReadOutcome.Failure).reason)
    }

    /**
     * Simulates Android ART's Expat SAXParserFactoryImpl which rejects Xerces-specific features,
     * XInclude toggling, and JAXP external-access properties.
     */
    private class AndroidRestrictedSaxParserFactory(
        private val delegate: SAXParserFactory,
    ) : SAXParserFactory() {
        override fun setNamespaceAware(awareness: Boolean) {
            delegate.isNamespaceAware = awareness
        }

        override fun setXIncludeAware(state: Boolean) {
            throw UnsupportedOperationException("XInclude not supported on Android Expat")
        }

        override fun setFeature(name: String, value: Boolean) {
            throw SAXNotRecognizedException("Feature not recognized: $name")
        }

        override fun getFeature(name: String): Boolean =
            throw SAXNotRecognizedException("Feature not recognized: $name")

        override fun newSAXParser(): SAXParser = RestrictedSaxParser(delegate.newSAXParser())
    }

    private class RestrictedSaxParser(
        private val delegate: SAXParser,
    ) : SAXParser() {
        @Deprecated("Deprecated in SAXParser")
        override fun getParser() = delegate.parser

        override fun getXMLReader(): XMLReader = delegate.xmlReader

        override fun isNamespaceAware(): Boolean = delegate.isNamespaceAware

        override fun isValidating(): Boolean = delegate.isValidating

        override fun setProperty(name: String, value: Any) {
            throw SAXNotSupportedException("Property not supported on Android Expat: $name")
        }

        override fun getProperty(name: String): Any =
            throw SAXNotSupportedException("Property not supported: $name")

        override fun parse(stream: InputStream, handler: DefaultHandler) {
            delegate.parse(stream, handler)
        }
    }

    private class BrokenConfigSaxParserFactory : SAXParserFactory() {
        override fun newSAXParser(): SAXParser =
            throw ParserConfigurationException("Simulated parser configuration failure")

        override fun setFeature(name: String, value: Boolean) = Unit

        override fun getFeature(name: String): Boolean = false
    }
}

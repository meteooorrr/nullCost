package com.nullcost.core.parser

import java.io.ByteArrayInputStream
import java.nio.charset.Charset
import javax.xml.XMLConstants
import javax.xml.parsers.ParserConfigurationException
import javax.xml.parsers.SAXParser
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXNotRecognizedException
import org.xml.sax.SAXNotSupportedException
import org.xml.sax.SAXParseException
import org.xml.sax.ext.LexicalHandler
import org.xml.sax.helpers.DefaultHandler

internal data class WorkbookSheetDescriptor(
    val name: String,
    val relId: String?,
)

internal data class WorkbookMetadata(
    val sheets: List<WorkbookSheetDescriptor>,
    val usesDate1904: Boolean,
) {
    val firstSheetName: String?
        get() = sheets.firstOrNull()?.name

    val firstSheetRelId: String?
        get() = sheets.firstOrNull()?.relId

    val sheetNames: List<String>
        get() = sheets.map { it.name }
}

internal class XlsxSecurityLimitException(message: String) : RuntimeException(message)

internal class XlsxUnsafeXmlException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

internal object XlsxXmlParsers {
    private const val FEATURE_DISALLOW_DOCTYPE = "http://apache.org/xml/features/disallow-doctype-decl"
    private const val FEATURE_EXTERNAL_GENERAL = "http://xml.org/sax/features/external-general-entities"
    private const val FEATURE_EXTERNAL_PARAMETER = "http://xml.org/sax/features/external-parameter-entities"
    private const val FEATURE_LOAD_EXTERNAL_DTD = "http://apache.org/xml/features/nonvalidating/load-external-dtd"
    private const val PROPERTY_LEXICAL_HANDLER = "http://xml.org/sax/properties/lexical-handler"
    private const val OFFICE_REL_NS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private const val CDATA_OPEN = "<![CDATA["
    private const val CDATA_CLOSE = "]]>"
    private const val DOCTYPE_TOKEN = "<!DOCTYPE"
    private const val ENTITY_TOKEN = "<!ENTITY"

    fun parseWorkbook(
        xmlBytes: ByteArray,
        factoryProvider: () -> SAXParserFactory = SAXParserFactory::newInstance,
    ): WorkbookMetadata {
        val handler = WorkbookHandler()
        parseWithSecureSax(xmlBytes, handler, factoryProvider)
        return WorkbookMetadata(
            sheets = handler.sheets.toList(),
            usesDate1904 = handler.usesDate1904,
        )
    }

    fun parseRelationships(
        xmlBytes: ByteArray,
        factoryProvider: () -> SAXParserFactory = SAXParserFactory::newInstance,
    ): Map<String, String> {
        val handler = RelationshipsHandler()
        parseWithSecureSax(xmlBytes, handler, factoryProvider)
        return handler.targetsById
    }

    fun parseSharedStrings(
        xmlBytes: ByteArray,
        maxSharedStrings: Int,
        factoryProvider: () -> SAXParserFactory = SAXParserFactory::newInstance,
    ): List<String> {
        val handler = SharedStringsHandler(maxSharedStrings)
        parseWithSecureSax(xmlBytes, handler, factoryProvider)
        return handler.strings
    }

    fun parseWorksheet(
        xmlBytes: ByteArray,
        sharedStrings: List<String>,
        limits: XlsxLimits,
        factoryProvider: () -> SAXParserFactory = SAXParserFactory::newInstance,
    ): List<BillTableRow> {
        val handler = WorksheetHandler(sharedStrings = sharedStrings, limits = limits)
        parseWithSecureSax(xmlBytes, handler, factoryProvider)
        return handler.rows
    }

    /**
     * Converts an Excel cell reference (e.g. `"A1"`, `"C17"`, `"AA5"`) into a 0-based column index.
     * Returns `null` if the reference has no valid column prefix.
     */
    fun parseColumnIndex(cellRef: String?): Int? {
        if (cellRef.isNullOrEmpty()) return null
        var index = 0
        var letterCount = 0
        for (ch in cellRef) {
            val upper = when (ch) {
                in 'A'..'Z' -> ch
                in 'a'..'z' -> 'A' + (ch - 'a')
                else -> break
            }
            letterCount++
            if (letterCount > 4) return null
            index = index * 26 + (upper - 'A' + 1)
        }
        return if (letterCount == 0) null else index - 1
    }

    internal fun parseWithSecureSax(
        xmlBytes: ByteArray,
        handler: SafeXmlHandler,
        factoryProvider: () -> SAXParserFactory = SAXParserFactory::newInstance,
    ) {
        rejectUnsafeXmlDeclarations(xmlBytes)
        val parser = createSecureSaxParser(factoryProvider)
        try {
            parser.parse(ByteArrayInputStream(xmlBytes), handler)
        } catch (ex: SAXParseException) {
            val msg = ex.message.orEmpty()
            if (msg.contains("DOCTYPE", ignoreCase = true) || msg.contains("entity", ignoreCase = true)) {
                throw XlsxUnsafeXmlException("Disallowed XML DOCTYPE or external entity detected", ex)
            }
            throw ex
        }
    }

    /**
     * Configures SAX with portable defense-in-depth across desktop JDK 17 Xerces and Android ART Expat:
     * optional Xerces/JAXP features and properties are applied best-effort, while pre-scan,
     * [RejectDtdLexicalHandler], and [SafeXmlHandler.resolveEntity] unconditionally reject DTD/XXE.
     */
    private fun createSecureSaxParser(factoryProvider: () -> SAXParserFactory): SAXParser {
        val factory = factoryProvider()
        factory.isNamespaceAware = true
        runOptionalXmlConfig { factory.isXIncludeAware = false }
        runOptionalXmlConfig { factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
        runOptionalXmlConfig { factory.setFeature(FEATURE_DISALLOW_DOCTYPE, true) }
        runOptionalXmlConfig { factory.setFeature(FEATURE_EXTERNAL_GENERAL, false) }
        runOptionalXmlConfig { factory.setFeature(FEATURE_EXTERNAL_PARAMETER, false) }
        runOptionalXmlConfig { factory.setFeature(FEATURE_LOAD_EXTERNAL_DTD, false) }

        val parser = factory.newSAXParser()
        runOptionalXmlConfig { parser.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "") }
        runOptionalXmlConfig { parser.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "") }
        runOptionalXmlConfig {
            parser.xmlReader.setProperty(PROPERTY_LEXICAL_HANDLER, RejectDtdLexicalHandler)
        }
        return parser
    }

    private fun rejectUnsafeXmlDeclarations(xmlBytes: ByteArray) {
        if (xmlBytes.isEmpty()) return
        val decoded = String(xmlBytes, detectXmlCharset(xmlBytes))
        var i = 0
        while (i < decoded.length) {
            val isBangTag = decoded[i] == '<' && i + 1 < decoded.length && decoded[i + 1] == '!'
            if (!isBangTag) {
                i++
            } else if (decoded.regionMatches(i, CDATA_OPEN, 0, CDATA_OPEN.length)) {
                val closeIdx = decoded.indexOf(CDATA_CLOSE, startIndex = i + CDATA_OPEN.length)
                i = if (closeIdx >= 0) closeIdx + CDATA_CLOSE.length else decoded.length
            } else {
                val isDoctype = decoded.regionMatches(i, DOCTYPE_TOKEN, 0, DOCTYPE_TOKEN.length, ignoreCase = true)
                val isEntity = decoded.regionMatches(i, ENTITY_TOKEN, 0, ENTITY_TOKEN.length, ignoreCase = true)
                if (isDoctype || isEntity) {
                    throw XlsxUnsafeXmlException("Disallowed XML DOCTYPE or ENTITY declaration detected")
                }
                i++
            }
        }
    }

    private fun detectXmlCharset(bytes: ByteArray): Charset = when {
        hasPrefix(bytes, 0x00, 0x00, 0xFE, 0xFF) -> Charset.forName("UTF-32BE")
        hasPrefix(bytes, 0xFF, 0xFE, 0x00, 0x00) -> Charset.forName("UTF-32LE")
        hasPrefix(bytes, 0xFE, 0xFF) -> Charsets.UTF_16BE
        hasPrefix(bytes, 0xFF, 0xFE) -> Charsets.UTF_16LE
        hasPrefix(bytes, 0x00, '<'.code, 0x00) -> Charsets.UTF_16BE
        hasPrefix(bytes, '<'.code, 0x00) -> Charsets.UTF_16LE
        else -> Charsets.UTF_8
    }

    private fun hasPrefix(bytes: ByteArray, vararg prefix: Int): Boolean {
        if (bytes.size < prefix.size) return false
        for (i in prefix.indices) {
            if (bytes[i] != prefix[i].toByte()) return false
        }
        return true
    }

    private inline fun runOptionalXmlConfig(block: () -> Unit) {
        try {
            block()
        } catch (_: SAXNotRecognizedException) {
            // Optional JAXP/Xerces setting not recognized on this runtime (e.g., Android Expat).
        } catch (_: SAXNotSupportedException) {
            // Optional JAXP/Xerces setting not supported on this runtime.
        } catch (_: UnsupportedOperationException) {
            // Android Expat throws UnsupportedOperationException for XInclude / Xerces properties.
        } catch (_: ParserConfigurationException) {
            // Optional feature unsupported by underlying factory implementation.
        }
    }

    internal open class SafeXmlHandler : DefaultHandler() {
        override fun resolveEntity(publicId: String?, systemId: String?): InputSource {
            throw XlsxUnsafeXmlException("External XML entity resolution is disallowed")
        }

        override fun notationDecl(name: String?, publicId: String?, systemId: String?) {
            throw XlsxUnsafeXmlException("XML NOTATION declaration is disallowed")
        }

        override fun unparsedEntityDecl(
            name: String?,
            publicId: String?,
            systemId: String?,
            notationName: String?,
        ) {
            throw XlsxUnsafeXmlException("XML unparsed ENTITY declaration is disallowed")
        }
    }

    private object RejectDtdLexicalHandler : LexicalHandler {
        override fun startDTD(name: String?, publicId: String?, systemId: String?) {
            throw XlsxUnsafeXmlException("XML DOCTYPE declaration is disallowed")
        }

        override fun endDTD() = Unit
        override fun startEntity(name: String?) = Unit
        override fun endEntity(name: String?) = Unit
        override fun startCDATA() = Unit
        override fun endCDATA() = Unit
        override fun comment(ch: CharArray?, start: Int, length: Int) = Unit
    }

    private class WorkbookHandler : SafeXmlHandler() {
        val sheets = mutableListOf<WorkbookSheetDescriptor>()
        var usesDate1904: Boolean = false

        override fun startElement(
            uri: String?,
            localName: String?,
            qName: String?,
            attributes: Attributes,
        ) {
            val name = localName?.ifEmpty { qName } ?: qName
            when (name) {
                "workbookPr" -> {
                    val date1904 = attributes.getValue("date1904")
                    usesDate1904 = date1904 == "1" || date1904.equals("true", ignoreCase = true)
                }
                "sheet" -> {
                    val sheetName = attributes.getValue("name").orEmpty()
                    val relId = attributes.getValue(OFFICE_REL_NS, "id")
                        ?: attributes.getValue("r:id")
                        ?: attributes.getValue("id")
                    sheets.add(WorkbookSheetDescriptor(name = sheetName, relId = relId))
                }
            }
        }
    }

    private class RelationshipsHandler : SafeXmlHandler() {
        val targetsById = linkedMapOf<String, String>()

        override fun startElement(
            uri: String?,
            localName: String?,
            qName: String?,
            attributes: Attributes,
        ) {
            val name = localName?.ifEmpty { qName } ?: qName
            if (name == "Relationship") {
                val id = attributes.getValue("Id")
                val target = attributes.getValue("Target")
                if (!id.isNullOrBlank() && !target.isNullOrBlank()) {
                    targetsById[id] = target
                }
            }
        }
    }

    private class SharedStringsHandler(
        private val maxSharedStrings: Int,
    ) : SafeXmlHandler() {
        val strings = mutableListOf<String>()
        private val currentItem = StringBuilder()
        private var inSi = false
        private var inText = false
        private var phoneticDepth = 0

        override fun startElement(
            uri: String?,
            localName: String?,
            qName: String?,
            attributes: Attributes,
        ) {
            when (elementName(localName, qName)) {
                "si" -> {
                    if (strings.size >= maxSharedStrings) {
                        throw XlsxSecurityLimitException("Shared string count exceeds limit $maxSharedStrings")
                    }
                    inSi = true
                    currentItem.setLength(0)
                }
                "rPh" -> phoneticDepth++
                "t" -> if (inSi && phoneticDepth == 0) inText = true
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (inText && phoneticDepth == 0) {
                currentItem.append(ch, start, length)
            }
        }

        override fun endElement(uri: String?, localName: String?, qName: String?) {
            when (elementName(localName, qName)) {
                "t" -> inText = false
                "rPh" -> if (phoneticDepth > 0) phoneticDepth--
                "si" -> {
                    if (inSi) {
                        strings.add(currentItem.toString())
                        inSi = false
                    }
                }
            }
        }
    }

    private class WorksheetHandler(
        private val sharedStrings: List<String>,
        private val limits: XlsxLimits,
    ) : SafeXmlHandler() {
        val rows = mutableListOf<BillTableRow>()
        private var lastRowNumber = 0
        private var currentRowNumber = 0
        private var currentRowCells = mutableListOf<String>()
        private var lastColIndex = -1
        private var inRow = false
        private var inCell = false
        private var currentCellType: String? = null
        private var currentColIndex = 0
        private var inValue = false
        private var inInlineString = false
        private var inInlineText = false
        private var phoneticDepth = 0
        private val cellBuffer = StringBuilder()

        override fun startElement(
            uri: String?,
            localName: String?,
            qName: String?,
            attributes: Attributes,
        ) {
            when (elementName(localName, qName)) {
                "row" -> onRowStart(attributes)
                "c" -> onCellStart(attributes)
                "v" -> if (inCell) {
                    inValue = true
                    cellBuffer.setLength(0)
                }
                "is" -> if (inCell) {
                    inInlineString = true
                    cellBuffer.setLength(0)
                }
                "rPh" -> if (inInlineString) phoneticDepth++
                "t" -> if (inInlineString && phoneticDepth == 0) inInlineText = true
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (inValue || (inInlineText && phoneticDepth == 0)) {
                cellBuffer.append(ch, start, length)
            }
        }

        override fun endElement(uri: String?, localName: String?, qName: String?) {
            when (elementName(localName, qName)) {
                "v" -> inValue = false
                "t" -> inInlineText = false
                "rPh" -> if (phoneticDepth > 0) phoneticDepth--
                "is" -> inInlineString = false
                "c" -> onCellEnd()
                "row" -> onRowEnd()
            }
        }

        private fun onRowStart(attributes: Attributes) {
            if (rows.size >= limits.maxRows) {
                throw XlsxSecurityLimitException("Worksheet row count exceeds limit ${limits.maxRows}")
            }
            val parsedRow = attributes.getValue("r")?.toIntOrNull()?.takeIf { it >= 1 }
            currentRowNumber = parsedRow ?: (lastRowNumber + 1)
            lastRowNumber = currentRowNumber
            currentRowCells = mutableListOf()
            lastColIndex = -1
            inRow = true
        }

        private fun onCellStart(attributes: Attributes) {
            if (!inRow) return
            val col = parseColumnIndex(attributes.getValue("r")) ?: (lastColIndex + 1)
            if (col >= limits.maxColumns) {
                throw XlsxSecurityLimitException(
                    "Worksheet column index $col at row $currentRowNumber exceeds limit ${limits.maxColumns}",
                )
            }
            currentColIndex = col
            lastColIndex = col
            currentCellType = attributes.getValue("t")
            cellBuffer.setLength(0)
            inCell = true
        }

        private fun onCellEnd() {
            if (!inCell) return
            val resolved = resolveCellText(currentCellType, cellBuffer.toString())
            while (currentRowCells.size <= currentColIndex) {
                currentRowCells.add("")
            }
            currentRowCells[currentColIndex] = resolved
            inCell = false
            inValue = false
            inInlineString = false
            inInlineText = false
            phoneticDepth = 0
        }

        private fun onRowEnd() {
            if (!inRow) return
            rows.add(BillTableRow(rowNumber = currentRowNumber, cells = currentRowCells))
            inRow = false
        }

        private fun resolveCellText(cellType: String?, rawValue: String): String = when (cellType) {
            "s" -> {
                val idx = rawValue.trim().toIntOrNull()
                if (idx != null && idx in sharedStrings.indices) sharedStrings[idx] else ""
            }
            "b" -> if (rawValue.trim() == "1") "TRUE" else "FALSE"
            else -> rawValue
        }
    }

    private fun elementName(localName: String?, qName: String?): String =
        localName?.ifEmpty { qName }.orEmpty()
}

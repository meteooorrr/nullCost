package com.nullcost.core.parser

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Pure-JVM test builder that constructs valid OOXML `.xlsx` archives in memory using [ZipOutputStream].
 */
internal object XlsxTestWorkbookBuilder {
    sealed interface TestCell {
        data class Shared(val text: String) : TestCell
        data class RichShared(val runs: List<String>, val phoneticRuns: List<String> = emptyList()) : TestCell
        data class Inline(val text: String) : TestCell
        data class FormulaString(val text: String) : TestCell
        data class Numeric(val rawNumber: String) : TestCell
        data class Bool(val value: Boolean) : TestCell
    }

    data class TestRow(
        val rowNumber: Int,
        val cellsByColumn: Map<String, TestCell>,
    )

    private class SharedStringTableBuilder {
        val items = mutableListOf<String>()
        private val plainIndex = linkedMapOf<String, Int>()

        fun addPlain(text: String): Int =
            plainIndex.getOrPut(text) {
                items.add("<si><t xml:space=\"preserve\">${escapeXml(text)}</t></si>")
                items.lastIndex
            }

        fun addRich(runs: List<String>, phoneticRuns: List<String>): Int {
            val sb = StringBuilder("<si>")
            for (run in runs) {
                sb.append("<r><rPr><b/></rPr><t xml:space=\"preserve\">")
                sb.append(escapeXml(run))
                sb.append("</t></r>")
            }
            for (ph in phoneticRuns) {
                sb.append("<rPh sb=\"0\" eb=\"1\"><t>").append(escapeXml(ph)).append("</t></rPh>")
            }
            sb.append("</si>")
            items.add(sb.toString())
            return items.lastIndex
        }

        fun toXml(): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" """ +
            """count="${items.size}" uniqueCount="${items.size}">""" +
            items.joinToString("") +
            """</sst>"""
    }

    data class TestSheetSpec(
        val name: String,
        val rows: List<TestRow>,
        val target: String,
    )

    fun buildMultiSheetWorkbook(
        sheets: List<TestSheetSpec>,
        usesDate1904: Boolean = false,
        extraEntries: Map<String, ByteArray> = emptyMap(),
    ): ByteArray {
        val sharedStrings = SharedStringTableBuilder()
        val entries = linkedMapOf<String, ByteArray>()
        val dateAttr = if (usesDate1904) """ date1904="1"""" else ""

        val sheetsXml = sheets.mapIndexed { idx, spec ->
            val sheetId = idx + 1
            """<sheet name="${escapeXml(spec.name)}" sheetId="$sheetId" r:id="rId$sheetId"/>"""
        }.joinToString("")
        val relsXml = sheets.mapIndexed { idx, spec ->
            val sheetId = idx + 1
            """<Relationship Id="rId$sheetId" """ +
                """Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" """ +
                """Target="${escapeXml(spec.target)}"/>"""
        }.joinToString("")

        entries["xl/workbook.xml"] = (
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                """<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" """ +
                """xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""" +
                """<workbookPr$dateAttr/><sheets>$sheetsXml</sheets></workbook>"""
            ).toByteArray(Charsets.UTF_8)
        entries["xl/_rels/workbook.xml.rels"] = (
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
                """$relsXml</Relationships>"""
            ).toByteArray(Charsets.UTF_8)

        for (spec in sheets) {
            val normalizedTarget = if (spec.target.startsWith("/")) {
                spec.target.removePrefix("/")
            } else {
                "xl/${spec.target}"
            }
            entries[normalizedTarget] = buildWorksheetXml(spec.rows, sharedStrings).toByteArray(Charsets.UTF_8)
        }
        if (sharedStrings.items.isNotEmpty()) {
            entries["xl/sharedStrings.xml"] = sharedStrings.toXml().toByteArray(Charsets.UTF_8)
        }
        entries.putAll(extraEntries)
        return zipEntries(entries)
    }

    fun buildWorkbook(
        rows: List<TestRow>,
        sheetName: String = "微信支付账单明细",
        sheetTarget: String = "worksheets/sheet1.xml",
        usesDate1904: Boolean = false,
        includeWorkbookAndRels: Boolean = true,
        extraEntries: Map<String, ByteArray> = emptyMap(),
    ): ByteArray {
        val sharedStrings = SharedStringTableBuilder()
        val sheetXml = buildWorksheetXml(rows, sharedStrings)

        val entries = linkedMapOf<String, ByteArray>()
        if (includeWorkbookAndRels) {
            entries.putAll(buildWorkbookMetadataEntries(sheetName, sheetTarget, usesDate1904))
        }
        if (sharedStrings.items.isNotEmpty()) {
            entries["xl/sharedStrings.xml"] = sharedStrings.toXml().toByteArray(Charsets.UTF_8)
        }
        val normalizedSheetEntry = if (sheetTarget.startsWith("/")) {
            sheetTarget.removePrefix("/")
        } else {
            "xl/$sheetTarget"
        }
        entries[normalizedSheetEntry] = sheetXml.toByteArray(Charsets.UTF_8)
        entries.putAll(extraEntries)

        return zipEntries(entries)
    }

    fun zipEntries(entries: Map<String, ByteArray>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            for ((name, bytes) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    private fun buildWorksheetXml(
        rows: List<TestRow>,
        sharedStrings: SharedStringTableBuilder,
    ): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
        for (row in rows) {
            append("""<row r="${row.rowNumber}">""")
            for ((colLetter, cell) in row.cellsByColumn) {
                appendCellXml(this, "$colLetter${row.rowNumber}", cell, sharedStrings)
            }
            append("</row>")
        }
        append("</sheetData></worksheet>")
    }

    private fun appendCellXml(
        sb: StringBuilder,
        ref: String,
        cell: TestCell,
        sharedStrings: SharedStringTableBuilder,
    ) {
        when (cell) {
            is TestCell.Shared -> {
                val idx = sharedStrings.addPlain(cell.text)
                sb.append("""<c r="$ref" t="s"><v>$idx</v></c>""")
            }
            is TestCell.RichShared -> {
                val idx = sharedStrings.addRich(cell.runs, cell.phoneticRuns)
                sb.append("""<c r="$ref" t="s"><v>$idx</v></c>""")
            }
            is TestCell.Inline -> {
                sb.append("""<c r="$ref" t="inlineStr"><is><t xml:space="preserve">""")
                sb.append(escapeXml(cell.text))
                sb.append("""</t></is></c>""")
            }
            is TestCell.FormulaString -> {
                sb.append("""<c r="$ref" t="str"><f>"x"</f><v>""")
                sb.append(escapeXml(cell.text))
                sb.append("""</v></c>""")
            }
            is TestCell.Numeric -> {
                sb.append("""<c r="$ref"><v>${escapeXml(cell.rawNumber)}</v></c>""")
            }
            is TestCell.Bool -> {
                val flag = if (cell.value) "1" else "0"
                sb.append("""<c r="$ref" t="b"><v>$flag</v></c>""")
            }
        }
    }

    private fun buildWorkbookMetadataEntries(
        sheetName: String,
        sheetTarget: String,
        usesDate1904: Boolean,
    ): Map<String, ByteArray> {
        val dateAttr = if (usesDate1904) """ date1904="1"""" else ""
        val workbookXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" """ +
            """xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""" +
            """<workbookPr$dateAttr/>""" +
            """<sheets><sheet name="${escapeXml(sheetName)}" sheetId="1" r:id="rId1"/></sheets>""" +
            """</workbook>"""
        val relsXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
            """<Relationship Id="rId1" """ +
            """Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" """ +
            """Target="${escapeXml(sheetTarget)}"/>""" +
            """</Relationships>"""
        return mapOf(
            "xl/workbook.xml" to workbookXml.toByteArray(Charsets.UTF_8),
            "xl/_rels/workbook.xml.rels" to relsXml.toByteArray(Charsets.UTF_8),
        )
    }

    private fun escapeXml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}

package com.fosskit.documents.engine

import android.content.Context
import android.net.Uri
import android.util.Xml
import com.fosskit.documents.data.DocType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class SheetData(
    val rows: List<List<String>>
) {
    val rowCount: Int get() = rows.size
    val colCount: Int get() = rows.maxOfOrNull { it.size } ?: 0

    fun normalized(minRows: Int = 10, minCols: Int = 5): SheetData {
        val targetRows = maxOf(rows.size, minRows)
        val targetCols = maxOf(colCount, minCols)
        val padded = List(targetRows) { r ->
            val existing = rows.getOrNull(r).orEmpty()
            List(targetCols) { c -> existing.getOrNull(c).orEmpty() }
        }
        return SheetData(padded)
    }

    fun toPlainTextTable(): String {
        return rows
            .filter { row -> row.any { it.isNotBlank() } }
            .joinToString("\n") { row ->
                row.joinToString(" | ") { it.trim() }
            }
    }
}

object SpreadsheetEngine {

    suspend fun readSpreadsheet(
        context: Context,
        uri: Uri,
        docType: DocType
    ): Result<SheetData> = withContext(Dispatchers.IO) {
        runCatching {
            val rawRows = when (docType) {
                DocType.XLSX -> readXlsx(context, uri)
                else -> readCsv(context, uri)
            }
            SheetData(rawRows).normalized()
        }
    }

    suspend fun writeSpreadsheet(
        context: Context,
        uri: Uri,
        docType: DocType,
        sheetData: SheetData
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                when (docType) {
                    DocType.XLSX -> writeXlsxToStream(out, sheetData.rows)
                    else -> writeCsvToStream(out, sheetData.rows)
                }
            } ?: error("Unable to open file for writing")
        }
    }

    fun columnIndexToLetters(index: Int): String {
        var n = index
        val sb = StringBuilder()
        while (n >= 0) {
            sb.insert(0, ('A'.code + (n % 26)).toChar())
            n = (n / 26) - 1
        }
        return sb.toString()
    }

    private fun columnLettersToIndex(letters: String): Int {
        var result = 0
        for (ch in letters.uppercase()) {
            if (ch in 'A'..'Z') {
                result = result * 26 + (ch - 'A' + 1)
            }
        }
        return (result - 1).coerceAtLeast(0)
    }

    // --- CSV Reader & Writer ---

    private fun readCsv(context: Context, uri: Uri): List<List<String>> {
        val text = context.contentResolver.openInputStream(uri)?.use { input ->
            input.bufferedReader(Charsets.UTF_8).readText()
        } ?: return emptyList()

        val rows = mutableListOf<List<String>>()
        val currentRow = mutableListOf<String>()
        val cell = StringBuilder()
        var inQuotes = false
        var i = 0

        while (i < text.length) {
            val c = text[i]
            when {
                inQuotes -> {
                    if (c == '"') {
                        if (i + 1 < text.length && text[i + 1] == '"') {
                            cell.append('"')
                            i++
                        } else {
                            inQuotes = false
                        }
                    } else {
                        cell.append(c)
                    }
                }
                c == '"' -> inQuotes = true
                c == ',' -> {
                    currentRow.add(cell.toString())
                    cell.clear()
                }
                c == '\r' -> {
                    if (i + 1 < text.length && text[i + 1] == '\n') i++
                    currentRow.add(cell.toString())
                    cell.clear()
                    rows.add(currentRow.toList())
                    currentRow.clear()
                }
                c == '\n' -> {
                    currentRow.add(cell.toString())
                    cell.clear()
                    rows.add(currentRow.toList())
                    currentRow.clear()
                }
                else -> cell.append(c)
            }
            i++
        }

        if (cell.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(cell.toString())
            rows.add(currentRow.toList())
        }
        return rows
    }

    private fun writeCsvToStream(out: OutputStream, rows: List<List<String>>) {
        val trimmedRows = trimTrailingEmptyRows(rows)
        val csv = buildString {
            trimmedRows.forEachIndexed { rIdx, row ->
                row.forEachIndexed { cIdx, value ->
                    if (cIdx > 0) append(',')
                    val needsQuotes = value.contains(',') || value.contains('"') || value.contains('\n') || value.contains('\r')
                    if (needsQuotes) {
                        append('"')
                        append(value.replace("\"", "\"\""))
                        append('"')
                    } else {
                        append(value)
                    }
                }
                if (rIdx < trimmedRows.lastIndex) append('\n')
            }
        }
        out.write(csv.toByteArray(Charsets.UTF_8))
    }

    // --- XLSX Reader & Writer ---

    private fun readXlsx(context: Context, uri: Uri): List<List<String>> {
        var sharedStringsBytes: ByteArray? = null
        var sheetBytes: ByteArray? = null

        context.contentResolver.openInputStream(uri)?.use { input ->
            ZipInputStream(input).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val name = entry.name.lowercase()
                    when {
                        name == "xl/sharedstrings.xml" -> sharedStringsBytes = zip.readBytes()
                        name == "xl/worksheets/sheet1.xml" -> sheetBytes = zip.readBytes()
                        sheetBytes == null && name.startsWith("xl/worksheets/sheet") && name.endsWith(".xml") -> {
                            sheetBytes = zip.readBytes()
                        }
                    }
                    entry = zip.nextEntry
                }
            }
        }

        val sharedStrings = sharedStringsBytes?.let { parseSharedStrings(it) } ?: emptyList()
        val targetSheet = sheetBytes ?: return emptyList()
        return parseWorksheetXml(targetSheet, sharedStrings)
    }

    private fun parseSharedStrings(bytes: ByteArray): List<String> {
        val list = mutableListOf<String>()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(ByteArrayInputStream(bytes), "UTF-8")

        val currentSi = StringBuilder()
        var inSi = false
        var inT = false

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name.lowercase()) {
                        "si" -> {
                            inSi = true
                            currentSi.clear()
                        }
                        "t" -> if (inSi) inT = true
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inSi && inT) currentSi.append(parser.text.orEmpty())
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name.lowercase()) {
                        "t" -> inT = false
                        "si" -> {
                            list.add(currentSi.toString())
                            inSi = false
                        }
                    }
                }
            }
            event = parser.next()
        }
        return list
    }

    private fun parseWorksheetXml(bytes: ByteArray, sharedStrings: List<String>): List<List<String>> {
        val rowsMap = mutableMapOf<Int, MutableMap<Int, String>>()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(ByteArrayInputStream(bytes), "UTF-8")

        var currentRowIdx = 0
        var currentColIdx = 0
        var cellType = ""
        var inValue = false
        var inInlineText = false
        val valueBuilder = StringBuilder()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name.lowercase()) {
                        "row" -> {
                            val rAttr = parser.getAttributeValue(null, "r")?.toIntOrNull()
                            currentRowIdx = if (rAttr != null) (rAttr - 1).coerceAtLeast(0) else currentRowIdx
                            currentColIdx = 0
                        }
                        "c" -> {
                            val ref = parser.getAttributeValue(null, "r").orEmpty()
                            val letters = ref.takeWhile { it.isLetter() }
                            if (letters.isNotEmpty()) {
                                currentColIdx = columnLettersToIndex(letters)
                            }
                            cellType = parser.getAttributeValue(null, "t").orEmpty()
                            valueBuilder.clear()
                        }
                        "v" -> inValue = true
                        "t" -> inInlineText = true
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inValue || inInlineText) {
                        valueBuilder.append(parser.text.orEmpty())
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name.lowercase()) {
                        "v" -> inValue = false
                        "t" -> inInlineText = false
                        "c" -> {
                            val raw = valueBuilder.toString()
                            val resolved = when (cellType) {
                                "s" -> raw.toIntOrNull()?.let { sharedStrings.getOrNull(it) } ?: raw
                                "b" -> if (raw == "1") "TRUE" else "FALSE"
                                else -> raw
                            }
                            if (resolved.isNotEmpty()) {
                                rowsMap.getOrPut(currentRowIdx) { mutableMapOf() }[currentColIdx] = resolved
                            }
                            currentColIdx++
                        }
                        "row" -> currentRowIdx++
                    }
                }
            }
            event = parser.next()
        }

        if (rowsMap.isEmpty()) return emptyList()
        val maxRow = rowsMap.keys.maxOrNull() ?: 0
        val maxCol = rowsMap.values.flatMap { it.keys }.maxOrNull() ?: 0

        return List(maxRow + 1) { r ->
            val rowCells = rowsMap[r]
            List(maxCol + 1) { c -> rowCells?.get(c).orEmpty() }
        }
    }

    fun writeXlsxToStream(outputStream: OutputStream, rows: List<List<String>>) {
        val trimmedRows = trimTrailingEmptyRows(rows)
        val ooxmlBase = "http://schemas.openxmlformats.org"
        val ctNs = "$ooxmlBase/package/2006/content-types"
        val relNs = "$ooxmlBase/package/2006/relationships"
        val docRel = "$ooxmlBase/officeDocument/2006/relationships"
        val sheetNs = "$ooxmlBase/spreadsheetml/2006/main"

        val contentTypesXml = buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
            append("<Types xmlns=\"$ctNs\">")
            append("<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>")
            append("<Default Extension=\"xml\" ContentType=\"application/xml\"/>")
            append("<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>")
            append("<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>")
            append("</Types>")
        }

        val rootRelsXml = buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
            append("<Relationships xmlns=\"$relNs\">")
            append("<Relationship Id=\"rId1\" Type=\"$docRel/officeDocument\" Target=\"xl/workbook.xml\"/>")
            append("</Relationships>")
        }

        val workbookXml = buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
            append("<workbook xmlns=\"$sheetNs\" xmlns:r=\"$docRel\">")
            append("<sheets><sheet name=\"Sheet1\" sheetId=\"1\" r:id=\"rId1\"/></sheets>")
            append("</workbook>")
        }

        val workbookRelsXml = buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
            append("<Relationships xmlns=\"$relNs\">")
            append("<Relationship Id=\"rId1\" Type=\"$docRel/worksheet\" Target=\"worksheets/sheet1.xml\"/>")
            append("</Relationships>")
        }

        val sheetXml = buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
            append("<worksheet xmlns=\"$sheetNs\"><sheetData>")
            trimmedRows.forEachIndexed { rIdx, row ->
                val rowNum = rIdx + 1
                append("<row r=\"$rowNum\">")
                row.forEachIndexed { cIdx, value ->
                    if (value.isNotEmpty()) {
                        val ref = "${columnIndexToLetters(cIdx)}$rowNum"
                        val numeric = value.toDoubleOrNull()
                        if (numeric != null && !value.startsWith("0") || value == "0") {
                            append("<c r=\"$ref\"><v>${escapeXml(value)}</v></c>")
                        } else {
                            append("<c r=\"$ref\" t=\"inlineStr\"><is><t>${escapeXml(value)}</t></is></c>")
                        }
                    }
                }
                append("</row>")
            }
            append("</sheetData></worksheet>")
        }

        ZipOutputStream(outputStream).use { zip ->
            fun putXml(name: String, xml: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(xml.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            putXml("[Content_Types].xml", contentTypesXml)
            putXml("_rels/.rels", rootRelsXml)
            putXml("xl/workbook.xml", workbookXml)
            putXml("xl/_rels/workbook.xml.rels", workbookRelsXml)
            putXml("xl/worksheets/sheet1.xml", sheetXml)
        }
    }

    private fun trimTrailingEmptyRows(rows: List<List<String>>): List<List<String>> {
        val lastNonEmpty = rows.indexOfLast { row -> row.any { it.isNotBlank() } }
        return if (lastNonEmpty < 0) listOf(listOf("")) else rows.take(lastNonEmpty + 1)
    }

    private fun escapeXml(input: String): String {
        return input
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }
}
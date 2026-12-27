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

object DocumentTextEngine {

    suspend fun readDocument(
        context: Context,
        uri: Uri,
        docType: DocType
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            when (docType) {
                DocType.DOCX -> readZipXmlText(context, uri, targetEntry = "word/document.xml", isOdt = false)
                DocType.ODT -> readZipXmlText(context, uri, targetEntry = "content.xml", isOdt = true)
                else -> {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        input.bufferedReader(Charsets.UTF_8).readText()
                    } ?: ""
                }
            }
        }
    }

    suspend fun writeDocument(
        context: Context,
        uri: Uri,
        docType: DocType,
        content: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                when (docType) {
                    DocType.DOCX -> writeDocxToStream(out, content)
                    else -> out.write(content.toByteArray(Charsets.UTF_8))
                }
            } ?: error("Unable to open file for writing")
        }
    }

    fun writeDocxToStream(outputStream: OutputStream, content: String) {
        val ooxmlBase = "http://schemas.openxmlformats.org"
        val ctNs = "$ooxmlBase/package/2006/content-types"
        val relNs = "$ooxmlBase/package/2006/relationships"
        val docRelType = "$ooxmlBase/officeDocument/2006/relationships/officeDocument"
        val wordNs = "$ooxmlBase/wordprocessingml/2006/main"
        val docMime = "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"
        val relMime = "application/vnd.openxmlformats-package.relationships+xml"

        val contentTypesXml = buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
            append("<Types xmlns=\"$ctNs\">")
            append("<Default ContentType=\"$relMime\" Extension=\"rels\"/>")
            append("<Default ContentType=\"application/xml\" Extension=\"xml\"/>")
            append("<Override ContentType=\"$docMime\" PartName=\"/word/document.xml\"/>")
            append("</Types>")
        }

        val rootRelsXml = buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
            append("<Relationships xmlns=\"$relNs\">")
            append("<Relationship Id=\"rId1\" Target=\"word/document.xml\" Type=\"$docRelType\"/>")
            append("</Relationships>")
        }

        val paragraphs = content.split("\n")
        val documentXml = buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
            append("<w:document xmlns:w=\"$wordNs\"><w:body>")
            for (line in paragraphs) {
                append("<w:p><w:r><w:t xml:space=\"preserve\">")
                append(escapeXml(line))
                append("</w:t></w:r></w:p>")
            }
            append("</w:body></w:document>")
        }

        ZipOutputStream(outputStream).use { zip ->
            zip.putNextEntry(ZipEntry("[Content_Types].xml"))
            zip.write(contentTypesXml.toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            zip.putNextEntry(ZipEntry("_rels/.rels"))
            zip.write(rootRelsXml.toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            zip.putNextEntry(ZipEntry("word/document.xml"))
            zip.write(documentXml.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
    }

    private fun readZipXmlText(
        context: Context,
        uri: Uri,
        targetEntry: String,
        isOdt: Boolean
    ): String {
        val xmlBytes = context.contentResolver.openInputStream(uri)?.use { input ->
            ZipInputStream(input).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (entry.name.equals(targetEntry, ignoreCase = true)) {
                        return@use zip.readBytes()
                    }
                    entry = zip.nextEntry
                }
                null
            }
        } ?: return ""

        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")

        val paragraphs = mutableListOf<String>()
        val currentParagraph = StringBuilder()
        var inParagraph = false
        var inTextNode = false
        var fallbackDepth = 0

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name.lowercase()
                    if (!isOdt && (tag == "mc:fallback" || tag == "fallback" || tag == "w:del" || tag == "w:instrtext")) {
                        fallbackDepth++
                    } else if (fallbackDepth == 0) {
                        if (isOdt) {
                            if (tag == "text:p" || tag == "text:h") {
                                inParagraph = true
                                currentParagraph.clear()
                            } else if (tag == "text:tab") {
                                currentParagraph.append("\t")
                            } else if (tag == "text:line-break") {
                                currentParagraph.append("\n")
                            }
                        } else {
                            when (tag) {
                                "w:p" -> {
                                    inParagraph = true
                                    currentParagraph.clear()
                                }
                                "w:t" -> inTextNode = true
                                "w:tab" -> currentParagraph.append("\t")
                                "w:br" -> currentParagraph.append("\n")
                            }
                        }
                    }
                }

                XmlPullParser.TEXT -> {
                    if (fallbackDepth == 0) {
                        if (isOdt && inParagraph) {
                            currentParagraph.append(parser.text.orEmpty())
                        } else if (!isOdt && inTextNode) {
                            currentParagraph.append(parser.text.orEmpty())
                        }
                    }
                }

                XmlPullParser.END_TAG -> {
                    val tag = parser.name.lowercase()
                    if (!isOdt && (tag == "mc:fallback" || tag == "fallback" || tag == "w:del" || tag == "w:instrtext")) {
                        fallbackDepth = (fallbackDepth - 1).coerceAtLeast(0)
                    } else if (fallbackDepth == 0) {
                        if (isOdt) {
                            if (tag == "text:p" || tag == "text:h") {
                                paragraphs.add(currentParagraph.toString())
                                inParagraph = false
                            }
                        } else {
                            if (tag == "w:t") {
                                inTextNode = false
                            } else if (tag == "w:p") {
                                paragraphs.add(currentParagraph.toString())
                                inParagraph = false
                            }
                        }
                    }
                }
            }
            eventType = parser.next()
        }

        return paragraphs.joinToString("\n")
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
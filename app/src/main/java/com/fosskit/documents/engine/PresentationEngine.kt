package com.fosskit.documents.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

data class SlideItem(
    val number: Int,
    val title: String,
    val bodyLines: List<String>,
    val images: List<Bitmap>
)

object PresentationEngine {

    suspend fun readPptx(
        context: Context,
        uri: Uri
    ): Result<List<SlideItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val slideXmlMap = mutableMapOf<Int, ByteArray>()
            val slideRelsMap = mutableMapOf<Int, ByteArray>()
            val mediaBytesMap = mutableMapOf<String, ByteArray>()

            val slideRegex = Regex("^ppt/slides/slide(\\d+)\\.xml$", RegexOption.IGNORE_CASE)
            val relsRegex = Regex("^ppt/slides/_rels/slide(\\d+)\\.xml\\.rels$", RegexOption.IGNORE_CASE)

            context.contentResolver.openInputStream(uri)?.use { input ->
                ZipInputStream(input).use { zip ->
                    var entry = zip.nextEntry
                    while (entry != null) {
                        val name = entry.name
                        val slideMatch = slideRegex.matchEntire(name)
                        val relsMatch = relsRegex.matchEntire(name)

                        when {
                            slideMatch != null -> {
                                val num = slideMatch.groupValues[1].toInt()
                                slideXmlMap[num] = zip.readBytes()
                            }
                            relsMatch != null -> {
                                val num = relsMatch.groupValues[1].toInt()
                                slideRelsMap[num] = zip.readBytes()
                            }
                            name.startsWith("ppt/media/", ignoreCase = true) && !entry.isDirectory -> {
                                mediaBytesMap[name.lowercase()] = zip.readBytes()
                            }
                        }
                        entry = zip.nextEntry
                    }
                }
            } ?: error("Unable to open presentation file")

            val sortedNumbers = slideXmlMap.keys.sorted()
            sortedNumbers.mapIndexed { idx, slideNum ->
                val xmlBytes = slideXmlMap[slideNum] ?: ByteArray(0)
                val paragraphs = parseSlideParagraphs(xmlBytes)
                val title = paragraphs.firstOrNull().orEmpty()
                val body = if (paragraphs.size > 1) paragraphs.drop(1) else emptyList()

                val images = slideRelsMap[slideNum]?.let { relsBytes ->
                    val imagePaths = parseSlideImageTargets(relsBytes)
                    imagePaths.mapNotNull { targetPath ->
                        mediaBytesMap[targetPath.lowercase()]?.let { decodeSampledBitmap(it, 1280) }
                    }
                }.orEmpty()

                SlideItem(
                    number = idx + 1,
                    title = title,
                    bodyLines = body,
                    images = images
                )
            }
        }
    }

    fun slidesToPlainText(slides: List<SlideItem>): String {
        return slides.joinToString("\n\n") { slide ->
            buildString {
                append("Slide ${slide.number}")
                if (slide.title.isNotBlank()) {
                    append(": ${slide.title}")
                }
                slide.bodyLines.forEach { line ->
                    append("\n• $line")
                }
            }
        }
    }

    private fun parseSlideParagraphs(xmlBytes: ByteArray): List<String> {
        if (xmlBytes.isEmpty()) return emptyList()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")

        val paragraphs = mutableListOf<String>()
        val currentParagraph = StringBuilder()
        var inText = false

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name.lowercase()) {
                        "a:p" -> currentParagraph.clear()
                        "a:t" -> inText = true
                        "a:br" -> currentParagraph.append("\n")
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inText) currentParagraph.append(parser.text.orEmpty())
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name.lowercase()) {
                        "a:t" -> inText = false
                        "a:p" -> {
                            val text = currentParagraph.toString().trim()
                            if (text.isNotEmpty()) paragraphs.add(text)
                        }
                    }
                }
            }
            event = parser.next()
        }
        return paragraphs
    }

    private fun parseSlideImageTargets(relsBytes: ByteArray): List<String> {
        val targets = mutableListOf<String>()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(ByteArrayInputStream(relsBytes), "UTF-8")

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name.equals("Relationship", ignoreCase = true)) {
                val type = parser.getAttributeValue(null, "Type").orEmpty()
                val target = parser.getAttributeValue(null, "Target").orEmpty()
                if (type.endsWith("/image", ignoreCase = true) && target.isNotBlank()) {
                    val normalized = when {
                        target.startsWith("../") -> "ppt/${target.removePrefix("../")}"
                        target.startsWith("/") -> target.removePrefix("/")
                        else -> "ppt/slides/$target"
                    }
                    targets.add(normalized)
                }
            }
            event = parser.next()
        }
        return targets.distinct()
    }

    private fun decodeSampledBitmap(bytes: ByteArray, maxDimension: Int): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

            var sampleSize = 1
            while ((bounds.outWidth / sampleSize) > maxDimension || (bounds.outHeight / sampleSize) > maxDimension) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
        }.getOrNull()
    }
}
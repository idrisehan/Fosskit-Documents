package com.fosskit.documents.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.io.Closeable
import java.io.File

class PdfReaderEngine private constructor(
    private val pfd: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
    private val tempFile: File
) : Closeable {

    val pageCount: Int = renderer.pageCount
    private val renderLock = Any()

    // Cache up to ~24 MB of rendered page bitmaps for smooth scrolling
    private val pageCache = object : LruCache<Int, Bitmap>(24 * 1024) {
        override fun sizeOf(key: Int, value: Bitmap): Int = value.byteCount / 1024
    }

    suspend fun renderPage(pageIndex: Int, targetWidthPx: Int): Result<Bitmap> = withContext(Dispatchers.IO) {
        runCatching {
            require(pageIndex in 0 until pageCount) { "Invalid page index: $pageIndex" }

            pageCache.get(pageIndex)?.let { cached ->
                if (!cached.isRecycled) return@runCatching cached
            }

            synchronized(renderLock) {
                pageCache.get(pageIndex)?.let { cached ->
                    if (!cached.isRecycled) return@synchronized cached
                }

                renderer.openPage(pageIndex).use { page ->
                    val safeWidth = targetWidthPx.coerceIn(480, 1200)
                    val aspectRatio = page.height.toFloat() / page.width.toFloat().coerceAtLeast(1f)
                    val targetHeight = (safeWidth * aspectRatio).toInt().coerceAtLeast(1)

                    val bitmap = Bitmap.createBitmap(safeWidth, targetHeight, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)

                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                    pageCache.put(pageIndex, bitmap)
                    bitmap
                }
            }
        }
    }

    override fun close() {
        synchronized(renderLock) {
            runCatching { pageCache.evictAll() }
            runCatching { renderer.close() }
            runCatching { pfd.close() }
            runCatching { tempFile.delete() }
        }
    }

    companion object {
        suspend fun open(context: Context, uri: Uri): Result<PdfReaderEngine> = withContext(Dispatchers.IO) {
            runCatching {
                val temp = File.createTempFile("fosskit_pdf_", ".pdf", context.cacheDir)
                context.contentResolver.openInputStream(uri)?.use { input ->
                    temp.outputStream().use { output -> input.copyTo(output) }
                } ?: error("Unable to read PDF file")

                val filePfd = ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer = PdfRenderer(filePfd)
                PdfReaderEngine(filePfd, renderer, temp)
            }
        }
    }
}

object PdfExporter {
    /**
     * Exports plain text or document content to an A4 PDF at the given SAF destination URI.
     */
    suspend fun exportTextToPdf(
        context: Context,
        destinationUri: Uri,
        title: String,
        content: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val pageWidth = 595 // A4 at 72 dpi
            val pageHeight = 842
            val margin = 48
            val contentWidth = pageWidth - (margin * 2)
            val maxContentHeight = pageHeight - (margin * 2)

            val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = 16f
                isFakeBoldText = true
            }

            val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.DKGRAY
                textSize = 11.5f
            }

            val fullText = if (content.isBlank()) " " else content
            val layout = StaticLayout.Builder
                .obtain(fullText, 0, fullText.length, bodyPaint, contentWidth)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(4f, 1.15f)
                .build()

            val pdfDocument = PdfDocument()
            try {
                var currentLine = 0
                var pageNumber = 1

                while (currentLine < layout.lineCount) {
                    val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create()
                    val page = pdfDocument.startPage(pageInfo)
                    val canvas = page.canvas
                    canvas.drawColor(Color.WHITE)

                    var yOffset = margin.toFloat()
                    if (pageNumber == 1 && title.isNotBlank()) {
                        canvas.drawText(title, margin.toFloat(), yOffset + 16f, titlePaint)
                        yOffset += 34f
                    }

                    val availableHeight = (pageHeight - margin) - yOffset
                    val startLineTop = layout.getLineTop(currentLine)
                    var endLine = currentLine

                    while (endLine < layout.lineCount) {
                        val lineBottom = layout.getLineBottom(endLine) - startLineTop
                        if (lineBottom > availableHeight && endLine > currentLine) break
                        endLine++
                    }

                    canvas.save()
                    canvas.translate(margin.toFloat(), yOffset - startLineTop)
                    canvas.clipRect(
                        0,
                        startLineTop,
                        contentWidth,
                        layout.getLineBottom(endLine - 1)
                    )
                    layout.draw(canvas)
                    canvas.restore()

                    pdfDocument.finishPage(page)
                    currentLine = endLine
                    pageNumber++
                }

                context.contentResolver.openOutputStream(destinationUri, "wt")?.use { out ->
                    pdfDocument.writeTo(out)
                } ?: error("Unable to open output stream for PDF export")
            } finally {
                pdfDocument.close()
            }
        }
    }
}
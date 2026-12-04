package com.kwentako.app.data.export

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.Bitmap
import android.graphics.Canvas
import java.io.File
import java.io.OutputStream
import javax.inject.Inject

/** Where PDF pages are drawn. On the phone this is Android's PdfDocument; tests record the drawing. */
interface PageSink {
    fun startPage(width: Int, height: Int, number: Int): Canvas
    fun finishPage()
    fun writeTo(out: OutputStream)
    fun close()
}

class PdfPageSink : PageSink {
    private val doc = PdfDocument()
    private var page: PdfDocument.Page? = null

    override fun startPage(width: Int, height: Int, number: Int): Canvas =
        doc.startPage(PdfDocument.PageInfo.Builder(width, height, number).create()).also { page = it }.canvas

    override fun finishPage() { page?.let(doc::finishPage); page = null }
    override fun writeTo(out: OutputStream) = doc.writeTo(out)
    override fun close() = doc.close()
}

/**
 * Draws pages onto white bitmaps instead of a PDF, for the on-screen preview. Same layout code,
 * so what the owner previews is exactly what she shares. [scale] = pixels per PDF point.
 */
class BitmapPageSink(private val scale: Float) : PageSink {
    val pages = mutableListOf<Bitmap>()

    override fun startPage(width: Int, height: Int, number: Int): Canvas {
        val bitmap = Bitmap.createBitmap((width * scale).toInt(), (height * scale).toInt(), Bitmap.Config.ARGB_8888)
        pages += bitmap
        return Canvas(bitmap).apply { drawColor(Color.WHITE); scale(scale, scale) }
    }

    override fun finishPage() = Unit
    override fun writeTo(out: OutputStream) = throw UnsupportedOperationException("preview only")
    override fun close() = Unit
}

/** Creates page sinks; replaced in tests (Robolectric has no PdfDocument). */
open class PageSinkFactory @Inject constructor() {
    open fun create(): PageSink = PdfPageSink()
}

/**
 * Minimal top-to-bottom text layout on A4 pages (595 × 842 pt) using Android's PdfDocument:
 * headings, label/value rows and simple tables. Starts a new page automatically and prints a
 * footer with the page number on every page.
 */
class PdfWriter(private val sink: PageSink, private val footer: (page: Int) -> String) {
    private var page: Canvas? = null
    private var pageNo = 0
    private var y = 0f

    private val body = paint(10f)
    private val bold = paint(10f, Typeface.DEFAULT_BOLD)
    private val heading = paint(13f, Typeface.DEFAULT_BOLD, GREEN)
    private val title = paint(20f, Typeface.DEFAULT_BOLD, GREEN)
    private val small = paint(8f, color = Color.GRAY)
    private val rule = Paint().apply { color = Color.LTGRAY; strokeWidth = 0.5f }

    private val canvas get() = page ?: newPage()

    fun title(text: String) { need(28f); canvas.drawText(text, MARGIN, y + 20f, title); y += 28f }
    fun subtitle(text: String) { need(14f); canvas.drawText(text, MARGIN, y + 10f, body); y += 14f }

    fun heading(text: String) {
        need(34f)
        y += 12f
        canvas.drawText(text, MARGIN, y + 13f, heading)
        y += 18f
        canvas.drawLine(MARGIN, y, PAGE_W - MARGIN, y, rule)
        y += 4f
    }

    /** "Label ............ value" with the value right-aligned. */
    fun row(label: String, value: String, strong: Boolean = false, indent: Float = 0f) {
        need(ROW_H)
        val p = if (strong) bold else body
        canvas.drawText(fit(label, p, CONTENT_W - indent - p.measureText(value) - 12f), MARGIN + indent, y + 10f, p)
        canvas.drawText(value, PAGE_W - MARGIN - p.measureText(value), y + 10f, p)
        y += ROW_H
    }

    /**
     * A table row. [weights] split the width; numbers (columns after the first) are right-aligned.
     */
    fun tableRow(cells: List<String>, weights: List<Float>, header: Boolean = false) {
        need(ROW_H)
        val p = if (header) bold else body
        val total = weights.sum()
        var x = MARGIN
        cells.forEachIndexed { i, cell ->
            val w = CONTENT_W * weights[i] / total
            val text = fit(cell, p, w - 6f)
            val tx = if (i == 0) x else x + w - p.measureText(text)
            canvas.drawText(text, tx, y + 10f, p)
            x += w
        }
        y += ROW_H
        if (header) { canvas.drawLine(MARGIN, y - 2f, PAGE_W - MARGIN, y - 2f, rule) }
    }

    fun note(text: String) { need(12f); canvas.drawText(fit(text, small, CONTENT_W), MARGIN, y + 8f, small); y += 12f }

    fun space(points: Float = 6f) { y += points }

    /** Ends the last page without writing a file (used for previews). */
    fun finish() = finishPage()

    fun writeTo(file: File) {
        finishPage()
        file.parentFile?.mkdirs()
        file.outputStream().use { sink.writeTo(it) }
        sink.close()
    }

    private fun need(height: Float) {
        if (page == null || y + height > PAGE_H - MARGIN - 16f) newPage()
    }

    private fun newPage(): Canvas {
        finishPage()
        pageNo++
        return sink.startPage(PAGE_W.toInt(), PAGE_H.toInt(), pageNo).also {
            page = it
            y = MARGIN
        }
    }

    private fun finishPage() {
        val p = page ?: return
        p.drawText(footer(pageNo), MARGIN, PAGE_H - MARGIN / 2, small)
        sink.finishPage()
        page = null
    }

    private fun paint(size: Float, typeface: Typeface = Typeface.DEFAULT, color: Int = Color.BLACK) =
        Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; this.typeface = typeface; this.color = color }

    companion object {
        const val PAGE_W = 595f
        const val PAGE_H = 842f
        const val MARGIN = 40f
        const val CONTENT_W = PAGE_W - 2 * MARGIN
        const val ROW_H = 14f
        val GREEN = Color.rgb(0x2E, 0x7D, 0x32)

        /** Shortens [text] with "…" so it fits [width]. */
        fun fit(text: String, paint: Paint, width: Float): String {
            if (paint.measureText(text) <= width) return text
            var end = text.length
            while (end > 1 && paint.measureText(text.substring(0, end) + "…") > width) end--
            return text.substring(0, end) + "…"
        }
    }
}

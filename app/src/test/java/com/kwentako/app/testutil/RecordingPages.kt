package com.kwentako.app.testutil

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import com.kwentako.app.data.export.PageSink
import com.kwentako.app.data.export.PageSinkFactory
import java.io.OutputStream

/**
 * Robolectric has no PdfDocument, so tests draw PDF pages onto bitmaps and record every text drawn.
 * This checks the real layout code; only the final PDF encoding is Android's.
 */
class RecordingPages : PageSinkFactory() {
    val pages = mutableListOf<MutableList<String>>()
    val allText: String get() = pages.flatten().joinToString("\n")

    override fun create(): PageSink = object : PageSink {
        override fun startPage(width: Int, height: Int, number: Int): Canvas {
            val texts = mutableListOf<String>().also { pages += it }
            return object : Canvas(Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)) {
                override fun drawText(text: String, x: Float, y: Float, paint: Paint) {
                    require(x >= 0 && x <= width && y >= 0 && y <= height) { "'$text' drawn off the page at ($x, $y)" }
                    texts += text
                    super.drawText(text, x, y, paint)
                }
            }
        }
        override fun finishPage() = Unit
        override fun writeTo(out: OutputStream) = out.write("%TEST\n".toByteArray() + allText.toByteArray())
        override fun close() = Unit
    }
}

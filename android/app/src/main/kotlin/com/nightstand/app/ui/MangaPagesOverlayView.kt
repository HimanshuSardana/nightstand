package com.nightstand.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.View
import androidx.pdf.PdfPoint
import androidx.pdf.view.PdfView
import com.nightstand.app.data.MangaPageStore
import java.util.concurrent.Executors

// Draws downloaded page images on top of the placeholder PDF pages (which
// remain black until loaded) and a spinner on pages still downloading, using
// PdfView's own pdf->view transform so positions/zoom stay exact.
class MangaPagesOverlayView(context: Context) : View(context) {
    var pdfView: PdfView? = null
    var store: MangaPageStore? = null
    var placeholderWidth: Float = 1200f
    var placeholderHeight: Float = 1700f

    private val pagePaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    private val executor = Executors.newSingleThreadExecutor()
    private val pending = HashSet<Int>()
    private val cache = object : LruCache<Int, Bitmap>(3) {}
    private val mainHandler = Handler(Looper.getMainLooper())

    // Invalidate on page-ready via the host's Compose update lambda; also used
    // when a decode finishes.
    fun refresh() = invalidate()

    private fun obtainBitmap(index: Int, store: MangaPageStore): Bitmap? {
        cache.get(index)?.let { return it }
        synchronized(pending) {
            if (!pending.add(index)) return null
        }
        executor.execute {
            val file = store.pageFile(index)
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            val bitmap = runCatching {
                if (file.exists() && file.length() > 0) BitmapFactory.decodeFile(file.absolutePath, opts) else null
            }.getOrNull()
            mainHandler.post {
                synchronized(pending) { pending.remove(index) }
                if (bitmap != null) cache.put(index, bitmap)
                invalidate()
            }
        }
        return null
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        runCatching { executor.shutdownNow() }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val view = pdfView ?: return
        val state = store ?: return
        val viewW = width.toFloat()
        val viewH = height.toFloat()
        if (viewW <= 0f || viewH <= 0f || state.pageCount <= 0) return

        val first = runCatching { view.firstVisiblePage }.getOrDefault(0)
        val visibleCount = runCatching { view.visiblePagesCount }.getOrDefault(state.pageCount)
        val from = if (visibleCount <= 0) 0 else (first - 1).coerceAtLeast(0)
        val to = if (visibleCount <= 0) {
            state.pageCount - 1
        } else {
            (first + visibleCount + 1).coerceAtMost(state.pageCount - 1)
        }
        val pageRect = RectF()

        for (index in from..to) {
            val topLeft = runCatching { view.pdfToViewPoint(PdfPoint(index, 0f, 0f)) }.getOrNull() ?: continue
            val bottomRight = runCatching {
                view.pdfToViewPoint(PdfPoint(index, placeholderWidth, placeholderHeight))
            }.getOrNull() ?: continue
            pageRect.set(
                minOf(topLeft.x, bottomRight.x),
                minOf(topLeft.y, bottomRight.y),
                maxOf(topLeft.x, bottomRight.x),
                maxOf(topLeft.y, bottomRight.y),
            )
            val visibleRect = RectF(pageRect)
            if (!visibleRect.intersect(0f, 0f, viewW, viewH)) continue

            val bitmap = if (state.isLoaded(index)) obtainBitmap(index, state) else null
            if (bitmap != null) {
                val bw = bitmap.width.toFloat()
                val bh = bitmap.height.toFloat()
                val scale = minOf(pageRect.width() / bw, pageRect.height() / bh)
                val dw = bw * scale
                val dh = bh * scale
                val left = pageRect.left + (pageRect.width() - dw) / 2f
                val top = pageRect.top + (pageRect.height() - dh) / 2f
                canvas.drawBitmap(
                    bitmap,
                    null,
                    RectF(left, top, left + dw, top + dh),
                    pagePaint,
                )
            }
        }
    }
}

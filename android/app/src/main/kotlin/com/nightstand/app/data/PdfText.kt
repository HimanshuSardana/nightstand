package com.nightstand.app.data

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDNamedDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.Closeable
import java.io.File

data class PdfWord(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

data class PdfTocEntry(
    val title: String,
    val pageIndex: Int,
    val level: Int,
)

// PdfRenderer gives pages as pictures only: no outline, no text.
// PDFBox supplies both from the same file.
class PdfDocumentData(file: File) : Closeable {
    private val document: PDDocument = PDDocument.load(file)
    private val lock = Any()
    private val wordCache = mutableMapOf<Int, List<PdfWord>>()

    val outline: List<PdfTocEntry> by lazy { extractOutline() }

    fun wordsForPage(pageIndex: Int): List<PdfWord> = synchronized(lock) {
        wordCache[pageIndex] ?: extractWords(pageIndex).also { wordCache[pageIndex] = it }
    }

    override fun close() {
        runCatching { document.close() }
    }

    private fun extractWords(pageIndex: Int): List<PdfWord> {
        val pages = document.pages
        if (pageIndex !in 0 until pages.count) return emptyList()
        val box = pages.get(pageIndex).mediaBox
        val pageW = box.width
        val pageH = box.height
        if (pageW <= 0f || pageH <= 0f) return emptyList()
        val stripper = WordStripper(box.lowerLeftX, box.lowerLeftY, pageW, pageH)
        stripper.startPage = pageIndex + 1
        stripper.endPage = pageIndex + 1
        runCatching { stripper.getText(document) }
        stripper.finish()
        return stripper.words
            .sortedWith(compareBy<PdfWord>({ (it.top * 200).toInt() }, { it.top }, { it.left }))
            .filter { it.text.isNotBlank() }
    }

    private fun extractOutline(): List<PdfTocEntry> {
        val root = runCatching { document.documentCatalog.documentOutline }.getOrNull() ?: return emptyList()
        val out = mutableListOf<PdfTocEntry>()
        collect(root, 0, out)
        return out
    }

    private fun collect(node: PDOutlineNode, depth: Int, out: MutableList<PdfTocEntry>) {
        var child: PDOutlineItem? = runCatching { node.firstChild }.getOrNull()
        var guard = 0
        while (child != null && guard++ < 10000) {
            val item = child
            val title = runCatching { item.title }.getOrNull()
                ?.replace(Regex("\\s+"), " ")?.trim()
            val page = destinationPage(item)
            if (!title.isNullOrBlank() && page != null) {
                out.add(PdfTocEntry(title, page, depth))
            }
            runCatching { item.firstChild }?.getOrNull()?.let { collect(item, depth + 1, out) }
            child = runCatching { item.nextSibling }.getOrNull()
        }
    }

    private fun destinationPage(item: PDOutlineItem): Int? {
        val fromDestination = pageOfDestination(runCatching { item.destination }.getOrNull())
        if (fromDestination != null) return fromDestination
        val action = runCatching { item.action }.getOrNull()
        if (action is PDActionGoTo) {
            return pageOfDestination(runCatching { action.destination }.getOrNull())
        }
        return null
    }

    private fun pageOfDestination(destination: PDDestination?): Int? {
        var dest = destination ?: return null
        if (dest is PDNamedDestination) {
            val name = runCatching { dest.namedDestination }.getOrNull() ?: return null
            dest = runCatching {
                document.documentCatalog.dests?.getDestination(name)
            }.getOrNull() ?: return null
        }
        if (dest is PDPageDestination) {
            val page = runCatching { dest.page }.getOrNull() ?: return null
            val index = runCatching { document.pages.indexOf(page) }.getOrDefault(-1)
            return index.takeIf { it >= 0 }
        }
        return null
    }

    private class WordStripper(
        private val originX: Float,
        private val originY: Float,
        private val pageW: Float,
        private val pageH: Float,
    ) : PDFTextStripper() {
        val words = mutableListOf<PdfWord>()
        private val buffer = StringBuilder()
        private var left = 0f
        private var top = 0f
        private var right = 0f
        private var bottom = 0f
        private var baseline = 0f

        private fun flush() {
            if (buffer.isNotEmpty()) {
                words.add(
                    PdfWord(
                        text = buffer.toString(),
                        left = ((left - originX) / pageW).coerceIn(0f, 1f),
                        top = ((top - originY) / pageH).coerceIn(0f, 1f),
                        right = ((right - originX) / pageW).coerceIn(0f, 1f),
                        bottom = ((bottom - originY) / pageH).coerceIn(0f, 1f),
                    ),
                )
                buffer.setLength(0)
            }
        }

        override fun processTextPosition(textPosition: TextPosition) {
            super.processTextPosition(textPosition)
            val unicode = textPosition.unicode ?: return
            val x = textPosition.xDirAdj
            val y = textPosition.yDirAdj
            val w = textPosition.widthDirAdj
            val h = textPosition.heightDir
            if (unicode.isBlank() || unicode == "\u00A0") {
                flush()
                return
            }
            if (buffer.isNotEmpty()) {
                val gap = x - right
                if (kotlin.math.abs(y - baseline) > h * 0.6f || gap > h * 0.45f) {
                    flush()
                }
            }
            val charTop = y - h * 0.85f
            val charBottom = y + h * 0.25f
            if (buffer.isEmpty()) {
                left = x
                top = charTop
                bottom = charBottom
                baseline = y
            } else {
                top = minOf(top, charTop)
                bottom = maxOf(bottom, charBottom)
            }
            right = x + w
            buffer.append(unicode)
        }

        fun finish() = flush()
    }


}

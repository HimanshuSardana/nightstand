package com.nightstand.app.ui

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FormatColorFill
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.nightstand.app.data.Api
import com.nightstand.app.data.Book
import com.nightstand.app.data.Highlight
import com.nightstand.app.data.PdfDirection
import com.nightstand.app.data.PdfDocumentData
import com.nightstand.app.data.PdfWord
import com.nightstand.app.data.ServerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.Closeable
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

internal class NativePdf private constructor(
    private val pfd: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
    val documentData: PdfDocumentData?,
) : Closeable {
    val pageCount: Int = renderer.pageCount
    private val lock = Mutex()

    suspend fun render(index: Int, targetWidth: Int): Bitmap = lock.withLock {
        withContext(Dispatchers.IO) {
            val page = renderer.openPage(index)
            try {
                val width = targetWidth.coerceAtLeast(64)
                val height = (width.toFloat() * page.height / page.width).roundToInt().coerceAtLeast(64)
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap
            } finally {
                page.close()
            }
        }
    }

    override fun close() {
        runCatching { renderer.close() }
        runCatching { pfd.close() }
        runCatching { documentData?.close() }
    }

    companion object {
        fun open(file: File): NativePdf {
            val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            return try {
                NativePdf(pfd, PdfRenderer(pfd), runCatching { PdfDocumentData(file).also { it.outline } }.getOrNull())
            } catch (e: Exception) {
                pfd.close()
                throw e
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfReaderScreen(book: Book, onBack: () -> Unit) {
    var retryKey by remember { mutableIntStateOf(0) }
    val download = rememberDownloadedBook(book, retryKey)
    val holder = remember(book.id) { mutableStateOf<NativePdf?>(null) }
    var openError by remember(book.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(download) {
        val ready = download as? DownloadState.Ready ?: return@LaunchedEffect
        try {
            holder.value = withContext(Dispatchers.IO) { NativePdf.open(ready.file) }
            openError = null
        } catch (e: Exception) {
            openError = e.message ?: "this PDF could not be read"
        }
    }
    DisposableEffect(book.id) {
        onDispose { holder.value?.close() }
    }

    val pdf = holder.value
    if (openError != null) {
        ReaderLoading(book.title, DownloadState.Failed(openError!!), onBack, {
            openError = null
            holder.value?.close()
            holder.value = null
            retryKey++
        })
        return
    }
    if (pdf == null) {
        ReaderLoading(book.title, download, onBack, { retryKey++ })
        return
    }

    var showChrome by remember { mutableStateOf(true) }
    val theme = currentReaderTheme()
    var showContents by remember { mutableStateOf(false) }
    var dragPage by remember { mutableStateOf<Float?>(null) }
    var zoomedPage by remember { mutableStateOf<Int?>(null) }
    var highlights by remember(book.id) { mutableStateOf<List<Highlight>>(emptyList()) }
    var editHighlight by remember { mutableStateOf<Highlight?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val direction = ServerConfig.pdfDirection

    LaunchedEffect(book.id) {
        runCatching { Api.listHighlights(book.id) }.onSuccess { highlights = it }
    }

    fun createPdfHighlight(pageIndex: Int, rects: List<List<Float>>, text: String) {
        val rectsJson = JSONArray()
        rects.forEach { r -> rectsJson.put(JSONArray(r.map { it.toDouble() })) }
        val anchor = JSONObject().put("page", pageIndex + 1).put("rects", rectsJson)
        scope.launch {
            runCatching { Api.createHighlight(book.id, anchor, text.take(2000), ServerConfig.highlightColorName) }
                .onSuccess { created -> highlights = highlights + created }
                .onFailure { error ->
                    Toast.makeText(context, error.message ?: "could not save the highlight", Toast.LENGTH_SHORT).show()
                }
        }
    }

    fun createWordsHighlight(pageIndex: Int, words: List<PdfWord>) {
        if (words.isEmpty()) return
        val merged = mutableListOf<List<Float>>()
        var curL = words[0].left; var curT = words[0].top; var curR = words[0].right; var curB = words[0].bottom
        for (w in words.drop(1)) {
            if (kotlin.math.abs(w.top - curT) < 0.004f) {
                curR = maxOf(curR, w.right); curB = maxOf(curB, w.bottom); curT = minOf(curT, w.top)
            } else {
                merged.add(listOf(curL, curT, curR - curL, curB - curT))
                curL = w.left; curT = w.top; curR = w.right; curB = w.bottom
            }
        }
        merged.add(listOf(curL, curT, curR - curL, curB - curT))
        createPdfHighlight(pageIndex, merged, words.joinToString(" ") { it.text })
    }

    val initialPage = ((book.progress.page ?: 1) - 1).coerceIn(0, pdf.pageCount - 1)
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { pdf.pageCount })

    LaunchedEffect(pagerState.settledPage) {
        zoomedPage = null
        delay(350)
        val page = pagerState.settledPage + 1
        val location = JSONObject().put("page", page)
        runCatching { Api.saveBookProgress(book.id, location, page.toDouble() / pdf.pageCount) }
    }

    val currentPage = dragPage?.roundToInt()?.coerceIn(0, pdf.pageCount - 1) ?: pagerState.currentPage
    val overall = (currentPage + 1).toFloat() / pdf.pageCount
    val sliderPosition = if (pdf.pageCount > 1) currentPage.toFloat() / (pdf.pageCount - 1) else 0f

    fun jumpTo(page: Int) {
        val target = page.coerceIn(0, pdf.pageCount - 1)
        zoomedPage = null
        scope.launch { pagerState.scrollToPage(target) }
    }

    Box(Modifier.fillMaxSize().background(theme.background)) {
        ToggleChromeOnTap({ showChrome = !showChrome }, Modifier.fillMaxSize()) {
            if (direction == PdfDirection.Vertical) {
                VerticalPager(
                    state = pagerState,
                    userScrollEnabled = zoomedPage == null,
                    beyondViewportPageCount = 1,
                    modifier = Modifier.fillMaxSize(),
                ) { pageIndex ->
                    PdfPageView(
                        pdf = pdf,
                        pageIndex = pageIndex,
                        highlights = highlights.filter { it.page == pageIndex + 1 && it.rects.isNotEmpty() },
                        onHighlightWords = { selected -> createWordsHighlight(pageIndex, selected) },
                        onHighlightRect = { rect ->
                            createPdfHighlight(
                                pageIndex,
                                listOf(listOf(rect.left, rect.top, rect.width, rect.height)),
                                "",
                            )
                        },
                        onTapHighlight = { editHighlight = it },
                        onZoomed = { zoomed -> zoomedPage = if (zoomed) pageIndex else null },
                    )
                }
            } else {
                HorizontalPager(
                    state = pagerState,
                    userScrollEnabled = zoomedPage == null,
                    beyondViewportPageCount = 1,
                    modifier = Modifier.fillMaxSize(),
                ) { pageIndex ->
                    PdfPageView(
                        pdf = pdf,
                        pageIndex = pageIndex,
                        highlights = highlights.filter { it.page == pageIndex + 1 && it.rects.isNotEmpty() },
                        onHighlightWords = { selected -> createWordsHighlight(pageIndex, selected) },
                        onHighlightRect = { rect ->
                            createPdfHighlight(
                                pageIndex,
                                listOf(listOf(rect.left, rect.top, rect.width, rect.height)),
                                "",
                            )
                        },
                        onTapHighlight = { editHighlight = it },
                        onZoomed = { zoomed -> zoomedPage = if (zoomed) pageIndex else null },
                    )
                }
            }
        }

        if (showChrome) {
            Box(Modifier.align(Alignment.TopCenter)) {
                ReaderTopBar(
                    title = book.title,
                    subtitle = "Page ${currentPage + 1} of ${pdf.pageCount}",
                    overall = overall,
                    theme = theme,
                    onBack = onBack,
                    onContents = { showContents = true },
                )
            }
            Box(Modifier.align(Alignment.BottomCenter)) {
                ReaderBottomBar(
                    label = String.format(Locale.US, "%.2f%% (Page %d / %d)", overall * 100, currentPage + 1, pdf.pageCount),
                    position = sliderPosition,
                    theme = theme,
                    onPositionChange = { dragPage = it * (pdf.pageCount - 1) },
                    onPositionChangeFinished = {
                        val target = dragPage?.roundToInt() ?: pagerState.currentPage
                        dragPage = null
                        jumpTo(target)
                    },
                )
            }
        }
    }

    if (showContents) {
        ModalBottomSheet(
            onDismissRequest = { showContents = false },
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            val toc = pdf.documentData?.outline.orEmpty()
            Column(Modifier.fillMaxWidth()) {
                Text(
                    "Contents",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
                if (toc.isNotEmpty()) {
                    val currentEntry = toc.lastOrNull { it.pageIndex <= currentPage }
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp),
                        contentPadding = PaddingValues(vertical = 4.dp),
                    ) {
                        itemsIndexed(toc, key = { index, entry -> "$index-${entry.pageIndex}-${entry.level}-${entry.title.hashCode()}" }) { _, entry ->
                            val isCurrent = entry == currentEntry
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showContents = false
                                        jumpTo(entry.pageIndex)
                                    }
                                    .padding(
                                        start = (16 + entry.level * 18).dp,
                                        end = 16.dp,
                                        top = 10.dp,
                                        bottom = 10.dp,
                                    ),
                            ) {
                                Text(
                                    entry.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (isCurrent) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    "${entry.pageIndex + 1}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                } else {
                    Text(
                        "This PDF doesn't include a table of contents. Jump to a page:",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp),
                    ) {
                        items(pdf.pageCount) { index ->
                            PdfThumbnail(
                                pdf = pdf,
                                index = index,
                                current = index == currentPage,
                                onClick = {
                                    showContents = false
                                    jumpTo(index)
                                },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    editHighlight?.let { target ->
        HighlightColorDialog(
            preview = target.text.ifBlank { null },
            currentColor = target.color,
            onPick = { colorName ->
                editHighlight = null
                if (target.color != colorName) {
                    scope.launch {
                        runCatching { Api.updateHighlightColor(target.id, colorName) }
                            .onSuccess { updated ->
                                highlights = highlights.map { if (it.id == updated.id) updated else it }
                            }
                            .onFailure { error ->
                                Toast.makeText(context, error.message ?: "could not update the highlight", Toast.LENGTH_SHORT).show()
                            }
                    }
                }
            },
            onDismiss = { editHighlight = null },
            onDelete = {
                editHighlight = null
                scope.launch {
                    runCatching { Api.deleteHighlight(target.id) }
                        .onSuccess { highlights = highlights.filterNot { it.id == target.id } }
                        .onFailure { error ->
                            Toast.makeText(context, error.message ?: "could not delete the highlight", Toast.LENGTH_SHORT).show()
                        }
                }
            },
        )
    }
}

@Composable
private fun PdfPageView(
    pdf: NativePdf,
    pageIndex: Int,
    highlights: List<Highlight>,
    onHighlightWords: (List<PdfWord>) -> Unit,
    onHighlightRect: (Rect) -> Unit,
    onTapHighlight: (Highlight) -> Unit,
    onZoomed: (Boolean) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.roundToPx() }.coerceAtLeast(64)
        val bitmap by produceState<Bitmap?>(null, pageIndex, widthPx, pdf) {
            value = runCatching { pdf.render(pageIndex, widthPx) }.getOrNull()
        }
        val words by produceState<List<PdfWord>>(emptyList(), pageIndex, pdf) {
            value = withContext(Dispatchers.IO) {
                runCatching { pdf.documentData?.wordsForPage(pageIndex) }.getOrNull().orEmpty()
            }
        }
        val page = bitmap
        var scale by remember(pageIndex) { mutableFloatStateOf(1f) }
        var offset by remember(pageIndex) { mutableStateOf(Offset.Zero) }
        var selection by remember(pageIndex) { mutableStateOf<Rect?>(null) }
        var wordAnchor by remember(pageIndex) { mutableStateOf<Int?>(null) }
        var wordHead by remember(pageIndex) { mutableStateOf<Int?>(null) }
        var pendingRect by remember(pageIndex) { mutableStateOf<Rect?>(null) }
        var showToolbar by remember(pageIndex) { mutableStateOf(false) }
        val accent = MaterialTheme.colorScheme.primary
        val defaultFill = highlightColor(ServerConfig.highlightColorName).copy(alpha = 0.45f)

        if (page == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@BoxWithConstraints
        }

        val ratio = page.width.toFloat() / page.height
        val containerW = maxWidth.value
        val containerH = maxHeight.value
        val fitsByHeight = containerW / containerH > ratio
        val pageW = (if (fitsByHeight) containerH * ratio else containerW).dp
        val pageH = (if (fitsByHeight) containerH else containerW / ratio).dp

        fun wordAt(pos: Offset, nodeW: Float, nodeH: Float): Int? {
            if (words.isEmpty() || nodeW <= 0f || nodeH <= 0f) return null
            val fx = pos.x / nodeW
            val fy = pos.y / nodeH
            val direct = words.indexOfFirst { w ->
                fx >= w.left - 0.004f && fx <= w.right + 0.004f &&
                    fy >= w.top - 0.006f && fy <= w.bottom + 0.006f
            }
            if (direct >= 0) return direct
            var best = -1
            var bestDist = Float.MAX_VALUE
            words.forEachIndexed { index, w ->
                val dx = fx - (w.left + w.right) / 2f
                val dy = fy - (w.top + w.bottom) / 2f
                val dist = dx * dx + dy * dy * 4f
                if (dist < bestDist) {
                    bestDist = dist
                    best = index
                }
            }
            return best.takeIf { it >= 0 }
        }

        val selectedWords: List<PdfWord> = if (wordAnchor != null && wordHead != null && words.isNotEmpty()) {
            val lo = minOf(wordAnchor!!, wordHead!!).coerceIn(0, words.lastIndex)
            val hi = maxOf(wordAnchor!!, wordHead!!).coerceIn(0, words.lastIndex)
            words.subList(lo, hi + 1)
        } else {
            emptyList()
        }

        Box(
            modifier = Modifier
                .size(pageW, pageH)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                }
                .pointerInput(pageIndex, pageW, pageH) {
                    val nodeSize = size
                    awaitEachGesture {
                        do {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.count { it.pressed }
                            if (pressed >= 2 || scale > 1.01f) {
                                val zoom = event.calculateZoom()
                                val pan = event.calculatePan()
                                val nextScale = (scale * zoom).coerceIn(1f, 5f)
                                scale = nextScale
                                val candidate = if (nextScale <= 1.01f) Offset.Zero else offset + pan
                                val maxX = (nodeSize.width * (nextScale - 1f) / 2f).coerceAtLeast(0f)
                                val maxY = (nodeSize.height * (nextScale - 1f) / 2f).coerceAtLeast(0f)
                                offset = Offset(
                                    candidate.x.coerceIn(-maxX, maxX),
                                    candidate.y.coerceIn(-maxY, maxY),
                                )
                                onZoomed(nextScale > 1.01f)
                                event.changes.forEach { change ->
                                    if (change.pressed) change.consume()
                                }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                }
                .pointerInput(pageIndex, pageW, pageH, words) {
                    val nodeSize = size
                    detectDragGesturesAfterLongPress(
                        onDragStart = { start ->
                            showToolbar = false
                            pendingRect = null
                            if (words.isNotEmpty()) {
                                val idx = wordAt(start, nodeSize.width.toFloat(), nodeSize.height.toFloat())
                                wordAnchor = idx
                                wordHead = idx
                                selection = null
                            } else {
                                wordAnchor = null
                                wordHead = null
                                selection = Rect(start.x, start.y, start.x, start.y)
                            }
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            if (words.isNotEmpty()) {
                                wordHead = wordAt(change.position, nodeSize.width.toFloat(), nodeSize.height.toFloat())
                                    ?: wordHead
                            } else {
                                selection?.let { current ->
                                    val point = change.position
                                    selection = Rect(
                                        minOf(current.left, point.x),
                                        minOf(current.top, point.y),
                                        maxOf(current.right, point.x),
                                        maxOf(current.bottom, point.y),
                                    )
                                }
                            }
                        },
                        onDragEnd = {
                            if (words.isNotEmpty()) {
                                if (wordAnchor != null && wordHead != null) {
                                    showToolbar = true
                                } else {
                                    wordAnchor = null
                                    wordHead = null
                                }
                            } else {
                                val current = selection
                                selection = null
                                if (current != null && nodeSize.width > 0 && nodeSize.height > 0 &&
                                    current.width > 8f && current.height > 8f
                                ) {
                                    val x = (current.left / nodeSize.width).coerceIn(0f, 1f)
                                    val y = (current.top / nodeSize.height).coerceIn(0f, 1f)
                                    val width = (current.width / nodeSize.width).coerceIn(0f, 1f - x)
                                    val height = (current.height / nodeSize.height).coerceIn(0f, 1f - y)
                                    if (width > 0.005f && height > 0.005f) {
                                        pendingRect = Rect(x, y, x + width, y + height)
                                        showToolbar = true
                                    }
                                }
                            }
                        },
                        onDragCancel = {
                            selection = null
                            wordAnchor = null
                            wordHead = null
                            pendingRect = null
                            showToolbar = false
                        },
                    )
                }
                .pointerInput(pageIndex, pageW, pageH, highlights) {
                    val nodeSize = size
                    detectTapGestures(onTap = { pos ->
                        if (nodeSize.width > 0 && nodeSize.height > 0) {
                            val fx = pos.x / nodeSize.width
                            val fy = pos.y / nodeSize.height
                            val hit = highlights.firstOrNull { h ->
                                h.rects.any { r ->
                                    r.size == 4 &&
                                        fx >= r[0] - 0.004f && fx <= r[0] + r[2] + 0.004f &&
                                        fy >= r[1] - 0.006f && fy <= r[1] + r[3] + 0.006f
                                }
                            }
                            if (hit != null) {
                                onTapHighlight(hit)
                            } else if (showToolbar) {
                                showToolbar = false
                                wordAnchor = null
                                wordHead = null
                                pendingRect = null
                            }
                        }
                    })
                },
            contentAlignment = Alignment.Center,
        ) {
            Image(
                bitmap = page.asImageBitmap(),
                contentDescription = "Page ${pageIndex + 1}",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
            Canvas(Modifier.fillMaxSize()) {
                highlights.forEach { highlight ->
                    val fill = highlightColor(highlight.color).copy(alpha = 0.42f)
                    highlight.rects.forEach { rect ->
                        if (rect.size == 4) {
                            drawRect(
                                color = fill,
                                topLeft = Offset(rect[0] * size.width, rect[1] * size.height),
                                size = Size(rect[2] * size.width, rect[3] * size.height),
                            )
                        }
                    }
                }
                selectedWords.forEach { word ->
                    drawRect(
                        color = defaultFill,
                        topLeft = Offset(word.left * size.width, word.top * size.height),
                        size = Size(
                            (word.right - word.left) * size.width,
                            (word.bottom - word.top) * size.height,
                        ),
                    )
                }
                selection?.let { rect ->
                    drawRect(
                        color = accent.copy(alpha = 0.25f),
                        topLeft = rect.topLeft,
                        size = rect.size,
                    )
                    drawRect(
                        color = accent,
                        topLeft = rect.topLeft,
                        size = rect.size,
                        style = Stroke(width = 2f),
                    )
                }
            }
        }

        if (showToolbar && (selectedWords.isNotEmpty() || pendingRect != null)) {
            val boundsLeft = if (selectedWords.isNotEmpty()) selectedWords.minOf { it.left } else pendingRect!!.left
            val boundsTop = if (selectedWords.isNotEmpty()) selectedWords.minOf { it.top } else pendingRect!!.top
            val boundsRight = if (selectedWords.isNotEmpty()) selectedWords.maxOf { it.right } else pendingRect!!.right
            val boundsBottom = if (selectedWords.isNotEmpty()) selectedWords.maxOf { it.bottom } else pendingRect!!.bottom
            val pageWPx = with(density) { pageW.roundToPx() }.toFloat()
            val pageHPx = with(density) { pageH.roundToPx() }.toFloat()
            val originX = (with(density) { maxWidth.roundToPx() } - pageWPx) / 2f
            val originY = (with(density) { maxHeight.roundToPx() } - pageHPx) / 2f
            fun screenX(fraction: Float): Float =
                originX + pageWPx / 2f + (fraction * pageWPx - pageWPx / 2f) * scale + offset.x
            fun screenY(fraction: Float): Float =
                originY + pageHPx / 2f + (fraction * pageHPx - pageHPx / 2f) * scale + offset.y
            val selCenterX = (screenX(boundsLeft) + screenX(boundsRight)) / 2f
            val selTop = screenY(boundsTop)
            val selBottom = screenY(boundsBottom)
            val toolbarWPx = with(density) { 170.dp.roundToPx() }
            val abovePx = with(density) { 56.dp.roundToPx() }
            val gapPx = with(density) { 8.dp.roundToPx() }
            val desiredX = (selCenterX - toolbarWPx / 2f).roundToInt()
            val desiredY = if (selTop > abovePx) (selTop - abovePx).roundToInt() else (selBottom + gapPx).roundToInt()
            val provider = object : PopupPositionProvider {
                override fun calculatePosition(
                    anchorBounds: IntRect,
                    windowSize: IntSize,
                    layoutDirection: LayoutDirection,
                    popupContentSize: IntSize,
                ): IntOffset {
                    val maxX = (anchorBounds.width - popupContentSize.width).coerceAtLeast(0)
                    val maxY = (anchorBounds.height - popupContentSize.height).coerceAtLeast(0)
                    return IntOffset(
                        (anchorBounds.left + desiredX).coerceIn(anchorBounds.left, anchorBounds.left + maxX),
                        (anchorBounds.top + desiredY).coerceIn(anchorBounds.top, anchorBounds.top + maxY),
                    )
                }
            }
            Popup(
                popupPositionProvider = provider,
                properties = PopupProperties(focusable = false, dismissOnBackPress = false, dismissOnClickOutside = false),
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shadowElevation = 6.dp,
                    modifier = Modifier.width(170.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = {
                                if (selectedWords.isNotEmpty()) {
                                    onHighlightWords(selectedWords)
                                } else {
                                    pendingRect?.let { onHighlightRect(it) }
                                }
                                wordAnchor = null
                                wordHead = null
                                pendingRect = null
                                showToolbar = false
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Filled.FormatColorFill, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Highlight")
                        }
                        IconButton(
                            onClick = {
                                wordAnchor = null
                                wordHead = null
                                pendingRect = null
                                showToolbar = false
                            },
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Dismiss")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfThumbnail(
    pdf: NativePdf,
    index: Int,
    current: Boolean,
    onClick: () -> Unit,
) {
    val density = LocalDensity.current
    val widthPx = with(density) { 110.dp.roundToPx() }.coerceAtLeast(64)
    val bitmap by produceState<Bitmap?>(null, index, pdf) {
        value = runCatching { pdf.render(index, widthPx) }.getOrNull()
    }
    val page = bitmap
    val shape = RoundedCornerShape(8.dp)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(6.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(page?.let { it.width.toFloat() / it.height } ?: 0.72f)
                .background(
                    if (current) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    shape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (page != null) {
                Image(
                    bitmap = page.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(2.dp),
                )
            } else {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "${index + 1}",
            style = MaterialTheme.typography.labelSmall,
            color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

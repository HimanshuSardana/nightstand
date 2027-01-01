@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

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
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.material3.LoadingIndicator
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.PopupProperties
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.net.Uri
import android.view.View
import androidx.compose.ui.graphics.toArgb
import androidx.pdf.ExperimentalPdfApi
import androidx.pdf.PdfDocument
import androidx.pdf.SandboxedPdfLoader
import androidx.pdf.PdfPoint
import androidx.pdf.selection.SelectionMenuComponent
import androidx.pdf.view.PdfView
import androidx.pdf.selection.model.TextSelection
import com.nightstand.app.data.Api
import com.nightstand.app.data.Book
import com.nightstand.app.data.BooksStore
import com.nightstand.app.data.Highlight
import com.nightstand.app.data.PdfDirection
import com.nightstand.app.data.PdfDocumentData
import com.nightstand.app.data.PdfWord
import com.nightstand.app.data.ReadingStatsStore
import com.nightstand.app.data.ServerConfig
import com.nightstand.app.data.TtsManager
import com.nightstand.app.data.NarrationMediaController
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalPdfApi::class)
@Composable
fun PdfReaderScreen(book: Book, onBack: () -> Unit, initialHighlight: Highlight? = null) {
    var retryKey by remember { mutableIntStateOf(0) }
    val download = rememberDownloadedBook(book, retryKey)
    val holder = remember(book.id) { mutableStateOf<NativePdf?>(null) }
    var openError by remember(book.id) { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val loader = remember { SandboxedPdfLoader(context.applicationContext) }
    val documentHolder = remember(book.id) { mutableStateOf<PdfDocument?>(null) }
    var docError by remember(book.id) { mutableStateOf<String?>(null) }
    var pdfViewRef by remember { mutableStateOf<PdfView?>(null) }

    LaunchedEffect(download) {
        val ready = download as? DownloadState.Ready ?: return@LaunchedEffect
        try {
            holder.value = withContext(Dispatchers.IO) { NativePdf.open(ready.file) }
            openError = null
        } catch (e: Exception) {
            openError = e.message ?: "this PDF could not be read"
            return@LaunchedEffect
        }
        try {
            val pfd = withContext(Dispatchers.IO) {
                ParcelFileDescriptor.open(ready.file, ParcelFileDescriptor.MODE_READ_ONLY)
            }
            documentHolder.value = loader.openDocument(Uri.fromFile(ready.file), pfd)
            docError = null
        } catch (e: Exception) {
            docError = e.message ?: "this PDF could not be opened"
        }
    }
    DisposableEffect(book.id) {
        onDispose {
            holder.value?.close()
            documentHolder.value?.close()
        }
    }

    val pdf = holder.value
    val pdfDocument = documentHolder.value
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
    if (docError != null && pdfDocument == null) {
        ReaderLoading(book.title, DownloadState.Failed(docError!!), onBack, {
            docError = null
            retryKey++
        })
        return
    }
    ReadingSessionTracker(book.id, book.title)

    var showChrome by remember { mutableStateOf(true) }
    val theme = currentReaderTheme()
    val pageFlash = rememberEInkPageFlash()
    var showContents by remember { mutableStateOf(false) }
    var showNarrationSettings by remember { mutableStateOf(false) }
    var dragPage by remember { mutableStateOf<Float?>(null) }
    var highlights by remember(book.id) { mutableStateOf<List<Highlight>>(emptyList()) }
    var editHighlight by remember { mutableStateOf<Highlight?>(null) }
    val initialPage = ((initialHighlight?.page ?: book.progress.page ?: 1) - 1)
        .coerceIn(0, (pdf.pageCount - 1).coerceAtLeast(0))
    var currentPageState by remember(book.id, initialHighlight?.id) {
        mutableIntStateOf(initialPage)
    }
    var viewportPage by remember(book.id) { mutableIntStateOf(-1) }
    var restoringInitialPage by remember(book.id, initialHighlight?.id) { mutableStateOf(true) }
    var progressTracking by remember(book.id, initialHighlight?.id) {
        mutableStateOf(initialHighlight == null)
    }
    var furthestPage by remember(book.id, initialHighlight?.id) { mutableIntStateOf(initialPage) }
    var lastFlashedPage by remember(book.id, pdf) { mutableIntStateOf(currentPageState) }
    var pageFlashReady by remember(book.id, pdf) { mutableStateOf(false) }
    LaunchedEffect(book.id, pdf) {
        delay(500)
        pageFlashReady = true
    }
    LaunchedEffect(currentPageState) {
        if (pageFlashReady && currentPageState != lastFlashedPage) {
            pageFlash.trigger()
        }
        lastFlashedPage = currentPageState
    }
    var selectionBounds by remember(book.id) { mutableStateOf<List<OverlayHighlightRect>>(emptyList()) }
    var overlayRects by remember(book.id) { mutableStateOf<List<OverlayHighlightRect>>(emptyList()) }
    val currentOverlayRects = rememberUpdatedState(overlayRects)
    val currentHighlights = rememberUpdatedState(highlights)
    val handleColor = MaterialTheme.colorScheme.primary.toArgb()
    val scope = rememberCoroutineScope()

    val ttsManager = remember(book.id) { TtsManager(context) }
    var ttsPlaying by remember(book.id) { mutableStateOf(false) }
    var ttsStarted by remember(book.id) { mutableStateOf(false) }
    var ttsEnded by remember(book.id) { mutableStateOf(false) }
    var ttsPageIndex by remember(book.id) { mutableIntStateOf(-1) }
    var ttsRect by remember(book.id) { mutableStateOf<OverlayHighlightRect?>(null) }
    val ttsRectSnapshot = ttsRect
    val ttsColorArgb = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f).toArgb()
    val pageWordsCache = remember(book.id) {
        mutableMapOf<Int, Pair<String, List<Pair<IntRange, com.nightstand.app.data.PdfWord>>>>()
    }
    val ttsPageSizes = remember(book.id) { mutableMapOf<Int, Pair<Float, Float>>() }
    val currentPageForTts by rememberUpdatedState(currentPageState)

    suspend fun pdfPageText(page: Int): String {
        pageWordsCache[page]?.let { return it.first }
        val words = withContext(Dispatchers.IO) {
            pdf.documentData?.wordsForPage(page) ?: emptyList()
        }
        val sb = StringBuilder()
        val ranges = mutableListOf<Pair<IntRange, com.nightstand.app.data.PdfWord>>()
        for (word in words) {
            val trimmed = word.text.trim()
            if (trimmed.isEmpty()) continue
            if (sb.isNotEmpty()) sb.append(' ')
            val start = sb.length
            sb.append(trimmed)
            ranges += (start until sb.length) to word
        }
        val text = sb.toString()
        pageWordsCache[page] = text to ranges
        return text
    }

    fun startPdfNarration(fromPage: Int) {
        ttsManager.play(pdf.pageCount, fromPage.coerceIn(0, (pdf.pageCount - 1).coerceAtLeast(0))) { page ->
            pdfPageText(page)
        }
        ttsStarted = true
        ttsEnded = false
    }

    fun playPdfTts() {
        progressTracking = true
        restoringInitialPage = false
        if (ttsEnded || !ttsStarted) startPdfNarration(currentPageForTts) else ttsManager.resume()
    }

    fun togglePdfTts() {
        if (ttsPlaying) ttsManager.pause() else playPdfTts()
    }

    val mediaController = remember(book.id) {
        lateinit var controller: NarrationMediaController
        controller = NarrationMediaController(
            context,
            book.title,
            onPlayRequest = { playPdfTts() },
            onPauseRequest = { ttsManager.pause() },
            onStopRequest = {
                ttsManager.stop()
                ttsPlaying = false
                ttsStarted = false
                ttsEnded = true
                ttsPageIndex = -1
                ttsRect = null
                controller.hide()
            },
        )
        controller
    }

    LaunchedEffect(ttsPlaying, currentPageState) {
        mediaController.setPlaying(ttsPlaying, "Page ${currentPageState + 1} of ${pdf.pageCount}")
    }

    LaunchedEffect(ttsManager) {
        ttsManager.onPlayingChanged = { playing -> ttsPlaying = playing }
        ttsManager.listener = object : TtsManager.Listener {
            override fun onWord(itemIndex: Int, start: Int, end: Int) {
                scope.launch {
                    if (itemIndex != ttsPageIndex) {
                        ttsPageIndex = itemIndex
                        runCatching { pdfViewRef?.scrollToPage(itemIndex) }
                    }
                    val ranges = pageWordsCache[itemIndex]?.second ?: return@launch
                    val match = ranges.firstOrNull { start in it.first } ?: return@launch
                    val word = match.second
                    val doc = documentHolder.value ?: return@launch
                    val size = ttsPageSizes.getOrPut(itemIndex) {
                        val info = doc.getPageInfo(itemIndex)
                        info.width.toFloat() to info.height.toFloat()
                    }
                    ttsRect = OverlayHighlightRect(
                        pageNum = itemIndex,
                        left = word.left * size.first,
                        top = word.top * size.second,
                        right = word.right * size.first,
                        bottom = word.bottom * size.second,
                        colorArgb = ttsColorArgb,
                    )
                }
            }

            override fun onFinished() {
                scope.launch {
                    mediaController.hide()
                    ttsPlaying = false
                    ttsEnded = true
                    ttsPageIndex = -1
                    ttsRect = null
                }
            }

            override fun onError(message: String) {
                scope.launch {
                    mediaController.hide()
                    ttsPlaying = false
                    ttsEnded = true
                    ttsRect = null
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    DisposableEffect(book.id, ttsManager) {
        onDispose {
            ttsManager.shutdown()
            mediaController.release()
        }
    }

    LaunchedEffect(book.id) {
        runCatching { Api.listHighlights(book.id) }.onSuccess { highlights = it }
    }

    suspend fun saveSelection(captured: androidx.pdf.selection.Selection?) {
        // Read the holder, not the composition-captured pdfDocument: the
        // selection-menu preparer is registered once in the PdfView factory
        // and would otherwise keep the first-pass (null) document forever.
        val doc = documentHolder.value ?: run {
            android.util.Log.w("NightstandPdf", "saveSelection: no document")
            return
        }
        val selection = captured ?: run {
            android.util.Log.w("NightstandPdf", "saveSelection: no captured selection (type=null)")
            return
        }
        android.util.Log.i(
            "NightstandPdf",
            "saveSelection: type=${selection.javaClass.name} bounds=${selection.bounds.size}",
        )
        val byPage = selection.bounds.groupBy { it.pageNum }
        for ((pageNum, rects) in byPage) {
            val info = runCatching { doc.getPageInfo(pageNum) }.getOrNull() ?: continue
            val w = info.width.toFloat().coerceAtLeast(1f)
            val h = info.height.toFloat().coerceAtLeast(1f)
            val rectsJson = JSONArray()
            rects.forEach { r ->
                rectsJson.put(
                    JSONArray(
                        listOf(
                            (r.left / w).toDouble(),
                            (r.top / h).toDouble(),
                            ((r.right - r.left) / w).toDouble(),
                            ((r.bottom - r.top) / h).toDouble(),
                        ),
                    ),
                )
            }
            val anchor = JSONObject().put("page", pageNum + 1).put("rects", rectsJson)
            runCatching {
                Api.createHighlight(
                    book.id,
                    anchor,
                    (selection as? TextSelection)?.text?.toString().orEmpty().take(2000),
                    ServerConfig.highlightColorName,
                )
            }.onSuccess { created ->
                    android.util.Log.i("NightstandPdf", "highlight saved id=${created.id} page=${created.page}")
                    highlights = highlights + created
                }
                .onFailure { error ->
                    android.util.Log.e("NightstandPdf", "highlight save failed", error)
                    Toast.makeText(
                        context,
                        error.message ?: "could not save the highlight",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
        }
        pdfViewRef?.clearCurrentSelection()
    }

    LaunchedEffect(pdfDocument, pdfViewRef, initialHighlight?.id) {
        val view = pdfViewRef ?: return@LaunchedEffect
        if (pdfDocument == null) return@LaunchedEffect
        var attempts = 0
        while (restoringInitialPage && viewportPage != initialPage && attempts < 15) {
            runCatching { view.scrollToPage(initialPage) }
            attempts++
            withFrameNanos {}
            delay(if (attempts < 3) 32 else 100)
        }
        if (restoringInitialPage && viewportPage != initialPage) {
            runCatching { view.scrollToPage(initialPage) }
            withFrameNanos {}
        }
        restoringInitialPage = false
    }

    LaunchedEffect(currentPageState, pdfDocument, progressTracking, restoringInitialPage) {
        if (pdfDocument == null || !progressTracking || restoringInitialPage) return@LaunchedEffect
        delay(350)
        val page = currentPageState + 1
        val location = JSONObject().put("page", page)
        BooksStore.saveProgress(book.id, location, page.toDouble() / pdf.pageCount)
    }

    LaunchedEffect(book.id, pdfDocument, progressTracking, restoringInitialPage) {
        if (pdfDocument == null || !progressTracking || restoringInitialPage) return@LaunchedEffect
        if (initialHighlight != null || ReadingStatsStore.hasBook(book.id)) return@LaunchedEffect
        val words = withContext(Dispatchers.IO) {
            pdf.documentData?.wordsForPage(initialPage)?.size ?: 0
        }
        if (words > 0) ReadingStatsStore.addWords(book.id, book.title, words.toLong())
    }

    LaunchedEffect(currentPageState, pdfDocument, progressTracking, restoringInitialPage) {
        if (pdfDocument == null || !progressTracking || restoringInitialPage) return@LaunchedEffect
        val target = currentPageState.coerceIn(0, (pdf.pageCount - 1).coerceAtLeast(0))
        if (target > furthestPage) {
            val jump = target - furthestPage
            if (jump in 1..2) {
                val words = withContext(Dispatchers.IO) {
                    (furthestPage + 1..target).sumOf { index ->
                        pdf.documentData?.wordsForPage(index)?.size ?: 0
                    }
                }
                if (words > 0) ReadingStatsStore.addWords(book.id, book.title, words.toLong())
            }
            furthestPage = target
        }
    }

    LaunchedEffect(pdfDocument, highlights) {
        val doc = pdfDocument ?: return@LaunchedEffect
        val sizes = mutableMapOf<Int, Pair<Float, Float>>()
        val converted = mutableListOf<OverlayHighlightRect>()
        for (highlight in highlights) {
            val pageNum = (highlight.page ?: continue) - 1
            if (pageNum !in 0 until pdf.pageCount) continue
            val size = sizes.getOrPut(pageNum) {
                val info = doc.getPageInfo(pageNum)
                info.width.toFloat() to info.height.toFloat()
            }
            val colorArgb = highlightColor(highlight.color).copy(alpha = 0.45f).toArgb()
            highlight.rects.forEach { rect ->
                if (rect.size == 4) {
                    converted.add(
                        OverlayHighlightRect(
                            pageNum = pageNum,
                            left = rect[0] * size.first,
                            top = rect[1] * size.second,
                            right = (rect[0] + rect[2]) * size.first,
                            bottom = (rect[1] + rect[3]) * size.second,
                            colorArgb = colorArgb,
                            highlightId = highlight.id,
                        ),
                    )
                }
            }
        }
        overlayRects = converted
    }

    val currentPage = dragPage?.roundToInt()?.coerceIn(0, pdf.pageCount - 1)
        ?: currentPageState.coerceIn(0, pdf.pageCount - 1)
    val overall = (currentPage + 1).toFloat() / pdf.pageCount
    val sliderPosition = if (pdf.pageCount > 1) currentPage.toFloat() / (pdf.pageCount - 1) else 0f

    fun jumpTo(page: Int) {
        val target = page.coerceIn(0, pdf.pageCount - 1)
        progressTracking = true
        restoringInitialPage = false
        pdfViewRef?.scrollToPage(target)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(theme.background)
            .semantics {
                onClick(label = "Show or hide reader controls") {
                    showChrome = !showChrome
                    true
                }
            },
    ) {
        Box(Modifier.fillMaxSize()) {
            AndroidView(
                factory = { ctx ->
                    var downTime = 0L
                        var downX = 0f
                        var downY = 0f
                        PdfView(ctx).apply {
                        pdfViewRef = this
                        setOnTouchListener { _, event ->
                            when (event.actionMasked) {
                                android.view.MotionEvent.ACTION_DOWN -> {
                                    downTime = event.eventTime
                                    downX = event.x
                                    downY = event.y
                                    false
                                }
                                android.view.MotionEvent.ACTION_MOVE -> {
                                    val dx = event.x - downX
                                    val dy = event.y - downY
                                    if (dx * dx + dy * dy > 12 * 12) {
                                        progressTracking = true
                                        restoringInitialPage = false
                                    }
                                    false
                                }
                                android.view.MotionEvent.ACTION_UP -> {
                                    val dt = event.eventTime - downTime
                                    val dx = event.x - downX
                                    val dy = event.y - downY
                                    if (dt < 250 && dx * dx + dy * dy < 24 * 24) {
                                        val view = pdfViewRef
                                        val hit = if (view != null) {
                                            currentOverlayRects.value.firstOrNull { rect ->
                                                val tl = view.pdfToViewPoint(
                                                    PdfPoint(rect.pageNum, rect.left, rect.top),
                                                ) ?: return@firstOrNull false
                                                val br = view.pdfToViewPoint(
                                                    PdfPoint(rect.pageNum, rect.right, rect.bottom),
                                                ) ?: return@firstOrNull false
                                                val left = minOf(tl.x, br.x)
                                                val right = maxOf(tl.x, br.x)
                                                val top = minOf(tl.y, br.y)
                                                val bottom = maxOf(tl.y, br.y)
                                                event.x in left..right && event.y in top..bottom
                                            }?.highlightId
                                        } else {
                                            null
                                        }
                                        if (hit != null) {
                                            editHighlight = currentHighlights.value.firstOrNull { it.id == hit }
                                        } else {
                                            showChrome = !showChrome
                                        }
                                    } else if (dx * dx + dy * dy > 12 * 12) {
                                        progressTracking = true
                                        restoringInitialPage = false
                                    }
                                    false
                                }
                                else -> false
                            }
                        }
                        addOnViewportChangedListener(
                            object : PdfView.OnViewportChangedListener {
                                override fun onViewportChanged(
                                    firstVisiblePage: Int,
                                    visiblePagesCount: Int,
                                    visiblePageRects: android.util.SparseArray<android.graphics.RectF>,
                                    zoom: Float,
                                ) {
                                    if (restoringInitialPage && firstVisiblePage != initialPage) return
                                    if (restoringInitialPage && firstVisiblePage == initialPage) {
                                        restoringInitialPage = false
                                    }
                                    viewportPage = firstVisiblePage
                                    currentPageState = firstVisiblePage
                                }
                            },
                        )
                        addOnSelectionChangedListener(
                            object : PdfView.OnSelectionChangedListener {
                                override fun onSelectionChanged(newSelection: androidx.pdf.selection.Selection?) {
                                    val textSelection = newSelection as? TextSelection
                                    selectionBounds = textSelection?.bounds?.map { rect ->
                                        OverlayHighlightRect(
                                            pageNum = rect.pageNum,
                                            left = rect.left,
                                            top = rect.top,
                                            right = rect.right,
                                            bottom = rect.bottom,
                                            colorArgb = 0,
                                        )
                                    }.orEmpty()
                                }
                            },
                        )
                        addSelectionMenuItemPreparer(
                            object : PdfView.SelectionMenuItemPreparer {
                                override fun onPrepareSelectionMenuItems(
                                    items: MutableList<androidx.pdf.selection.ContextMenuComponent>,
                                ) {
                                    items.add(
                                        SelectionMenuComponent("highlight", "Highlight", null) {
                                            val captured = pdfViewRef?.currentSelection
                                            close()
                                            scope.launch { saveSelection(captured) }
                                        },
                                    )
                                }
                            },
                        )
                    }
                },
                update = { view ->
                    if (view.pdfDocument !== pdfDocument) {
                        view.pdfDocument = pdfDocument
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }

        AndroidView(
            factory = { ctx ->
                HighlightOverlayView(ctx).also { overlay ->
                    pdfViewRef?.addOnViewportChangedListener(
                            object : PdfView.OnViewportChangedListener {
                                override fun onViewportChanged(
                                    firstVisiblePage: Int,
                                    visiblePagesCount: Int,
                                    visiblePageRects: android.util.SparseArray<android.graphics.RectF>,
                                    zoom: Float,
                                ) {
                                    overlay.invalidate()
                                }
                            },
                        )
                }
            },
            update = { view ->
                view.pdfView = pdfViewRef
                view.rects = overlayRects + listOfNotNull(ttsRectSnapshot)
                view.selectionRects = selectionBounds
                view.handleColorArgb = handleColor
                view.invalidate()
            },
            modifier = Modifier.fillMaxSize(),
        )

        Box(Modifier.align(Alignment.TopCenter)) {
            SlideDownOnVisible(showChrome) {
                ReaderTopBar(
                    title = book.title,
                    subtitle = "Page ${currentPage + 1} of ${pdf.pageCount}",
                    overall = overall,
                    theme = theme,
                    onBack = onBack,
                    onContents = { showContents = true },
                    ttsPlaying = ttsPlaying,
                    onToggleTts = { togglePdfTts() },
                    onLongClickTts = { showNarrationSettings = true },
                )
            }
        }
        Box(Modifier.align(Alignment.BottomCenter)) {
            SlideUpOnVisible(showChrome) {
                ReaderBottomBar(
                    label = "${(overall * 100).toInt()}% · Page ${currentPage + 1} of ${pdf.pageCount}",
                    position = sliderPosition,
                    theme = theme,
                    onPositionChange = { dragPage = it * (pdf.pageCount - 1) },
                    onPositionChangeFinished = {
                        val target = dragPage?.roundToInt() ?: currentPageState
                        dragPage = null
                        jumpTo(target)
                    },
                )
            }
        }
        EInkPageFlashOverlay(pageFlash, theme)
    }

    if (showNarrationSettings) {
        NarrationSettingsSheet(
            ttsManager = ttsManager,
            onDismiss = { showNarrationSettings = false },
        )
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
    val shape = ereaderAwareShape(RoundedCornerShape(8.dp))
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .selectable(
                selected = current,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .semantics { contentDescription = "Page ${index + 1}" }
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
                LoadingIndicator(Modifier.size(18.dp))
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


private data class OverlayHighlightRect(
    val pageNum: Int,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val colorArgb: Int,
    val highlightId: String? = null,
)

// Draws saved highlights through PdfView's own pdf->view transform, so
// position/zoom stay correct without duplicating its layout math.
private class HighlightOverlayView(context: android.content.Context) : View(context) {
    var pdfView: androidx.pdf.view.PdfView? = null
    var rects: List<OverlayHighlightRect> = emptyList()
    var selectionRects: List<OverlayHighlightRect> = emptyList()
    var handleColorArgb: Int = 0xFF6750A4.toInt()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val view = pdfView ?: return
        val tmpRect = RectF()
        for (rect in rects) {
            val topLeft = view.pdfToViewPoint(PdfPoint(rect.pageNum, rect.left, rect.top)) ?: continue
            val bottomRight = view.pdfToViewPoint(PdfPoint(rect.pageNum, rect.right, rect.bottom)) ?: continue
            tmpRect.set(
                minOf(topLeft.x, bottomRight.x),
                minOf(topLeft.y, bottomRight.y),
                maxOf(topLeft.x, bottomRight.x),
                maxOf(topLeft.y, bottomRight.y),
            )
            val visible = RectF(tmpRect)
            if (!visible.intersect(0f, 0f, width.toFloat(), height.toFloat())) continue
            paint.color = rect.colorArgb
            canvas.drawRect(tmpRect, paint)
        }
        drawHandles(canvas, view)
    }

    // PdfView alpha18 selection handles render invisibly; draw our own at
    // the same boundary points using PdfView's transform.
    private fun drawHandles(canvas: Canvas, pdfView: androidx.pdf.view.PdfView) {
        if (selectionRects.isEmpty()) return
        val density = resources.displayMetrics.density
        val radius = 10f * density
        val first = selectionRects.first()
        val last = selectionRects.last()
        val start = pdfView.pdfToViewPoint(PdfPoint(first.pageNum, first.left, first.top)) ?: return
        val end = pdfView.pdfToViewPoint(PdfPoint(last.pageNum, last.right, last.bottom)) ?: return
        handlePaint.color = handleColorArgb
        drawTeardrop(canvas, start.x, start.y, radius)
        drawTeardrop(canvas, end.x, end.y, radius)
    }

    private fun drawTeardrop(canvas: Canvas, tipX: Float, tipY: Float, radius: Float) {
        val density = resources.displayMetrics.density
        val centerY = tipY + radius * 0.95f
        val path = android.graphics.Path().apply {
            moveTo(tipX, tipY)
            lineTo(tipX - radius * 0.55f, centerY - radius * 0.35f)
            addArc(
                RectF(tipX - radius, centerY - radius, tipX + radius, centerY + radius),
                180f, 360f,
            )
            lineTo(tipX, tipY)
            close()
        }
        canvas.drawPath(path, handlePaint)
        handlePaint.color = android.graphics.Color.WHITE
        handlePaint.style = Paint.Style.STROKE
        handlePaint.strokeWidth = 1.5f * density
        canvas.drawPath(path, handlePaint)
        handlePaint.style = Paint.Style.FILL
        handlePaint.color = handleColorArgb
    }
}

@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.nightstand.app.ui

import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.runtime.key
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.pdf.ExperimentalPdfApi
import androidx.pdf.PdfDocument
import androidx.pdf.SandboxedPdfLoader
import androidx.pdf.view.PdfView
import com.nightstand.app.data.Api
import com.nightstand.app.data.ChapterPage
import coil3.BitmapImage
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import com.nightstand.app.data.MangaPageStore
import com.nightstand.app.data.MangaPdfCache
import com.nightstand.app.data.MangaStatsStore
import com.nightstand.app.data.RecentReadingStore
import com.nightstand.app.data.MangaPdfBuilder
import com.nightstand.app.data.MangaReadingMode
import com.nightstand.app.data.ServerConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalPdfApi::class)
@Composable
fun MangaPdfReaderScreen(chapterId: String, seriesId: String, onBack: () -> Unit, onNextChapter: (String) -> Unit) {
    val context = LocalContext.current
    val theme = currentReaderTheme()
    val pageFlash = rememberEInkPageFlash()
    val accent = MaterialTheme.colorScheme.primary
    val loader = remember { SandboxedPdfLoader(context.applicationContext) }
    val scope = rememberCoroutineScope()
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current

    var data by remember(chapterId) { mutableStateOf<ChapterPage?>(null) }
    var fetchError by remember(chapterId) { mutableStateOf<String?>(null) }
    var retryKey by remember(chapterId) { mutableIntStateOf(0) }
    var buildError by remember(chapterId) { mutableStateOf<String?>(null) }

    var pdfFile by remember(chapterId) { mutableStateOf<File?>(null) }
    var placeholderMode by remember(chapterId) { mutableStateOf(false) }
    var pageStore by remember(chapterId) { mutableStateOf<MangaPageStore?>(null) }
    var overlayRef by remember(chapterId) { mutableStateOf<MangaPagesOverlayView?>(null) }
    var placeholderW by remember(chapterId) { mutableIntStateOf(MangaPdfBuilder.PLACEHOLDER_WIDTH) }
    var placeholderH by remember(chapterId) { mutableIntStateOf(MangaPdfBuilder.PLACEHOLDER_HEIGHT) }
    val density = LocalDensity.current
    var loadingMarks by remember(chapterId) { mutableStateOf<List<PageLoadingMark>>(emptyList()) }
    var document by remember(chapterId) { mutableStateOf<PdfDocument?>(null) }
    var pageCount by remember(chapterId) { mutableIntStateOf(0) }
    var currentPage by remember(chapterId) { mutableIntStateOf(0) }
    var pendingPage by remember(chapterId) { mutableStateOf<Int?>(null) }
    var statsRestored by remember(chapterId) { mutableStateOf(false) }
    var pdfViewRef by remember(chapterId) { mutableStateOf<PdfView?>(null) }
    var showChrome by remember(chapterId) { mutableStateOf(true) }
    var showMangaSettings by remember(chapterId) { mutableStateOf(false) }
    var dragPage by remember(chapterId) { mutableStateOf<Float?>(null) }
    var sheetPage by remember(chapterId) { mutableStateOf<Int?>(null) }
    var pagerStateRef by remember(chapterId) { mutableStateOf<PagerState?>(null) }
    var pageVersion by remember(chapterId) { mutableIntStateOf(0) }
    val readingMode = ServerConfig.mangaReadingMode
    val pagedMode = readingMode != MangaReadingMode.LongStrip
    var actionBusy by remember(chapterId) { mutableStateOf(false) }
    var nextChapterId by remember(chapterId) { mutableStateOf<String?>(null) }
    var pullOffsetPx by remember(chapterId) { mutableFloatStateOf(0f) }
    var pullArmed by remember(chapterId) { mutableStateOf(false) }

    fun updateLoadingMarks() {
        val view = pdfViewRef
        val st = pageStore
        if (!placeholderMode || view == null || st == null) {
            if (loadingMarks.isNotEmpty()) loadingMarks = emptyList()
            return
        }
        val viewW = view.width.toFloat()
        val viewH = view.height.toFloat()
        if (viewW <= 0f || viewH <= 0f) return
        val first = runCatching { view.firstVisiblePage }.getOrDefault(0)
        val count = runCatching { view.visiblePagesCount }.getOrDefault(st.pageCount)
        val from = if (count <= 0) 0 else (first - 1).coerceAtLeast(0)
        val to = if (count <= 0) st.pageCount - 1 else (first + count + 1).coerceAtMost(st.pageCount - 1)
        val marks = mutableListOf<PageLoadingMark>()
        val pageRect = android.graphics.RectF()
        val visible = android.graphics.RectF()
        for (i in from..to) {
            if (st.isLoaded(i) || st.isFailed(i)) continue
            val tl = runCatching { view.pdfToViewPoint(androidx.pdf.PdfPoint(i, 0f, 0f)) }.getOrNull() ?: continue
            val br = runCatching {
                view.pdfToViewPoint(androidx.pdf.PdfPoint(i, placeholderW.toFloat(), placeholderH.toFloat()))
            }.getOrNull() ?: continue
            pageRect.set(
                minOf(tl.x, br.x),
                minOf(tl.y, br.y),
                maxOf(tl.x, br.x),
                maxOf(tl.y, br.y),
            )
            visible.set(pageRect)
            if (!visible.intersect(0f, 0f, viewW, viewH)) continue
            marks.add(
                PageLoadingMark(
                    key = i,
                    x = with(density) { visible.centerX().toDp() },
                    y = with(density) { visible.centerY().toDp() },
                ),
            )
        }
        loadingMarks = marks
    }

    LaunchedEffect(chapterId, retryKey) {
        try {
            data = Api.getChapter(chapterId)
            fetchError = null
        } catch (e: Exception) {
            fetchError = e.message ?: "could not load this chapter"
        }
    }

    val chapterData = data
    LaunchedEffect(chapterData) {
        val info = chapterData ?: return@LaunchedEffect
        RecentReadingStore.recordManga(context, info.series, info.chapter)
    }
    MangaReadingSessionTracker(seriesId, chapterData?.series?.title ?: "Manga")
    val urls = chapterData?.pages?.mapNotNull { Api.absolute(it) } ?: emptyList()
    val number = chapterData?.let {
        val n = it.chapter.number
        if (n % 1.0 == 0.0) n.toInt().toString() else n.toString()
    } ?: ""

    LaunchedEffect(seriesId, chapterData?.chapter?.number) {
        val currentNumber = chapterData?.chapter?.number ?: return@LaunchedEffect
        if (nextChapterId != null) return@LaunchedEffect
        runCatching { Api.listChapters(seriesId) }.onSuccess { chapters ->
            nextChapterId = chapters
                .filter { it.number > currentNumber }
                .minByOrNull { it.number }
                ?.id
        }
    }

    fun goNextChapter() {
        scope.launch {
            val next = nextChapterId ?: runCatching {
                val currentNumber = chapterData?.chapter?.number ?: return@runCatching null
                Api.listChapters(seriesId)
                    .filter { it.number > currentNumber }
                    .minByOrNull { it.number }
                    ?.id
            }.getOrNull()
            if (next == null) {
                Toast.makeText(context, "No next chapter", Toast.LENGTH_SHORT).show()
                return@launch
            }
            runCatching { Api.setChapterRead(chapterId, true) }
            chapterData?.let { info ->
                MangaStatsStore.markChapterCompleted(
                    seriesId = seriesId,
                    seriesTitle = info.series.title,
                    chapterId = chapterId,
                    seriesChapterCount = info.series.chapterCount,
                )
            }
            onNextChapter(next)
        }
    }

    LaunchedEffect(chapterId, retryKey, chapterData) {
        if (chapterData == null || urls.isEmpty()) return@LaunchedEffect
        buildError = null
        val restoreIdx = chapterData.chapter.lastPageRead.coerceIn(0, urls.lastIndex)
        if (chapterData.chapter.lastPageRead >= 0) {
            MangaStatsStore.skipToPage(chapterId, restoreIdx)
        }
        if (pendingPage == null) pendingPage = restoreIdx
        val finalFile = MangaPdfBuilder.chapterPdf(context, chapterId)
        if (finalFile.exists() && finalFile.length() > 0) {
            placeholderMode = false
            pageStore = null
            pdfFile = finalFile
            return@LaunchedEffect
        }

        // No cached PDF yet: download page 0 first to learn the chapter's page
        // aspect ratio, then open a placeholder document that already has every
        // page as a black rectangle of that size, so the viewer shows the whole
        // chapter at once. Remaining pages are downloaded and overlaid
        // individually as they arrive, and the cached PDF is assembled after.
        val dir = MangaPdfBuilder.pagesDir(context, chapterId)
        withContext(Dispatchers.IO) {
            dir.deleteRecursively()
            dir.mkdirs()
        }
        val loader = SingletonImageLoader.get(context.applicationContext)

        suspend fun fetchPage(index: Int): Boolean {
            for (attempt in 0 until 3) {
                currentCoroutineContext().ensureActive()
                try {
                    val result = loader.execute(ImageRequest.Builder(context).data(urls[index]).build())
                    var bitmap = (result.image as? BitmapImage)?.bitmap
                        ?: error("page ${index + 1} could not be loaded")
                    bitmap = MangaPdfBuilder.scalePage(bitmap)
                    val tmp = File(dir, "$index.jpg.part")
                    val target = File(dir, "$index.jpg")
                    withContext(Dispatchers.IO) {
                        tmp.outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out) }
                        if (target.exists()) target.delete()
                        if (!tmp.renameTo(target)) {
                            tmp.copyTo(target, overwrite = true)
                            tmp.delete()
                        }
                    }
                    return true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    delay(400)
                }
            }
            return false
        }

        val store = MangaPageStore(dir, urls.size)
        var firstLoaded = false
        var w = MangaPdfBuilder.PLACEHOLDER_WIDTH
        var h = MangaPdfBuilder.PLACEHOLDER_HEIGHT
        if (urls.isNotEmpty()) {
            firstLoaded = fetchPage(0)
            if (firstLoaded) {
                store.markLoaded(0)
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(File(dir, "0.jpg").absolutePath, opts)
                if (opts.outWidth > 0 && opts.outHeight > 0) {
                    w = opts.outWidth
                    h = opts.outHeight
                }
            }
        }
        placeholderW = w
        placeholderH = h
        val placeholder = try {
            withContext(Dispatchers.IO) {
                MangaPdfBuilder.createPlaceholderPdf(context, chapterId, urls.size, w, h)
            }
        } catch (e: Exception) {
            buildError = e.message ?: "could not prepare this chapter"
            return@LaunchedEffect
        }
        pageStore = store
        placeholderMode = true
        pdfFile = placeholder

        val remaining = ((if (firstLoaded) 1 else 0) until urls.size).toMutableSet()
        while (remaining.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val anchor = if (pageCount > 0) currentPage else restoreIdx
            val index = remaining.minByOrNull { kotlin.math.abs(it - anchor) } ?: break
            remaining.remove(index)
            val ok = fetchPage(index)
            if (ok) {
                store.markLoaded(index)
                pageVersion++
                overlayRef?.post { overlayRef?.invalidate() }
                updateLoadingMarks()
            } else {
                store.markFailed(index)
                pageVersion++
            }
        }

        if (!store.hasFailures) {
            try {
                val built = withContext(Dispatchers.IO) {
                    MangaPdfBuilder.assembleFromPageFiles(context, chapterId, dir, urls.size)
                }
                if (built != null) {
                    MangaPdfBuilder.chapterPlaceholder(context, chapterId).delete()
                    MangaPdfCache.pruneChapterCache(context)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    LaunchedEffect(placeholderMode, pageStore, document) {
        if (!placeholderMode) {
            loadingMarks = emptyList()
            return@LaunchedEffect
        }
        while (true) {
            updateLoadingMarks()
            val st = pageStore
            if (st != null && st.isResolved()) break
            delay(50)
        }
    }

    LaunchedEffect(pdfFile) {
        val file = pdfFile ?: return@LaunchedEffect
        val previous = document
        var opened: PdfDocument? = null
        try {
            val pfd = withContext(Dispatchers.IO) {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            }
            val doc = loader.openDocument(Uri.fromFile(file), pfd)
            opened = doc
            // Set the document and scroll position directly on the view before
            // publishing state, so the first frame drawn is already on the
            // restored page (no flash of page 1 / layout shift).
            val restoreTarget = pendingPage
            val target = (restoreTarget ?: currentPage).coerceIn(0, (doc.pageCount - 1).coerceAtLeast(0))
            if (restoreTarget != null) currentPage = target
            pdfViewRef?.let { view ->
                view.pdfDocument = doc
                if (restoreTarget != null) {
                    view.scrollToPage(target)
                }
            }
            if (restoreTarget != null) pendingPage = null
            document = doc
            pageCount = doc.pageCount
            statsRestored = true
            if (previous != null && previous !== doc) runCatching { previous.close() }
        } catch (e: kotlinx.coroutines.CancellationException) {
            opened?.let { if (document !== it) runCatching { it.close() } }
            throw e
        } catch (e: Exception) {
            if (pdfFile == file) {
                if (buildError == null) buildError = e.message ?: "this chapter could not be opened"
            }
        }
    }
    DisposableEffect(chapterId) {
        onDispose {
            runCatching { document?.close() }
            if (placeholderMode) runCatching { pageStore?.dir?.deleteRecursively() }
        }
    }

    LaunchedEffect(currentPage, pageCount, chapterData, statsRestored) {
        if (!statsRestored) return@LaunchedEffect
        val info = chapterData ?: return@LaunchedEffect
        val total = info.pages.size.takeIf { it > 0 } ?: pageCount
        if (total <= 0) return@LaunchedEffect
        MangaStatsStore.recordPage(
            seriesId = seriesId,
            seriesTitle = info.series.title,
            chapterId = chapterId,
            seriesChapterCount = info.series.chapterCount,
            pageIndex = currentPage.coerceIn(0, total - 1),
        )
    }

    LaunchedEffect(currentPage, urls.size) {
        if (urls.isEmpty()) return@LaunchedEffect
        delay(600)
        runCatching { Api.saveChapterProgress(chapterId, currentPage, urls.size) }
        if (currentPage >= urls.size - 1) {
            runCatching { Api.setChapterRead(chapterId, true) }
            chapterData?.let { info ->
                MangaStatsStore.markChapterCompleted(
                    seriesId = seriesId,
                    seriesTitle = info.series.title,
                    chapterId = chapterId,
                    seriesChapterCount = info.series.chapterCount,
                )
            }
        }
    }

    fun pageFileName(index: Int): String {
        val safeSeries = chapterData?.series?.title?.replace(Regex("[^A-Za-z0-9]+"), "-")
            ?.trim('-')?.take(40) ?: "manga"
        return "Nightstand-$safeSeries-ch$number-p${index + 1}.jpg"
    }

    suspend fun actionPageBitmap(index: Int): Bitmap? {
        val st = pageStore
        if (st != null) {
            val f = st.pageFile(index)
            if (f.exists() && f.length() > 0) {
                return withContext(Dispatchers.IO) { BitmapFactory.decodeFile(f.absolutePath) }
            }
            if (placeholderMode) return null
        }
        val file = pdfFile ?: return null
        return renderMangaPage(file, index)
    }

    fun savePageBitmap(index: Int) {
        if (actionBusy) return
        actionBusy = true
        scope.launch {
            try {
                val bitmap = actionPageBitmap(index)
                if (bitmap == null) {
                    val msg = if (placeholderMode && pageStore?.isLoaded(index) != true) {
                        "Page is still loading"
                    } else {
                        "Could not render this page"
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                } else {
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, pageFileName(index))
                        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                        put(
                            MediaStore.Images.Media.RELATIVE_PATH,
                            Environment.DIRECTORY_PICTURES + "/Nightstand",
                        )
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                    val uri = context.contentResolver.insert(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        values,
                    ) ?: throw IllegalStateException("insert failed")
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
                    }
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    context.contentResolver.update(uri, values, null, null)
                    Toast.makeText(context, "Saved to Pictures/Nightstand", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Toast.makeText(context, e.message ?: "Save failed", Toast.LENGTH_SHORT).show()
            } finally {
                actionBusy = false
                sheetPage = null
            }
        }
    }

    fun sharePageBitmap(index: Int) {
        if (actionBusy) return
        actionBusy = true
        scope.launch {
            try {
                val bitmap = actionPageBitmap(index)
                if (bitmap == null) {
                    val msg = if (placeholderMode && pageStore?.isLoaded(index) != true) {
                        "Page is still loading"
                    } else {
                        "Could not render this page"
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                } else {
                    val dir = File(context.cacheDir, "shared").apply { mkdirs() }
                    val outFile = File(dir, pageFileName(index))
                    FileOutputStream(outFile).use { out ->
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
                    }
                    val uri = FileProvider.getUriForFile(
                        context,
                        context.packageName + ".fileprovider",
                        outFile,
                    )
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "image/jpeg"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(intent, "Share page"))
                }
            } catch (e: Exception) {
                Toast.makeText(context, e.message ?: "Share failed", Toast.LENGTH_SHORT).show()
            } finally {
                actionBusy = false
                sheetPage = null
            }
        }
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
        val currentPdf = pdfFile
        if (currentPdf != null) {
            if (pagedMode) {
                if (pageCount > 0) {
                    key(readingMode) {
                        MangaPagedReader(
                            mode = readingMode,
                            pdfFile = currentPdf,
                            pageStore = pageStore,
                            placeholderMode = placeholderMode,
                            pageCount = pageCount,
                            initialPage = currentPage,
                            pageVersion = pageVersion,
                            theme = theme,
                            fitToWidth = ServerConfig.mangaFitWidth,
                            onPageSettled = {
                                if (it != currentPage) pageFlash.trigger()
                                currentPage = it
                            },
                            onTap = { showChrome = !showChrome },
                            onLongPress = {
                                haptic.performHapticFeedback(
                                    androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress,
                                )
                                sheetPage = currentPage
                                showChrome = false
                            },
                            onPagerState = { pagerStateRef = it },
                            onPullNextChapter = { goNextChapter() },
                            onPullState = { offset, armed ->
                                pullOffsetPx = offset
                                pullArmed = armed
                            },
                        )
                    }
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        LoadingIndicator(Modifier.size(48.dp), color = accent)
                    }
                }
            } else {
                DisposableEffect(Unit) {
                    onDispose {
                        pdfViewRef = null
                        overlayRef = null
                        loadingMarks = emptyList()
                    }
                }
            AndroidView(
                factory = { ctx ->
                    var downTime = 0L
                    var downX = 0f
                    var downY = 0f
                    // Raw touch coordinates: PdfView already pans in view pixels, 1:1 with the finger at every zoom.
                    PdfView(ctx).apply {
                        pdfViewRef = this
                        verticalPageSpacing = 0
                        var longPressJob: kotlinx.coroutines.Job? = null
                        var longFired = false
                        val pullThresholdPx = 150f * ctx.resources.displayMetrics.density
                        setOnTouchListener { _, event ->
                            when (event.actionMasked) {
                                android.view.MotionEvent.ACTION_DOWN -> {
                                    downTime = event.eventTime
                                    downX = event.x
                                    downY = event.y
                                    longFired = false
                                    longPressJob?.cancel()
                                    longPressJob = scope.launch {
                                        delay(450)
                                        longFired = true
                                        haptic.performHapticFeedback(
                                            androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress,
                                        )
                                        sheetPage = currentPage
                                        showChrome = false
                                    }
                                    false
                                }
                                android.view.MotionEvent.ACTION_MOVE -> {
                                    val dx = event.x - downX
                                    val dy = event.y - downY
                                    if (dx * dx + dy * dy >= 24 * 24) {
                                        longPressJob?.cancel()
                                        longPressJob = null
                                    }
                                    if (!longFired && urls.isNotEmpty() && dy < 0 && -dy > kotlin.math.abs(dx) &&
                                        isAtDocumentEnd(this)
                                    ) {
                                        pullOffsetPx = -dy
                                        val armedNow = -dy >= pullThresholdPx
                                        if (armedNow && !pullArmed) {
                                            haptic.performHapticFeedback(
                                                androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove,
                                            )
                                        }
                                        pullArmed = armedNow
                                    }
                                    false
                                }
                                android.view.MotionEvent.ACTION_UP -> {
                                    longPressJob?.cancel()
                                    longPressJob = null
                                    if (pullOffsetPx > 0f) {
                                        val armed = pullArmed
                                        pullOffsetPx = 0f
                                        pullArmed = false
                                        if (armed) goNextChapter()
                                        return@setOnTouchListener false
                                    }
                                    val dt = event.eventTime - downTime
                                    val dx = event.x - downX
                                    val dy = event.y - downY
                                    val moved2 = dx * dx + dy * dy
                                    when {
                                        longFired -> Unit
                                        dt >= 450 && moved2 < 24 * 24 -> {
                                            sheetPage = currentPage
                                            showChrome = false
                                        }
                                        dt < 250 && moved2 < 24 * 24 -> {
                                            if (sheetPage != null) sheetPage = null else showChrome = !showChrome
                                        }
                                    }
                                    false
                                }
                                android.view.MotionEvent.ACTION_CANCEL -> {
                                    longPressJob?.cancel()
                                    longPressJob = null
                                    pullOffsetPx = 0f
                                    pullArmed = false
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
                                    if (firstVisiblePage != currentPage) {
                                        pageFlash.trigger()
                                        currentPage = firstVisiblePage
                                    }
                                    overlayRef?.invalidate()
                                    updateLoadingMarks()
                                }
                            },
                        )
                    }
                },
                update = { view ->
                    if (view.pdfDocument !== document) {
                        view.pdfDocument = document
                        document?.let { doc ->
                            if (doc.pageCount > 0) {
                                val target = (pendingPage ?: currentPage).coerceIn(0, doc.pageCount - 1)
                                runCatching { view.scrollToPage(target) }
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            if (placeholderMode && pageStore != null) {
                AndroidView(
                    factory = { ctx ->
                        MangaPagesOverlayView(ctx).also { overlayRef = it }
                    },
                    update = { view ->
                        view.pdfView = pdfViewRef
                        view.store = pageStore
                        view.placeholderWidth = placeholderW.toFloat()
                        view.placeholderHeight = placeholderH.toFloat()
                        view.invalidate()
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            loadingMarks.forEach { mark ->
                Box(
                    Modifier
                        .offset(x = mark.x - 28.dp, y = mark.y - 28.dp)
                        .size(56.dp),
                ) {
                    LoadingIndicator(Modifier.fillMaxSize(), color = Color.White)
                }
            }
            }
        }

        when {
            buildError != null && pdfFile == null -> {
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                ) {
                    Text("This chapter could not be loaded", color = theme.ink, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(6.dp))
                    Text(buildError ?: "", color = theme.muted, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(16.dp))
                    OutlinedButton(onClick = {
                        buildError = null
                        retryKey++
                    }) { Text("Try again") }
                }
            }
            pdfFile == null -> {
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                ) {
                    LoadingIndicator(Modifier.size(56.dp), color = accent)
                    Spacer(Modifier.height(16.dp))
                    Text(
                        if (fetchError != null) fetchError!! else "Loading chapter…",
                        color = theme.muted,
                        textAlign = TextAlign.Center,
                    )
                    if (fetchError != null) {
                        Spacer(Modifier.height(16.dp))
                        OutlinedButton(onClick = { retryKey++ }) { Text("Try again") }
                    }
                }
            }
        }

        val totalForSlider = pageCount.coerceAtLeast(1)
        val shownPage = dragPage?.roundToInt()?.coerceIn(0, totalForSlider - 1)
            ?: currentPage.coerceIn(0, totalForSlider - 1)
        val overall = if (urls.isNotEmpty()) (shownPage + 1).toFloat() / urls.size else 0f
        val sliderPosition = if (totalForSlider > 1) shownPage.toFloat() / (totalForSlider - 1) else 0f

        Box(Modifier.align(Alignment.TopCenter)) {
            SlideDownOnVisible(showChrome && pdfFile != null) {
                ReaderTopBar(
                    title = chapterData?.series?.title ?: "",
                    subtitle = "Ch. $number · ${shownPage + 1} / ${urls.size.coerceAtLeast(pageCount)}",
                    overall = overall.coerceIn(0f, 1f),
                    theme = theme,
                    onBack = onBack,
                    onContents = null,
                    onReaderSettings = { showMangaSettings = true },
                )
            }
        }
        Box(Modifier.align(Alignment.BottomCenter)) {
            SlideUpOnVisible(showChrome && pdfFile != null) {
                ReaderBottomBar(
                    label = "${(overall * 100).toInt()}% · Page ${shownPage + 1} of ${urls.size.coerceAtLeast(pageCount)}",
                    position = sliderPosition,
                    theme = theme,
                    onPositionChange = { dragPage = it * (totalForSlider - 1) },
                    onPositionChangeFinished = {
                        val target = dragPage?.roundToInt()?.coerceIn(0, totalForSlider - 1) ?: currentPage
                        dragPage = null
                        if (target != currentPage) pageFlash.trigger()
                        MangaStatsStore.skipToPage(chapterId, target)
                        currentPage = target
                        scope.launch {
                            if (readingMode == MangaReadingMode.LongStrip) {
                                runCatching { pdfViewRef?.scrollToPage(target) }
                            } else {
                                runCatching { pagerStateRef?.scrollToPage(target) }
                            }
                        }
                    },
                )
            }
        }

        AnimatedVisibility(
            visible = pullOffsetPx > 0f,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn() + slideInVertically(
                initialOffsetY = { it },
                animationSpec = spring<IntOffset>(dampingRatio = 0.8f, stiffness = 380f),
            ),
            exit = fadeOut() + slideOutVertically(
                targetOffsetY = { it },
                animationSpec = spring<IntOffset>(dampingRatio = 0.9f, stiffness = 500f),
            ),
        ) {
            val maxPullPx = with(LocalDensity.current) { 72.dp.roundToPx() }.toFloat()
            val visualPx = (pullOffsetPx * 0.45f).coerceAtMost(maxPullPx)
            val reducedMotion = rememberReducedMotion()
            val rotation by animateFloatAsState(
                targetValue = if (pullArmed) 0f else 180f,
                animationSpec = if (reducedMotion) {
                    androidx.compose.animation.core.snap()
                } else {
                    spring<Float>(dampingRatio = 0.8f, stiffness = 380f)
                },
                label = "pullArrowRotation",
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(bottom = 18.dp)
                    .offset { IntOffset(0, -visualPx.toInt()) },
            ) {
                Surface(
                    shape = ereaderAwareShape(CircleShape),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shadowElevation = if (com.nightstand.app.data.ServerConfig.ereaderMode) 0.dp else 6.dp,
                    tonalElevation = 3.dp,
                ) {
                    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        androidx.compose.material3.Icon(
                            Icons.Filled.ArrowDownward,
                            contentDescription = null,
                            tint = if (pullArmed) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.graphicsLayer { rotationZ = rotation },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = ereaderAwareShape(RoundedCornerShape(50)),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shadowElevation = if (com.nightstand.app.data.ServerConfig.ereaderMode) 0.dp else 6.dp,
                    tonalElevation = 3.dp,
                ) {
                    Text(
                        if (pullArmed) "Release for next chapter" else "Pull for next chapter",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }
        }

        EInkPageFlashOverlay(pageFlash, theme)

        if (sheetPage != null) {
            val index = sheetPage!!
            ModalBottomSheet(
                onDismissRequest = { sheetPage = null },
                containerColor = MaterialTheme.colorScheme.surface,
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(bottom = 16.dp),
                ) {
                    Text(
                        "Page ${index + 1}",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                    MangaSheetAction(
                        icon = { tint -> androidx.compose.material3.Icon(Icons.Filled.Download, null, tint = tint) },
                        title = "Save image",
                        subtitle = "Pictures/Nightstand",
                        enabled = !actionBusy,
                        onClick = { savePageBitmap(index) },
                    )
                    MangaSheetAction(
                        icon = { tint -> androidx.compose.material3.Icon(Icons.Filled.Share, null, tint = tint) },
                        title = "Share image",
                        subtitle = null,
                        enabled = !actionBusy,
                        onClick = { sharePageBitmap(index) },
                    )
                    MangaSheetAction(
                        icon = { tint -> androidx.compose.material3.Icon(Icons.Filled.ArrowDownward, null, tint = tint) },
                        title = "Next chapter",
                        subtitle = null,
                        enabled = !actionBusy,
                        onClick = {
                            sheetPage = null
                            goNextChapter()
                        },
                    )
                }
            }
        }

        if (showMangaSettings) {
            ModalBottomSheet(
                onDismissRequest = { showMangaSettings = false },
                containerColor = MaterialTheme.colorScheme.surface,
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(bottom = 20.dp),
                ) {
                    Text(
                        "Reading mode",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp),
                    )
                    Column(Modifier.selectableGroup()) {
                        MangaReadingMode.entries.forEach { mode ->
                            val selected = ServerConfig.mangaReadingMode == mode
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .selectable(
                                        selected = selected,
                                        onClick = {
                                            ServerConfig.updateMangaReadingMode(mode)
                                            showMangaSettings = false
                                        },
                                        role = Role.RadioButton,
                                    )
                                    .padding(horizontal = 24.dp, vertical = 12.dp),
                            ) {
                                RadioButton(selected = selected, onClick = null)
                                Column(Modifier.padding(start = 14.dp)) {
                                    Text(
                                        mode.label,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        mode.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Page display",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp),
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .toggleable(
                                value = ServerConfig.mangaFitWidth,
                                role = Role.Switch,
                            ) { ServerConfig.updateMangaFitWidth(it) }
                            .padding(horizontal = 24.dp, vertical = 10.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Fit to width",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                "Fill the screen width and scroll tall pages vertically",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = ServerConfig.mangaFitWidth,
                            onCheckedChange = null,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MangaSheetAction(
    icon: @Composable (Color) -> Unit,
    title: String,
    subtitle: String?,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val tint = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 14.dp),
    ) {
        icon(tint)
        Spacer(Modifier.width(20.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = tint)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

internal suspend fun renderMangaPage(file: File, page: Int): Bitmap? = withContext(Dispatchers.IO) {
    try {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                if (page !in 0 until renderer.pageCount) return@withContext null
                renderer.openPage(page).use { pg ->
                    // Render at the page's actual width (up to a cap) rather than
                    // fitting the longest side, otherwise long-strip pages lose
                    // their horizontal resolution and look pixelated.
                    val maxWidth = 1600
                    val maxPixels = 24_000_000L
                    val widthScale = minOf(1f, maxWidth.toFloat() / pg.width.coerceAtLeast(1))
                    val pixels = pg.width.toLong() * pg.height.toLong()
                    val pixelScale = if (pixels > maxPixels) {
                        kotlin.math.sqrt(maxPixels.toDouble() / pixels.toDouble()).toFloat()
                    } else {
                        1f
                    }
                    val scale = minOf(widthScale, pixelScale, 1f)
                    val w = (pg.width * scale).toInt().coerceAtLeast(1)
                    val h = (pg.height * scale).toInt().coerceAtLeast(1)
                    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(android.graphics.Color.WHITE)
                    pg.render(bitmap, Rect(0, 0, w, h), null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap
                }
            }
        }
    } catch (e: Exception) {
        null
    }
}

// At the end of a multi-page document PdfView's firstVisiblePage is
// lastIndex-1 on tall screens (two pages visible), so the pull-to-next-chapter
// trigger can't rely on page numbers. PdfView's visible-area accessor is
// internal in Kotlin; the JVM methods are public with mangled names.
private val pdfVisibleAreaMethod by lazy {
    runCatching {
        androidx.pdf.view.PdfView::class.java.getMethod("getVisibleAreaInContentCoords\$pdf_viewer")
    }.getOrNull()
}
private val pdfContentHeightMethod by lazy {
    runCatching {
        androidx.pdf.view.PdfView::class.java.getMethod("getContentHeight\$pdf_viewer")
    }.getOrNull()
}

private fun isAtDocumentEnd(view: androidx.pdf.view.PdfView): Boolean = runCatching {
    val rect = pdfVisibleAreaMethod?.invoke(view) as? android.graphics.RectF ?: return@runCatching false
    val contentHeight = pdfContentHeightMethod?.invoke(view) as? Float ?: return@runCatching false
    rect.bottom >= contentHeight - 2f
}.getOrDefault(false)

private data class PageLoadingMark(
    val key: Int,
    val x: androidx.compose.ui.unit.Dp,
    val y: androidx.compose.ui.unit.Dp,
)

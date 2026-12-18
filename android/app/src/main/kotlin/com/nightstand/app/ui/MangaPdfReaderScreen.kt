@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.nightstand.app.ui

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.view.MotionEvent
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material3.Surface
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
import com.nightstand.app.data.MangaPdfBuilder
import kotlinx.coroutines.Dispatchers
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
    val accent = MaterialTheme.colorScheme.primary
    val loader = remember { SandboxedPdfLoader(context.applicationContext) }
    val scope = rememberCoroutineScope()
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current

    var data by remember(chapterId) { mutableStateOf<ChapterPage?>(null) }
    var fetchError by remember(chapterId) { mutableStateOf<String?>(null) }
    var retryKey by remember(chapterId) { mutableIntStateOf(0) }
    var buildError by remember(chapterId) { mutableStateOf<String?>(null) }
    var buildDone by remember(chapterId) { mutableIntStateOf(0) }
    var buildTotal by remember(chapterId) { mutableIntStateOf(0) }

    var pdfFile by remember(chapterId) { mutableStateOf<File?>(null) }
    var pdfVersion by remember(chapterId) { mutableIntStateOf(0) }
    var pendingVersion by remember(chapterId) { mutableIntStateOf(0) }
    var document by remember(chapterId) { mutableStateOf<PdfDocument?>(null) }
    var pageCount by remember(chapterId) { mutableIntStateOf(0) }
    var currentPage by remember(chapterId) { mutableIntStateOf(0) }
    var pendingPage by remember(chapterId) { mutableStateOf<Int?>(null) }
    var pdfViewRef by remember(chapterId) { mutableStateOf<PdfView?>(null) }
    var showChrome by remember(chapterId) { mutableStateOf(true) }
    var dragPage by remember(chapterId) { mutableStateOf<Float?>(null) }
    var sheetPage by remember(chapterId) { mutableStateOf<Int?>(null) }
    var actionBusy by remember(chapterId) { mutableStateOf(false) }
    var nextChapterId by remember(chapterId) { mutableStateOf<String?>(null) }
    var pullOffsetPx by remember(chapterId) { mutableFloatStateOf(0f) }
    var pullArmed by remember(chapterId) { mutableStateOf(false) }

    LaunchedEffect(chapterId, retryKey) {
        try {
            data = Api.getChapter(chapterId)
            fetchError = null
        } catch (e: Exception) {
            fetchError = e.message ?: "could not load this chapter"
        }
    }

    val chapterData = data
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
            onNextChapter(next)
        }
    }

    LaunchedEffect(chapterId, retryKey, chapterData) {
        if (chapterData == null || urls.isEmpty()) return@LaunchedEffect
        buildError = null
        buildTotal = urls.size
        if (pendingPage == null) {
            pendingPage = chapterData.chapter.lastPageRead.coerceIn(0, urls.lastIndex)
        }
        try {
            val final = MangaPdfBuilder.build(
                context = context,
                chapterId = chapterId,
                urls = urls,
                onProgress = { done, total ->
                    buildDone = done
                    buildTotal = total
                },
                onSnapshot = { snapshot ->
                    val nearFrontier = pageCount > 0 && currentPage >= pageCount - 2
                    if (pdfFile == null) {
                        pdfFile = snapshot
                    } else if (nearFrontier) {
                        pendingPage = currentPage
                        pendingVersion = pdfVersion + 1
                        pdfVersion++
                    }
                },
            )
            if (pdfFile != final) {
                pendingPage = currentPage
                pendingVersion = pdfVersion + 1
                pdfVersion++
                pdfFile = final
            }
        } catch (e: Exception) {
            if (pdfFile == null) buildError = e.message ?: "could not prepare this chapter"
        }
    }

    LaunchedEffect(pdfFile, pdfVersion) {
        val file = pdfFile ?: return@LaunchedEffect
        val myVersion = pdfVersion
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
            val restoreTarget = pendingPage?.takeIf { pendingVersion == myVersion }
            pdfViewRef?.let { view ->
                view.pdfDocument = doc
                if (restoreTarget != null) {
                    view.scrollToPage(restoreTarget.coerceIn(0, (doc.pageCount - 1).coerceAtLeast(0)))
                }
            }
            if (restoreTarget != null) {
                pendingPage = null
                pendingVersion = -1
            }
            document = doc
            pageCount = doc.pageCount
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
        onDispose { runCatching { document?.close() } }
    }

    LaunchedEffect(currentPage, urls.size) {
        if (urls.isEmpty()) return@LaunchedEffect
        delay(600)
        runCatching { Api.saveChapterProgress(chapterId, currentPage, urls.size) }
        if (currentPage >= urls.size - 1) {
            runCatching { Api.setChapterRead(chapterId, true) }
        }
    }

    fun pageFileName(index: Int): String {
        val safeSeries = chapterData?.series?.title?.replace(Regex("[^A-Za-z0-9]+"), "-")
            ?.trim('-')?.take(40) ?: "manga"
        return "Nightstand-$safeSeries-ch$number-p${index + 1}.jpg"
    }

    fun savePageBitmap(index: Int) {
        val file = pdfFile ?: return
        if (actionBusy) return
        actionBusy = true
        scope.launch {
            try {
                val bitmap = renderMangaPage(file, index)
                if (bitmap == null) {
                    Toast.makeText(context, "Could not render this page", Toast.LENGTH_SHORT).show()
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
        val file = pdfFile ?: return
        if (actionBusy) return
        actionBusy = true
        scope.launch {
            try {
                val bitmap = renderMangaPage(file, index)
                if (bitmap == null) {
                    Toast.makeText(context, "Could not render this page", Toast.LENGTH_SHORT).show()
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

    Box(Modifier.fillMaxSize().background(theme.background)) {
        if (pdfFile != null) {
            AndroidView(
                factory = { ctx ->
                    var downTime = 0L
                    var downX = 0f
                    var downY = 0f
                    MangaPdfView(ctx).apply {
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
                                    currentPage = firstVisiblePage
                                }
                            },
                        )
                    }
                },
                update = { view ->
                    if (view.pdfDocument !== document) {
                        view.pdfDocument = document
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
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
                        if (fetchError != null) fetchError!!
                        else if (buildTotal > 0) "Preparing chapter… $buildDone / $buildTotal pages"
                        else "Loading chapter…",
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
                )
            }
        }
        Box(Modifier.align(Alignment.BottomCenter)) {
            SlideUpOnVisible(showChrome && pdfFile != null) {
                ReaderBottomBar(
                    label = String.format(Locale.US, "%.2f%% (Page %d / %d)", overall * 100, shownPage + 1, urls.size.coerceAtLeast(pageCount)),
                    position = sliderPosition,
                    theme = theme,
                    onPositionChange = { dragPage = it * (totalForSlider - 1) },
                    onPositionChangeFinished = {
                        val target = dragPage?.roundToInt()?.coerceIn(0, totalForSlider - 1) ?: currentPage
                        dragPage = null
                        scope.launch { runCatching { pdfViewRef?.scrollToPage(target) } }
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
            val rotation by animateFloatAsState(
                targetValue = if (pullArmed) 0f else 180f,
                animationSpec = spring<Float>(dampingRatio = 0.8f, stiffness = 380f),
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
                        icon = { tint -> androidx.compose.material3.Icon(Icons.Filled.Download, "Save image", tint = tint) },
                        title = "Save image",
                        subtitle = "Pictures/Nightstand",
                        enabled = !actionBusy,
                        onClick = { savePageBitmap(index) },
                    )
                    MangaSheetAction(
                        icon = { tint -> androidx.compose.material3.Icon(Icons.Filled.Share, "Share image", tint = tint) },
                        title = "Share image",
                        subtitle = null,
                        enabled = !actionBusy,
                        onClick = { sharePageBitmap(index) },
                    )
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
            .clickable(enabled = enabled, onClick = onClick)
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

private suspend fun renderMangaPage(file: File, page: Int): Bitmap? = withContext(Dispatchers.IO) {
    try {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                if (page !in 0 until renderer.pageCount) return@withContext null
                renderer.openPage(page).use { pg ->
                    val maxDim = 2000
                    val scale = minOf(1f, maxDim.toFloat() / maxOf(pg.width, pg.height))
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

// PdfView pans in document space, so while zoomed a finger drag moves the
// content by drag/zoom on screen. Scaling single-finger touch coordinates by
// the current zoom before PdfView sees them cancels that division, making
// pan/fling speed match 1x. Pinch gestures (2+ pointers) pass through raw.
private class MangaPdfView(ctx: Context) : PdfView(ctx) {
    private var anchorX = 0f
    private var anchorY = 0f
    private var transforming = false

    override fun onTouchEvent(event: MotionEvent?): Boolean {
        if (event == null) return super.onTouchEvent(event)
        val z = zoom
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                anchorX = event.x
                anchorY = event.y
                transforming = z > 1.01f
            }
            else -> if (event.pointerCount != 1) transforming = false
        }
        if (!transforming) return super.onTouchEvent(event)
        val nx = anchorX + (event.x - anchorX) * z
        val ny = anchorY + (event.y - anchorY) * z
        val copy = MotionEvent.obtain(event.downTime, event.eventTime, event.action, nx, ny, event.metaState)
        val result = super.onTouchEvent(copy)
        copy.recycle()
        if (event.actionMasked == MotionEvent.ACTION_UP ||
            event.actionMasked == MotionEvent.ACTION_CANCEL
        ) {
            transforming = false
        }
        return result
    }
}

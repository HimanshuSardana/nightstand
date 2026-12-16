package com.nightstand.app.ui

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nightstand.app.data.Api
import com.nightstand.app.data.Book
import com.nightstand.app.data.PdfDirection
import com.nightstand.app.data.ServerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.Closeable
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

internal class NativePdf private constructor(
    private val pfd: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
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
    }

    companion object {
        fun open(file: File): NativePdf {
            val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            return try {
                NativePdf(pfd, PdfRenderer(pfd))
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
    var theme by remember { mutableStateOf(ReaderTheme.Night) }
    var showSettings by remember { mutableStateOf(false) }
    var showContents by remember { mutableStateOf(false) }
    var dragPage by remember { mutableStateOf<Float?>(null) }
    var zoomedPage by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    val direction = ServerConfig.pdfDirection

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
                    onSettings = { showSettings = true },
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
            Column(Modifier.fillMaxWidth()) {
                Text(
                    "Contents",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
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
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (showSettings) {
        ReaderSettingsDialog(
            theme = theme,
            fontScale = 1f,
            showFontScale = false,
            onThemeChange = { theme = it },
            onFontScaleChange = {},
            onDismiss = { showSettings = false },
        )
    }
}

@Composable
private fun PdfPageView(
    pdf: NativePdf,
    pageIndex: Int,
    onZoomed: (Boolean) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.roundToPx() }.coerceAtLeast(64)
        val bitmap by produceState<Bitmap?>(null, pageIndex, widthPx, pdf) {
            value = runCatching { pdf.render(pageIndex, widthPx) }.getOrNull()
        }
        val page = bitmap
        var scale by remember(pageIndex) { mutableFloatStateOf(1f) }
        var offset by remember(pageIndex) { mutableStateOf(Offset.Zero) }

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
                },
            contentAlignment = Alignment.Center,
        ) {
            Image(
                bitmap = page.asImageBitmap(),
                contentDescription = "Page ${pageIndex + 1}",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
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

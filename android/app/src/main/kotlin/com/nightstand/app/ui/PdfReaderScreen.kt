package com.nightstand.app.ui

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.nightstand.app.data.Api
import com.nightstand.app.data.Book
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
    var dragPage by remember { mutableStateOf<Float?>(null) }
    val scope = rememberCoroutineScope()

    val initialPage = ((book.progress.page ?: 1) - 1).coerceIn(0, pdf.pageCount - 1)
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { pdf.pageCount })

    LaunchedEffect(pagerState.settledPage) {
        delay(350)
        val page = pagerState.settledPage + 1
        val location = JSONObject().put("page", page)
        runCatching { Api.saveBookProgress(book.id, location, page.toDouble() / pdf.pageCount) }
    }

    val currentPage = dragPage?.roundToInt()?.coerceIn(0, pdf.pageCount - 1) ?: pagerState.currentPage
    val overall = (currentPage + 1).toFloat() / pdf.pageCount
    val sliderPosition = if (pdf.pageCount > 1) currentPage.toFloat() / (pdf.pageCount - 1) else 0f

    Box(Modifier.fillMaxSize().background(theme.background)) {
        ToggleChromeOnTap({ showChrome = !showChrome }, Modifier.fillMaxSize()) {
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                modifier = Modifier.fillMaxSize(),
            ) { pageIndex ->
                PdfPage(pdf, pageIndex)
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
                    onContents = null,
                    onSettings = { showSettings = true },
                )
            }
            Box(Modifier.align(Alignment.BottomCenter)) {
                ReaderBottomBar(
                    label = String.format(Locale.US, "%.2f%% (Page %d / %d)", overall * 100, currentPage + 1, pdf.pageCount),
                    position = if (dragPage != null) sliderPosition else sliderPosition,
                    theme = theme,
                    onPositionChange = { dragPage = it * (pdf.pageCount - 1) },
                    onPositionChangeFinished = {
                        val target = dragPage?.roundToInt() ?: pagerState.currentPage
                        dragPage = null
                        scope.launch { pagerState.scrollToPage(target.coerceIn(0, pdf.pageCount - 1)) }
                    },
                )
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
private fun PdfPage(pdf: NativePdf, pageIndex: Int) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.roundToPx() }
        val bitmap by produceState<Bitmap?>(initialValue = null, pageIndex, widthPx) {
            value = runCatching { pdf.render(pageIndex, widthPx) }.getOrNull()
        }
        val page = bitmap
        if (page == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            Image(
                bitmap = page.asImageBitmap(),
                contentDescription = "Page ${pageIndex + 1}",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(horizontal = 0.dp),
            )
        }
    }
}

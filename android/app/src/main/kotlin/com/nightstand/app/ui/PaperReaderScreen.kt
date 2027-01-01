@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.nightstand.app.ui

import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.pdf.ExperimentalPdfApi
import androidx.pdf.PdfDocument
import androidx.pdf.SandboxedPdfLoader
import androidx.pdf.view.PdfView
import com.nightstand.app.data.PdfDocumentData
import com.nightstand.app.data.PdfTocEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalPdfApi::class, ExperimentalMaterial3Api::class)
@Composable
fun PaperReaderScreen(file: File, title: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val loader = remember { SandboxedPdfLoader(context.applicationContext) }
    var pdfViewRef by remember { mutableStateOf<PdfView?>(null) }
    var document by remember(file) { mutableStateOf<PdfDocument?>(null) }
    var error by remember(file) { mutableStateOf<String?>(null) }
    var currentPage by remember(file) { mutableIntStateOf(0) }
    var pageCount by remember(file) { mutableIntStateOf(0) }
    var retryKey by remember(file) { mutableIntStateOf(0) }
    var showChrome by remember { mutableStateOf(true) }
    var showContents by remember { mutableStateOf(false) }
    var dragPage by remember { mutableStateOf<Float?>(null) }
    val theme = currentReaderTheme()
    val pageFlash = rememberEInkPageFlash()
    val scope = rememberCoroutineScope()
    var lastFlashedPage by remember(file) { mutableIntStateOf(currentPage) }
    LaunchedEffect(currentPage) {
        if (currentPage != lastFlashedPage) {
            lastFlashedPage = currentPage
            pageFlash.trigger()
        }
    }

    LaunchedEffect(file, retryKey) {
        error = null
        try {
            val pfd = withContext(Dispatchers.IO) {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            }
            val doc = loader.openDocument(Uri.fromFile(file), pfd)
            document = doc
            pageCount = doc.pageCount
        } catch (e: Exception) {
            error = e.message ?: "this PDF could not be opened"
        }
    }
    DisposableEffect(file) {
        onDispose { document?.close() }
    }

    val toc by produceState<List<PdfTocEntry>>(emptyList(), file) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                PdfDocumentData(file).use { it.outline }
            }.getOrDefault(emptyList())
        }
    }

    if (error != null) {
        ReaderLoading(title, DownloadState.Failed(error!!), onBack, {
            error = null
            document?.close()
            document = null
            retryKey++
        })
        return
    }

    val total = pageCount.coerceAtLeast(1)
    val shownPage = dragPage?.roundToInt()?.coerceIn(0, total - 1) ?: currentPage.coerceIn(0, total - 1)
    val overall = (shownPage + 1).toFloat() / total
    val sliderPosition = if (total > 1) shownPage.toFloat() / (total - 1) else 0f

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
                                android.view.MotionEvent.ACTION_UP -> {
                                    val dt = event.eventTime - downTime
                                    val dx = event.x - downX
                                    val dy = event.y - downY
                                    if (dt < 250 && dx * dx + dy * dy < 24 * 24) {
                                        showChrome = !showChrome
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

        if (document == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                LoadingIndicator(Modifier.size(56.dp))
            }
        }

        Box(Modifier.align(Alignment.TopCenter)) {
            SlideDownOnVisible(showChrome) {
                ReaderTopBar(
                    title = title,
                    subtitle = "Page ${shownPage + 1} of $total",
                    overall = overall,
                    theme = theme,
                    onBack = onBack,
                    onContents = if (toc.isNotEmpty()) {
                        { showContents = true }
                    } else {
                        null
                    },
                )
            }
        }
        Box(Modifier.align(Alignment.BottomCenter)) {
            SlideUpOnVisible(showChrome) {
                ReaderBottomBar(
                    label = "${(overall * 100).toInt()}% · Page ${shownPage + 1} of $total",
                    position = sliderPosition,
                    theme = theme,
                    onPositionChange = { dragPage = it * (total - 1) },
                    onPositionChangeFinished = {
                        val target = dragPage?.roundToInt()?.coerceIn(0, total - 1) ?: currentPage
                        dragPage = null
                        scope.launch { runCatching { pdfViewRef?.scrollToPage(target) } }
                    },
                )
            }
        }
        EInkPageFlashOverlay(pageFlash, theme)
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
                if (toc.isEmpty()) {
                    Text(
                        "This PDF doesn't include a table of contents.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp),
                        contentPadding = PaddingValues(vertical = 4.dp),
                    ) {
                        itemsIndexed(toc, key = { index, entry -> "$index-${entry.pageIndex}-${entry.level}-${entry.title.hashCode()}" }) { _, entry ->
                            val isCurrent = entry.pageIndex == shownPage
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showContents = false
                                        scope.launch {
                                            runCatching { pdfViewRef?.scrollToPage(entry.pageIndex) }
                                        }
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
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

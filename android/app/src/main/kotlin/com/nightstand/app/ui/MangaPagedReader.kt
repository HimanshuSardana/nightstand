@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.nightstand.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.nightstand.app.data.MangaPageStore
import com.nightstand.app.data.MangaReadingMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
internal fun MangaPagedReader(
    mode: MangaReadingMode,
    pdfFile: File,
    pageStore: MangaPageStore?,
    placeholderMode: Boolean,
    pageCount: Int,
    initialPage: Int,
    pageVersion: Int,
    theme: ReaderTheme,
    onPageSettled: (Int) -> Unit,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onPagerState: (PagerState?) -> Unit,
) {
    val pagerState = rememberPagerState(
        initialPage = initialPage.coerceIn(0, (pageCount - 1).coerceAtLeast(0)),
        pageCount = { pageCount },
    )
    val pageCache = remember { LruCache<Int, Bitmap>(4) }
    val zoomedPages = remember { mutableStateMapOf<Int, Boolean>() }
    val currentOnPageSettled by rememberUpdatedState(onPageSettled)
    val currentOnPagerState by rememberUpdatedState(onPagerState)
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnLongPress by rememberUpdatedState(onLongPress)

    DisposableEffect(pagerState) {
        currentOnPagerState(pagerState)
        onDispose { currentOnPagerState(null) }
    }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { currentOnPageSettled(it) }
    }

    val pagerLocked = zoomedPages[pagerState.currentPage] == true
    val pageContent: @Composable (Int) -> Unit = { page ->
        MangaPageImage(
            pageIndex = page,
            pdfFile = pdfFile,
            store = pageStore,
            placeholderMode = placeholderMode,
            pageVersion = pageVersion,
            theme = theme,
            cache = pageCache,
            onTap = { currentOnTap() },
            onLongPress = { currentOnLongPress() },
            onZoomChanged = { zoomed -> zoomedPages[page] = zoomed },
            modifier = Modifier.fillMaxSize(),
        )
    }

    if (mode == MangaReadingMode.PagedHorizontal) {
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            userScrollEnabled = !pagerLocked,
            modifier = Modifier.fillMaxSize(),
        ) { page -> pageContent(page) }
    } else {
        VerticalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            userScrollEnabled = !pagerLocked,
            modifier = Modifier.fillMaxSize(),
        ) { page -> pageContent(page) }
    }
}

private sealed interface PageLoad {
    data class Ready(val bitmap: Bitmap) : PageLoad
    data object Waiting : PageLoad
    data object Failed : PageLoad
}

@Composable
private fun MangaPageImage(
    pageIndex: Int,
    pdfFile: File,
    store: MangaPageStore?,
    placeholderMode: Boolean,
    pageVersion: Int,
    theme: ReaderTheme,
    cache: LruCache<Int, Bitmap>,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onZoomChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var bitmap by remember(pageIndex, pdfFile) { mutableStateOf(cache.get(pageIndex)) }
    var failed by remember(pageIndex, pdfFile) { mutableStateOf(false) }
    var scale by remember(pageIndex, pdfFile) { mutableFloatStateOf(1f) }
    var offsetX by remember(pageIndex, pdfFile) { mutableFloatStateOf(0f) }
    var offsetY by remember(pageIndex, pdfFile) { mutableFloatStateOf(0f) }
    var animationJob by remember(pageIndex, pdfFile) { mutableStateOf<Job?>(null) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    val scope = rememberCoroutineScope()

    val currentBitmap by rememberUpdatedState(bitmap)
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnLongPress by rememberUpdatedState(onLongPress)
    val currentOnZoomChanged by rememberUpdatedState(onZoomChanged)

    LaunchedEffect(pageIndex, pdfFile, placeholderMode, store, pageVersion) {
        if (bitmap != null || failed) return@LaunchedEffect
        val result = withContext(Dispatchers.IO) {
            if (placeholderMode) {
                val pageStore = store ?: return@withContext PageLoad.Waiting
                when {
                    pageStore.isFailed(pageIndex) -> PageLoad.Failed
                    pageStore.isLoaded(pageIndex) -> {
                        val file = pageStore.pageFile(pageIndex)
                        val opts = BitmapFactory.Options().apply {
                            inPreferredConfig = Bitmap.Config.RGB_565
                        }
                        val decoded = runCatching {
                            if (file.exists() && file.length() > 0) {
                                BitmapFactory.decodeFile(file.absolutePath, opts)
                            } else {
                                null
                            }
                        }.getOrNull()
                        if (decoded != null) PageLoad.Ready(decoded) else PageLoad.Failed
                    }
                    else -> PageLoad.Waiting
                }
            } else {
                val rendered = renderMangaPage(pdfFile, pageIndex)
                if (rendered != null) PageLoad.Ready(rendered) else PageLoad.Failed
            }
        }
        when (result) {
            is PageLoad.Ready -> {
                cache.put(pageIndex, result.bitmap)
                bitmap = result.bitmap
            }
            PageLoad.Failed -> failed = true
            PageLoad.Waiting -> Unit
        }
    }

    LaunchedEffect(Unit) {
        snapshotFlow { scale > 1.01f }
            .distinctUntilChanged()
            .collect { currentOnZoomChanged(it) }
    }
    DisposableEffect(pageIndex) {
        onDispose { currentOnZoomChanged(false) }
    }

    Box(
        modifier = modifier
            .background(theme.background)
            .clipToBounds()
            .onSizeChanged { containerSize = it }
            .pointerInput(pageIndex, pdfFile) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var multiTouch = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        if (pressedCount == 0) break
                        if (pressedCount > 1) multiTouch = true
                        if ((multiTouch || scale > 1.01f) && currentBitmap != null) {
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            val centroid = event.calculateCentroid(useCurrent = true)
                            if (!centroid.x.isNaN() && !centroid.y.isNaN() && (zoom != 1f || pan != Offset.Zero)) {
                                animationJob?.cancel()
                                animationJob = null
                                val oldScale = scale
                                val oldOffset = Offset(offsetX, offsetY)
                                val newScale = (oldScale * zoom).coerceIn(1f, 5f)
                                val center = Offset(containerSize.width / 2f, containerSize.height / 2f)
                                val c = centroid - center
                                val ratio = if (oldScale > 0f) newScale / oldScale else 1f
                                val raw = if (zoom != 1f) {
                                    oldOffset * ratio + c * (1f - ratio) + pan
                                } else {
                                    oldOffset + pan
                                }
                                val clamped = if (newScale <= 1.001f) {
                                    Offset.Zero
                                } else {
                                    clampOffset(raw, newScale, currentBitmap, containerSize)
                                }
                                scale = newScale
                                offsetX = clamped.x
                                offsetY = clamped.y
                            }
                            event.changes.forEach { change ->
                                if (change.positionChanged()) change.consume()
                            }
                        }
                    }
                }
            }
            .pointerInput(pageIndex, pdfFile) {
                detectTapGestures(
                    onTap = { currentOnTap() },
                    onDoubleTap = { tap ->
                        val image = currentBitmap ?: return@detectTapGestures
                        val oldScale = scale
                        val startX = offsetX
                        val startY = offsetY
                        val targetScale = if (oldScale > 1.01f) 1f else 2.5f
                        val targetOffset = if (targetScale <= 1.001f) {
                            Offset.Zero
                        } else {
                            val oldOffset = Offset(startX, startY)
                            val center = Offset(containerSize.width / 2f, containerSize.height / 2f)
                            val c = tap - center
                            val ratio = targetScale / oldScale
                            val raw = oldOffset * ratio + c * (1f - ratio)
                            clampOffset(raw, targetScale, image, containerSize)
                        }
                        animationJob?.cancel()
                        if (targetScale > 1.01f) currentOnZoomChanged(true)
                        val spec = tween<Float>(
                            durationMillis = 200,
                            easing = CubicBezierEasing(0.42f, 0f, 0.58f, 1f),
                        )
                        animationJob = scope.launch {
                            coroutineScope {
                                launch {
                                    animate(oldScale, targetScale, animationSpec = spec) { value, _ ->
                                        scale = value
                                    }
                                }
                                launch {
                                    animate(startX, targetOffset.x, animationSpec = spec) { value, _ ->
                                        offsetX = value
                                    }
                                }
                                launch {
                                    animate(startY, targetOffset.y, animationSpec = spec) { value, _ ->
                                        offsetY = value
                                    }
                                }
                            }
                        }
                    },
                    onLongPress = { currentOnLongPress() },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        val current = bitmap
        when {
            current != null -> {
                Image(
                    bitmap = current.asImageBitmap(),
                    contentDescription = "Page ${pageIndex + 1}",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offsetX
                            translationY = offsetY
                        },
                )
            }
            failed -> {
                Text(
                    "Page ${pageIndex + 1} could not be loaded",
                    style = MaterialTheme.typography.bodyMedium,
                    color = theme.muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(24.dp),
                )
            }
            else -> {
                LoadingIndicator(
                    modifier = Modifier.size(48.dp),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

private fun clampOffset(offset: Offset, scale: Float, bitmap: Bitmap, size: IntSize): Offset {
    if (scale <= 1.001f || size.width <= 0 || size.height <= 0) return Offset.Zero
    val fit = minOf(size.width / bitmap.width.toFloat(), size.height / bitmap.height.toFloat())
    val displayWidth = bitmap.width * fit * scale
    val displayHeight = bitmap.height * fit * scale
    val maxX = ((displayWidth - size.width) / 2f).coerceAtLeast(0f)
    val maxY = ((displayHeight - size.height) / 2f).coerceAtLeast(0f)
    return Offset(offset.x.coerceIn(-maxX, maxX), offset.y.coerceIn(-maxY, maxY))
}

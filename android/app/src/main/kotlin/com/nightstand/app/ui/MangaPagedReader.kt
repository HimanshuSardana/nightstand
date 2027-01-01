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
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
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
    fitToWidth: Boolean,
    onPageSettled: (Int) -> Unit,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onPagerState: (PagerState?) -> Unit,
    onPullNextChapter: () -> Unit,
    onPullState: (Float, Boolean) -> Unit,
) {
    val pagerState = rememberPagerState(
        initialPage = initialPage.coerceIn(0, (pageCount - 1).coerceAtLeast(0)),
        pageCount = { pageCount },
    )
    val pageCache = remember { LruCache<Int, Bitmap>(4) }
    val scope = rememberCoroutineScope()
    val sharedScale = remember(pdfFile) { mutableFloatStateOf(1f) }
    val currentOnPageSettled by rememberUpdatedState(onPageSettled)
    val currentOnPagerState by rememberUpdatedState(onPagerState)
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnLongPress by rememberUpdatedState(onLongPress)
    val currentOnPullNextChapter by rememberUpdatedState(onPullNextChapter)
    val currentOnPullState by rememberUpdatedState(onPullState)

    DisposableEffect(pagerState) {
        currentOnPagerState(pagerState)
        onDispose {
            currentOnPagerState(null)
            currentOnPullState(0f, false)
        }
    }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { currentOnPageSettled(it) }
    }

    val pageContent: @Composable (Int) -> Unit = { page ->
        MangaPageImage(
            pageIndex = page,
            pdfFile = pdfFile,
            store = pageStore,
            placeholderMode = placeholderMode,
            pageVersion = pageVersion,
            theme = theme,
            fitToWidth = fitToWidth,
            cache = pageCache,
            sharedScale = sharedScale.floatValue,
            onSharedScaleChange = { sharedScale.floatValue = it },
            onTap = { currentOnTap() },
            onLongPress = { currentOnLongPress() },
            verticalPaging = mode != MangaReadingMode.PagedHorizontal,
            onEdgeTurn = { forward ->
                val target = pagerState.currentPage + if (forward) 1 else -1
                if (target in 0 until pageCount) {
                    scope.launch { pagerState.animateScrollToPage(target) }
                }
            },
            isLastPage = page == pageCount - 1,
            onPullNextChapter = { currentOnPullNextChapter() },
            onPullState = { offset, armed -> currentOnPullState(offset, armed) },
            modifier = Modifier.fillMaxSize(),
        )
    }

    if (mode == MangaReadingMode.PagedHorizontal) {
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxSize(),
        ) { page -> pageContent(page) }
    } else {
        VerticalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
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
    fitToWidth: Boolean,
    cache: LruCache<Int, Bitmap>,
    sharedScale: Float,
    onSharedScaleChange: (Float) -> Unit,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    verticalPaging: Boolean,
    onEdgeTurn: (Boolean) -> Unit,
    isLastPage: Boolean,
    onPullNextChapter: () -> Unit,
    onPullState: (Float, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var bitmap by remember(pageIndex, pdfFile) { mutableStateOf(cache.get(pageIndex)) }
    var failed by remember(pageIndex, pdfFile) { mutableStateOf(false) }
    var offsetX by remember(pageIndex, pdfFile) { mutableFloatStateOf(0f) }
    var offsetY by remember(pageIndex, pdfFile) { mutableFloatStateOf(0f) }
    var animationJob by remember(pageIndex, pdfFile) { mutableStateOf<Job?>(null) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var userAdjusted by remember(pageIndex, pdfFile) { mutableStateOf(false) }
    val reducedMotion = rememberReducedMotion()
    val scope = rememberCoroutineScope()

    val currentBitmap by rememberUpdatedState(bitmap)
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnLongPress by rememberUpdatedState(onLongPress)
    val currentOnEdgeTurn by rememberUpdatedState(onEdgeTurn)
    val currentOnPullNextChapter by rememberUpdatedState(onPullNextChapter)
    val currentOnPullState by rememberUpdatedState(onPullState)
    val currentScale by rememberUpdatedState(sharedScale)
    val currentOnScaleChange by rememberUpdatedState(onSharedScaleChange)
    val currentFitToWidth by rememberUpdatedState(fitToWidth)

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

    // Whenever a page is (or becomes) zoomed in or is a tall long-strip page
    // without the user having panned it, start at the top edge instead of the
    // centered origin. This also runs for preloaded neighbouring pages, so
    // turning to a page lands at its top rather than the middle.
    LaunchedEffect(fitToWidth) {
        userAdjusted = false
    }
    LaunchedEffect(bitmap, containerSize, sharedScale, fitToWidth, userAdjusted) {
        val image = bitmap ?: return@LaunchedEffect
        if (containerSize.width <= 0 || containerSize.height <= 0) return@LaunchedEffect
        if (userAdjusted) return@LaunchedEffect
        val top = clampOffset(Offset(0f, Float.MAX_VALUE), sharedScale, image, containerSize, fitToWidth)
        offsetX = top.x
        offsetY = top.y
    }


    Box(
        modifier = modifier
            .background(theme.background)
            .clipToBounds()
            .onSizeChanged { containerSize = it }
            .semantics {
                onClick(label = "Show or hide reader controls") {
                    currentOnTap()
                    true
                }
                customActions = listOf(
                    CustomAccessibilityAction("Zoom in") {
                        currentOnScaleChange((currentScale * 1.5f).coerceAtMost(5f))
                        true
                    },
                    CustomAccessibilityAction("Reset zoom") {
                        currentOnScaleChange(1f)
                        offsetX = 0f
                        offsetY = 0f
                        userAdjusted = false
                        true
                    },
                )
            }
            .pointerInput(pageIndex, pdfFile, verticalPaging, isLastPage) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var multiTouch = false
                    var edgePull = 0f
                    var edgeTurned = false
                    var pullTracking = false
                    var pullDistance = 0f
                    val edgeThreshold = 64.dp.toPx()
                    val pullThreshold = 150.dp.toPx()
                    val touchSlop = viewConfiguration.touchSlop
                    val startBitmap = currentBitmap
                    val startTall = startBitmap != null &&
                        overflowsVertically(startBitmap, containerSize, currentFitToWidth)
                    // On a tall page, swiping up scrolls through the page first.
                    // Only start the last-page pull gesture if we're already at
                    // the bottom edge when the touch begins.
                    val pullAllowed = currentScale > 1.01f || startBitmap == null || !startTall ||
                        offsetY <= -maxOffset(
                            startBitmap,
                            containerSize,
                            currentScale,
                            currentFitToWidth,
                        ).y + 1f
                    fun resetPull() {
                        if (pullTracking) {
                            pullTracking = false
                            pullDistance = 0f
                            currentOnPullState(0f, false)
                        }
                    }
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressedCount = event.changes.count { it.pressed }
                            if (pressedCount == 0) {
                                if (pullTracking) {
                                    val shouldTrigger = pullDistance >= pullThreshold
                                    resetPull()
                                    if (shouldTrigger) currentOnPullNextChapter()
                                }
                                break
                            }
                            if (pressedCount > 1) {
                                multiTouch = true
                                edgePull = 0f
                                resetPull()
                            }
                            val currentScaleValue = currentScale
                            if (!edgeTurned && !multiTouch && isLastPage && currentScaleValue <= 1.01f && pullAllowed) {
                                val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                                if (change != null) {
                                    val dx = change.position.x - down.position.x
                                    val dy = change.position.y - down.position.y
                                    val upward = dy < 0f && -dy > kotlin.math.abs(dx)
                                    if (!pullTracking) {
                                        if (upward && -dy > touchSlop) {
                                            pullTracking = true
                                            pullDistance = -dy
                                            currentOnPullState(pullDistance, pullDistance >= pullThreshold)
                                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                                        }
                                    } else if (!upward) {
                                        resetPull()
                                    } else {
                                        pullDistance = -dy
                                        currentOnPullState(pullDistance, pullDistance >= pullThreshold)
                                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                                    }
                                }
                            }
                            val panBitmap = currentBitmap
                            val tallAtBase = panBitmap != null && currentScaleValue <= 1.01f &&
                                overflowsVertically(panBitmap, containerSize, currentFitToWidth)
                            if (!edgeTurned && (multiTouch || currentScaleValue > 1.01f || tallAtBase) && panBitmap != null) {
                                val zoom = event.calculateZoom()
                                val pan = event.calculatePan()
                                val centroid = event.calculateCentroid(useCurrent = true)
                                // At base scale on a tall page only vertical drags
                                // scroll the page; leave horizontal swipes to the
                                // pager so changing pages still feels native.
                                val horizontalSwipe = !multiTouch && zoom == 1f &&
                                    currentScaleValue <= 1.01f &&
                                    kotlin.math.abs(pan.y) < kotlin.math.abs(pan.x)
                                var consumed = false
                                if (!horizontalSwipe && !centroid.x.isNaN() && !centroid.y.isNaN() &&
                                    (zoom != 1f || pan != Offset.Zero)
                                ) {
                                    userAdjusted = true
                                    animationJob?.cancel()
                                    animationJob = null
                                    val oldScale = currentScale
                                    val oldOffset = if (oldScale <= 1.001f &&
                                        !overflowsVertically(panBitmap, containerSize, currentFitToWidth)
                                    ) {
                                        Offset.Zero
                                    } else {
                                        Offset(offsetX, offsetY)
                                    }
                                    val newScale = (oldScale * zoom).coerceIn(1f, 5f)
                                    val center = Offset(containerSize.width / 2f, containerSize.height / 2f)
                                    val c = centroid - center
                                    val ratio = if (oldScale > 0f) newScale / oldScale else 1f
                                    val raw = if (zoom != 1f) {
                                        oldOffset * ratio + c * (1f - ratio) + pan
                                    } else {
                                        oldOffset + pan
                                    }
                                    val clamped = clampOffset(
                                        raw,
                                        newScale,
                                        panBitmap,
                                        containerSize,
                                        currentFitToWidth,
                                    )
                                    val overflow = if (verticalPaging) {
                                        raw.y - clamped.y
                                    } else {
                                        raw.x - clamped.x
                                    }
                                    val panningAtBase = !multiTouch && zoom == 1f && newScale == oldScale &&
                                        (newScale > 1.01f ||
                                            overflowsVertically(panBitmap, containerSize, currentFitToWidth))
                                    if (panningAtBase) {
                                        if (overflow == 0f) {
                                            edgePull = 0f
                                            if (isLastPage) resetPull()
                                        } else if (edgePull == 0f || (edgePull < 0f) == (overflow < 0f)) {
                                            edgePull += overflow
                                        } else {
                                            edgePull = overflow
                                        }
                                    } else {
                                        edgePull = 0f
                                        if (isLastPage) resetPull()
                                    }
                                    currentOnScaleChange(newScale)
                                    offsetX = clamped.x
                                    offsetY = clamped.y
                                    if (isLastPage && edgePull < 0f) {
                                        pullTracking = true
                                        pullDistance = -edgePull
                                        currentOnPullState(pullDistance, pullDistance >= pullThreshold)
                                    }
                                    val offsetChanged = clamped.x != oldOffset.x || clamped.y != oldOffset.y
                                    consumed = zoom != 1f || multiTouch || offsetChanged || edgePull != 0f || pullTracking
                                    if (edgePull <= -edgeThreshold || edgePull >= edgeThreshold) {
                                        if (isLastPage && edgePull < 0f) {
                                            // Keep pulling for the next chapter until release.
                                        } else {
                                            val forward = edgePull < 0f
                                            edgePull = 0f
                                            edgeTurned = true
                                            currentOnEdgeTurn(forward)
                                        }
                                    }
                                }
                                if (consumed) {
                                    event.changes.forEach { change ->
                                        if (change.positionChanged()) change.consume()
                                    }
                                }
                            }
                        }
                    } finally {
                        resetPull()
                    }
                }
            }
            .pointerInput(pageIndex, pdfFile) {
                detectTapGestures(
                    onTap = { currentOnTap() },
                    onDoubleTap = { tap ->
                        userAdjusted = true
                        val image = currentBitmap ?: return@detectTapGestures
                        val oldScale = currentScale
                        val tallPage = overflowsVertically(image, containerSize, currentFitToWidth)
                        val startX = if (oldScale <= 1.001f && !tallPage) 0f else offsetX
                        val startY = if (oldScale <= 1.001f && !tallPage) 0f else offsetY
                        val targetScale = if (oldScale > 1.01f) 1f else 2.5f
                        val targetOffset = if (targetScale <= 1.001f) {
                            clampOffset(Offset(startX, startY), 1f, image, containerSize, currentFitToWidth)
                        } else {
                            val oldOffset = Offset(startX, startY)
                            val center = Offset(containerSize.width / 2f, containerSize.height / 2f)
                            val c = tap - center
                            val ratio = targetScale / oldScale
                            val raw = oldOffset * ratio + c * (1f - ratio)
                            clampOffset(raw, targetScale, image, containerSize, currentFitToWidth)
                        }
                        animationJob?.cancel()
                        if (reducedMotion) {
                            currentOnScaleChange(targetScale)
                            offsetX = targetOffset.x
                            offsetY = targetOffset.y
                        } else {
                            val spec = tween<Float>(
                                durationMillis = 200,
                                easing = CubicBezierEasing(0.42f, 0f, 0.58f, 1f),
                            )
                            animationJob = scope.launch {
                                coroutineScope {
                                    launch {
                                        animate(oldScale, targetScale, animationSpec = spec) { value, _ ->
                                            currentOnScaleChange(value)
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
                val fillWidth = shouldFillWidth(current, containerSize, fitToWidth)
                Image(
                    bitmap = current.asImageBitmap(),
                    contentDescription = "Page ${pageIndex + 1}",
                    contentScale = if (fillWidth) ContentScale.FillWidth else ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val s = sharedScale
                            scaleX = s
                            scaleY = s
                            if (s <= 1.001f) {
                                translationX = 0f
                                translationY = 0f
                            } else {
                                translationX = offsetX
                                translationY = offsetY
                            }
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

// When "Fit to width" is enabled, pages fill the viewport width instead of
// being shrunk to fit entirely inside it. Tall pages are then scrolled
// vertically.
private fun shouldFillWidth(bitmap: Bitmap, size: IntSize, fitToWidth: Boolean): Boolean {
    if (!fitToWidth) return false
    return size.width > 0 && size.height > 0 && bitmap.width > 0
}

private fun overflowsVertically(bitmap: Bitmap, size: IntSize, fitToWidth: Boolean): Boolean {
    if (!shouldFillWidth(bitmap, size, fitToWidth)) return false
    val displayHeight = bitmap.height.toFloat() * size.width.toFloat() / bitmap.width.toFloat()
    return displayHeight > size.height + 0.5f
}

private fun maxOffset(
    bitmap: Bitmap,
    size: IntSize,
    scale: Float,
    fitToWidth: Boolean,
): Offset {
    if (size.width <= 0 || size.height <= 0 || bitmap.width <= 0 || bitmap.height <= 0) {
        return Offset.Zero
    }
    val base = if (shouldFillWidth(bitmap, size, fitToWidth)) {
        size.width.toFloat() / bitmap.width.toFloat()
    } else {
        minOf(size.width / bitmap.width.toFloat(), size.height / bitmap.height.toFloat())
    }
    val displayWidth = bitmap.width * base * scale
    val displayHeight = bitmap.height * base * scale
    return Offset(
        ((displayWidth - size.width) / 2f).coerceAtLeast(0f),
        ((displayHeight - size.height) / 2f).coerceAtLeast(0f),
    )
}

private fun clampOffset(
    offset: Offset,
    scale: Float,
    bitmap: Bitmap,
    size: IntSize,
    fitToWidth: Boolean,
): Offset {
    if (size.width <= 0 || size.height <= 0 || bitmap.width <= 0 || bitmap.height <= 0) {
        return Offset.Zero
    }
    val max = maxOffset(bitmap, size, scale, fitToWidth)
    return Offset(offset.x.coerceIn(-max.x, max.x), offset.y.coerceIn(-max.y, max.y))
}

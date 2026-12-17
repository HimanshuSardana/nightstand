@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.nightstand.app.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.VerticalDivider
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.core.content.FileProvider
import coil3.BitmapImage
import coil3.ImageLoader
import coil3.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import coil3.compose.AsyncImage
import com.nightstand.app.data.Api
import com.nightstand.app.data.ChapterPage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun MangaChapterScreen(chapterId: String, seriesId: String, onBack: () -> Unit) {
    var data by remember(chapterId) { mutableStateOf<ChapterPage?>(null) }
    var failure by remember(chapterId) { mutableStateOf<String?>(null) }
    var retryKey by remember { mutableIntStateOf(0) }
    val theme = ReaderTheme.Night
    val accent = MaterialTheme.colorScheme.primary

    LaunchedEffect(chapterId, retryKey) {
        try {
            data = Api.getChapter(chapterId)
            failure = null
        } catch (e: Exception) {
            failure = e.message ?: "could not load this chapter"
        }
    }

    val page = data
    if (page == null) {
        Column(
            Modifier
                .fillMaxSize()
                .background(theme.background)
                .statusBarsPadding(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = theme.ink)
                }
                Text(
                    "Chapter",
                    color = theme.ink,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (failure != null) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
                        Text("This chapter could not be loaded", color = theme.ink, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            failure ?: "",
                            color = theme.muted,
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(Modifier.height(16.dp))
                        OutlinedButton(onClick = { retryKey++ }) { Text("Try again") }
                    }
                } else {
                    LoadingIndicator(Modifier.size(48.dp), color = accent)
                }
            }
        }
        return
    }

    val urls = page.pages.mapNotNull { Api.absolute(it) }
    val initial = page.chapter.lastPageRead.coerceIn(0, (urls.size - 1).coerceAtLeast(0))
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initial)
    var showChrome by remember { mutableStateOf(true) }
    var dragPosition by remember { mutableStateOf<Float?>(null) }
    var chapterScale by remember(chapterId) { mutableFloatStateOf(1f) }
    var chapterOffset by remember(chapterId) { mutableStateOf(Offset.Zero) }
    var lastTapTime by remember(chapterId) { mutableLongStateOf(0L) }
    var lastTapPos by remember(chapterId) { mutableStateOf(Offset.Zero) }
    val scope = rememberCoroutineScope()
    val firstVisible = listState.firstVisibleItemIndex
    val context = LocalContext.current
    val imageLoader = remember(context) { ImageLoader(context) }
    var toolbarPage by remember(chapterId) { mutableStateOf<Int?>(null) }
    var actionBusy by remember(chapterId) { mutableStateOf(false) }

    suspend fun loadPageBitmap(index: Int): Bitmap? = withContext(Dispatchers.IO) {
        val url = urls.getOrNull(index) ?: return@withContext null
        val result = imageLoader.execute(ImageRequest.Builder(context).data(url).build())
        (result.image as? BitmapImage)?.bitmap
    }

    fun pageFileName(index: Int): String {
        val safeSeries = page.series.title.replace(Regex("[^A-Za-z0-9]+"), "-").trim('-').take(40)
        val n = page.chapter.number
        val number = if (n % 1.0 == 0.0) n.toInt().toString() else n.toString()
        return "Nightstand-$safeSeries-ch$number-p${index + 1}.jpg"
    }

    fun savePage(index: Int) {
        if (actionBusy) return
        actionBusy = true
        scope.launch {
            try {
                val bitmap = loadPageBitmap(index)
                if (bitmap == null) {
                    Toast.makeText(context, "Could not load this page", Toast.LENGTH_SHORT).show()
                } else {
                    val name = pageFileName(index)
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, name)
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
                toolbarPage = null
            }
        }
    }

    fun sharePage(index: Int) {
        if (actionBusy) return
        actionBusy = true
        scope.launch {
            try {
                val bitmap = loadPageBitmap(index)
                if (bitmap == null) {
                    Toast.makeText(context, "Could not load this page", Toast.LENGTH_SHORT).show()
                } else {
                    val dir = File(context.cacheDir, "shared").apply { mkdirs() }
                    val file = File(dir, pageFileName(index))
                    FileOutputStream(file).use { out ->
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
                    }
                    val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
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
                toolbarPage = null
            }
        }
    }

    LaunchedEffect(firstVisible, urls.size) {
        if (urls.isEmpty()) return@LaunchedEffect
        delay(600)
        runCatching { Api.saveChapterProgress(chapterId, firstVisible, urls.size) }
        if (firstVisible >= urls.size - 1) {
            runCatching { Api.setChapterRead(chapterId, true) }
        }
    }

    val progress = if (urls.size > 1) firstVisible.toFloat() / (urls.size - 1) else 0f
    val number = if (page.chapter.number % 1.0 == 0.0) {
        page.chapter.number.toInt().toString()
    } else page.chapter.number.toString()

    Box(Modifier.fillMaxSize().background(theme.background)) {
        Box(Modifier.align(Alignment.TopCenter)) {
        SlideDownOnVisible(showChrome) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(theme.background)
                    .statusBarsPadding(),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = theme.ink)
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                        Text(
                            page.series.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = theme.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "Ch. $number · ${firstVisible + 1} / ${urls.size}",
                            style = MaterialTheme.typography.labelMedium,
                            color = theme.muted,
                        )
                    }
                }
                LinearProgressIndicator(
                    progress = { ((firstVisible + 1).toFloat() / urls.size.coerceAtLeast(1)).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    color = accent,
                    trackColor = theme.ink.copy(alpha = 0.15f),
                )
            }
        }
        }

        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFF0B0A08))
                        .pointerInput(chapterId) {
                            awaitEachGesture {
                                var prevDist = 0f
                                do {
                                    val event = awaitPointerEvent()
                                    val pressed = event.changes.filter { it.pressed }
                                    if (pressed.size >= 2) {
                                        val dist = (pressed[0].position - pressed[1].position).getDistance()
                                        if (prevDist > 0f && dist > 0f) {
                                            val next = (chapterScale * (dist / prevDist)).coerceIn(1f, 5f)
                                            chapterScale = next
                                            if (next <= 1.01f) chapterOffset = Offset.Zero
                                        }
                                        prevDist = dist
                                        event.changes.forEach { it.consume() }
                                    } else {
                                        prevDist = 0f
                                    }
                                } while (event.changes.any { it.pressed })
                            }
                        },
                ) {
                    itemsIndexed(urls) { index, url ->
                        MangaPageImage(
                            url = url,
                            scale = chapterScale,
                            offset = chapterOffset,
                            onScaleChange = { newScale, newOffset ->
                                chapterScale = newScale
                                chapterOffset = newOffset
                            },
                            lastTapTime = lastTapTime,
                            lastTapPos = lastTapPos,
                            onTapStateChange = { t, pos ->
                                lastTapTime = t
                                lastTapPos = pos
                            },
                            onTapToggle = {
                                if (toolbarPage != null) toolbarPage = null else showChrome = !showChrome
                            },
                            onLongPress = {
                                toolbarPage = index
                                showChrome = false
                            },
                        )
                    }
                }
        }

        Box(Modifier.align(Alignment.BottomCenter)) {
        SlideUpOnVisible(showChrome) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(theme.background)
                    .navigationBarsPadding()
                    .padding(top = 8.dp, bottom = 4.dp),
            ) {
                Text(
                    "${firstVisible + 1} / ${urls.size}",
                    style = MaterialTheme.typography.titleMedium,
                    color = theme.ink,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
                Slider(
                    value = (dragPosition ?: progress).coerceIn(0f, 1f),
                    onValueChange = { dragPosition = it },
                    onValueChangeFinished = {
                        val target = ((dragPosition ?: progress) * (urls.size - 1).coerceAtLeast(1))
                            .roundToInt()
                            .coerceIn(0, (urls.size - 1).coerceAtLeast(0))
                        dragPosition = null
                        scope.launch { listState.scrollToItem(target) }
                    },
                    valueRange = 0f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = accent,
                        activeTrackColor = accent,
                        inactiveTrackColor = theme.ink.copy(alpha = 0.2f),
                    ),
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }
        }

        if (toolbarPage != null) {
            val index = toolbarPage!!
            ModalBottomSheet(
                onDismissRequest = { toolbarPage = null },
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
                        icon = { tint -> Icon(Icons.Filled.Download, "Save image", tint = tint) },
                        title = "Save image",
                        subtitle = "Pictures/Nightstand",
                        enabled = !actionBusy,
                        onClick = { savePage(index) },
                    )
                    MangaSheetAction(
                        icon = { tint -> Icon(Icons.Filled.Share, "Share image", tint = tint) },
                        title = "Share image",
                        subtitle = null,
                        enabled = !actionBusy,
                        onClick = { sharePage(index) },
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

@Composable
private fun MangaPageImage(
    url: String,
    scale: Float,
    offset: Offset,
    onScaleChange: (Float, Offset) -> Unit,
    lastTapTime: Long,
    lastTapPos: Offset,
    onTapStateChange: (Long, Offset) -> Unit,
    onTapToggle: () -> Unit,
    onLongPress: () -> Unit,
) {
    var aspect by remember(url) { mutableFloatStateOf(0f) }
    val haptic = LocalHapticFeedback.current
    val currentScaleState = rememberUpdatedState(scale)
    val currentOffsetState = rememberUpdatedState(offset)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val viewportWPx = with(LocalDensity.current) { maxWidth.roundToPx() }.toFloat()
        val pageWidthDp = maxWidth
        val baseHeight = if (aspect > 0f) maxWidth / aspect else 520.dp
        Box(
            Modifier
                .fillMaxWidth()
                .height(baseHeight * scale)
                .clipToBounds(),
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.FillWidth,
                onSuccess = { state ->
                    val size = state.painter.intrinsicSize
                    val w = size.width
                    val h = size.height
                    if (w.isFinite() && h.isFinite() && w > 0f && h > 0f) {
                        aspect = w / h
                    }
                },
                modifier = Modifier
                    .width(pageWidthDp * scale)
                    .height(baseHeight * scale)
                    .graphicsLayer {
                        translationX = offset.x
                        translationY = offset.y
                    }
                    .pointerInput(url) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val downTime = down.uptimeMillis
                            val downPos = down.position
                            var handledZoom = false
                            var longFired = false
                            var currentScale = scale
                            var currentOffset = offset
                            var lastEvent: androidx.compose.ui.input.pointer.PointerEvent? = null
                            var maxMoved = 0f
                            var lastTime = downTime
                            var trackingLongPress = true
                            while (true) {
                                val event = if (trackingLongPress && !longFired && currentScale <= 1.01f) {
                                    val remaining = 450L - (lastTime - downTime)
                                    if (remaining <= 0L) null else withTimeoutOrNull(remaining) { awaitPointerEvent() }
                                } else {
                                    awaitPointerEvent()
                                }
                                if (event == null) {
                                    if (!longFired && currentScale <= 1.01f && maxMoved < 24f) {
                                        longFired = true
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onLongPress()
                                    }
                                    trackingLongPress = false
                                    continue
                                }
                                lastEvent = event
                                val pressedChange = event.changes.firstOrNull { it.pressed }
                                if (pressedChange != null) {
                                    lastTime = pressedChange.uptimeMillis
                                    maxMoved = maxOf(maxMoved, (pressedChange.position - downPos).getDistance())
                                    if (maxMoved >= 24f) trackingLongPress = false
                                }
                                val pressed = event.changes.count { it.pressed }
                                if (pressed == 1 && currentScale > 1.01f) {
                                    handledZoom = true
                                    val zoom = event.calculateZoom()
                                    val pan = event.calculatePan()
                                    val nextScale = (currentScale * zoom).coerceIn(1f, 5f)
                                    currentScale = nextScale
                                    val candidate = if (nextScale <= 1.01f) Offset.Zero else currentOffset + pan
                                    val maxX = ((size.width - viewportWPx) / 2f).coerceAtLeast(0f)
                                    val maxY = (size.height * (1f - 1f / nextScale) / 2f).coerceAtLeast(0f)
                                    currentOffset = Offset(
                                        candidate.x.coerceIn(-maxX, maxX),
                                        candidate.y.coerceIn(-maxY, maxY),
                                    )
                                    onScaleChange(currentScale, currentOffset)
                                    event.changes.forEach { change ->
                                        if (change.pressed) change.consume()
                                    }
                                }
                                if (event.changes.none { it.pressed }) break
                            }
                            val finalEvent = lastEvent
                            if (!handledZoom && finalEvent != null) {
                                val upEvent = finalEvent.changes.firstOrNull { !it.pressed } ?: finalEvent.changes.firstOrNull()
                                if (upEvent != null) {
                                    val duration = upEvent.uptimeMillis - downTime
                                    val moved = (upEvent.position - downPos).getDistance()
                                    if (!longFired && duration >= 450 && moved < 24f && currentScale <= 1.01f) {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onLongPress()
                                    } else if (duration < 250 && moved < 24f) {
                                        val now = upEvent.uptimeMillis
                                        val isDouble = now - lastTapTime < 300 &&
                                            (upEvent.position - lastTapPos).getDistance() < 64f
                                        if (isDouble) {
                                            if (currentScale > 1.01f) {
                                                onScaleChange(1f, Offset.Zero)
                                            } else {
                                                val target = 2.5f
                                                val maxX = ((size.width * target - viewportWPx) / 2f).coerceAtLeast(0f)
                                                val maxY = (size.height * (target - 1f) / 2f).coerceAtLeast(0f)
                                                onScaleChange(
                                                    target,
                                                    Offset(
                                                        (-(upEvent.position.x - size.width / 2f) * (target - 1f)).coerceIn(-maxX, maxX),
                                                        (-(upEvent.position.y - size.height / 2f) * (target - 1f)).coerceIn(-maxY, maxY),
                                                    ),
                                                )
                                            }
                                            onTapStateChange(0L, upEvent.position)
                                        } else {
                                            onTapToggle()
                                            onTapStateChange(now, upEvent.position)
                                        }
                                        finalEvent.changes.forEach { it.consume() }
                                    }
                                }
                            }
                        }
                    },
            )
        }
    }
}

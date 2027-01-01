package com.nightstand.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.os.Build
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.util.TypedValue
import android.view.ActionMode
import android.view.Menu
import android.view.MotionEvent
import android.widget.TextView
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Switch
import androidx.compose.material3.Slider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nightstand.app.data.Api
import com.nightstand.app.data.Book
import com.nightstand.app.data.BooksStore
import com.nightstand.app.data.EpubDocument
import com.nightstand.app.data.EpubParser
import com.nightstand.app.data.Highlight
import com.nightstand.app.data.ReadingStatsStore
import com.nightstand.app.data.ServerConfig
import com.nightstand.app.data.TtsManager
import com.nightstand.app.data.readingWordCount
import com.nightstand.app.data.NarrationMediaController
import com.nightstand.app.data.readingWordCount
import com.nightstand.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EpubReaderScreen(book: Book, onBack: () -> Unit, initialHighlight: Highlight? = null) {
    var retryKey by remember { mutableIntStateOf(0) }
    val download = rememberDownloadedBook(book, retryKey)
    val context = LocalContext.current
    var document by remember(book.id) { mutableStateOf<EpubDocument?>(null) }
    var parseError by remember(book.id) { mutableStateOf<String?>(null) }
    var highlights by remember(book.id) { mutableStateOf<List<Highlight>>(emptyList()) }
    var editHighlight by remember { mutableStateOf<Highlight?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(book.id) {
        runCatching { Api.listHighlights(book.id) }.onSuccess { highlights = it }
    }

    val readyFile = (download as? DownloadState.Ready)?.file
    LaunchedEffect(readyFile) {
        val file = readyFile ?: return@LaunchedEffect
        try {
            document = withContext(Dispatchers.IO) { EpubParser.parse(file) }
            parseError = null
        } catch (e: Exception) {
            parseError = e.message ?: "this EPUB could not be read"
        }
    }

    val doc = document
    if (parseError != null) {
        val errorTheme = currentReaderTheme()
        val errorButtonColors = ButtonDefaults.outlinedButtonColors(contentColor = errorTheme.ink)
        val errorButtonBorder = BorderStroke(1.dp, errorTheme.ink.copy(alpha = 0.5f))
        Column(Modifier.fillMaxSize().background(errorTheme.background).statusBarsPadding()) {
            androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = errorTheme.ink)
                }
                Text(book.title, color = errorTheme.ink, style = MaterialTheme.typography.titleMedium)
            }
            Column(
                Modifier.fillMaxSize().padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("This EPUB could not be read", color = errorTheme.ink, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(6.dp))
                Text(parseError ?: "", color = errorTheme.muted, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                OutlinedButton(
                    onClick = {
                        val file = File(File(context.filesDir, "books"), "${book.id}.${book.format}")
                        file.delete()
                        parseError = null
                        document = null
                        retryKey++
                    },
                    colors = errorButtonColors,
                    border = errorButtonBorder,
                ) { Text("Try again") }
            }
        }
        return
    }
    if (doc == null) {
        ReaderLoading(book.title, download, onBack, { retryKey++ })
        return
    }
    ReadingSessionTracker(book.id, book.title)


    val highlightTarget = remember(book.id, doc, initialHighlight?.id) {
        initialHighlight?.let { resolveEpubHighlightTarget(it, doc) }
    }
    val chapterWordCounts = remember(book.id, doc) {
        doc.chapters.map { chapter ->
            chapter.blocks.sumOf { block ->
                if (block.image != null) 0 else block.text.readingWordCount()
            }
        }
    }
    val totalBookWords = remember(chapterWordCounts) { chapterWordCounts.sum() }
    fun wordPositionFor(chapter: Int, fraction: Float): Double {
        if (totalBookWords <= 0 || chapterWordCounts.isEmpty()) return 0.0
        val safeChapter = chapter.coerceIn(0, chapterWordCounts.lastIndex)
        val before = chapterWordCounts.take(safeChapter).sum()
        return before.toDouble() + chapterWordCounts[safeChapter].toDouble() * fraction.coerceIn(0f, 1f)
    }
    val initialWordPosition = remember(book.id, doc, highlightTarget) {
        if (totalBookWords <= 0) {
            0.0
        } else if (highlightTarget != null) {
            val ch = highlightTarget.chapter.coerceIn(0, chapterWordCounts.lastIndex)
            val before = chapterWordCounts.take(ch).sum()
            val within = highlightTarget.block?.let { block ->
                doc.chapters[ch].blocks.take(block).sumOf { b ->
                    if (b.image != null) 0 else b.text.readingWordCount()
                }
            } ?: 0
            (before + within).toDouble()
        } else {
            val chapter = book.progress.chapter
            val offset = book.progress.offset
            if (chapter != null && chapter in chapterWordCounts.indices) {
                val before = chapterWordCounts.take(chapter).sum()
                before.toDouble() + chapterWordCounts[chapter].toDouble() * (offset ?: 0f).coerceIn(0f, 1f)
            } else {
                totalBookWords * book.progress.percent.coerceIn(0.0, 1.0)
            }
        }
    }
    var wordHighWater by remember(book.id, doc) { mutableStateOf(initialWordPosition) }
    var progressTracking by remember(book.id, initialHighlight?.id) {
        mutableStateOf(initialHighlight == null)
    }
    var chapterIndex by remember(book.id, doc, initialHighlight?.id) {
        val start = highlightTarget?.chapter
            ?: book.progress.chapter
            ?: (book.progress.percent * doc.chapters.size).toInt()
        mutableIntStateOf(start.coerceIn(0, doc.chapters.size - 1))
    }
    var restoreFraction by remember {
        mutableStateOf(if (initialHighlight != null) null else book.progress.offset)
    }
    var restoreNonce by remember { mutableIntStateOf(0) }
    val listState = rememberLazyListState()
    var showChrome by remember { mutableStateOf(true) }
    val theme = currentReaderTheme()
    val pageFlash = rememberEInkPageFlash()
    var lastFlashedChapter by remember(book.id, doc) { mutableIntStateOf(chapterIndex) }
    LaunchedEffect(chapterIndex) {
        if (chapterIndex != lastFlashedChapter) {
            lastFlashedChapter = chapterIndex
            pageFlash.trigger()
        }
    }
    val fontScale = ServerConfig.readerFontScale
    var showContents by remember { mutableStateOf(false) }
    fun createHighlight(start: Int, end: Int, blockIndex: Int, block: com.nightstand.app.data.EpubBlock, spineIndex: Int) {
        val s0 = start.coerceIn(0, block.text.length)
        val e0 = end.coerceIn(s0, block.text.length)
        if (e0 <= s0) return
        val selectedText = block.text.substring(s0, e0)
        val path = block.domPath.ifBlank { "/4" }
        val spine = "/6/${2 * (spineIndex + 1)}"
        val cfi = "epubcfi($spine!$path/1:$s0,$spine!$path/1:$e0)"
        val anchor = JSONObject()
            .put("cfi", cfi)
            .put("chapter", chapterIndex)
            .put("block", blockIndex)
            .put("start", s0)
            .put("end", e0)
        scope.launch {
            runCatching { Api.createHighlight(book.id, anchor, selectedText.take(2000), ServerConfig.highlightColorName) }
                .onSuccess { created -> highlights = highlights + created }
                .onFailure { error ->
                    Toast.makeText(context, error.message ?: "could not save the highlight", Toast.LENGTH_SHORT).show()
                }
        }
    }

    val chapter = doc.chapters[chapterIndex]

    val ttsManager = remember(book.id) { TtsManager(context) }
    var ttsPlaying by remember(book.id) { mutableStateOf(false) }
    var ttsStarted by remember(book.id) { mutableStateOf(false) }
    var ttsEnded by remember(book.id) { mutableStateOf(false) }
    var ttsBlockIndex by remember(book.id) { mutableIntStateOf(-1) }
    val ttsWordColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f).toArgb()
    var ttsWordRange by remember(book.id) { mutableStateOf<IntRange?>(null) }
    var pendingHighlightBlock by remember(book.id, doc, initialHighlight?.id) {
        mutableStateOf(highlightTarget?.block)
    }
    var highlightJumpPending by remember(book.id, doc, initialHighlight?.id) {
        mutableStateOf(highlightTarget?.block != null)
    }
    val currentChapterIndex by rememberUpdatedState(chapterIndex)
    val topInsetPx = with(LocalDensity.current) { 110.dp.roundToPx() }

    fun stopPendingHighlightJump() {
        pendingHighlightBlock = null
        highlightJumpPending = false
    }

    LaunchedEffect(chapterIndex, doc, initialHighlight?.id, highlightTarget) {
        val target = pendingHighlightBlock ?: return@LaunchedEffect
        if (highlightTarget != null && chapterIndex != highlightTarget.chapter) {
            return@LaunchedEffect
        }
        pendingHighlightBlock = null
        withFrameNanos {}
        val safeIndex = target.coerceIn(0, (chapter.blocks.size - 1).coerceAtLeast(0))
        listState.scrollToItem(safeIndex)
        runCatching { listState.dispatchRawDelta(-topInsetPx.toFloat()) }
        withFrameNanos {}
        highlightJumpPending = false
    }

    LaunchedEffect(initialHighlight?.id, doc, highlightJumpPending, progressTracking) {
        if (initialHighlight == null || progressTracking || highlightJumpPending) return@LaunchedEffect
        // Jumping to a highlight must not count as reading progress. Once the
        // jump settles, arm saving when the reader starts scrolling themselves.
        snapshotFlow { listState.isScrollInProgress }.first { !it }
        snapshotFlow { listState.isScrollInProgress }.first { it }
        progressTracking = true
    }

    fun scrollToBlock(index: Int) {
        val safeIndex = index.coerceIn(0, (chapter.blocks.size - 1).coerceAtLeast(0))
        scope.launch {
            runCatching { listState.animateScrollToItem(safeIndex) }
        }
    }

    fun startNarration(fromBlock: Int) {
        progressTracking = true
        stopPendingHighlightJump()
        val provider: suspend (Int) -> String = { idx ->
            doc.chapters[currentChapterIndex].blocks.getOrNull(idx)?.text ?: ""
        }
        ttsManager.play(doc.chapters[currentChapterIndex].blocks.size, fromBlock, provider)
        ttsStarted = true
        ttsEnded = false
    }

    fun approxCurrentBlock(): Int {
        val index = listState.firstVisibleItemIndex.coerceIn(0, (chapter.blocks.size - 1).coerceAtLeast(0))
        return index
    }

    fun playTts() {
        if (ttsEnded || !ttsStarted) {
            startNarration(if (ttsEnded) 0 else approxCurrentBlock())
        } else {
            ttsManager.resume()
        }
    }

    fun toggleTts() {
        if (ttsPlaying) ttsManager.pause() else playTts()
    }

    var showFontSettings by remember(book.id) { mutableStateOf(false) }
    var showNarrationSettings by remember(book.id) { mutableStateOf(false) }

    var viewportHeightPx by remember { mutableIntStateOf(0) }

    fun epubPageBy(direction: Float) {
        progressTracking = true
        stopPendingHighlightJump()
        val amount = viewportHeightPx.coerceAtLeast(1) * 0.85f
        val canGoBack = listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0
        val canGoForward = listState.canScrollForward
        when {
            direction < 0 && !canGoBack -> {
                if (chapterIndex > 0) {
                    restoreFraction = 1f
                    chapterIndex--
                    restoreNonce++
                } else {
                    scope.launch { listState.scrollToItem(0) }
                }
            }
            direction > 0 && !canGoForward -> {
                if (chapterIndex < doc.chapters.lastIndex) {
                    restoreFraction = 0f
                    chapterIndex++
                    restoreNonce++
                }
            }
            else -> {
                scope.launch {
                    val beforeIndex = listState.firstVisibleItemIndex
                    val beforeOffset = listState.firstVisibleItemScrollOffset
                    val consumed = runCatching { listState.dispatchRawDelta(amount * direction) }.getOrDefault(0f)
                    if (consumed != 0f || beforeIndex != listState.firstVisibleItemIndex || beforeOffset != listState.firstVisibleItemScrollOffset) {
                        pageFlash.trigger()
                    }
                }
            }
        }
    }

    fun epubTapZone(fraction: Float) {
        if (!ServerConfig.ereaderMode) {
            showChrome = !showChrome
            return
        }
        when {
            fraction < 0.33f -> epubPageBy(-1f)
            fraction > 0.66f -> epubPageBy(1f)
            else -> showChrome = !showChrome
        }
    }

    val mediaController = remember(book.id) {
        lateinit var controller: NarrationMediaController
        controller = NarrationMediaController(
            context,
            book.title,
            onPlayRequest = { playTts() },
            onPauseRequest = { ttsManager.pause() },
            onStopRequest = {
                ttsManager.stop()
                ttsPlaying = false
                ttsStarted = false
                ttsEnded = true
                ttsBlockIndex = -1
                ttsWordRange = null
                controller.hide()
            },
        )
        controller
    }

    LaunchedEffect(ttsPlaying, chapterIndex) {
        mediaController.setPlaying(
            ttsPlaying,
            "Ch. ${chapterIndex + 1} · ${doc.chapters[chapterIndex].title}",
        )
    }

    LaunchedEffect(ttsManager) {
        ttsManager.onPlayingChanged = { playing -> ttsPlaying = playing }
        ttsManager.listener = object : TtsManager.Listener {
            override fun onWord(itemIndex: Int, start: Int, end: Int) {
                scope.launch {
                    if (itemIndex != ttsBlockIndex) {
                        ttsBlockIndex = itemIndex
                        scrollToBlock(itemIndex)
                    }
                    ttsWordRange = start..end
                }
            }

            override fun onFinished() {
                scope.launch {
                    mediaController.hide()
                    ttsPlaying = false
                    ttsEnded = true
                    ttsBlockIndex = -1
                    ttsWordRange = null
                    val next = currentChapterIndex + 1
                    if (next <= doc.chapters.lastIndex) {
                        chapterIndex = next
                        restoreFraction = 0f
                        restoreNonce++
                        delay(400)
                        ttsEnded = false
                        startNarration(0)
                    }
                }
            }

            override fun onError(message: String) {
                scope.launch {
                    mediaController.hide()
                    ttsPlaying = false
                    ttsEnded = true
                    ttsWordRange = null
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    LaunchedEffect(chapterIndex) {
        if (ttsStarted && !ttsEnded) {
            ttsManager.stop()
            ttsPlaying = false
            ttsStarted = false
        }
        ttsBlockIndex = -1
        ttsWordRange = null
    }

    DisposableEffect(book.id, ttsManager) {
        onDispose {
            ttsManager.shutdown()
            mediaController.release()
        }
    }

    LaunchedEffect(chapterIndex, restoreNonce, doc) {
        val fraction = restoreFraction
        restoreFraction = null
        if (fraction == null) return@LaunchedEffect
        val blocks = doc.chapters[chapterIndex].blocks
        if (fraction > 0f && blocks.isNotEmpty()) {
            withFrameNanos {}
            val targetBlock = if (fraction >= 1f) {
                blocks.size
            } else {
                (fraction * blocks.size).toInt().coerceIn(0, blocks.lastIndex)
            }
            listState.scrollToItem(targetBlock)
        } else {
            listState.scrollToItem(0)
        }
    }

    LaunchedEffect(chapterIndex, doc, progressTracking) {
        if (!progressTracking) return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }.collectLatest {
            delay(700)
            val within = lazyChapterFraction(listState, doc.chapters[chapterIndex].blocks.size)
            val overall = ((chapterIndex + within) / doc.chapters.size).coerceIn(0f, 1f)
            val location = JSONObject().put("chapter", chapterIndex).put("offset", within.toDouble())
            BooksStore.saveProgress(book.id, location, overall.toDouble())
            val before = if (chapterIndex > 0) chapterWordCounts.take(chapterIndex).sum() else 0L
            val chapterWords = chapterWordCounts.getOrElse(chapterIndex) { 0L }
            val currentWords = before.toDouble() + chapterWords.toDouble() * within
            if (currentWords > wordHighWater) {
                val whole = (currentWords - wordHighWater).toLong()
                if (whole > 0L) {
                    wordHighWater += whole.toDouble()
                    ReadingStatsStore.addWords(book.id, book.title, whole)
                }
            }
        }
    }

    val bodySize = 19f * fontScale
    val lineHeight = 31f * fontScale

    Box(
        Modifier
            .fillMaxSize()
            .background(theme.background)
            .onSizeChanged { viewportHeightPx = it.height },
    ) {
        ToggleChromeOnTap({ showChrome = !showChrome }, Modifier.fillMaxSize()) {
            BoxWithConstraints(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) {
            val availableWidth = maxWidth
            val readingWidth = minOf(
                ServerConfig.readerPageWidthDp.dp,
                (availableWidth - 48.dp).coerceAtLeast(0.dp),
            )
            val horizontalPadding = ((availableWidth - readingWidth) / 2).coerceAtLeast(24.dp)
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = horizontalPadding, end = horizontalPadding, top = 96.dp, bottom = 180.dp),
            ) {
                itemsIndexed(
                    items = chapter.blocks,
                    key = { index, _ -> "block-$chapterIndex-$index" },
                ) { blockIndex, block ->
                    val image = block.image
                    if (image != null) {
                        Image(
                            bitmap = image.asImageBitmap(),
                            contentDescription = "Illustration",
                            contentScale = ContentScale.FillWidth,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(image.width.toFloat() / image.height.coerceAtLeast(1))
                                .padding(vertical = 12.dp),
                        )
                    } else {
                        val heading = block.heading
                        val ink = if (heading > 0) theme.ink else theme.ink.copy(alpha = 0.92f)
                        val style = if (heading > 0) {
                            MaterialTheme.typography.headlineSmall.copy(
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = (27f - heading * 2f).coerceAtLeast(18f).times(fontScale).sp,
                                lineHeight = (36f - heading * 2f).coerceAtLeast(24f).times(fontScale).sp,
                                color = ink,
                            )
                        } else {
                            MaterialTheme.typography.bodyLarge.copy(
                                fontFamily = FontFamily.Serif,
                                fontSize = bodySize.sp,
                                lineHeight = lineHeight.sp,
                                color = ink,
                            )
                        }
                        val blockHighlights = highlights.filter {
                            it.chapter == chapterIndex && it.block == blockIndex
                        }
                        EpubBlockText(
                            wordRange = if (blockIndex == ttsBlockIndex) ttsWordRange else null,
                            ttsWordColor = ttsWordColor,
                            text = block.text,
                            heading = heading,
                            fontScale = fontScale,
                            ink = ink,
                            selectionColor = MaterialTheme.colorScheme.primary.toArgb(),
                            highlights = blockHighlights,
                            onCreateHighlight = { start, end ->
                                createHighlight(start, end, blockIndex, block, chapter.spineIndex)
                            },
                            onTapHighlight = { editHighlight = it },
                            onBlockTap = { fraction -> epubTapZone(fraction) },
                            lineScale = ServerConfig.epubLineScale,
                            boldBody = ServerConfig.epubBold,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = if (heading > 0) 22.dp else 20.dp),
                        )
                    }
                }
                item(key = "next-$chapterIndex") {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    TextButton(
                        onClick = {
                            if (chapterIndex < doc.chapters.lastIndex) {
                                progressTracking = true
                                stopPendingHighlightJump()
                                wordHighWater = maxOf(wordHighWater, wordPositionFor(chapterIndex + 1, 0f))
                                restoreFraction = 0f
                                chapterIndex++
                                restoreNonce++
                            }
                        },
                        enabled = chapterIndex < doc.chapters.lastIndex,
                    ) {
                        Text(if (chapterIndex < doc.chapters.lastIndex) "Next chapter" else "End of book")
                    }
                    }
                }
            }
            }
        }

        Box(Modifier.align(Alignment.TopCenter)) {
            SlideDownOnVisible(showChrome) {
                EpubReaderTopBar(
                    listState = listState,
                    blockCount = chapter.blocks.size,
                    chapterIndex = chapterIndex,
                    chapterCount = doc.chapters.size,
                    bookTitle = book.title,
                    chapterTitle = chapter.title,
                    theme = theme,
                    onBack = onBack,
                    onContents = { showContents = true },
                    ttsPlaying = ttsPlaying,
                    onToggleTts = { toggleTts() },
                    onLongClickTts = { showNarrationSettings = true },
                    onFontSettings = { showFontSettings = true },
                )
            }
        }
        Box(Modifier.align(Alignment.BottomCenter)) {
            SlideUpOnVisible(showChrome) {
                EpubReaderBottomBar(
                    listState = listState,
                    blockCount = chapter.blocks.size,
                    chapterIndex = chapterIndex,
                    chapterCount = doc.chapters.size,
                    theme = theme,
                    onSeek = { newChapter, newFraction ->
                        progressTracking = true
                        stopPendingHighlightJump()
                        restoreFraction = newFraction
                        wordHighWater = maxOf(wordHighWater, wordPositionFor(newChapter, newFraction))
                        if (newChapter == chapterIndex) restoreNonce++ else chapterIndex = newChapter
                    },
                )
            }
        }
        EInkPageFlashOverlay(pageFlash, theme)
    }

    if (showFontSettings) {
        EpubFontSettingsSheet(onDismiss = { showFontSettings = false })
    }

    if (showNarrationSettings) {
        NarrationSettingsSheet(
            ttsManager = ttsManager,
            onDismiss = { showNarrationSettings = false },
        )
    }

    if (showContents) {
        ModalBottomSheet(onDismissRequest = { showContents = false }, containerColor = MaterialTheme.colorScheme.surface) {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
                itemsIndexed(doc.chapters) { index, item ->
                    TextButton(
                        onClick = {
                            progressTracking = true
                            stopPendingHighlightJump()
                            wordHighWater = maxOf(wordHighWater, wordPositionFor(index, 0f))
                            restoreFraction = 0f
                            showContents = false
                            if (index == chapterIndex) restoreNonce++ else chapterIndex = index
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            "${index + 1}. ${item.title}",
                            color = if (index == chapterIndex) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            textAlign = TextAlign.Start,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        )
                    }
                }
                item { Spacer(Modifier.navigationBarsPadding().height(16.dp)) }
            }
        }
    }

    editHighlight?.let { target ->
        val targetBlock = doc.chapters.getOrNull(chapterIndex)?.blocks?.getOrNull(target.block ?: -1)
        HighlightColorDialog(
            preview = target.text.ifBlank { targetBlock?.text },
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
                                Toast.makeText(
                                    context,
                                    error.message ?: "could not update the highlight",
                                    Toast.LENGTH_SHORT,
                                ).show()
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
                            Toast.makeText(
                                context,
                                error.message ?: "could not delete the highlight",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                }
            },
        )
    }

}

private data class EpubHighlightTarget(val chapter: Int, val block: Int?)

private fun resolveEpubHighlightTarget(
    highlight: Highlight,
    doc: EpubDocument,
): EpubHighlightTarget? {
    if (doc.chapters.isEmpty()) return null
    val cfi = highlight.cfi
    val cfiChapter = cfi?.let { raw ->
        val spineStep = Regex("""epubcfi\(/6/(\d+)""").find(raw)?.groupValues?.get(1)?.toIntOrNull()
            ?: return@let null
        val spineIndex = spineStep / 2 - 1
        doc.chapters.indexOfFirst { it.spineIndex == spineIndex }.takeIf { it >= 0 }
            ?: spineIndex.takeIf { it in doc.chapters.indices }
    }
    val chapter = highlight.chapter?.coerceIn(0, doc.chapters.lastIndex)
        ?: cfiChapter
        ?: return null
    val blocks = doc.chapters[chapter].blocks
    highlight.block?.takeIf { it in blocks.indices }?.let {
        return EpubHighlightTarget(chapter, it)
    }
    if (cfi == null) return EpubHighlightTarget(chapter, null)
    val path = cfi.substringAfter('!', "")
        .substringBefore(',')
        .substringBefore(':')
        .replace(Regex("""\[[^\]]*]"""), "")
        .trimEnd('/')
    if (path.isBlank()) return EpubHighlightTarget(chapter, null)
    val exact = blocks.indexOfFirst { it.domPath.isNotBlank() && it.domPath == path }
    val block = if (exact >= 0) {
        exact
    } else {
        blocks.withIndex()
            .filter { it.value.domPath.isNotBlank() && path.startsWith(it.value.domPath + "/") }
            .maxByOrNull { it.value.domPath.length }
            ?.index
    }
    return EpubHighlightTarget(chapter, block)
}

private fun lazyChapterFraction(state: LazyListState, blockCount: Int): Float {
    if (blockCount <= 0) return 0f
    val first = state.firstVisibleItemIndex
    if (first >= blockCount) return 1f
    if (first < 0) return 0f
    val info = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == first }
    val height = info?.size?.coerceAtLeast(1) ?: 1
    val partial = (state.firstVisibleItemScrollOffset.toFloat() / height).coerceIn(0f, 1f)
    return ((first + partial) / blockCount).coerceIn(0f, 1f)
}

@Composable
private fun EpubReaderTopBar(
    listState: LazyListState,
    blockCount: Int,
    chapterIndex: Int,
    chapterCount: Int,
    bookTitle: String,
    chapterTitle: String,
    theme: ReaderTheme,
    onBack: () -> Unit,
    onContents: () -> Unit,
    ttsPlaying: Boolean,
    onToggleTts: () -> Unit,
    onLongClickTts: () -> Unit,
    onFontSettings: () -> Unit,
) {
    val chapterFraction = lazyChapterFraction(listState, blockCount)
    val overall = ((chapterIndex + chapterFraction) / chapterCount.coerceAtLeast(1)).coerceIn(0f, 1f)
    ReaderTopBar(
        title = bookTitle,
        subtitle = chapterTitle,
        overall = overall,
        theme = theme,
        onBack = onBack,
        onContents = onContents,
        ttsPlaying = ttsPlaying,
        onToggleTts = onToggleTts,
        onLongClickTts = onLongClickTts,
        onFontSettings = onFontSettings,
    )
}

@Composable
private fun EpubReaderBottomBar(
    listState: LazyListState,
    blockCount: Int,
    chapterIndex: Int,
    chapterCount: Int,
    theme: ReaderTheme,
    onSeek: (Int, Float) -> Unit,
) {
    var dragOverall by remember { mutableStateOf<Float?>(null) }
    val chapterFraction = lazyChapterFraction(listState, blockCount)
    val safeCount = chapterCount.coerceAtLeast(1)
    val overall = ((chapterIndex + chapterFraction) / safeCount).coerceIn(0f, 1f)
    ReaderBottomBar(
        label = "${(overall * 100).toInt()}% (${(chapterFraction * 100).toInt()}%)",
        position = dragOverall ?: overall,
        theme = theme,
        tickFractions = (1 until safeCount).map { it.toFloat() / safeCount.toFloat() },
        onPositionChange = { dragOverall = it },
        onPositionChangeFinished = {
            val target = dragOverall ?: overall
            dragOverall = null
            val pos = target * safeCount
            val newChapter = pos.toInt().coerceIn(0, safeCount - 1)
            val newFraction = (pos - newChapter).coerceIn(0f, 1f)
            onSeek(newChapter, newFraction)
        },
    )
}

@Composable
private fun EpubBlockText(
    text: String,
    heading: Int,
    fontScale: Float,
    ink: androidx.compose.ui.graphics.Color,
    selectionColor: Int,
    highlights: List<Highlight>,
    onCreateHighlight: (Int, Int) -> Unit,
    onTapHighlight: (Highlight) -> Unit,
    onBlockTap: (Float) -> Unit = {},
    lineScale: Float = 1f,
    boldBody: Boolean = false,
    wordRange: IntRange? = null,
    ttsWordColor: Int = 0,
    modifier: Modifier = Modifier,
) {
    val currentHighlights by rememberUpdatedState(highlights)
    val currentOnCreate by rememberUpdatedState(onCreateHighlight)
    val currentOnTap by rememberUpdatedState(onTapHighlight)
    val currentOnBlockTap by rememberUpdatedState(onBlockTap)
    val key = remember(text, heading, fontScale, ink, highlights, lineScale, boldBody) {
        buildString {
            append(text.hashCode()).append('|').append(heading).append('|').append(fontScale)
            append('|').append(ink).append('|')
            highlights.forEach {
                append(it.id).append(':').append(it.color).append(':')
                    .append(it.startOffset).append('-').append(it.endOffset).append(';')
            }
        }
    }
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            val textView = TextView(ctx)
            var downTime = 0L
            var downX = 0f
            var downY = 0f
            textView.setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downTime = event.eventTime
                        downX = event.x
                        downY = event.y
                    }
                    MotionEvent.ACTION_UP -> {
                        val dt = event.eventTime - downTime
                        val dx = event.x - downX
                        val dy = event.y - downY
                        if (dt < 250 && dx * dx + dy * dy < 24 * 24) {
                            val tv = view as TextView
                            val layout = tv.layout
                            if (layout != null) {
                                val x = event.x - tv.totalPaddingLeft + tv.scrollX
                                val y = event.y - tv.totalPaddingTop + tv.scrollY
                                val line = layout.getLineForVertical(y.coerceAtLeast(0f).toInt())
                                val offset = layout.getOffsetForHorizontal(line, x)
                                val hit = currentHighlights.firstOrNull { h ->
                                    val s0 = h.startOffset ?: 0
                                    val e0 = h.endOffset ?: text.length
                                    offset in s0 until e0
                                }
                                if (hit != null) {
                                    currentOnTap(hit)
                                } else if (tv.selectionStart == tv.selectionEnd) {
                                    currentOnBlockTap(if (view.width > 0) event.x / view.width else 0.5f)
                                }
                            }
                        }
                    }
                }
                false
            }
            textView.customSelectionActionModeCallback = object : ActionMode.Callback {
                override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                    menu.add(0, 1, 0, "Highlight")
                    menu.add(0, 2, 0, android.R.string.copy)
                    menu.add(0, 3, 0, android.R.string.selectAll)
                    return true
                }

                override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean = false

                override fun onActionItemClicked(mode: ActionMode, item: android.view.MenuItem): Boolean {
                    val tv = textView
                    val start = tv.selectionStart
                    val end = tv.selectionEnd
                    return when (item.itemId) {
                        1 -> {
                            if (start >= 0 && end > start) currentOnCreate(start, end)
                            mode.finish()
                            true
                        }
                        2 -> {
                            if (start >= 0 && end > start) {
                                val clipboard = tv.context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText(null, tv.text.subSequence(start, end)))
                            }
                            mode.finish()
                            true
                        }
                        3 -> {
                            android.text.Selection.setSelection(tv.text as android.text.Spannable, 0, tv.text.length)
                            true
                        }
                        else -> false
                    }
                }

                override fun onDestroyActionMode(mode: ActionMode) = Unit
            }
            textView
        },
        update = { view ->
            if (view.tag != key) {
                view.tag = key
                view.typeface = if (heading > 0 || boldBody) {
                    Typeface.create(Typeface.SERIF, Typeface.BOLD)
                } else {
                    Typeface.SERIF
                }
                val sizeSp = if (heading > 0) {
                    (27f - heading * 2f).coerceAtLeast(18f) * fontScale
                } else {
                    19f * fontScale
                }
                view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
                view.setTextColor(ink.toArgb())
                view.highlightColor = selectionColor
                view.setLineSpacing(0f, if (heading > 0) 1.15f else 1.35f * lineScale)
                view.setTextIsSelectable(true)
                val builder = SpannableStringBuilder(text)
                highlights.forEach { h ->
                    val s0 = (h.startOffset ?: 0).coerceIn(0, text.length)
                    val e0 = (h.endOffset ?: text.length).coerceIn(s0, text.length)
                    if (e0 > s0) {
                        builder.setSpan(
                            BackgroundColorSpan(highlightColor(h.color).copy(alpha = 0.45f).toArgb()),
                            s0, e0, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                        )
                    }
                }
                view.text = builder
                view.setTag(R.id.nightstand_tts_range, null)
                view.setTag(R.id.nightstand_tts_span, null)
            }
            val tagged = view.getTag(R.id.nightstand_tts_range) as? IntRange
            if (tagged != wordRange) {
                view.setTag(R.id.nightstand_tts_range, wordRange)
                val spannable = view.text as? Spannable
                val previousSpan = view.getTag(R.id.nightstand_tts_span) as? BackgroundColorSpan
                if (spannable != null) {
                    if (previousSpan != null) spannable.removeSpan(previousSpan)
                    if (wordRange != null && wordRange.first >= 0 && wordRange.first < spannable.length) {
                        val span = BackgroundColorSpan(ttsWordColor)
                        spannable.setSpan(
                            span,
                            wordRange.first,
                            wordRange.last.coerceIn(wordRange.first, spannable.length),
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                        )
                        view.setTag(R.id.nightstand_tts_span, span)
                    } else {
                        view.setTag(R.id.nightstand_tts_span, null)
                    }
                    view.invalidate()
                }
            }
        },
    )
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EpubFontSettingsSheet(onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 8.dp),
        ) {
            Text("Aa", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(16.dp))
            Text("Font size", style = MaterialTheme.typography.titleSmall)
            Slider(
                value = ServerConfig.readerFontScale,
                onValueChange = { ServerConfig.updateReaderFontScale(it) },
                valueRange = 0.8f..1.6f,
                steps = 15,
                modifier = Modifier.semantics {
                    contentDescription = "Font size"
                    stateDescription = "${(ServerConfig.readerFontScale * 19).toInt()} sp"
                },
            )
            Text(
                "${(ServerConfig.readerFontScale * 19).toInt()} sp",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            Text("Line spacing", style = MaterialTheme.typography.titleSmall)
            Slider(
                value = ServerConfig.epubLineScale,
                onValueChange = { ServerConfig.updateEpubLineScale(it) },
                valueRange = 0.9f..1.6f,
                steps = 13,
                modifier = Modifier.semantics {
                    contentDescription = "Line spacing"
                    stateDescription = "%.2fx".format(ServerConfig.epubLineScale)
                },
            )
            Text(
                "%.2fx".format(ServerConfig.epubLineScale),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            Text("Page width", style = MaterialTheme.typography.titleSmall)
            Slider(
                value = ServerConfig.readerPageWidthDp,
                onValueChange = { ServerConfig.updateReaderPageWidth(it) },
                valueRange = 480f..1100f,
                steps = 30,
                modifier = Modifier.semantics {
                    contentDescription = "Page width"
                    stateDescription = "${ServerConfig.readerPageWidthDp.toInt()} dp"
                },
            )
            Text(
                "${ServerConfig.readerPageWidthDp.toInt()} dp",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = ServerConfig.epubBold,
                        role = androidx.compose.ui.semantics.Role.Switch,
                        onValueChange = { ServerConfig.updateEpubBold(it) },
                    ),
            ) {
                Text("Bold text", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Switch(
                    checked = ServerConfig.epubBold,
                    onCheckedChange = null,
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

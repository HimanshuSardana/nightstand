package com.nightstand.app.ui

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nightstand.app.data.Api
import com.nightstand.app.data.Book
import com.nightstand.app.data.EpubDocument
import com.nightstand.app.data.EpubParser
import com.nightstand.app.data.Highlight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EpubReaderScreen(book: Book, onBack: () -> Unit) {
    var retryKey by remember { mutableIntStateOf(0) }
    val download = rememberDownloadedBook(book, retryKey)
    val context = LocalContext.current
    var document by remember(book.id) { mutableStateOf<EpubDocument?>(null) }
    var parseError by remember(book.id) { mutableStateOf<String?>(null) }
    var highlights by remember(book.id) { mutableStateOf<List<Highlight>>(emptyList()) }
    var pendingBlock by remember { mutableStateOf<PendingEpubBlock?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(book.id) {
        runCatching { Api.listHighlights(book.id) }.onSuccess { highlights = it }
    }

    LaunchedEffect(download) {
        val ready = download as? DownloadState.Ready ?: return@LaunchedEffect
        try {
            document = withContext(Dispatchers.IO) { EpubParser.parse(ready.file) }
            parseError = null
        } catch (e: Exception) {
            parseError = e.message ?: "this EPUB could not be read"
        }
    }

    val doc = document
    if (parseError != null) {
        val errorTheme = ReaderTheme.Night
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
                OutlinedButton(onClick = {
                    val file = File(File(context.filesDir, "books"), "${book.id}.${book.format}")
                    file.delete()
                    parseError = null
                    document = null
                    retryKey++
                }) { Text("Try again") }
            }
        }
        return
    }
    if (doc == null) {
        ReaderLoading(book.title, download, onBack, { retryKey++ })
        return
    }

    var chapterIndex by remember(book.id, doc) {
        val start = book.progress.chapter
            ?: (book.progress.percent * doc.chapters.size).toInt()
        mutableIntStateOf(start.coerceIn(0, doc.chapters.size - 1))
    }
    var restoreFraction by remember { mutableStateOf(book.progress.offset) }
    var restoreNonce by remember { mutableIntStateOf(0) }
    val scrollState = rememberScrollState()
    var showChrome by remember { mutableStateOf(true) }
    var theme by remember { mutableStateOf(ReaderTheme.Night) }
    var fontScale by remember { mutableFloatStateOf(1f) }
    var showSettings by remember { mutableStateOf(false) }
    var showContents by remember { mutableStateOf(false) }
    var dragOverall by remember { mutableStateOf<Float?>(null) }

    val chapter = doc.chapters[chapterIndex]

    LaunchedEffect(chapterIndex, restoreNonce, doc) {
        scrollState.scrollTo(0)
        val fraction = restoreFraction
        if (fraction != null) {
            restoreFraction = null
            if (fraction > 0f) {
                repeat(2) { withFrameNanos {} }
                if (scrollState.maxValue > 0) {
                    scrollState.scrollTo((scrollState.maxValue * fraction).toInt())
                }
            }
        }
    }

    LaunchedEffect(chapterIndex, doc) {
        snapshotFlow { scrollState.value to scrollState.maxValue }.collectLatest { (value, max) ->
            delay(700)
            val within = if (max > 0) value.toFloat() / max else 0f
            val overall = ((chapterIndex + within) / doc.chapters.size).coerceIn(0f, 1f)
            val location = JSONObject().put("chapter", chapterIndex).put("offset", within.toDouble())
            runCatching { Api.saveBookProgress(book.id, location, overall.toDouble()) }
        }
    }

    val chapterFraction = if (scrollState.maxValue > 0) {
        (scrollState.value.toFloat() / scrollState.maxValue).coerceIn(0f, 1f)
    } else 0f
    val overall = ((chapterIndex + chapterFraction) / doc.chapters.size).coerceIn(0f, 1f)
    val bodySize = 19f * fontScale
    val lineHeight = 31f * fontScale

    Box(Modifier.fillMaxSize().background(theme.background)) {
        ToggleChromeOnTap({ showChrome = !showChrome }, Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp),
            ) {
                Spacer(Modifier.height(96.dp))
                chapter.blocks.forEachIndexed { blockIndex, block ->
                    val image = block.image
                    if (image != null) {
                        Image(
                            bitmap = image.asImageBitmap(),
                            contentDescription = null,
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
                        val existing = highlights.firstOrNull {
                            it.chapter == chapterIndex && it.block == blockIndex
                        }
                        val shape = RoundedCornerShape(6.dp)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = if (heading > 0) 22.dp else 20.dp)
                                .clip(shape)
                                .then(
                                    if (existing != null) {
                                        Modifier.background(
                                            highlightColor(existing.color).copy(alpha = 0.35f),
                                            shape,
                                        )
                                    } else {
                                        Modifier
                                    },
                                )
                                .pointerInput(chapterIndex, blockIndex) {
                                    detectTapGestures(onLongPress = {
                                        pendingBlock = PendingEpubBlock(chapterIndex, blockIndex, block.text)
                                    })
                                },
                        ) {
                            Text(
                                block.text,
                                style = style,
                                textAlign = TextAlign.Start,
                                modifier = Modifier.padding(
                                    horizontal = if (existing != null) 8.dp else 0.dp,
                                    vertical = if (existing != null) 6.dp else 0.dp,
                                ),
                            )
                        }
                    }
                }
                TextButton(
                    onClick = {
                        if (chapterIndex < doc.chapters.lastIndex) {
                            restoreFraction = 0f
                            chapterIndex++
                            restoreNonce++
                        }
                    },
                    enabled = chapterIndex < doc.chapters.lastIndex,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    Text(if (chapterIndex < doc.chapters.lastIndex) "Next chapter" else "End of book")
                }
                Spacer(Modifier.height(180.dp))
            }
        }

        if (showChrome) {
            Box(Modifier.align(Alignment.TopCenter)) {
                ReaderTopBar(
                    title = book.title,
                    subtitle = chapter.title,
                    overall = overall,
                    theme = theme,
                    onBack = onBack,
                    onContents = { showContents = true },
                    onSettings = { showSettings = true },
                )
            }
            Box(Modifier.align(Alignment.BottomCenter)) {
                ReaderBottomBar(
                    label = String.format(Locale.US, "%.2f%% (%.2f%%)", overall * 100, chapterFraction * 100),
                    position = dragOverall ?: overall,
                    theme = theme,
                    onPositionChange = { dragOverall = it },
                    onPositionChangeFinished = {
                        val target = dragOverall ?: overall
                        dragOverall = null
                        val pos = target * doc.chapters.size
                        val newChapter = pos.toInt().coerceIn(0, doc.chapters.size - 1)
                        restoreFraction = (pos - newChapter).coerceIn(0f, 1f)
                        if (newChapter == chapterIndex) restoreNonce++ else chapterIndex = newChapter
                    },
                )
            }
        }
    }

    if (showContents) {
        ModalBottomSheet(onDismissRequest = { showContents = false }, containerColor = MaterialTheme.colorScheme.surface) {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
                itemsIndexed(doc.chapters) { index, item ->
                    TextButton(
                        onClick = {
                            restoreFraction = 0f
                            showContents = false
                            if (index == chapterIndex) restoreNonce++ else chapterIndex = index
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            "${index + 1}. ${item.title}",
                            textAlign = TextAlign.Start,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        )
                    }
                }
                item { Spacer(Modifier.navigationBarsPadding().height(16.dp)) }
            }
        }
    }

    if (showSettings) {
        ReaderSettingsDialog(
            theme = theme,
            fontScale = fontScale,
            onThemeChange = { theme = it },
            onFontScaleChange = { fontScale = it },
            onDismiss = { showSettings = false },
        )
    }

    pendingBlock?.let { pending ->
        val docChapter = doc.chapters.getOrNull(pending.chapterIndex)
        val block = docChapter?.blocks?.getOrNull(pending.blockIndex)
        if (docChapter != null && block != null) {
            val existing = highlights.firstOrNull {
                it.chapter == pending.chapterIndex && it.block == pending.blockIndex
            }
            val deleteAction: (() -> Unit)? = existing?.let { highlight ->
                {
                    pendingBlock = null
                    scope.launch {
                        runCatching { Api.deleteHighlight(highlight.id) }
                            .onSuccess { highlights = highlights.filterNot { it.id == highlight.id } }
                            .onFailure { error ->
                                Toast.makeText(
                                    context,
                                    error.message ?: "could not delete the highlight",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                    }
                }
            }
            HighlightColorDialog(
                preview = pending.text,
                currentColor = existing?.color,
                onPick = { colorName ->
                    pendingBlock = null
                    if (existing != null) {
                        if (existing.color != colorName) {
                            scope.launch {
                                runCatching { Api.updateHighlightColor(existing.id, colorName) }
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
                    } else {
                        val docPath = block.domPath.ifBlank { "/4" }
                        val spine = "/6/${2 * (docChapter.spineIndex + 1)}"
                        val cfi = "epubcfi($spine!$docPath/1:0,$spine!$docPath/1:${block.text.length.coerceAtLeast(1)})"
                        val anchor = JSONObject()
                            .put("cfi", cfi)
                            .put("chapter", pending.chapterIndex)
                            .put("block", pending.blockIndex)
                        scope.launch {
                            runCatching {
                                Api.createHighlight(book.id, anchor, block.text.take(2000), colorName)
                            }
                                .onSuccess { created -> highlights = highlights + created }
                                .onFailure { error ->
                                    Toast.makeText(
                                        context,
                                        error.message ?: "could not save the highlight",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                        }
                    }
                },
                onDismiss = { pendingBlock = null },
                onDelete = deleteAction,
            )
        }
    }
}

private data class PendingEpubBlock(
    val chapterIndex: Int,
    val blockIndex: Int,
    val text: String,
)

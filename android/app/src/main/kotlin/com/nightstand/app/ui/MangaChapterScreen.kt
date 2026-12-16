package com.nightstand.app.ui

import androidx.compose.foundation.background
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
import androidx.compose.material3.CircularProgressIndicator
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
                    CircularProgressIndicator(color = accent)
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
    val scope = rememberCoroutineScope()
    val firstVisible = listState.firstVisibleItemIndex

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

    Column(Modifier.fillMaxSize().background(theme.background)) {
        if (showChrome) {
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

        Box(Modifier.weight(1f)) {
            ToggleChromeOnTap({ showChrome = !showChrome }, Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().background(Color(0xFF0B0A08)),
                ) {
                    itemsIndexed(urls) { _, url ->
                        MangaPageImage(url)
                    }
                }
            }
        }

        if (showChrome) {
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
    }
}

@Composable
private fun MangaPageImage(url: String) {
    var aspect by remember(url) { mutableFloatStateOf(0f) }
    val base = Modifier.fillMaxWidth()
    val sized = if (aspect > 0f) base.aspectRatio(aspect) else base.height(520.dp)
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
        modifier = sized,
    )
}

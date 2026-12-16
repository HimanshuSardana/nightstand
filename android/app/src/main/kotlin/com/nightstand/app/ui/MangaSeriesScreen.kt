package com.nightstand.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nightstand.app.data.Api
import com.nightstand.app.data.MangaChapter
import com.nightstand.app.data.MangaSeries
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MangaSeriesScreen(
    seriesId: String,
    onBack: () -> Unit,
    onOpenChapter: (chapterId: String, seriesId: String) -> Unit,
) {
    var series by remember { mutableStateOf<MangaSeries?>(null) }
    var chapters by remember { mutableStateOf<List<MangaChapter>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var failure by remember { mutableStateOf<String?>(null) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var continueBusy by remember { mutableStateOf(false) }
    var likeBusy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(seriesId, refreshKey) {
        loading = true
        try {
            val refresh = refreshKey > 0
            series = Api.getSeries(seriesId, refresh)
            chapters = Api.listChapters(seriesId, refresh)
            failure = null
        } catch (e: Exception) {
            failure = e.message ?: "could not read this series"
        }
        loading = false
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        series?.title ?: "Manga",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { refreshKey++ }) {
                        Icon(Icons.Filled.Refresh, "Refresh")
                    }
                },
            )
        },
    ) { padding ->
        val current = series
        when {
            current == null && loading -> Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }

            current == null && failure != null -> Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "This series could not be read",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    failure ?: "",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(16.dp))
                OutlinedButton(onClick = { refreshKey++ }) { Text("Try again") }
            }

            current != null -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(bottom = 32.dp),
            ) {
                item {
                    Column(Modifier.padding(16.dp)) {
                        Row {
                            val cover = Api.absolute(current.coverUrl)
                            Box(
                                Modifier
                                    .width(112.dp)
                                    .height(168.dp),
                            ) {
                                MangaCover(
                                    current.coverUrl,
                                    current.title,
                                    Modifier.fillMaxSize(),
                                )
                                if (cover == null) Unit
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    current.title,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                current.author?.let {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        it,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                val meta = listOfNotNull(current.status, current.type).joinToString(" · ")
                                if (meta.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        meta,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (current.genres.isNotEmpty()) {
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        current.genres.joinToString(", "),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = {
                                            if (!continueBusy) {
                                                continueBusy = true
                                                scope.launch {
                                                    try {
                                                        val chapter = Api.continueSeries(seriesId)
                                                        onOpenChapter(chapter.id, seriesId)
                                                    } catch (e: Exception) {
                                                        failure = e.message ?: "could not continue"
                                                    } finally {
                                                        continueBusy = false
                                                    }
                                                }
                                            }
                                        },
                                        enabled = !continueBusy,
                                    ) {
                                        Text(if (continueBusy) "Opening…" else "Continue")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            if (!likeBusy) {
                                                likeBusy = true
                                                scope.launch {
                                                    try {
                                                        series = Api.setFollowing(seriesId, !current.following)
                                                    } catch (e: Exception) {
                                                        failure = e.message
                                                    } finally {
                                                        likeBusy = false
                                                    }
                                                }
                                            }
                                        },
                                        enabled = !likeBusy,
                                    ) {
                                        Text(if (current.following) "Following" else "Follow")
                                    }
                                }
                            }
                        }
                        current.description?.takeIf { it.isNotBlank() }?.let { description ->
                            Spacer(Modifier.height(14.dp))
                            Text(
                                description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 8,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (failure != null) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                failure ?: "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
                item {
                    Text(
                        "Chapters (${chapters.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
                if (chapters.isEmpty() && loading) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                }
                items(chapters, key = { it.id }) { chapter ->
                    ChapterRow(
                        chapter = chapter,
                        onClick = { onOpenChapter(chapter.id, seriesId) },
                        onToggleRead = {
                            scope.launch {
                                runCatching { Api.setChapterRead(chapter.id, !chapter.read) }
                                    .onSuccess { updated ->
                                        chapters = chapters.map { if (it.id == updated.id) updated else it }
                                    }
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ChapterRow(
    chapter: MangaChapter,
    onClick: () -> Unit,
    onToggleRead: () -> Unit,
) {
    val number = if (chapter.number % 1.0 == 0.0) chapter.number.toInt().toString() else chapter.number.toString()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 16.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                "$number · ${chapter.title}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (chapter.read) FontWeight.Normal else FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = if (chapter.read) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            val detail = when {
                chapter.read -> "Read"
                chapter.lastPageRead > 0 -> "Page ${chapter.lastPageRead + 1}"
                else -> chapter.scanlator
            }
            if (!detail.isNullOrBlank()) {
                Text(
                    detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        TextButton(onClick = onToggleRead) {
            Text(if (chapter.read) "Read" else "Unread")
        }
    }
}

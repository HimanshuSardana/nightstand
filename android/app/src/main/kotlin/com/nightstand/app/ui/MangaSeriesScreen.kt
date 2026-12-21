@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.nightstand.app.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.Button
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nightstand.app.data.Api
import com.nightstand.app.data.MangaChapter
import com.nightstand.app.data.MangaSeries
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    var selectedChapter by remember { mutableStateOf<MangaChapter?>(null) }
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

    fun applyRead(ids: Set<String>, read: Boolean) {
        if (ids.isEmpty()) return
        chapters = chapters.map { if (it.id in ids) it.copy(read = read) else it }
        scope.launch {
            var failed = false
            for (id in ids) {
                try {
                    Api.setChapterRead(id, read)
                } catch (e: Exception) {
                    failed = true
                }
            }
            if (failed) {
                runCatching { Api.listChapters(seriesId) }.onSuccess { chapters = it }
            }
        }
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
            ) { LoadingIndicator(Modifier.size(44.dp)) }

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

            current != null -> PullToRefreshBox(
                isRefreshing = loading,
                onRefresh = { refreshKey++ },
                modifier = Modifier.fillMaxSize().padding(padding),
            ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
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
                                                        val updated = Api.setFollowing(seriesId, !current.following)
                                                        updateMangaFollowing(updated)
                                                        series = updated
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
                            ExpandableDescription(description)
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
                            LoadingIndicator(Modifier.size(44.dp))
                        }
                    }
                }
                items(chapters, key = { it.id }) { chapter ->
                    ChapterRow(
                        chapter = chapter,
                        onClick = { onOpenChapter(chapter.id, seriesId) },
                        onLongClick = { selectedChapter = chapter },
                    )
                }
            }
            }
        }
    }

    selectedChapter?.let { chapter ->
        val index = chapters.indexOfFirst { it.id == chapter.id }
        val aboveUnread = if (index > 0) chapters.take(index).filter { !it.read } else emptyList()
        val belowUnread = if (index >= 0 && index < chapters.lastIndex) {
            chapters.drop(index + 1).filter { !it.read }
        } else {
            emptyList()
        }
        val number = if (chapter.number % 1.0 == 0.0) {
            chapter.number.toInt().toString()
        } else {
            chapter.number.toString()
        }
        ModalBottomSheet(
            onDismissRequest = { selectedChapter = null },
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    "Chapter $number · ${chapter.title}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                )
                ChapterActionRow(
                    icon = { Icon(Icons.Filled.Check, contentDescription = null) },
                    label = if (chapter.read) "Mark as unread" else "Mark as read",
                    onClick = {
                        selectedChapter = null
                        applyRead(setOf(chapter.id), !chapter.read)
                    },
                )
                ChapterActionRow(
                    icon = { Icon(Icons.Filled.UnfoldLess, contentDescription = null) },
                    label = "Mark all above as read",
                    enabled = aboveUnread.isNotEmpty(),
                    onClick = {
                        selectedChapter = null
                        applyRead(aboveUnread.map { it.id }.toSet(), true)
                    },
                )
                ChapterActionRow(
                    icon = { Icon(Icons.Filled.UnfoldMore, contentDescription = null) },
                    label = "Mark all below as read",
                    enabled = belowUnread.isNotEmpty(),
                    onClick = {
                        selectedChapter = null
                        applyRead(belowUnread.map { it.id }.toSet(), true)
                    },
                )
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun ExpandableDescription(description: String) {
    val style = MaterialTheme.typography.bodyMedium
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    val primary = MaterialTheme.colorScheme.primary
    var expanded by remember(description) { mutableStateOf(false) }
    val reducedMotion = rememberReducedMotion()
    val measurer = rememberTextMeasurer()
    val toggleListener = object : LinkInteractionListener {
        override fun onClick(link: LinkAnnotation) {
            expanded = !expanded
        }
    }
    fun toggleText(label: String) = buildAnnotatedString {
        pushLink(
            LinkAnnotation.Clickable(
                tag = "description-toggle",
                styles = TextLinkStyles(
                    style = SpanStyle(color = primary, fontWeight = FontWeight.SemiBold),
                ),
                linkInteractionListener = toggleListener,
            ),
        )
        append(label)
        pop()
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val maxWidthPx = with(androidx.compose.ui.platform.LocalDensity.current) { maxWidth.roundToPx() }
        val constraints = Constraints(maxWidth = maxWidthPx)
        val collapsed = remember(description, maxWidthPx) {
            val layout = measurer.measure(
                text = androidx.compose.ui.text.AnnotatedString(description),
                style = style,
                constraints = constraints,
                maxLines = CollapsedDescriptionLines,
                overflow = TextOverflow.Ellipsis,
            )
            if (layout.lineCount <= CollapsedDescriptionLines ||
                layout.getLineEnd(CollapsedDescriptionLines - 1, visibleEnd = true) >= description.length
            ) {
                null
            } else {
                var end = layout.getLineEnd(CollapsedDescriptionLines - 1, visibleEnd = true)
                var candidate = buildAnnotatedString {
                    append(description.substring(0, end).trimEnd())
                    append("\u2026 ")
                    append(toggleText("Read more"))
                }
                var measured = measurer.measure(candidate, style, constraints = constraints, maxLines = CollapsedDescriptionLines, overflow = TextOverflow.Clip)
                while (measured.lineCount > CollapsedDescriptionLines && end > 0) {
                    val prevSpace = description.lastIndexOf(' ', end - 1)
                    end = if (prevSpace > 0) prevSpace else (end - 10).coerceAtLeast(0)
                    candidate = buildAnnotatedString {
                        append(description.substring(0, end).trimEnd())
                        append("\u2026 ")
                        append(toggleText("Read more"))
                    }
                    measured = measurer.measure(candidate, style, constraints = constraints, maxLines = CollapsedDescriptionLines, overflow = TextOverflow.Clip)
                }
                candidate
            }
        }
        val text = when {
            expanded -> buildAnnotatedString {
                append(description.trimEnd())
                append(" ")
                append(toggleText("Read less"))
            }
            collapsed != null -> collapsed
            else -> null
        }
        val animationSpec = if (reducedMotion) {
            androidx.compose.animation.core.snap<IntSize>()
        } else {
            spring<IntSize>(dampingRatio = 0.85f, stiffness = 300f)
        }
        if (text != null) {
            Text(
                text = text,
                style = style,
                color = color,
                maxLines = if (expanded) Int.MAX_VALUE else CollapsedDescriptionLines,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.animateContentSize(animationSpec),
            )
        } else {
            Text(description, style = style, color = color)
        }
    }
}

private const val CollapsedDescriptionLines = 8

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChapterRow(
    chapter: MangaChapter,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val number = if (chapter.number % 1.0 == 0.0) chapter.number.toInt().toString() else chapter.number.toString()
    val haptics = LocalHapticFeedback.current
    val titleColor = if (chapter.read) {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClick()
                },
            )
            .padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 16.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                chapter.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Normal,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = titleColor,
            )
            val dateText = formatChapterDate(chapter.dateUpload)
            val pageText = if (chapter.lastPageRead > 0 && !chapter.read) {
                "Page ${chapter.lastPageRead + 1}"
            } else {
                null
            }
            val detail = listOfNotNull("#$number", dateText, pageText).joinToString(" · ")
                .ifBlank { chapter.scanlator.orEmpty() }
            if (!detail.isNullOrBlank()) {
                Text(
                    detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = titleColor.copy(alpha = 0.75f),
                )
            }
        }
    }
}

@Composable
private fun ChapterActionRow(
    icon: @Composable () -> Unit,
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val tint = if (enabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 14.dp),
    ) {
        androidx.compose.runtime.CompositionLocalProvider(
            value = androidx.compose.material3.LocalContentColor provides tint,
        ) {
            icon()
        }
        Spacer(Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = tint)
    }
}


private fun formatChapterDate(epochMillis: Long): String? {
    if (epochMillis <= 0) return null
    val millis = if (epochMillis < 100_000_000_000L) epochMillis * 1000 else epochMillis
    return SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(millis))
}

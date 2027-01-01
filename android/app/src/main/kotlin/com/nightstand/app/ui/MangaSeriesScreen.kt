@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.nightstand.app.ui

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.semantics.Role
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
import com.nightstand.app.data.MangaDownloadItem
import com.nightstand.app.data.MangaDownloadStore
import com.nightstand.app.data.MangaStarStore
import com.nightstand.app.data.OfflineState
import com.nightstand.app.data.MangaSeries
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val mangaWriteScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun MangaSeriesScreen(
    seriesId: String,
    onBack: () -> Unit,
    onOpenChapter: (chapterId: String, seriesId: String) -> Unit,
) {
    val context = LocalContext.current
    var series by remember { mutableStateOf<MangaSeries?>(null) }
    var chapters by remember { mutableStateOf<List<MangaChapter>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var failure by remember { mutableStateOf<String?>(null) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var continueBusy by remember { mutableStateOf(false) }
    var likeBusy by remember { mutableStateOf(false) }
    var selectedChapter by remember { mutableStateOf<MangaChapter?>(null) }
    var selectedIds by remember(seriesId) { mutableStateOf(setOf<String>()) }
    var revealedChapterId by remember(seriesId) { mutableStateOf<String?>(null) }
    var starRevealedChapterId by remember(seriesId) { mutableStateOf<String?>(null) }
    val selectionMode = selectedIds.isNotEmpty()
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val titleThresholdPx = with(LocalDensity.current) { 72.dp.roundToPx() }
    val showTopBarTitle by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > titleThresholdPx
        }
    }
    val topBarTitleAlpha by animateFloatAsState(
        targetValue = if (showTopBarTitle) 1f else 0f,
        animationSpec = tween(180, easing = NightstandMotion.EaseOut),
        label = "seriesTopBarTitle",
    )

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
        val updatedChapters = chapters.map { if (it.id in ids) it.copy(read = read) else it }
        chapters = updatedChapters
        val updatedSeries = series?.copy(readChapters = updatedChapters.count { it.read })
        if (updatedSeries != null) {
            series = updatedSeries
            updateMangaFollowing(updatedSeries)
        }
        mangaWriteScope.launch {
            try {
                val saved = Api.setChaptersRead(seriesId, ids.toList(), read)
                series = saved
                updateMangaFollowing(saved)
            } catch (e: Exception) {
                runCatching { Api.listChapters(seriesId) }.onSuccess { chapters = it }
                runCatching { Api.getSeries(seriesId) }.onSuccess {
                    series = it
                    updateMangaFollowing(it)
                }
            }
        }
    }

    fun enqueueChapters(targets: List<MangaChapter>) {
        val pending = targets.filterNot {
            MangaDownloadStore.isDownloaded(it.id) || MangaDownloadStore.isQueuedOrDownloading(it.id)
        }
        if (pending.isEmpty()) return
        val currentSeries = series
        val seriesTitle = currentSeries?.title ?: "Manga"
        val items = pending.map { ch ->
            MangaDownloadItem(
                chapterId = ch.id,
                seriesId = seriesId,
                seriesTitle = seriesTitle,
                chapterTitle = ch.title,
                chapterNumber = ch.number,
                seriesCoverUrl = currentSeries?.coverUrl,
                seriesAuthor = currentSeries?.author,
            )
        }
        MangaDownloadStore.enqueue(context, items)
        val count = items.size
        Toast.makeText(context, "Queued $count chapter${if (count == 1) "" else "s"}", Toast.LENGTH_SHORT).show()
    }

    fun downloadSelected() {
        if (selectedIds.isEmpty()) return
        enqueueChapters(chapters.filter { it.id in selectedIds })
        selectedIds = emptySet()
        revealedChapterId = null
        starRevealedChapterId = null
    }

    fun toggleSelection(id: String) {
        val next = if (id in selectedIds) selectedIds - id else selectedIds + id
        selectedIds = next
        if (next.isEmpty()) revealedChapterId = null
    }

    BackHandler(selectionMode) {
        selectedIds = emptySet()
        revealedChapterId = null
        starRevealedChapterId = null
    }
    BackHandler(!selectionMode && revealedChapterId != null) { revealedChapterId = null }
    BackHandler(!selectionMode && starRevealedChapterId != null) { starRevealedChapterId = null }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    AnimatedContent(targetState = selectionMode, label = "seriesTitleMode") { selecting ->
                        if (selecting) {
                            Text(
                                "${selectedIds.size} selected",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        } else if (showTopBarTitle) {
                            Text(
                                series?.title ?: "",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = {
                        if (selectionMode) {
                            selectedIds = emptySet()
                            revealedChapterId = null
                            starRevealedChapterId = null
                        } else {
                            onBack()
                        }
                    }) {
                        AnimatedContent(targetState = selectionMode, label = "seriesNavIcon") { selecting ->
                            Icon(
                                if (selecting) Icons.Filled.Close else Icons.AutoMirrored.Filled.ArrowBack,
                                if (selecting) "Clear selection" else "Back",
                            )
                        }
                    }
                },
                actions = {
                    AnimatedVisibility(
                        visible = selectionMode,
                        enter = expandHorizontally() + fadeIn(),
                        exit = shrinkHorizontally() + fadeOut(),
                    ) {
                        IconButton(onClick = { downloadSelected() }) {
                            Icon(Icons.Filled.Download, "Download selected")
                        }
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
                state = listState,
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
                                androidx.compose.foundation.layout.FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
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
                val offline = OfflineState.isOffline
                val visibleChapters = if (offline) chapters.filter { MangaDownloadStore.isDownloaded(it.id) } else chapters
                item {
                    Text(
                        if (offline) "Downloaded chapters (${visibleChapters.size})" else "Chapters (${chapters.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
                if (visibleChapters.isEmpty() && loading) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                            LoadingIndicator(Modifier.size(44.dp))
                        }
                    }
                }
                if (visibleChapters.isEmpty() && !loading) {
                    item {
                        Text(
                            if (offline) "No downloaded chapters." else "No chapters found.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                }
                items(visibleChapters, key = { it.id }) { chapter ->
                    val selected = chapter.id in selectedIds
                    val downloaded = MangaDownloadStore.isDownloaded(chapter.id)
                    val dlProgress = MangaDownloadStore.progressFor(chapter.id)
                    ChapterRow(
                        chapter = chapter,
                        selected = selected,
                        selectionMode = selectionMode,
                        revealed = revealedChapterId == chapter.id,
                        downloaded = downloaded,
                        downloadProgress = dlProgress,
                        onClick = {
                            if (selectionMode) {
                                toggleSelection(chapter.id)
                            } else {
                                onOpenChapter(chapter.id, seriesId)
                            }
                        },
                        onLongClick = { selectedChapter = chapter },
                        starred = MangaStarStore.isStarred(chapter.id),
                        starRevealed = starRevealedChapterId == chapter.id,
                        onReveal = {
                            revealedChapterId = chapter.id
                            starRevealedChapterId = null
                        },
                        onHide = { if (revealedChapterId == chapter.id) revealedChapterId = null },
                        onStarReveal = {
                            starRevealedChapterId = chapter.id
                            revealedChapterId = null
                        },
                        onStarHide = { if (starRevealedChapterId == chapter.id) starRevealedChapterId = null },
                        onToggleStar = {
                            MangaStarStore.toggle(chapter, series)
                            starRevealedChapterId = null
                        },
                        onToggleSelected = { toggleSelection(chapter.id) },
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
                val starred = MangaStarStore.isStarred(chapter.id)
                ChapterActionRow(
                    icon = {
                        Icon(
                            if (starred) Icons.Filled.Star else Icons.Outlined.StarBorder,
                            contentDescription = null,
                        )
                    },
                    label = if (starred) "Unstar chapter" else "Star chapter",
                    onClick = {
                        selectedChapter = null
                        MangaStarStore.toggle(chapter, series)
                    },
                )
                ChapterActionRow(
                    icon = { Icon(Icons.Filled.Check, contentDescription = null) },
                    label = "Select chapter",
                    onClick = {
                        selectedChapter = null
                        selectedIds = selectedIds + chapter.id
                    },
                )
                val downloaded = MangaDownloadStore.isDownloaded(chapter.id)
                val queued = MangaDownloadStore.isQueuedOrDownloading(chapter.id)
                if (!downloaded && !queued) {
                    ChapterActionRow(
                        icon = { Icon(Icons.Filled.Download, contentDescription = null) },
                        label = "Download chapter",
                        onClick = {
                            selectedChapter = null
                            enqueueChapters(listOf(chapter))
                        },
                    )
                }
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
    val collapsed = remember(description) {
        val words = description.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.size <= CollapsedDescriptionWords) {
            null
        } else {
            words.take(CollapsedDescriptionWords).joinToString(" ")
        }
    }
    val text = when {
        collapsed == null -> buildAnnotatedString { append(description.trimEnd()) }
        expanded -> buildAnnotatedString {
            append(description.trimEnd())
            append(" ")
            append(toggleText("Read less"))
        }
        else -> buildAnnotatedString {
            append(collapsed)
            append(" ")
            append(toggleText("Read more"))
        }
    }
    val animationSpec = if (reducedMotion) {
        androidx.compose.animation.core.snap<IntSize>()
    } else {
        spring<IntSize>(dampingRatio = 0.85f, stiffness = 300f)
    }
    Text(
        text = text,
        style = style,
        color = color,
        modifier = Modifier.animateContentSize(animationSpec),
    )
}

private const val CollapsedDescriptionWords = 50

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChapterRow(
    chapter: MangaChapter,
    selected: Boolean,
    selectionMode: Boolean,
    revealed: Boolean,
    starred: Boolean,
    starRevealed: Boolean,
    downloaded: Boolean,
    downloadProgress: Float?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onReveal: () -> Unit,
    onHide: () -> Unit,
    onStarReveal: () -> Unit,
    onStarHide: () -> Unit,
    onToggleStar: () -> Unit,
    onToggleSelected: () -> Unit,
) {
    val number = if (chapter.number % 1.0 == 0.0) chapter.number.toInt().toString() else chapter.number.toString()
    val haptics = LocalHapticFeedback.current
    val titleColor = if (chapter.read) {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val actionSlot = 48.dp
    val maxRevealPx = with(LocalDensity.current) { actionSlot.toPx() }
    var revealFraction by remember(chapter.id) { mutableFloatStateOf(0f) }
    var dragging by remember(chapter.id) { mutableStateOf(false) }
    val reducedMotion = rememberReducedMotion()
    val currentSelectionMode by rememberUpdatedState(selectionMode)
    val currentRevealed by rememberUpdatedState(revealed)
    val currentStarRevealed by rememberUpdatedState(starRevealed)
    val currentOnReveal by rememberUpdatedState(onReveal)
    val currentOnHide by rememberUpdatedState(onHide)
    val currentOnStarReveal by rememberUpdatedState(onStarReveal)
    val currentOnStarHide by rememberUpdatedState(onStarHide)

    LaunchedEffect(selectionMode, revealed, starRevealed, dragging) {
        if (!dragging) {
            val target = when {
                selectionMode || revealed -> 1f
                starRevealed -> -1f
                else -> 0f
            }
            if (revealFraction != target) {
                if (reducedMotion) {
                    revealFraction = target
                } else {
                    animate(revealFraction, target, animationSpec = tween(160)) { value, _ ->
                        revealFraction = value
                    }
                }
            }
        }
    }

    val dragState = rememberDraggableState { delta ->
        if (!currentSelectionMode) {
            val next = (revealFraction + delta / maxRevealPx).coerceIn(-1f, 1f)
            if (next > 0f && !currentRevealed) {
                currentOnStarHide()
                currentOnReveal()
            } else if (next < 0f && !currentStarRevealed) {
                currentOnHide()
                currentOnStarReveal()
            }
            revealFraction = next
        }
    }

    val checkboxReveal = revealFraction.coerceIn(0f, 1f)
    val starReveal = (-revealFraction).coerceIn(0f, 1f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clipToBounds(),
    ) {
        if (!selectionMode && (starRevealed || starReveal > 0.001f)) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(actionSlot * starReveal)
                    .height(actionSlot)
                    .clipToBounds(),
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .width(actionSlot)
                        .height(actionSlot),
                    contentAlignment = Alignment.Center,
                ) {
                    IconButton(onClick = onToggleStar) {
                        Icon(
                            if (starred) Icons.Filled.Star else Icons.Outlined.StarBorder,
                            contentDescription = if (starred) "Unstar chapter" else "Star chapter",
                            tint = if (starred) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .graphicsLayer { translationX = -maxRevealPx * starReveal }
                .draggable(
                    state = dragState,
                    orientation = Orientation.Horizontal,
                    enabled = !selectionMode,
                    onDragStarted = {
                        if (!currentSelectionMode) dragging = true
                    },
                    onDragStopped = {
                        dragging = false
                        if (!currentSelectionMode) {
                            if (revealFraction >= 0.35f) {
                                currentOnStarHide()
                                currentOnReveal()
                            } else if (revealFraction <= -0.35f) {
                                currentOnHide()
                                currentOnStarReveal()
                            } else {
                                currentOnHide()
                                currentOnStarHide()
                            }
                        }
                    },
                )
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLongClick()
                    },
                )
                .padding(
                    start = 8.dp + actionSlot * checkboxReveal,
                    top = 4.dp,
                    bottom = 4.dp,
                    end = 16.dp + actionSlot * starReveal,
                ),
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
                val detail = listOfNotNull(
                    "#$number",
                    dateText,
                    pageText,
                    if (chapter.read) "Read" else null,
                ).joinToString(" · ")
                    .ifBlank { chapter.scanlator.orEmpty() }
                if (!detail.isNullOrBlank()) {
                    Text(
                        detail,
                        style = MaterialTheme.typography.labelSmall,
                        color = titleColor.copy(alpha = 0.75f),
                    )
                }
            }
            if (starred) {
                Icon(
                    Icons.Filled.Star,
                    contentDescription = "Starred",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 8.dp).size(18.dp),
                )
            }
            when {
                downloadProgress != null -> {
                    FilledDownloadIndicator(
                        progress = downloadProgress,
                        modifier = Modifier.padding(start = 8.dp).size(22.dp),
                    )
                }
                downloaded -> {
                    Icon(
                        Icons.Filled.DownloadDone,
                        contentDescription = "Downloaded",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 8.dp).size(20.dp),
                    )
                }
            }
        }
        if (selectionMode || revealed || checkboxReveal > 0.001f) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(actionSlot * checkboxReveal)
                    .height(actionSlot)
                    .clipToBounds(),
            ) {
                Box(
                    modifier = Modifier
                        .width(actionSlot)
                        .height(actionSlot),
                    contentAlignment = Alignment.Center,
                ) {
                    Checkbox(
                        checked = selected,
                        onCheckedChange = { onToggleSelected() },
                    )
                }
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
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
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


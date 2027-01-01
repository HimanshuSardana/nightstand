@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.nightstand.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items as lazyItems
import androidx.compose.foundation.lazy.grid.GridCells
import com.nightstand.app.data.LibraryLayout
import com.nightstand.app.data.ServerConfig
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.TextButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nightstand.app.data.Api
import com.nightstand.app.data.BrowseItem
import com.nightstand.app.data.MangaSeries
import com.nightstand.app.data.MangaDownloadStore
import com.nightstand.app.data.OfflineState
import kotlinx.coroutines.launch

private enum class MangaTab(val label: String) {
    Following("Following"),
    Popular("Popular"),
    Latest("Latest"),
}

private data class MangaBrowseCache(
    val items: List<BrowseItem>,
    val hasNext: Boolean,
    val page: Int,
)

private object MangaCache {
    var followed: List<MangaSeries>? = null
    var followedReloadKey: Int = -1
    val browse = mutableMapOf<MangaTab, MangaBrowseCache>()

    fun upsertFollowed(series: MangaSeries) {
        val current = followed.orEmpty().filterNot { it.id == series.id }
        followed = if (series.following) {
            (current + series).sortedByDescending { it.lastReadAt.orEmpty() }
        } else {
            current
        }
    }
}

internal fun updateMangaFollowing(series: MangaSeries) {
    MangaCache.upsertFollowed(series)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MangaScreen(
    onOpenSeries: (String) -> Unit,
    pagerState: androidx.compose.foundation.pager.PagerState,
    libraryQuery: String,
    remoteOpen: Boolean,
    remoteQuery: String,
    remoteTick: Int,
    reloadKey: Int = 0,
) {
    val tab = MangaTab.entries[pagerState.currentPage]
    val cachedBrowse = MangaCache.browse[tab]
    var followed by remember { mutableStateOf(MangaCache.followed) }
    var browse by remember { mutableStateOf(cachedBrowse?.items ?: emptyList()) }
    var hasNext by remember { mutableStateOf(cachedBrowse?.hasNext ?: false) }
    var page by remember { mutableIntStateOf(cachedBrowse?.page ?: 1) }
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var busyId by remember { mutableStateOf<String?>(null) }
    var actionSeries by remember { mutableStateOf<MangaSeries?>(null) }
    var pendingRemove by remember { mutableStateOf<MangaSeries?>(null) }
    val scope = rememberCoroutineScope()
    val reducedMotion = rememberReducedMotion()
    val offline = OfflineState.isOffline

    suspend fun loadFollowed() {
        loading = true
        try {
            val data = Api.listSeries(true).sortedByDescending { it.lastReadAt.orEmpty() }
            MangaCache.followed = data
            MangaCache.followedReloadKey = reloadKey
            followed = data
            failure = null
        } catch (e: Exception) {
            failure = e.message ?: "could not read the manga list"
        }
        loading = false
    }

    suspend fun loadBrowse(target: MangaTab, reset: Boolean, force: Boolean = false) {
        if (reset && !force) {
            val cached = MangaCache.browse[target]
            if (cached != null) {
                browse = cached.items
                hasNext = cached.hasNext
                page = cached.page
                failure = null
                return
            }
        }
        val nextPage = if (reset) 1 else page + 1
        val result = when (target) {
            MangaTab.Popular -> Api.mangaPopular(nextPage)
            MangaTab.Latest -> Api.mangaLatest(nextPage)
            MangaTab.Following -> return
        }
        val items = if (reset) result.items else browse + result.items
        browse = items
        hasNext = result.hasNext
        page = nextPage
        failure = null
        MangaCache.browse[target] = MangaBrowseCache(items, result.hasNext, nextPage)
    }

    fun refresh(target: MangaTab) {
        scope.launch {
            loading = true
            failure = null
            when (target) {
                MangaTab.Following -> loadFollowed()
                else -> runCatching { loadBrowse(target, reset = true, force = true) }
                    .onFailure { failure = it.message ?: "could not load manga" }
            }
            loading = false
        }
    }

    var remoteResults by remember { mutableStateOf<List<BrowseItem>>(emptyList()) }
    var remoteLoading by remember { mutableStateOf(false) }
    var remoteRetry by remember { mutableIntStateOf(0) }
    LaunchedEffect(remoteOpen) {
        if (!remoteOpen) {
            remoteResults = emptyList()
            remoteLoading = false
            remoteRetry = 0
        }
    }
    LaunchedEffect(remoteTick, remoteRetry, remoteOpen) {
        if (remoteOpen && remoteTick > 0 && remoteQuery.isNotBlank()) {
            remoteLoading = true
            failure = null
            runCatching { Api.mangaSearch(remoteQuery.trim()) }
                .onSuccess { remoteResults = it.items }
                .onFailure { failure = it.message ?: "the search failed" }
            remoteLoading = false
        }
    }

    LaunchedEffect(tab, reloadKey, offline) {
        if (offline) return@LaunchedEffect
        failure = null
        when (tab) {
            MangaTab.Following -> {
                val cached = MangaCache.followed
                if (cached == null || MangaCache.followedReloadKey != reloadKey) {
                    loadFollowed()
                } else {
                    followed = cached
                }
            }
            else -> {
                val cached = MangaCache.browse[tab]
                if (cached != null) {
                    browse = cached.items
                    hasNext = cached.hasNext
                    page = cached.page
                } else {
                    loading = true
                    runCatching { loadBrowse(tab, reset = true, force = true) }
                        .onFailure { failure = it.message ?: "could not load manga" }
                    loading = false
                }
            }
        }
    }

    fun openBrowse(item: BrowseItem) {
        if (busyId != null) return
        busyId = item.id
        scope.launch {
            try {
                val series = Api.openSeries(item.id)
                onOpenSeries(series.id)
            } catch (e: Exception) {
                failure = e.message ?: "could not open this series"
            } finally {
                busyId = null
            }
        }
    }

    fun followRemote(item: BrowseItem) {
        if (busyId != null) return
        busyId = item.id
        scope.launch {
            try {
                val series = Api.followSeries(item.id)
                updateMangaFollowing(series)
                onOpenSeries(series.id)
            } catch (e: Exception) {
                failure = e.message ?: "could not follow this series"
            } finally {
                busyId = null
            }
        }
    }

    if (offline) {
        Column(Modifier.fillMaxSize()) {
            val downloaded = MangaDownloadStore.offlineSeries()
            val filtered = downloaded.filter {
                libraryQuery.isBlank() || it.title.contains(libraryQuery, ignoreCase = true)
            }
            if (filtered.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text(
                        "No downloaded manga chapters.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else if (ServerConfig.mangaLayout == LibraryLayout.List) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxSize().responsiveListWidth(),
                ) {
                    lazyItems(filtered, key = { it.id }) { meta ->
                        MangaRow(
                            title = meta.title,
                            imageUrl = meta.coverUrl,
                            author = meta.author ?: "Unknown author",
                            onClick = { onOpenSeries(meta.id) },
                        )
                    }
                }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(responsiveGridColumns()),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(filtered, key = { it.id }) { meta ->
                        MangaCard(
                            title = meta.title,
                            imageUrl = meta.coverUrl,
                            author = meta.author ?: "Unknown author",
                            onClick = { onOpenSeries(meta.id) },
                        )
                    }
                }
            }
        }
        return
    }

    if (remoteOpen) {
        Column(Modifier.fillMaxSize()) {
            when {
                remoteLoading && remoteResults.isEmpty() -> MangaSkeleton(LibraryLayout.List)
                failure != null && remoteResults.isEmpty() -> Column(
                    modifier = Modifier.fillMaxSize().padding(32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        "The search failed",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(failure ?: "", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(16.dp))
                    OutlinedButton(onClick = { remoteRetry++ }) { Text("Try again") }
                }
                remoteResults.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        if (remoteQuery.isBlank() || remoteTick == 0) "Search for a manga to add it to your library" else "No results for that search.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxSize().responsiveListWidth(),
                    ) {
                        lazyItems(remoteResults, key = { it.id }) { item ->
                            MangaRow(
                                title = item.title,
                                imageUrl = item.thumbnailUrl,
                                busy = busyId == item.id,
                                onClick = { followRemote(item) },
                            )
                        }
                    }
                }
            }
        }
        return
    }

    val filteredBrowse = browse.filter { item ->
        libraryQuery.isBlank() || item.title.contains(libraryQuery, ignoreCase = true)
    }
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(
            selectedTabIndex = tab.ordinal,
            divider = { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant) },
        ) {
            MangaTab.entries.forEach { option ->
                Tab(
                    selected = tab == option,
                    onClick = { scope.launch { pagerState.animateScrollToPage(option.ordinal) } },
                    text = { Text(option.label, maxLines = 1) },
                    selectedContentColor = MaterialTheme.colorScheme.primary,
                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f),
        ) { pageIndex ->
            val tab = MangaTab.entries[pageIndex]
Column(Modifier.fillMaxSize()) {
                PullToRefreshBox(
                    isRefreshing = loading,
                    onRefresh = { refresh(tab) },
                    modifier = Modifier.fillMaxSize(),
                ) {
        val showSkeleton = loading && (if (tab == MangaTab.Following) followed == null else browse.isEmpty())
        AnimatedContent(
            targetState = showSkeleton,
            transitionSpec = {
                fadeIn(tween(200, easing = NightstandMotion.EaseOut)) togetherWith
                    fadeOut(tween(140, easing = NightstandMotion.EaseOut))
            },
            label = "mangaLoad",
        ) { skeleton ->
            if (skeleton) {
                MangaSkeleton(ServerConfig.mangaLayout)
            } else when {
                failure != null && ((tab == MangaTab.Following && followed == null) ||
                    (tab != MangaTab.Following && browse.isEmpty())) -> Column(
                    modifier = Modifier.fillMaxSize().padding(32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        "Could not reach the manga source",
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
                    OutlinedButton(onClick = { refresh(tab) }) { Text("Try again") }
                }

                tab == MangaTab.Following -> {
                    val list = followed.orEmpty().filter { series ->
                        libraryQuery.isBlank() ||
                            series.title.contains(libraryQuery, ignoreCase = true) ||
                            (series.author?.contains(libraryQuery, ignoreCase = true) == true)
                    }
                    if (list.isEmpty()) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(32.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                "Nothing followed yet",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Browse Popular or Latest and tap a series to follow it.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(16.dp))
                            OutlinedButton(onClick = { scope.launch { pagerState.animateScrollToPage(MangaTab.Popular.ordinal) } }) { Text("Browse popular") }
                        }
                    } else if (ServerConfig.mangaLayout == LibraryLayout.List) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                        LazyColumn(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.responsiveListWidth(),
                        ) {
                            if (failure != null) {
                                item(key = "failure") {
                                    Text(
                                        failure ?: "",
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(vertical = 6.dp),
                                    )
                                }
                            }
                            lazyItems(list, key = { it.id }) { series ->
                                MangaRow(
                                    title = series.title,
                                    imageUrl = series.coverUrl,
                                    author = series.author ?: "Unknown author",
                                    progress = series.progressFraction,
                                    onClick = { onOpenSeries(series.id) },
                                    onLongClick = { actionSeries = series },
                                    modifier = nightstandAnimateItem(reducedMotion),
                                )
                            }
                        }
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(responsiveGridColumns()),
                            contentPadding = PaddingValues(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            if (failure != null) {
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    Text(
                                        failure ?: "",
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                            items(list, key = { it.id }) { series ->
                                MangaCard(
                                    title = series.title,
                                    imageUrl = series.coverUrl,
                                    author = series.author ?: "Unknown author",
                                    progress = series.progressFraction,
                                    onClick = { onOpenSeries(series.id) },
                                    onLongClick = { actionSeries = series },
                                    modifier = nightstandAnimateItem(reducedMotion),
                                )
                            }
                        }
                    }
                }

                else -> if (ServerConfig.mangaLayout == LibraryLayout.List) {
                  Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.responsiveListWidth(),
                    ) {
                        if (failure != null) {
                            item(key = "failure") {
                                Text(
                                    failure ?: "",
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(vertical = 6.dp),
                                )
                            }
                        }
                        if (filteredBrowse.isEmpty() && libraryQuery.isNotBlank()) {
                            item(key = "empty") {
                                Text(
                                    "No manga match that.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 24.dp),
                                )
                            }
                        }
                        lazyItems(filteredBrowse, key = { it.id }) { item ->
                            MangaRow(
                                title = item.title,
                                imageUrl = item.thumbnailUrl,
                                busy = busyId == item.id,
                                onClick = { openBrowse(item) },
                            )
                        }
                        if (hasNext) {
                            item {
                                Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                                    OutlinedButton(
                                        onClick = {
                                            if (!loadingMore) {
                                                loadingMore = true
                                                scope.launch {
                                                    runCatching { loadBrowse(tab, reset = false) }
                                                        .onFailure { failure = it.message ?: "could not load more" }
                                                    loadingMore = false
                                                }
                                            }
                                        },
                                        enabled = !loadingMore,
                                    ) {
                                        Text(if (loadingMore) "Loading…" else "Load more")
                                    }
                                }
                            }
                        }
                    }
                  }
                } else LazyVerticalGrid(
                    columns = GridCells.Fixed(responsiveGridColumns()),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (failure != null) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                failure ?: "",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    if (filteredBrowse.isEmpty() && libraryQuery.isNotBlank()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                "No manga match that.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 24.dp),
                            )
                        }
                    }
                    items(filteredBrowse, key = { it.id }) { item ->
                        MangaCard(
                            title = item.title,
                            imageUrl = item.thumbnailUrl,
                            busy = busyId == item.id,
                            onClick = { openBrowse(item) },
                        )
                    }
                    if (hasNext) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                OutlinedButton(
                                    onClick = {
                                        if (!loadingMore) {
                                            loadingMore = true
                                            scope.launch {
                                                runCatching { loadBrowse(tab, reset = false) }
                                                    .onFailure { failure = it.message ?: "could not load more" }
                                                loadingMore = false
                                            }
                                        }
                                    },
                                    enabled = !loadingMore,
                                ) {
                                    Text(if (loadingMore) "Loading…" else "Load more")
                                }
                            }
                        }
                    }
                }
            }
            }
            }
        }
                }
    }

    actionSeries?.let { series ->
        ModalBottomSheet(
            onDismissRequest = { actionSeries = null },
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    series.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            actionSeries = null
                            pendingRemove = series
                        }
                        .padding(horizontal = 8.dp, vertical = 14.dp),
                ) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.width(16.dp))
                    Text(
                        "Remove from library",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    pendingRemove?.let { series ->
        AlertDialog(
            onDismissRequest = { pendingRemove = null },
            title = { Text("Remove manga?") },
            text = {
                Text("Remove \"${series.title}\" and its reading progress?")
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingRemove = null
                    val next = followed?.filterNot { it.id == series.id }
                    followed = next
                    MangaCache.followed = next
                    scope.launch {
                        try {
                            Api.deleteSeries(series.id)
                            failure = null
                        } catch (e: Exception) {
                            failure = e.message ?: "the series could not be removed"
                            loadFollowed()
                        }
                    }
                }) {
                    Text("Remove", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemove = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
internal fun MangaCover(
    imageUrl: String?,
    title: String,
    modifier: Modifier = Modifier,
) {
    val cover = Api.absolute(imageUrl)
    Box(
        modifier = modifier
            .clip(ereaderAwareShape(RoundedCornerShape(10.dp)))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(6.dp),
        )
        if (cover != null) {
            AsyncImage(
                model = cover,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MangaCard(
    title: String,
    imageUrl: String?,
    onClick: () -> Unit,
    subtitle: String? = null,
    busy: Boolean = false,
    author: String? = null,
    progress: Float? = null,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    Column(
        modifier = modifier
            .clip(ereaderAwareShape(RoundedCornerShape(10.dp)))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick?.let { action ->
                    {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        action()
                    }
                },
            ),
    ) {
        Box {
            MangaCover(imageUrl, title, Modifier.fillMaxWidth().aspectRatio(2f / 3f))
            if (busy) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(2f / 3f)
                        .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center,
                ) {
                    LoadingIndicator(Modifier.height(28.dp).aspectRatio(1f))
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            title,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (!author.isNullOrBlank()) {
            Text(
                author,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        } else if (subtitle != null) {
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (progress != null) {
            Spacer(Modifier.height(6.dp))
            MangaProgressRow(progress)
        }
    }
}


@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MangaRow(
    title: String,
    imageUrl: String?,
    onClick: () -> Unit,
    subtitle: String? = null,
    busy: Boolean = false,
    author: String? = null,
    progress: Float? = null,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick?.let { action ->
                    {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        action()
                    }
                },
            )
            .padding(vertical = 8.dp),
    ) {
        Box {
            MangaCover(imageUrl, title, Modifier.width(52.dp).aspectRatio(2f / 3f))
            if (busy) {
                Box(
                    Modifier
                        .width(52.dp)
                        .aspectRatio(2f / 3f)
                        .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center,
                ) {
                    LoadingIndicator(Modifier.height(24.dp).aspectRatio(1f))
                }
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!author.isNullOrBlank()) {
                Text(
                    author,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (progress != null) {
                Spacer(Modifier.height(6.dp))
                MangaProgressRow(progress)
            }
        }
    }
}

@Composable
private fun MangaProgressRow(progress: Float) {
    val percent = (progress.coerceIn(0f, 1f) * 100).toInt()
    Row(verticalAlignment = Alignment.CenterVertically) {
        LinearProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            modifier = Modifier.weight(1f).height(3.dp),
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            if (percent > 0) "$percent%" else "—",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

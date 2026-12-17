package com.nightstand.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nightstand.app.data.Api
import com.nightstand.app.data.BrowseItem
import com.nightstand.app.data.MangaSeries
import kotlinx.coroutines.launch

private enum class MangaTab(val label: String) {
    Following("Following"),
    Popular("Popular"),
    Latest("Latest"),
    Search("Search"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MangaScreen(onOpenSeries: (String) -> Unit) {
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { MangaTab.entries.size })
    val tab = MangaTab.entries[pagerState.currentPage]
    var followed by remember { mutableStateOf<List<MangaSeries>?>(null) }
    var browse by remember { mutableStateOf<List<BrowseItem>>(emptyList()) }
    var hasNext by remember { mutableStateOf(false) }
    var page by remember { mutableIntStateOf(1) }
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var appliedQuery by rememberSaveable { mutableStateOf("") }
    var searchNonce by remember { mutableIntStateOf(0) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var busyId by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current

    suspend fun loadFollowed() {
        loading = true
        try {
            followed = Api.listSeries(true)
            failure = null
        } catch (e: Exception) {
            failure = e.message ?: "could not read the manga list"
        }
        loading = false
    }

    suspend fun loadBrowse(reset: Boolean) {
        val nextPage = if (reset) 1 else page + 1
        val result = when (tab) {
            MangaTab.Popular -> Api.mangaPopular(nextPage)
            MangaTab.Latest -> Api.mangaLatest(nextPage)
            MangaTab.Search -> Api.mangaSearch(appliedQuery, nextPage)
            MangaTab.Following -> return
        }
        browse = if (reset) result.items else browse + result.items
        hasNext = result.hasNext
        page = nextPage
        failure = null
    }

    LaunchedEffect(tab, refreshKey, searchNonce, appliedQuery) {
        failure = null
        when (tab) {
            MangaTab.Following -> if (followed == null || refreshKey > 0) loadFollowed()
            MangaTab.Search -> {
                if (appliedQuery.isBlank()) {
                    browse = emptyList()
                    hasNext = false
                } else {
                    loading = true
                    runCatching { loadBrowse(true) }.onFailure { failure = it.message ?: "search failed" }
                    loading = false
                }
            }
            else -> {
                loading = true
                runCatching { loadBrowse(true) }.onFailure { failure = it.message ?: "could not load manga" }
                loading = false
            }
        }
    }

    fun follow(item: BrowseItem) {
        if (busyId != null) return
        busyId = item.id
        scope.launch {
            try {
                val series = Api.followSeries(item.id)
                onOpenSeries(series.id)
            } catch (e: Exception) {
                failure = e.message ?: "could not follow this series"
            } finally {
                busyId = null
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        TabRow(
            selectedTabIndex = tab.ordinal,
            indicator = { tabPositions ->
                val current = tabPositions[pagerState.currentPage]
                Box(
                    Modifier
                        .tabIndicatorOffset(current)
                        .height(3.dp)
                        .padding(horizontal = 16.dp)
                        .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(50)),
                )
            },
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
                    onRefresh = { refreshKey++ },
                    modifier = Modifier.fillMaxSize(),
                ) {
            if (tab == MangaTab.Search) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Search manga") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            appliedQuery = query.trim()
                            searchNonce++
                            keyboard?.hide()
                        }),
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = {
                        appliedQuery = query.trim()
                        searchNonce++
                        keyboard?.hide()
                    }) {
                        Icon(Icons.Filled.Search, contentDescription = "Search")
                    }
                }
            }

            when {
                loading && (if (tab == MangaTab.Following) followed == null else browse.isEmpty()) ->
                    MangaSkeleton(ServerConfig.mangaLayout)

                failure != null -> Column(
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
                    OutlinedButton(onClick = { refreshKey++ }) { Text("Try again") }
                }

                tab == MangaTab.Following -> {
                    val list = followed.orEmpty()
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
                        LazyColumn(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            lazyItems(list, key = { it.id }) { series ->
                                MangaRow(
                                    title = series.title,
                                    imageUrl = series.coverUrl,
                                    subtitle = listOfNotNull(
                                        if (series.chapterCount > 0) "${series.chapterCount} chapters" else null,
                                        series.author,
                                    ).joinToString(" · ").ifBlank { null },
                                    onClick = { onOpenSeries(series.id) },
                                )
                            }
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(3),
                            contentPadding = PaddingValues(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(list, key = { it.id }) { series ->
                                MangaCard(
                                    title = series.title,
                                    imageUrl = series.coverUrl,
                                    subtitle = if (series.chapterCount > 0) "${series.chapterCount} ch" else null,
                                    onClick = { onOpenSeries(series.id) },
                                )
                            }
                        }
                    }
                }

                tab == MangaTab.Search && appliedQuery.isBlank() -> Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "Search Weeb Central",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                else -> if (ServerConfig.mangaLayout == LibraryLayout.List) {
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        lazyItems(browse, key = { it.id }) { item ->
                            MangaRow(
                                title = item.title,
                                imageUrl = item.thumbnailUrl,
                                busy = busyId == item.id,
                                onClick = { follow(item) },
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
                                                    runCatching { loadBrowse(false) }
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
                } else LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(browse, key = { it.id }) { item ->
                        MangaCard(
                            title = item.title,
                            imageUrl = item.thumbnailUrl,
                            busy = busyId == item.id,
                            onClick = { follow(item) },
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
                                                runCatching { loadBrowse(false) }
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

@Composable
internal fun MangaCover(
    imageUrl: String?,
    title: String,
    modifier: Modifier = Modifier,
) {
    val cover = Api.absolute(imageUrl)
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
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

@Composable
private fun MangaCard(
    title: String,
    imageUrl: String?,
    onClick: () -> Unit,
    subtitle: String? = null,
    busy: Boolean = false,
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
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
                    CircularProgressIndicator(Modifier.height(28.dp).aspectRatio(1f))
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
        if (subtitle != null) {
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}


@Composable
private fun MangaRow(
    title: String,
    imageUrl: String?,
    onClick: () -> Unit,
    subtitle: String? = null,
    busy: Boolean = false,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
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
                    CircularProgressIndicator(Modifier.height(24.dp).aspectRatio(1f))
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
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

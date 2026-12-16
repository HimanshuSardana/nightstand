package com.nightstand.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nightstand.app.data.Book

private sealed interface Route {
    data object Home : Route
    data class Reader(val book: Book) : Route
    data class MangaSeries(val id: String) : Route
    data class MangaChapter(val chapterId: String, val seriesId: String) : Route
    data object AddBook : Route
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NightstandApp() {
    var route by remember { mutableStateOf<Route>(Route.Home) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var shelfReload by remember { mutableIntStateOf(0) }
    var shelfQuery by rememberSaveable { mutableStateOf("") }

    BackHandler(enabled = route != Route.Home) {
        route = when (val current = route) {
            is Route.Reader -> {
                shelfReload++
                Route.Home
            }
            is Route.MangaChapter -> Route.MangaSeries(current.seriesId)
            else -> Route.Home
        }
    }

    when (val current = route) {
        is Route.Reader -> ReaderScreen(
            book = current.book,
            onBack = {
                shelfReload++
                route = Route.Home
            },
        )
        is Route.MangaSeries -> MangaSeriesScreen(
            seriesId = current.id,
            onBack = { route = Route.Home },
            onOpenChapter = { chapterId, seriesId ->
                route = Route.MangaChapter(chapterId, seriesId)
            },
        )
        is Route.MangaChapter -> MangaChapterScreen(
            chapterId = current.chapterId,
            seriesId = current.seriesId,
            onBack = { route = Route.MangaSeries(current.seriesId) },
        )
        Route.AddBook -> Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Add a book") },
                    navigationIcon = {
                        IconButton(onClick = { route = Route.Home }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                        }
                    },
                )
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                AddScreen(
                    onBookAdded = {
                        shelfReload++
                        tab = 0
                        route = Route.Home
                    },
                )
            }
        }
        Route.Home -> Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        when (tab) {
                            0 -> ShelfSearchField(
                                value = shelfQuery,
                                onValueChange = { shelfQuery = it },
                                modifier = Modifier.fillMaxWidth().padding(end = 4.dp),
                            )
                            1 -> Text("Manga")
                            else -> Text("Settings")
                        }
                    },
                )
            },
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(
                        selected = tab == 0,
                        onClick = { tab = 0 },
                        icon = { Icon(Icons.Filled.Home, contentDescription = null) },
                        label = { Text("Books") },
                    )
                    NavigationBarItem(
                        selected = tab == 1,
                        onClick = { tab = 1 },
                        icon = { Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null) },
                        label = { Text("Manga") },
                    )
                    NavigationBarItem(
                        selected = tab == 2,
                        onClick = { tab = 2 },
                        icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                        label = { Text("Settings") },
                    )
                }
            },
            floatingActionButton = {
                if (tab == 0) {
                    ExtendedFloatingActionButton(
                        onClick = { route = Route.AddBook },
                        icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                        text = { Text("Add a book") },
                    )
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                when (tab) {
                    0 -> ShelfScreen(
                        onOpenBook = { route = Route.Reader(it) },
                        onAddBook = { route = Route.AddBook },
                        reloadKey = shelfReload,
                        query = shelfQuery,
                        onQueryChange = { shelfQuery = it },
                    )
                    1 -> MangaScreen(onOpenSeries = { route = Route.MangaSeries(it) })
                    else -> SettingsTab()
                }
            }
        }
    }
}

@Composable
private fun ShelfSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val container = MaterialTheme.colorScheme.surfaceContainerHighest
    val ink = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val shape = RoundedCornerShape(50)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = ink),
        cursorBrush = SolidColor(ink),
        modifier = modifier.height(46.dp),
        decorationBox = { inner ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxSize()
                    .background(container, shape)
                    .border(1.dp, container, shape)
                    .padding(horizontal = 16.dp),
            ) {
                Icon(
                    Icons.Filled.Search,
                    contentDescription = null,
                    tint = muted,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(
                            "Search books",
                            style = MaterialTheme.typography.bodyMedium,
                            color = muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                }
            }
        },
    )
}

@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.nightstand.app.ui

import androidx.activity.compose.BackHandler
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.ui.draw.alpha
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.RssFeed
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.launch
import com.nightstand.app.data.Api
import com.nightstand.app.data.Book
import com.nightstand.app.data.BooksStore
import com.nightstand.app.data.Highlight
import com.nightstand.app.data.NetworkStatus
import com.nightstand.app.data.OfflineState
import com.nightstand.app.data.ServerConfig
import com.nightstand.app.data.StatsSync
import com.nightstand.app.data.RssPost

private sealed interface Route {
    data object Home : Route
    data class Reader(val book: Book, val highlight: Highlight? = null) : Route
    data object Highlights : Route
    data class MangaSeries(val id: String) : Route
    data class MangaChapter(val chapterId: String, val seriesId: String) : Route
    data object SearchBooks : Route
    data class Paper(val file: File, val title: String) : Route
    data class RssArticle(val post: RssPost) : Route
    data class FeedPosts(val url: String) : Route
    data object MangaStarred : Route
}

private fun routeDepth(route: Route): Int = when (route) {
    is Route.MangaChapter -> 2
    is Route.Reader, is Route.Highlights, is Route.MangaSeries, is Route.MangaStarred, is Route.RssArticle, is Route.FeedPosts, is Route.Paper, Route.SearchBooks -> 1
    Route.Home -> 0
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NightstandApp() {
    var route by remember { mutableStateOf<Route>(Route.Home) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var shelfReload by remember { mutableIntStateOf(0) }
    var mangaReload by remember { mutableIntStateOf(0) }
    var shelfQuery by rememberSaveable { mutableStateOf("") }
    var shelfSearchOpen by rememberSaveable { mutableStateOf(false) }
    var mangaSearchOpen by rememberSaveable { mutableStateOf(false) }
    var mangaQuery by rememberSaveable { mutableStateOf("") }
    var mangaRemoteOpen by rememberSaveable { mutableStateOf(false) }
    var mangaRemoteQuery by rememberSaveable { mutableStateOf("") }
    var mangaRemoteTick by rememberSaveable { mutableIntStateOf(0) }
    var papersSearchOpen by rememberSaveable { mutableStateOf(false) }
    var papersQuery by rememberSaveable { mutableStateOf("") }
    var papersSubmitTick by rememberSaveable { mutableIntStateOf(0) }
    var rssAddTick by rememberSaveable { mutableIntStateOf(0) }
    var booksFabExpanded by remember { mutableStateOf(false) }
    val fabElevation = if (ServerConfig.ereaderMode) {
        FloatingActionButtonDefaults.elevation(
            defaultElevation = 0.dp,
            pressedElevation = 0.dp,
            focusedElevation = 0.dp,
            hoveredElevation = 0.dp,
        )
    } else {
        FloatingActionButtonDefaults.elevation()
    }
    val reducedMotion = rememberReducedMotion()
    var settingsSubPage by remember { mutableStateOf<SettingsPage?>(null) }
    val appContext = androidx.compose.ui.platform.LocalContext.current
    val localView = LocalView.current
    val offlineNow = OfflineState.isOffline
    val statusBarBg by animateColorAsState(
        targetValue = if (offlineNow) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        animationSpec = tween(
            durationMillis = if (reducedMotion) 0 else 220,
            easing = NightstandMotion.EaseOut,
        ),
        label = "statusBarBg",
    )
    val systemDark = isSystemInDarkTheme()
    SideEffect {
        val activity = localView.context.findActivity() ?: return@SideEffect
        val controller = WindowCompat.getInsetsController(activity.window, localView)
        controller.isAppearanceLightStatusBars = if (offlineNow && route == Route.Home) {
            statusBarBg.luminance() > 0.5f
        } else {
            !systemDark
        }
    }
    val mangaPagerState = rememberPagerState(initialPage = 0, pageCount = { 3 })
    val appScope = androidx.compose.runtime.rememberCoroutineScope()
    val networkHandler = remember { Handler(Looper.getMainLooper()) }
    DisposableEffect(appContext) {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                networkHandler.post {
                    NetworkStatus.connected = true
                    OfflineState.runtimeOffline = false
                    shelfReload++
                }
            }

            override fun onLost(network: Network) {
                networkHandler.post {
                    val online = cm?.activeNetwork != null
                    NetworkStatus.connected = online
                    if (!online) OfflineState.runtimeOffline = true
                }
            }
        }
        NetworkStatus.refresh(appContext)
        if (!NetworkStatus.connected) OfflineState.runtimeOffline = true
        runCatching { cm?.registerDefaultNetworkCallback(callback) }
        onDispose { runCatching { cm?.unregisterNetworkCallback(callback) } }
    }
    LaunchedEffect(ServerConfig.offlineMode, OfflineState.runtimeOffline, NetworkStatus.connected) {
        if (!OfflineState.isOffline) {
            BooksStore.syncPending()
            StatsSync.sync()
        }
    }
    LaunchedEffect(route) {
        if (!OfflineState.isOffline && NetworkStatus.connected) StatsSync.sync()
    }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(120_000)
            if (!OfflineState.isOffline && NetworkStatus.connected) StatsSync.sync()
        }
    }
    var uploadBusyName by remember { mutableStateOf<String?>(null) }
    val uploadLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            val name = uploadDisplayName(appContext, uri)
            uploadBusyName = name
            appScope.launch {
                val temp = File(appContext.cacheDir, "upload-${System.currentTimeMillis()}")
                try {
                    val book = withContext(Dispatchers.IO) {
                        appContext.contentResolver.openInputStream(uri)?.use { input ->
                            temp.outputStream().use { output -> input.copyTo(output) }
                        } ?: error("could not read the selected file")
                        Api.uploadBook(temp, uploadMime(appContext, uri, name), name)
                    }
                    shelfReload++
                    Toast.makeText(appContext, "Added \"${book.title}\"", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(appContext, e.message ?: "the upload failed", Toast.LENGTH_SHORT).show()
                } finally {
                    temp.delete()
                    uploadBusyName = null
                }
            }
        }
    }

    LaunchedEffect(tab) {
        if (tab != 0) booksFabExpanded = false
        if (tab != 4) settingsSubPage = null
    }

    BackHandler(enabled = route == Route.Home && tab == 0 && shelfSearchOpen) {
        shelfQuery = ""
        shelfSearchOpen = false
    }

    BackHandler(enabled = route != Route.Home) {
        route = when (val current = route) {
            is Route.Reader -> {
                shelfReload++
                Route.Home
            }
            is Route.MangaChapter -> Route.MangaSeries(current.seriesId)
            is Route.MangaSeries -> {
                mangaReload++
                Route.Home
            }
            else -> Route.Home
        }
    }

    if (uploadBusyName != null) {
        Dialog(onDismissRequest = {}) {
            Surface(shape = ereaderAwareShape(RoundedCornerShape(28.dp)), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                ) {
                    LoadingIndicator(Modifier.size(32.dp))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Uploading", style = MaterialTheme.typography.titleSmall)
                        Text(
                            uploadBusyName ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }

    AnimatedContent(
        targetState = route,
        transitionSpec = {
            val easeOut = NightstandMotion.EaseOut
            if (reducedMotion) {
                fadeIn(tween(120, easing = easeOut)) togetherWith fadeOut(tween(120, easing = easeOut))
            } else {
                val forward = routeDepth(targetState) >= routeDepth(initialState)
                val enter = if (forward) {
                    slideInHorizontally(tween(240, easing = easeOut)) { it } + fadeIn(tween(240, easing = easeOut))
                } else {
                    slideInHorizontally(tween(240, easing = easeOut)) { -it / 4 } + fadeIn(tween(240, easing = easeOut))
                }
                val exit = if (forward) {
                    slideOutHorizontally(tween(240, easing = easeOut)) { -it / 4 } + fadeOut(tween(200, easing = easeOut))
                } else {
                    slideOutHorizontally(tween(240, easing = easeOut)) { it } + fadeOut(tween(200, easing = easeOut))
                }
                enter.togetherWith(exit)
            }
        },
        label = "route",
    ) { current ->
    when (current) {
        is Route.Reader -> ReaderScreen(
            book = current.book,
            initialHighlight = current.highlight,
            onBack = {
                shelfReload++
                route = Route.Home
            },
        )
        Route.Highlights -> HighlightsScreen(
            onBack = { route = Route.Home },
            onOpenHighlight = { book, highlight ->
                route = Route.Reader(book, highlight)
            },
        )
        is Route.MangaSeries -> MangaSeriesScreen(
            seriesId = current.id,
            onBack = {
                mangaReload++
                route = Route.Home
            },
            onOpenChapter = { chapterId, seriesId ->
                route = Route.MangaChapter(chapterId, seriesId)
            },
        )
        is Route.MangaChapter -> MangaPdfReaderScreen(
            chapterId = current.chapterId,
            seriesId = current.seriesId,
            onBack = { route = Route.MangaSeries(current.seriesId) },
            onNextChapter = { route = Route.MangaChapter(it, current.seriesId) },
        )
        Route.MangaStarred -> MangaStarredScreen(
            onBack = { route = Route.Home },
            onOpenChapter = { chapterId, seriesId ->
                route = Route.MangaChapter(chapterId, seriesId)
            },
        )
        is Route.FeedPosts -> FeedPostsScreen(
            feedUrl = current.url,
            onBack = { route = Route.Home },
            onOpenArticle = { route = Route.RssArticle(it) },
        )
        is Route.RssArticle -> RssArticleScreen(
            post = current.post,
            onBack = { route = Route.Home },
        )
        is Route.Paper -> PaperReaderScreen(
            file = current.file,
            title = current.title,
            onBack = { route = Route.Home },
        )
        Route.SearchBooks -> Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Search for a book") },
                    navigationIcon = {
                        IconButton(onClick = { route = Route.Home }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                        }
                    },
                )
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                SearchBooksScreen(
                    onBookAdded = {
                        shelfReload++
                        tab = 0
                        route = Route.Home
                    },
                )
            }
        }
        Route.Home -> {
            val configuration = LocalConfiguration.current
            val useRail = configuration.screenWidthDp >= 840 &&
                configuration.screenWidthDp > configuration.screenHeightDp
            Row(Modifier.fillMaxSize()) {
                if (useRail) {
                    NightstandNavigationRail(tab = tab, onTabChange = { tab = it })
                }
                Box(Modifier.weight(1f).fillMaxHeight()) {
                Scaffold(
            topBar = {
                val offlineEnter = tween<androidx.compose.ui.unit.IntSize>(
                    durationMillis = if (reducedMotion) 0 else 220,
                    easing = NightstandMotion.EaseOut,
                )
                val offlineFade = tween<Float>(
                    durationMillis = if (reducedMotion) 0 else 220,
                    easing = NightstandMotion.EaseOut,
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(statusBarBg)
                        .statusBarsPadding(),
                ) {
                    AnimatedVisibility(
                        visible = offlineNow,
                        enter = expandVertically(
                            expandFrom = Alignment.Top,
                            animationSpec = offlineEnter,
                        ) + fadeIn(offlineFade),
                        exit = shrinkVertically(
                            shrinkTowards = Alignment.Top,
                            animationSpec = offlineEnter,
                        ) + fadeOut(offlineFade),
                    ) {
                        OfflineModeBar()
                    }
                    TopAppBar(
                        windowInsets = WindowInsets(0, 0, 0, 0),
                    navigationIcon = {
                        if (tab == 4 && settingsSubPage != null) {
                            IconButton(onClick = { settingsSubPage = null }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                            }
                        }
                    },
                    title = {
                        when (tab) {
                            0 -> {
                                val easeOut = NightstandMotion.EaseOut
                                val titleAlpha by animateFloatAsState(
                                    targetValue = if (shelfSearchOpen) 0f else 1f,
                                    animationSpec = tween(160, easing = easeOut),
                                    label = "booksTitleAlpha",
                                )
                                Box(Modifier.fillMaxWidth()) {
                                    Text(
                                        "Books",
                                        modifier = Modifier.alpha(titleAlpha),
                                    )
                                    androidx.compose.animation.AnimatedVisibility(
                                        visible = shelfSearchOpen,
                                        enter = fadeIn(tween(240, easing = easeOut)) +
                                            expandHorizontally(
                                                expandFrom = Alignment.End,
                                                animationSpec = tween(240, easing = easeOut),
                                            ),
                                        exit = fadeOut(tween(140, easing = NightstandMotion.EaseOut)) +
                                            shrinkHorizontally(
                                                shrinkTowards = Alignment.End,
                                                animationSpec = tween(140, easing = NightstandMotion.EaseOut),
                                            ),
                                    ) {
                                        ShelfSearchField(
                                            value = shelfQuery,
                                            onValueChange = { shelfQuery = it },
                                            onClose = {
                                                shelfQuery = ""
                                                shelfSearchOpen = false
                                            },
                                            modifier = Modifier.fillMaxWidth().padding(end = 4.dp),
                                        )
                                    }
                                }
                            }
                            1 -> if (mangaRemoteOpen) {
                                ShelfSearchField(
                                    value = mangaRemoteQuery,
                                    onValueChange = { mangaRemoteQuery = it },
                                    placeholder = "Search manga to add",
                                    onClose = { mangaRemoteOpen = false },
                                    onSubmit = { mangaRemoteTick++ },
                                    modifier = Modifier.fillMaxWidth().padding(end = 4.dp),
                                )
                            } else if (mangaSearchOpen) {
                                ShelfSearchField(
                                    value = mangaQuery,
                                    onValueChange = { mangaQuery = it },
                                    placeholder = "Search my manga",
                                    onClose = {
                                        mangaQuery = ""
                                        mangaSearchOpen = false
                                    },
                                    modifier = Modifier.fillMaxWidth().padding(end = 4.dp),
                                )
                            } else {
                                Text("Manga")
                            }
                            2 -> if (papersSearchOpen) {
                                ShelfSearchField(
                                    value = papersQuery,
                                    onValueChange = { papersQuery = it },
                                    placeholder = "Search papers",
                                    onClose = {
                                        papersQuery = ""
                                        papersSearchOpen = false
                                    },
                                    onSubmit = {
                                        papersSubmitTick++
                                        papersSearchOpen = false
                                    },
                                    modifier = Modifier.fillMaxWidth().padding(end = 4.dp),
                                )
                            } else {
                                Text("Papers")
                            }
                            3 -> Text("Feeds")
                            else -> Text(settingsSubPage?.pageTitle ?: "Settings")
                        }
                    },
                    actions = {
                        if (tab == 0) {
                            val openProgress by animateFloatAsState(
                                targetValue = if (shelfSearchOpen) 1f else 0f,
                                animationSpec = tween(
                                    durationMillis = if (shelfSearchOpen) 240 else 140,
                                    easing = NightstandMotion.EaseOut,
                                ),
                                label = "searchOpenProgress",
                            )
                            Box(
                                modifier = Modifier
                                    .width((48f * (1f - openProgress)).dp)
                                    .alpha(1f - openProgress),
                            ) {
                                IconButton(
                                    onClick = { shelfSearchOpen = true },
                                    enabled = !shelfSearchOpen,
                                ) {
                                    Icon(Icons.Filled.Search, contentDescription = "Search books")
                                }
                            }
                            IconButton(onClick = { route = Route.Highlights }) {
                                Icon(Icons.Outlined.BookmarkBorder, contentDescription = "Highlights")
                            }
                        }
                        if (tab == 1 && !mangaRemoteOpen) {
                            val prog by animateFloatAsState(
                                targetValue = if (mangaSearchOpen) 1f else 0f,
                                animationSpec = tween(durationMillis = if (mangaSearchOpen) 240 else 140, easing = NightstandMotion.EaseOut),
                                label = "mangaSearchProgress",
                            )
                            Box(Modifier.width((48f * (1f - prog)).dp).alpha(1f - prog)) {
                                IconButton(onClick = { mangaSearchOpen = true }, enabled = !mangaSearchOpen) {
                                    Icon(Icons.Filled.Search, contentDescription = "Search manga")
                                }
                            }
                            IconButton(onClick = { route = Route.MangaStarred }) {
                                Icon(Icons.Filled.Star, contentDescription = "Starred chapters")
                            }
                        }
                        if (tab == 2) {
                            val prog by animateFloatAsState(
                                targetValue = if (papersSearchOpen) 1f else 0f,
                                animationSpec = tween(durationMillis = if (papersSearchOpen) 240 else 140, easing = NightstandMotion.EaseOut),
                                label = "papersSearchProgress",
                            )
                            Box(Modifier.width((48f * (1f - prog)).dp).alpha(1f - prog)) {
                                IconButton(onClick = { papersSearchOpen = true }, enabled = !papersSearchOpen) {
                                    Icon(Icons.Filled.Search, contentDescription = "Search papers")
                                }
                            }
                        }
                    },
                )
                }
            },
            bottomBar = {
                if (!useRail) {
                    NightstandNavigationBar(tab = tab, onTabChange = { tab = it })
                }
            },
            floatingActionButton = {
                if (tab == 1) {
                    ExtendedFloatingActionButton(
                        shape = ereaderAwareShape(RoundedCornerShape(28.dp)),
                        elevation = fabElevation,
                        onClick = {
                            mangaSearchOpen = false
                            mangaQuery = ""
                            mangaRemoteOpen = true
                        },
                        icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                        text = { Text("Add manga") },
                    )
                } else if (tab == 3) {
                    ExtendedFloatingActionButton(
                        shape = ereaderAwareShape(RoundedCornerShape(28.dp)),
                        elevation = fabElevation,
                        onClick = { rssAddTick++ },
                        icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                        text = { Text("Add feed") },
                    )
                } else if (tab == 2) {
                    ExtendedFloatingActionButton(
                        shape = ereaderAwareShape(RoundedCornerShape(28.dp)),
                        elevation = fabElevation,
                        onClick = { papersSearchOpen = true },
                        icon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        text = { Text("Search papers") },
                    )
                } else if (tab == 0) {
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        androidx.compose.animation.AnimatedVisibility(
                            visible = booksFabExpanded,
                            enter = fadeIn(tween(140, delayMillis = 50, easing = NightstandMotion.EaseOut)) +
                                slideInVertically(tween(180, delayMillis = 50, easing = NightstandMotion.EaseOut)) { it / 2 },
                            exit = fadeOut(tween(100, easing = NightstandMotion.EaseOut)) +
                                slideOutVertically(tween(120, easing = NightstandMotion.EaseOut)) { it / 2 },
                        ) {
                            BooksFabMenuRow(
                                label = "Search for a book",
                                icon = Icons.Filled.Search,
                                onClick = {
                                    booksFabExpanded = false
                                    route = Route.SearchBooks
                                },
                            )
                        }
                        androidx.compose.animation.AnimatedVisibility(
                            visible = booksFabExpanded,
                            enter = fadeIn(tween(140, easing = NightstandMotion.EaseOut)) +
                                slideInVertically(tween(180, easing = NightstandMotion.EaseOut)) { it / 2 },
                            exit = fadeOut(tween(100, easing = NightstandMotion.EaseOut)) +
                                slideOutVertically(tween(120, easing = NightstandMotion.EaseOut)) { it / 2 },
                        ) {
                            BooksFabMenuRow(
                                label = "Upload a book",
                                icon = Icons.Filled.FileUpload,
                                onClick = {
                                    booksFabExpanded = false
                                    uploadLauncher.launch(
                                        arrayOf("application/pdf", "application/epub+zip", "application/octet-stream"),
                                    )
                                },
                            )
                        }
                        val fabRotation by animateFloatAsState(
                            targetValue = if (booksFabExpanded) 45f else 0f,
                            animationSpec = NightstandMotion.Spring,
                            label = "booksFabRotation",
                        )
                        FloatingActionButton(
                            shape = ereaderAwareShape(RoundedCornerShape(28.dp)),
                            elevation = fabElevation,
                            onClick = { booksFabExpanded = !booksFabExpanded },
                        ) {
                            Icon(
                                Icons.Filled.Add,
                                contentDescription = "Add a book",
                                modifier = Modifier.graphicsLayer { rotationZ = fabRotation },
                            )
                        }
                    }
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                if (booksFabExpanded && tab == 0) {
                    val effectiveDark = when (ServerConfig.themeModeKey) {
                        "light" -> false
                        "dark" -> true
                        else -> androidx.compose.foundation.isSystemInDarkTheme()
                    }
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = if (effectiveDark) 0.32f else 0f))
                            .clickable { booksFabExpanded = false },
                    )
                }
                when (tab) {
                    0 -> ShelfScreen(
                        onOpenBook = { route = Route.Reader(it) },
                        onOpenSettings = { tab = 4 },
                        onAddBook = { booksFabExpanded = true },
                        reloadKey = shelfReload,
                        query = shelfQuery,
                        onQueryChange = { shelfQuery = it },
                    )
                    1 -> MangaScreen(
                        onOpenSeries = { route = Route.MangaSeries(it) },
                        pagerState = mangaPagerState,
                        libraryQuery = mangaQuery,
                        remoteOpen = mangaRemoteOpen,
                        remoteQuery = mangaRemoteQuery,
                        remoteTick = mangaRemoteTick,
                        reloadKey = mangaReload,
                    )
                    2 -> PapersScreen(
                        onOpenPdf = { file, title -> route = Route.Paper(file, title) },
                        query = papersQuery,
                        onQueryChange = { papersQuery = it },
                        submitTick = papersSubmitTick,
                    )
                    3 -> RssScreen(onOpenFeed = { route = Route.FeedPosts(it.url) }, addTick = rssAddTick)
                    else -> SettingsTab(page = settingsSubPage, onPageChange = { settingsSubPage = it })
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
private fun OfflineModeBar() {
    val pending = BooksStore.pendingCount
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().height(30.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (pending > 0) "Offline mode · $pending to sync" else "Offline mode",
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

// Stock NavigationBarItem animates its indicator with the FastSpatial// spring (stiffness 1400, damping 0.9), which settles in ~150ms and
// reads as a pop. Drive the pill here with the expressive default
// spatial spring (stiffness 380, damping 0.8) instead.
@Composable
private fun BooksFabMenuRow(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = ereaderAwareShape(RoundedCornerShape(50)),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = if (ServerConfig.ereaderMode) 0.dp else 3.dp,
            tonalElevation = 1.dp,
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
        SmallFloatingActionButton(
            onClick = onClick,
            elevation = if (ServerConfig.ereaderMode) {
                FloatingActionButtonDefaults.elevation(
                    defaultElevation = 0.dp,
                    pressedElevation = 0.dp,
                    focusedElevation = 0.dp,
                    hoveredElevation = 0.dp,
                )
            } else {
                FloatingActionButtonDefaults.elevation()
            },
            shape = ereaderAwareShape(RoundedCornerShape(16.dp)),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Icon(icon, contentDescription = label)
        }
    }
}

@Composable
private fun NightstandNavigationRail(tab: Int, onTabChange: (Int) -> Unit) {
    val items = listOf(
        Triple(0, "Books", com.nightstand.app.R.drawable.ic_lucide_library),
        Triple(1, "Manga", com.nightstand.app.R.drawable.ic_lucide_book_open),
        Triple(2, "Papers", com.nightstand.app.R.drawable.ic_lucide_file_text),
        Triple(3, "Feeds", com.nightstand.app.R.drawable.ic_lucide_rss),
        Triple(4, "Settings", com.nightstand.app.R.drawable.ic_lucide_settings),
    )
    NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Spacer(Modifier.weight(1f))
        items.forEach { (index, label, icon) ->
            NavigationRailItem(
                selected = tab == index,
                onClick = { onTabChange(index) },
                icon = {
                    Icon(
                        androidx.compose.ui.res.painterResource(icon),
                        contentDescription = label,
                    )
                },
                label = { Text(label) },
                alwaysShowLabel = true,
            )
        }
        Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun NightstandNavigationBar(tab: Int, onTabChange: (Int) -> Unit) {
    // Lucide icons (vendored as vector drawables in res/drawable).
    val items = listOf(
        Triple(0, "Books", com.nightstand.app.R.drawable.ic_lucide_library),
        Triple(1, "Manga", com.nightstand.app.R.drawable.ic_lucide_book_open),
        Triple(2, "Papers", com.nightstand.app.R.drawable.ic_lucide_file_text),
        Triple(3, "Feeds", com.nightstand.app.R.drawable.ic_lucide_rss),
        Triple(4, "Settings", com.nightstand.app.R.drawable.ic_lucide_settings),
    )
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            items.forEach { (index, label, icon) ->
                val selected = tab == index
                // Asymmetric on purpose: a symmetric slow spring leaves the
                // outgoing pill visible for ~0.5s next to the incoming one.
                val progress by animateFloatAsState(
                    targetValue = if (selected) 1f else 0f,
                    animationSpec = if (ServerConfig.ereaderMode) {
                        androidx.compose.animation.core.snap()
                    } else if (selected) {
                        NightstandMotion.Spring
                    } else {
                        tween(durationMillis = 120)
                    },
                    label = "tabIndicator-$index",
                )
                val iconTint = androidx.compose.ui.graphics.lerp(
                    MaterialTheme.colorScheme.onSurfaceVariant,
                    MaterialTheme.colorScheme.onSurface,
                    progress,
                )
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { this.selected = selected }
                        .selectable(
                            selected = selected,
                            onClick = { onTabChange(index) },
                            role = Role.Tab,
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() },
                        )
                        .padding(vertical = 4.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(width = 64.dp, height = 32.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    alpha = progress
                                    val s = 0.75f + 0.25f * progress
                                    scaleX = s
                                    scaleY = s
                                }
                                .background(
                                    MaterialTheme.colorScheme.secondaryContainer,
                                    ereaderAwareShape(RoundedCornerShape(50)),
                                ),
                        )
                        Icon(
                            androidx.compose.ui.res.painterResource(icon),
                            contentDescription = null,
                            tint = iconTint,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        label,
                        style = if (selected) {
                            MaterialTheme.typography.labelMedium
                        } else {
                            MaterialTheme.typography.labelSmall
                        },
                        color = iconTint,
                    )
                }
            }
        }
    }
}

@Composable
internal fun ShelfSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Search books",
    onClose: (() -> Unit)? = null,
    onSubmit: (() -> Unit)? = null,
) {
    val container = MaterialTheme.colorScheme.surfaceContainerHighest
    val ink = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val shape = ereaderAwareShape(RoundedCornerShape(50))
    val focusRequester = remember { FocusRequester() }
    if (onClose != null) {
        LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(160)
            focusRequester.requestFocus()
        }
    }
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = ink),
        cursorBrush = SolidColor(ink),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
            imeAction = androidx.compose.ui.text.input.ImeAction.Search,
        ),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(
            onSearch = { onSubmit?.invoke() },
        ),
        modifier = modifier.height(46.dp).then(if (onClose != null) Modifier.focusRequester(focusRequester) else Modifier),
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
                            placeholder,
                            style = MaterialTheme.typography.bodyMedium,
                            color = muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                }
                if (onSubmit != null) {
                    IconButton(
                        onClick = onSubmit,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            Icons.Filled.Search,
                            contentDescription = "Submit search",
                            tint = muted,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                if (onClose != null) {
                    IconButton(
                        onClick = {
                            onValueChange("")
                            onClose()
                        },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = "Close search",
                            tint = muted,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        },
    )
}

private fun uploadDisplayName(context: Context, uri: Uri): String {
    var name = "book"
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) name = cursor.getString(index) ?: name
                }
            }
    }
    return name
}

private fun uploadMime(context: Context, uri: Uri, name: String): String {
    val resolved = context.contentResolver.getType(uri)
    if (!resolved.isNullOrBlank() && resolved != "application/octet-stream") return resolved
    return if (name.endsWith(".epub", ignoreCase = true)) "application/epub+zip" else "application/pdf"
}

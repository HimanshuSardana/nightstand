@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.nightstand.app.ui

import androidx.activity.compose.BackHandler
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.ui.draw.clip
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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import org.json.JSONArray
import org.json.JSONObject
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.nightstand.app.data.Api
import com.nightstand.app.data.Book
import com.nightstand.app.data.BooksStore
import com.nightstand.app.data.Highlight
import com.nightstand.app.data.NetworkStatus
import com.nightstand.app.data.OfflineState
import com.nightstand.app.data.Progress
import com.nightstand.app.data.RecentReadingStore
import com.nightstand.app.data.ServerConfig
import com.nightstand.app.data.StatsSync
import com.nightstand.app.data.RssPost
import com.nightstand.app.widget.WidgetTarget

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

private fun JSONObject.nullableString(key: String): String? =
    if (isNull(key)) null else optString(key, "").takeIf { it.isNotEmpty() || has(key) }

private fun Progress.toJson(): JSONObject = JSONObject()
    .put("percent", percent)
    .put("updatedAt", updatedAt ?: JSONObject.NULL)
    .put("page", page ?: JSONObject.NULL)
    .put("cfi", cfi ?: JSONObject.NULL)
    .put("chapter", chapter ?: JSONObject.NULL)
    .put("offset", offset ?: JSONObject.NULL)

private fun progressFromJson(o: JSONObject?): Progress {
    if (o == null) return Progress()
    return Progress(
        percent = o.optDouble("percent", 0.0),
        updatedAt = o.nullableString("updatedAt"),
        page = if (o.isNull("page")) null else o.optInt("page"),
        cfi = o.nullableString("cfi"),
        chapter = if (o.isNull("chapter")) null else o.optInt("chapter"),
        offset = if (o.isNull("offset")) null else o.optDouble("offset").toFloat(),
    )
}

private fun Book.toJson(): JSONObject = JSONObject()
    .put("id", id)
    .put("title", title)
    .put("author", author)
    .put("description", description)
    .put("format", format)
    .put("size", size)
    .put("coverUrl", coverUrl ?: JSONObject.NULL)
    .put("fileUrl", fileUrl)
    .put("updatedAt", updatedAt ?: JSONObject.NULL)
    .put("progress", progress.toJson())

private fun bookFromJson(o: JSONObject): Book = Book(
    id = o.optString("id"),
    title = o.optString("title"),
    author = o.optString("author"),
    description = o.optString("description"),
    format = o.optString("format", "pdf"),
    size = o.optLong("size", 0L),
    coverUrl = o.nullableString("coverUrl"),
    fileUrl = o.optString("fileUrl"),
    updatedAt = o.nullableString("updatedAt"),
    progress = progressFromJson(o.optJSONObject("progress")),
)

private fun Highlight.toJson(): JSONObject {
    val rectsArray = JSONArray()
    rects.forEach { rect -> rectsArray.put(JSONArray(rect)) }
    return JSONObject()
        .put("id", id)
        .put("bookId", bookId)
        .put("text", text)
        .put("color", color)
        .put("note", note)
        .put("page", page ?: JSONObject.NULL)
        .put("rects", rectsArray)
        .put("chapter", chapter ?: JSONObject.NULL)
        .put("block", block ?: JSONObject.NULL)
        .put("cfi", cfi ?: JSONObject.NULL)
        .put("startOffset", startOffset ?: JSONObject.NULL)
        .put("endOffset", endOffset ?: JSONObject.NULL)
}

private fun highlightFromJson(o: JSONObject?): Highlight? {
    if (o == null) return null
    val rects = mutableListOf<List<Float>>()
    val rectsArray = o.optJSONArray("rects")
    if (rectsArray != null) {
        for (i in 0 until rectsArray.length()) {
            val inner = rectsArray.optJSONArray(i) ?: continue
            rects += List(inner.length()) { j -> inner.optDouble(j, 0.0).toFloat() }
        }
    }
    return Highlight(
        id = o.optString("id"),
        bookId = o.optString("bookId"),
        text = o.optString("text"),
        color = o.optString("color", "yellow"),
        note = o.optString("note"),
        page = if (o.isNull("page")) null else o.optInt("page"),
        rects = rects,
        chapter = if (o.isNull("chapter")) null else o.optInt("chapter"),
        block = if (o.isNull("block")) null else o.optInt("block"),
        cfi = o.nullableString("cfi"),
        startOffset = if (o.isNull("startOffset")) null else o.optInt("startOffset"),
        endOffset = if (o.isNull("endOffset")) null else o.optInt("endOffset"),
    )
}

private fun RssPost.toJson(): JSONObject = JSONObject()
    .put("title", title)
    .put("link", link)
    .put("description", description)
    .put("dateText", dateText)
    .put("author", author)
    .put("feedTitle", feedTitle)
    .put("scrapeFull", scrapeFull)
    .put("read", read)

private fun rssPostFromJson(o: JSONObject): RssPost = RssPost(
    title = o.optString("title"),
    link = o.optString("link"),
    description = o.optString("description"),
    dateText = o.optString("dateText"),
    author = o.optString("author"),
    feedTitle = o.optString("feedTitle"),
    scrapeFull = o.optBoolean("scrapeFull", false),
    read = o.optBoolean("read", false),
)

private fun routeToJson(route: Route): JSONObject = when (route) {
    Route.Home -> JSONObject().put("type", "home")
    is Route.Reader -> JSONObject()
        .put("type", "reader")
        .put("book", route.book.toJson())
        .put("highlight", route.highlight?.toJson() ?: JSONObject.NULL)
    Route.Highlights -> JSONObject().put("type", "highlights")
    is Route.MangaSeries -> JSONObject().put("type", "manga_series").put("id", route.id)
    is Route.MangaChapter -> JSONObject()
        .put("type", "manga_chapter")
        .put("chapterId", route.chapterId)
        .put("seriesId", route.seriesId)
    Route.SearchBooks -> JSONObject().put("type", "search_books")
    is Route.Paper -> JSONObject()
        .put("type", "paper")
        .put("path", route.file.absolutePath)
        .put("title", route.title)
    is Route.RssArticle -> JSONObject().put("type", "rss_article").put("post", route.post.toJson())
    is Route.FeedPosts -> JSONObject().put("type", "feed_posts").put("url", route.url)
    Route.MangaStarred -> JSONObject().put("type", "manga_starred")
}

private fun routeFromJson(o: JSONObject): Route = when (o.optString("type")) {
    "reader" -> Route.Reader(
        book = bookFromJson(o.optJSONObject("book") ?: JSONObject()),
        highlight = highlightFromJson(o.optJSONObject("highlight")),
    )
    "highlights" -> Route.Highlights
    "manga_series" -> Route.MangaSeries(o.optString("id"))
    "manga_chapter" -> Route.MangaChapter(o.optString("chapterId"), o.optString("seriesId"))
    "search_books" -> Route.SearchBooks
    "paper" -> Route.Paper(File(o.optString("path")), o.optString("title"))
    "rss_article" -> Route.RssArticle(rssPostFromJson(o.optJSONObject("post") ?: JSONObject()))
    "feed_posts" -> Route.FeedPosts(o.optString("url"))
    "manga_starred" -> Route.MangaStarred
    else -> Route.Home
}

private val routeStackSaver = Saver<List<Route>, String>(
    save = { routes ->
        val arr = JSONArray()
        routes.forEach { arr.put(routeToJson(it)) }
        arr.toString()
    },
    restore = { raw ->
        runCatching {
            val arr = JSONArray(raw)
            val list = (0 until arr.length()).map { routeFromJson(arr.getJSONObject(it)) }
            if (list.isNotEmpty() && list.first() is Route.Home) list else listOf(Route.Home)
        }.getOrNull()
    },
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NightstandApp(
    widgetTarget: WidgetTarget? = null,
    onWidgetTargetHandled: () -> Unit = {},
) {
    var backStack by rememberSaveable(stateSaver = routeStackSaver) {
        mutableStateOf(listOf<Route>(Route.Home))
    }
    var navForward by remember { mutableStateOf(true) }
    val route = backStack.last()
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
    var settingsPageName by rememberSaveable { mutableStateOf<String?>(null) }
    val settingsSubPage = SettingsPage.entries.firstOrNull { it.name == settingsPageName }
    fun pushRoute(next: Route) {
        navForward = true
        backStack = backStack + next
    }
    fun popRoute() {
        if (backStack.size <= 1) return
        val current = backStack.last()
        if (current is Route.Reader) shelfReload++
        if (current is Route.MangaSeries) mangaReload++
        navForward = false
        backStack = backStack.dropLast(1)
    }
    fun replaceTop(next: Route) {
        navForward = true
        backStack = backStack.dropLast(1) + next
    }
    val appContext = androidx.compose.ui.platform.LocalContext.current
    val localView = LocalView.current
    LaunchedEffect(widgetTarget) {
        val target = widgetTarget ?: return@LaunchedEffect
        when (target) {
            is WidgetTarget.Book -> {
                val cached = BooksStore.cachedBooks().firstOrNull { it.id == target.bookId }
                val recent = RecentReadingStore.lastBook(appContext)
                val book = cached ?: recent?.takeIf { it.id == target.bookId }?.toBook()
                if (book != null) {
                    RecentReadingStore.recordBook(appContext, book)
                    tab = 0
                    navForward = true
                    backStack = listOf(Route.Home, Route.Reader(book))
                }
            }
            is WidgetTarget.Manga -> {
                tab = 1
                navForward = true
                backStack = listOf(
                    Route.Home,
                    Route.MangaSeries(target.seriesId),
                    Route.MangaChapter(target.chapterId, target.seriesId),
                )
            }
        }
        onWidgetTargetHandled()
    }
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
    val appDark = when (ServerConfig.themeModeKey) {
        "light" -> false
        "dark" -> true
        else -> systemDark
    }
    val readerRoute = route is Route.Reader || route is Route.Paper || route is Route.RssArticle
    val readerTheme = currentReaderTheme()
    SideEffect {
        val activity = localView.context.findActivity() ?: return@SideEffect
        val controller = WindowCompat.getInsetsController(activity.window, localView)
        val lightStatusIcons = when {
            readerRoute -> readerTheme.background.luminance() > 0.5f
            offlineNow && route == Route.Home -> statusBarBg.luminance() > 0.5f
            else -> !appDark
        }
        controller.isAppearanceLightStatusBars = lightStatusIcons
        controller.isAppearanceLightNavigationBars = if (readerRoute) {
            readerTheme.background.luminance() > 0.5f
        } else {
            !appDark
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
            delay(120_000)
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
        if (tab != 4) settingsPageName = null
    }

    val canHandleBack = backStack.size > 1 || booksFabExpanded || shelfSearchOpen ||
        (route == Route.Home && tab == 4 && settingsPageName != null) ||
        (route == Route.Home && tab != 0)
    BackHandler(enabled = canHandleBack) {
        when {
            backStack.size > 1 -> popRoute()
            route == Route.Home && booksFabExpanded -> booksFabExpanded = false
            route == Route.Home && tab == 0 && shelfSearchOpen -> {
                shelfQuery = ""
                shelfSearchOpen = false
            }
            route == Route.Home && tab == 4 && settingsPageName != null -> settingsPageName = null
            route == Route.Home && tab != 0 -> tab = 0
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
                val forward = navForward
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
            onBack = { popRoute() },
        )
        Route.Highlights -> HighlightsScreen(
            onBack = { popRoute() },
            onOpenHighlight = { book, highlight ->
                RecentReadingStore.recordBook(appContext, book)
                pushRoute(Route.Reader(book, highlight))
            },
        )
        is Route.MangaSeries -> MangaSeriesScreen(
            seriesId = current.id,
            onBack = { popRoute() },
            onOpenChapter = { chapterId, seriesId ->
                pushRoute(Route.MangaChapter(chapterId, seriesId))
            },
        )
        is Route.MangaChapter -> MangaPdfReaderScreen(
            chapterId = current.chapterId,
            seriesId = current.seriesId,
            onBack = { popRoute() },
            onNextChapter = { replaceTop(Route.MangaChapter(it, current.seriesId)) },
        )
        Route.MangaStarred -> MangaStarredScreen(
            onBack = { popRoute() },
            onOpenChapter = { chapterId, seriesId ->
                pushRoute(Route.MangaChapter(chapterId, seriesId))
            },
        )
        is Route.FeedPosts -> FeedPostsScreen(
            feedUrl = current.url,
            onBack = { popRoute() },
            onOpenArticle = { pushRoute(Route.RssArticle(it)) },
        )
        is Route.RssArticle -> RssArticleScreen(
            post = current.post,
            onBack = { popRoute() },
        )
        is Route.Paper -> PaperReaderScreen(
            file = current.file,
            title = current.title,
            onBack = { popRoute() },
        )
        Route.SearchBooks -> Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Search for a book") },
                    navigationIcon = {
                        IconButton(onClick = { popRoute() }) {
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
                        navForward = false
                        backStack = listOf(Route.Home)
                    },
                )
            }
        }
        Route.Home -> {
            BoxWithConstraints(Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 600.dp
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
                        .statusBarsPadding()
                        .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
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
                            IconButton(onClick = { settingsPageName = null }) {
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
                                    animationSpec = tween(durationMillis = if (reducedMotion) 0 else 160, easing = easeOut),
                                    label = "booksTitleAlpha",
                                )
                                Box(Modifier.fillMaxWidth()) {
                                    Text(
                                        "Books",
                                        modifier = Modifier.alpha(titleAlpha),
                                    )
                                    androidx.compose.animation.AnimatedVisibility(
                                        visible = shelfSearchOpen,
                                        enter = fadeIn(tween(durationMillis = if (reducedMotion) 0 else 240, easing = easeOut)) +
                                            expandHorizontally(
                                                expandFrom = Alignment.End,
                                                animationSpec = tween(durationMillis = if (reducedMotion) 0 else 240, easing = easeOut),
                                            ),
                                        exit = fadeOut(tween(durationMillis = if (reducedMotion) 0 else 140, easing = NightstandMotion.EaseOut)) +
                                            shrinkHorizontally(
                                                shrinkTowards = Alignment.End,
                                                animationSpec = tween(durationMillis = if (reducedMotion) 0 else 140, easing = NightstandMotion.EaseOut),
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
                            if (!shelfSearchOpen) {
                                IconButton(onClick = { shelfSearchOpen = true }) {
                                    Icon(Icons.Filled.Search, contentDescription = "Search books")
                                }
                            }
                            IconButton(onClick = { pushRoute(Route.Highlights) }) {
                                Icon(Icons.Outlined.BookmarkBorder, contentDescription = "Highlights")
                            }
                        }
                        if (tab == 1 && !mangaRemoteOpen) {
                            if (!mangaSearchOpen) {
                                IconButton(onClick = { mangaSearchOpen = true }) {
                                    Icon(Icons.Filled.Search, contentDescription = "Search manga")
                                }
                            }
                            IconButton(onClick = { pushRoute(Route.MangaStarred) }) {
                                Icon(Icons.Filled.Star, contentDescription = "Starred chapters")
                            }
                        }
                        if (tab == 2) {
                            if (!papersSearchOpen) {
                                IconButton(onClick = { papersSearchOpen = true }) {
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
                            enter = fadeIn(tween(durationMillis = if (reducedMotion) 0 else 140, delayMillis = if (reducedMotion) 0 else 50, easing = NightstandMotion.EaseOut)) +
                                slideInVertically(tween(durationMillis = if (reducedMotion) 0 else 180, delayMillis = if (reducedMotion) 0 else 50, easing = NightstandMotion.EaseOut)) { it / 2 },
                            exit = fadeOut(tween(durationMillis = if (reducedMotion) 0 else 100, easing = NightstandMotion.EaseOut)) +
                                slideOutVertically(tween(durationMillis = if (reducedMotion) 0 else 120, easing = NightstandMotion.EaseOut)) { it / 2 },
                        ) {
                            BooksFabMenuRow(
                                label = "Search for a book",
                                icon = Icons.Filled.Search,
                                onClick = {
                                    booksFabExpanded = false
                                    pushRoute(Route.SearchBooks)
                                },
                            )
                        }
                        androidx.compose.animation.AnimatedVisibility(
                            visible = booksFabExpanded,
                            enter = fadeIn(tween(durationMillis = if (reducedMotion) 0 else 140, easing = NightstandMotion.EaseOut)) +
                                slideInVertically(tween(durationMillis = if (reducedMotion) 0 else 180, easing = NightstandMotion.EaseOut)) { it / 2 },
                            exit = fadeOut(tween(durationMillis = if (reducedMotion) 0 else 100, easing = NightstandMotion.EaseOut)) +
                                slideOutVertically(tween(durationMillis = if (reducedMotion) 0 else 120, easing = NightstandMotion.EaseOut)) { it / 2 },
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
                            animationSpec = if (reducedMotion) {
                                androidx.compose.animation.core.snap()
                            } else {
                                NightstandMotion.Spring
                            },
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
                            .semantics {
                                contentDescription = "Close add menu"
                                role = Role.Button
                            }
                            .clickable { booksFabExpanded = false },
                    )
                }
                when (tab) {
                    0 -> ShelfScreen(
                        onOpenBook = { book ->
                            RecentReadingStore.recordBook(appContext, book)
                            pushRoute(Route.Reader(book))
                        },
                        onOpenSettings = { tab = 4 },
                        onAddBook = { booksFabExpanded = true },
                        reloadKey = shelfReload,
                        query = shelfQuery,
                        onQueryChange = { shelfQuery = it },
                    )
                    1 -> MangaScreen(
                        onOpenSeries = { pushRoute(Route.MangaSeries(it)) },
                        pagerState = mangaPagerState,
                        libraryQuery = mangaQuery,
                        remoteOpen = mangaRemoteOpen,
                        remoteQuery = mangaRemoteQuery,
                        remoteTick = mangaRemoteTick,
                        reloadKey = mangaReload,
                    )
                    2 -> PapersScreen(
                        onOpenPdf = { file, title -> pushRoute(Route.Paper(file, title)) },
                        query = papersQuery,
                        onQueryChange = { papersQuery = it },
                        submitTick = papersSubmitTick,
                    )
                    3 -> RssScreen(onOpenFeed = { pushRoute(Route.FeedPosts(it.url)) }, addTick = rssAddTick)
                    else -> SettingsTab(page = settingsSubPage, onPageChange = { settingsPageName = it?.name })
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
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(ereaderAwareShape(RoundedCornerShape(50)))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 4.dp),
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
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }
        Surface(
            shape = ereaderAwareShape(RoundedCornerShape(16.dp)),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = if (ServerConfig.ereaderMode) 0.dp else 3.dp,
            tonalElevation = 1.dp,
        ) {
            Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
            }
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
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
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
                        .heightIn(min = 56.dp)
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
                        style = MaterialTheme.typography.labelMedium,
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
            delay(if (com.nightstand.app.data.ServerConfig.ereaderMode) 0 else 260)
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
        modifier = modifier
            .height(48.dp)
            .semantics { contentDescription = placeholder }
            .then(if (onClose != null) Modifier.focusRequester(focusRequester) else Modifier),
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
                    IconButton(onClick = onSubmit) {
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

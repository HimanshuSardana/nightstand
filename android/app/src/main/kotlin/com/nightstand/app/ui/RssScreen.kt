package com.nightstand.app.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RssFeed
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.draw.clip
import coil3.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import com.nightstand.app.data.ArticleBlock
import com.nightstand.app.data.ArticleFetcher
import com.nightstand.app.data.InlineRun
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.graphics.toArgb
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nightstand.app.data.RssApi
import com.nightstand.app.data.RssFeed
import com.nightstand.app.data.RssPost
import com.nightstand.app.data.RssStore
import com.nightstand.app.data.ServerConfig
import com.nightstand.app.data.normalizeFeedUrl
import kotlinx.coroutines.launch

@Composable
fun RssScreen(onOpenArticle: (RssPost) -> Unit) {
    val feeds = RssStore.feeds
    var selectedUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var posts by remember { mutableStateOf<List<RssPost>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var refreshKey by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(feeds) {
        if (selectedUrl == null || feeds.none { it.url == selectedUrl }) {
            selectedUrl = feeds.firstOrNull()?.url
        }
    }

    LaunchedEffect(selectedUrl, refreshKey) {
        val url = selectedUrl ?: return@LaunchedEffect
        loading = true
        failure = null
        try {
            val (title, fetched) = RssApi.fetchFeed(url)
            val feedTitle = feeds.firstOrNull { it.url == url }?.title?.ifBlank { title ?: url } ?: (title ?: url)
            if (!title.isNullOrBlank()) RssStore.rename(url, title)
            posts = fetched.map { it.copy(feedTitle = feedTitle, scrapeFull = feeds.firstOrNull { f -> f.url == url }?.scrapeFull ?: false) }
        } catch (e: Exception) {
            failure = e.message ?: "could not load this feed"
        } finally {
            loading = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        ) {
            Text(
                "Feeds",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { refreshKey++ }, enabled = !loading && selectedUrl != null) {
                Icon(Icons.Filled.Refresh, contentDescription = "Refresh feed")
            }
            IconButton(onClick = { showAdd = true }) {
                Icon(Icons.Filled.Add, contentDescription = "Add feed")
            }
        }

        if (feeds.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    Icons.Filled.RssFeed,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(40.dp),
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    "No feeds yet",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Add an RSS or Atom feed URL to follow its posts here.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = { showAdd = true }) { Text("Add a feed") }
            }
        } else {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(feeds, key = { it.url }) { feed ->
                    FilterChip(
                        selected = selectedUrl == feed.url,
                        onClick = { selectedUrl = feed.url },
                        label = { Text(feed.title.ifBlank { feed.url }, maxLines = 1) },
                        trailingIcon = {
                            IconButton(
                                onClick = {
                                    RssStore.remove(feed.url)
                                    if (selectedUrl == feed.url) {
                                        selectedUrl = null
                                        posts = emptyList()
                                    }
                                },
                                modifier = Modifier.size(20.dp),
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = "Remove feed", modifier = Modifier.size(16.dp))
                            }
                        },
                    )
                }
            }

            when {
                loading && posts.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                failure != null && posts.isEmpty() -> Column(
                    modifier = Modifier.fillMaxSize().padding(32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        "This feed could not be loaded",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(failure ?: "", color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(16.dp))
                    OutlinedButton(onClick = { refreshKey++ }) { Text("Try again") }
                }
                posts.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        if (loading) "Loading posts…" else "No posts in this feed yet.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> PullToRefreshBox(
                    isRefreshing = loading,
                    onRefresh = { refreshKey++ },
                    modifier = Modifier.fillMaxSize(),
                ) {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (failure != null) {
                        item {
                            Text(
                                failure ?: "",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    items(posts, key = { it.link.ifBlank { it.title } }) { post ->
                        PostCard(post, onClick = { onOpenArticle(post) })
                    }
                }
                }
            }
        }
    }

    if (showAdd) {
        var urlText by remember { mutableStateOf("") }
        var scrapeFull by remember { mutableStateOf(false) }
        var adding by remember { mutableStateOf(false) }
        var addError by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { if (!adding) showAdd = false },
            title = { Text("Add a feed") },
            text = {
                Column {
                    OutlinedTextField(
                        value = urlText,
                        onValueChange = {
                            urlText = it
                            addError = null
                        },
                        label = { Text("Feed URL") },
                        supportingText = {
                            Text(addError ?: "RSS or Atom feed address")
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Scrape full articles", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Fetch each post's full content to read in the app",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = scrapeFull, onCheckedChange = { scrapeFull = it }, enabled = !adding)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !adding && urlText.isNotBlank(),
                    onClick = {
                        adding = true
                        val url = normalizeFeedUrl(urlText)
                        scope.launch {
                            try {
                                val (title, _) = RssApi.fetchFeed(url)
                                RssStore.add(RssFeed(url, title ?: url, scrapeFull))
                                selectedUrl = url
                                showAdd = false
                            } catch (e: Exception) {
                                addError = e.message ?: "could not load that feed"
                            } finally {
                                adding = false
                            }
                        }
                    },
                ) { Text(if (adding) "Adding…" else "Add") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }, enabled = !adding) { Text("Cancel") } },
        )
    }
}

@Composable
private fun PostCard(post: RssPost, onClick: () -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                post.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            val byline = listOfNotNull(
                post.feedTitle.ifBlank { null },
                post.author.ifBlank { null },
                post.dateText.ifBlank { null },
            ).joinToString(" · ")
            if (byline.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    byline,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (post.description.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    post.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun RssArticleScreen(post: RssPost, onBack: () -> Unit) {
    val context = LocalContext.current
    BackHandler { onBack() }
    val theme = currentReaderTheme()
    var articleBlocks by remember(post.link) { mutableStateOf<List<ArticleBlock>?>(null) }
    var loadingArticle by remember(post.link) { mutableStateOf(false) }
    LaunchedEffect(post.link, post.scrapeFull) {
        if (post.scrapeFull && post.link.isNotBlank()) {
            loadingArticle = true
            articleBlocks = runCatching { ArticleFetcher.fetchArticle(post.link) }.getOrNull()
            loadingArticle = false
        }
    }
    Column(
        Modifier
            .fillMaxSize()
            .background(theme.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = theme.ink)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    post.feedTitle.ifBlank { "Article" },
                    style = MaterialTheme.typography.titleMedium,
                    color = theme.ink,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = listOfNotNull(post.author.ifBlank { null }, post.dateText.ifBlank { null })
                    .joinToString(" · ")
                if (subtitle.isNotBlank()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = theme.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (post.link.isNotBlank()) {
                IconButton(onClick = {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(post.link)))
                    }
                }) {
                    Icon(Icons.Filled.OpenInNew, "Open original", tint = theme.ink)
                }
            }
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 12.dp),
        ) {
            Text(
                post.title,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 26.sp,
                    lineHeight = 34.sp,
                    color = theme.ink,
                ),
            )
            Spacer(Modifier.height(16.dp))
            val blocks = articleBlocks
            if (blocks != null && blocks.isNotEmpty()) {
                ArticleContent(blocks, theme, ServerConfig.rssFontScale, ServerConfig.rssSerif)
            } else {
                if (loadingArticle) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "Loading full article…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = theme.muted,
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                }
                Text(
                    post.description.ifBlank { "No article text is included in this feed. Open the original to read it." },
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontFamily = if (ServerConfig.rssSerif) FontFamily.Serif else MaterialTheme.typography.bodyLarge.fontFamily,
                        fontSize = (19 * ServerConfig.rssFontScale).sp,
                        lineHeight = (31 * ServerConfig.rssFontScale * ServerConfig.rssLineScale).sp,
                        color = theme.ink.copy(alpha = 0.92f),
                    ),
                    textAlign = TextAlign.Start,
                )
            }
            Spacer(Modifier.height(32.dp))
            if (post.link.isNotBlank()) {
                Button(
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(post.link)))
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Open original article")
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}


@Composable
private fun ArticleContent(
    blocks: List<ArticleBlock>,
    theme: ReaderTheme,
    scale: Float,
    serif: Boolean,
) {
    val bodyFamily = if (serif) FontFamily.Serif else MaterialTheme.typography.bodyLarge.fontFamily
    androidx.compose.foundation.text.selection.SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            var orderedIndex = 0
            blocks.forEach { block ->
                if (block !is ArticleBlock.ListItem || !block.ordered) orderedIndex = 0
                when (block) {
                    is ArticleBlock.Heading -> {
                        val size = when (block.level) {
                            1 -> 28.sp
                            2 -> 24.sp
                            3 -> 21.sp
                            else -> 19.sp
                        }
                        Text(
                            block.text,
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontFamily = bodyFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = (size.value * scale).sp,
                                lineHeight = (size.value * 1.3f * scale).sp,
                                color = theme.ink,
                            ),
                        )
                    }
                    is ArticleBlock.Paragraph -> {
                        RichText(
                            runs = block.runs,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontFamily = bodyFamily,
                                fontSize = (19 * scale).sp,
                                lineHeight = (31 * scale * ServerConfig.rssLineScale).sp,
                                color = theme.ink.copy(alpha = 0.92f),
                            ),
                            theme = theme,
                            scale = scale,
                        )
                    }
                    is ArticleBlock.Quote -> {
                        Row {
                            Box(
                                Modifier
                                    .width(3.dp)
                                    .height(48.dp)
                                    .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(50)),
                            )
                            Spacer(Modifier.width(14.dp))
                            RichText(
                                runs = block.runs,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontFamily = bodyFamily,
                                    fontStyle = FontStyle.Italic,
                                    fontSize = (19 * scale).sp,
                                    lineHeight = (30 * scale * ServerConfig.rssLineScale).sp,
                                    color = theme.ink.copy(alpha = 0.8f),
                                ),
                                theme = theme,
                                scale = scale,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    is ArticleBlock.CodeBlock -> {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                block.code,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                ),
                                modifier = Modifier
                                    .horizontalScroll(rememberScrollState())
                                    .padding(14.dp),
                            )
                        }
                    }
                    is ArticleBlock.Math -> {
                        MathWebView(
                            tex = block.tex,
                            display = block.display,
                            inkHex = inkHex(theme.ink),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    is ArticleBlock.Image -> {
                        Column {
                            AsyncImage(
                                model = block.url,
                                contentDescription = block.alt,
                                contentScale = ContentScale.FillWidth,
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)),
                            )
                            if (block.alt.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    block.alt,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = theme.muted,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                    is ArticleBlock.ListItem -> {
                        Row {
                            Text(
                                if (block.ordered) "${++orderedIndex}." else "•",
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontFamily = bodyFamily,
                                    fontSize = (19 * scale).sp,
                                    color = theme.ink.copy(alpha = 0.92f),
                                ),
                            )
                            Spacer(Modifier.width(10.dp))
                            RichText(
                                runs = block.runs,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontFamily = bodyFamily,
                                    fontSize = (19 * scale).sp,
                                    lineHeight = 30.sp,
                                    color = theme.ink.copy(alpha = 0.92f),
                                ),
                                theme = theme,
                                scale = scale,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun annotatedRuns(runs: List<InlineRun>) = buildAnnotatedString {
    val primary = MaterialTheme.colorScheme.primary
    val codeBg = MaterialTheme.colorScheme.surfaceContainerHighest
    runs.forEach { run ->
        val style = SpanStyle(
            fontWeight = if (run.bold) FontWeight.Bold else null,
            fontStyle = if (run.italic) FontStyle.Italic else null,
            fontFamily = if (run.code) FontFamily.Monospace else null,
            background = if (run.code) codeBg else androidx.compose.ui.graphics.Color.Unspecified,
        )
        pushStyle(style)
        if (run.linkUrl != null) {
            pushLink(
                LinkAnnotation.Url(
                    url = run.linkUrl,
                    styles = TextLinkStyles(
                        style = SpanStyle(color = primary, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline),
                    ),
                ),
            )
            append(run.text)
            pop()
        } else {
            append(run.text)
        }
        pop()
    }
}


private fun inkHex(color: androidx.compose.ui.graphics.Color): String =
    "#%06X".format(color.toArgb() and 0xFFFFFF)

@Composable
private fun RichText(
    runs: List<InlineRun>,
    style: androidx.compose.ui.text.TextStyle,
    theme: ReaderTheme,
    scale: Float,
    modifier: Modifier = Modifier,
) {
    val mathIndexes = runs.withIndex().filter { it.value.math }
    if (mathIndexes.isEmpty()) {
        Text(annotatedRuns(runs), style = style, modifier = modifier)
        return
    }
    val fontSize = style.fontSize.value.takeIf { it.isFinite() && it > 0f } ?: (19f * scale)
    val annotated = buildAnnotatedString {
        runs.forEachIndexed { index, run ->
            if (run.math) {
                appendInlineContent(id = "math-$index", alternateText = run.text)
            } else {
                val runStyle = SpanStyle(
                    fontWeight = if (run.bold) FontWeight.Bold else null,
                    fontStyle = if (run.italic) androidx.compose.ui.text.font.FontStyle.Italic else null,
                    fontFamily = if (run.code) FontFamily.Monospace else null,
                )
                pushStyle(runStyle)
                append(run.text)
                pop()
            }
        }
    }
    val inlineContent = mathIndexes.associate { (index, run) ->
        val widthSp = (run.text.length * fontSize * 0.52f + 12f).coerceIn(28f, 300f)
        "math-$index" to InlineTextContent(
            placeholder = Placeholder(
                width = widthSp.sp,
                height = (fontSize * 1.5f).sp,
                placeholderVerticalAlign = PlaceholderVerticalAlign.AboveBaseline,
            ),
        ) {
            MathWebView(tex = run.text, display = false, inkHex = inkHex(theme.ink), modifier = Modifier.fillMaxSize())
        }
    }
    Text(annotated, style = style, modifier = modifier, inlineContent = inlineContent)
}

@Composable
private fun MathWebView(tex: String, display: Boolean, inkHex: String, modifier: Modifier = Modifier) {
    var heightDp by remember(tex, display) { mutableStateOf(if (display) 72.dp else 28.dp) }
    val html = remember(tex, display, inkHex) {
        val escaped = org.json.JSONObject.quote(tex)
        """<!DOCTYPE html><html><head><meta name="viewport" content="width=device-width, initial-scale=1">
<link rel="stylesheet" href="https://cdn.jsdelivr.net/npm/katex@0.16.11/dist/katex.min.css">
<style>body{margin:0;background:transparent;color:$inkHex;font-size:19px;text-align:${if (display) "center" else "left"}}.katex{color:$inkHex}</style>
</head><body><span id="t">$escaped</span>
<script src="https://cdn.jsdelivr.net/npm/katex@0.16.11/dist/katex.min.js"></script>
<script>try{katex.render($escaped,document.getElementById('t'),{displayMode:$display,throwOnError:false});}catch(e){}</script>
</body></html>"""
    }
    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                setBackgroundColor(0)
                isVerticalScrollBarEnabled = false
                isHorizontalScrollBarEnabled = false
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String) {
                        view.evaluateJavascript("document.body ? document.body.scrollHeight : 0") { result ->
                            val px = result?.toFloatOrNull() ?: 0f
                            if (px > 0f) {
                                val dp = px / resources.displayMetrics.density
                                heightDp = dp.dp.coerceIn(24.dp, 360.dp)
                            }
                        }
                    }
                }
                loadDataWithBaseURL("https://cdn.jsdelivr.net/", html, "text/html", "UTF-8", null)
            }
        },
        modifier = if (display) modifier.height(heightDp) else modifier,
    )
}

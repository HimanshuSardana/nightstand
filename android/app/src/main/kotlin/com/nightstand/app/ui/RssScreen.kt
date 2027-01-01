@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.nightstand.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Check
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
import androidx.compose.material3.LoadingIndicator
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
fun RssScreen(onOpenFeed: (RssFeed) -> Unit, addTick: Int = 0) {
    val feeds = RssStore.feeds
    var showAdd by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var pendingRemove by remember { mutableStateOf<RssFeed?>(null) }
    LaunchedEffect(Unit) {
        RssStore.ensureLoaded()
    }
    LaunchedEffect(addTick) {
        if (addTick > 0) showAdd = true
    }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize()) {
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                scope.launch {
                    refreshing = true
                    RssStore.refresh()
                    refreshing = false
                }
            },
            modifier = Modifier.fillMaxSize(),
        ) {
            if (feeds.isEmpty()) {
                LazyColumn(Modifier.fillMaxSize()) {
                    item {
                        Column(
                            modifier = Modifier.fillParentMaxSize().padding(32.dp),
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
                        }
                    }
                }
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxSize().widthIn(max = 680.dp),
                ) {
                    items(feeds, key = { it.url }) { feed ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(ereaderAwareShape(RoundedCornerShape(12.dp)))
                                    .clickable(role = Role.Button) { onOpenFeed(feed) },
                            ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(48.dp)
                                    .background(MaterialTheme.colorScheme.surfaceContainer, ereaderAwareShape(RoundedCornerShape(12.dp))),
                            ) {
                                Icon(
                                    Icons.Filled.RssFeed,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    feed.title.ifBlank { feed.url },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    feed.url,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            }
                            IconButton(onClick = { pendingRemove = feed }) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = "Remove feed",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
                }
            }
        }
    }
    pendingRemove?.let { feed ->
        ConfirmDeleteDialog(
            title = "Remove feed?",
            body = feed.title.ifBlank { feed.url },
            confirmLabel = "Remove",
            onConfirm = {
                pendingRemove = null
                scope.launch { runCatching { RssStore.remove(feed.url) } }
            },
            onDismiss = { pendingRemove = null },
        )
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .toggleable(
                                value = scrapeFull,
                                enabled = !adding,
                                role = Role.Switch,
                                onValueChange = { scrapeFull = it },
                            )
                            .padding(vertical = 4.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Scrape full articles", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Fetch each post's full content to read in the app",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = scrapeFull, onCheckedChange = null, enabled = !adding)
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
internal fun PostCard(post: RssPost, onClick: () -> Unit, onToggleRead: (() -> Unit)? = null) {
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
    ) {
        Column(
            Modifier
                .weight(1f)
                .clip(ereaderAwareShape(RoundedCornerShape(12.dp)))
                .clickable(role = Role.Button, onClick = onClick),
        ) {
            val readAlpha = if (post.read) 0.5f else 1f
            Text(
                post.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = readAlpha),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val byline = listOfNotNull(
                post.feedTitle.ifBlank { null },
                post.author.ifBlank { null },
                post.dateText.ifBlank { null },
            ).joinToString(" · ")
            if (byline.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    byline,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = readAlpha),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (post.description.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    post.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = readAlpha),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onToggleRead != null) {
            IconButton(onClick = onToggleRead) {
                Icon(
                    Icons.Filled.Check,
                    contentDescription = if (post.read) "Mark as unread" else "Mark as read",
                    tint = if (post.read) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
fun RssArticleScreen(post: RssPost, onBack: () -> Unit) {
    val context = LocalContext.current
    val theme = currentReaderTheme()
    var articleBlocks by remember(post.link) { mutableStateOf<List<ArticleBlock>?>(null) }
    var loadingArticle by remember(post.link) { mutableStateOf(false) }
    LaunchedEffect(post.link, post.scrapeFull) {
        if (post.scrapeFull && post.link.isNotBlank()) {
            loadingArticle = true
            articleBlocks = runCatching { ArticleFetcher.fetchArticle(context, post.link) }.getOrNull()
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
                    post.title,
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
        BoxWithConstraints(Modifier.fillMaxSize()) {
        val availableWidth = maxWidth
        val readingWidth = minOf(
            ServerConfig.readerPageWidthDp.dp,
            (availableWidth - 48.dp).coerceAtLeast(0.dp),
        )
        val horizontalPadding = ((availableWidth - readingWidth) / 2).coerceAtLeast(24.dp)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = horizontalPadding, vertical = 12.dp),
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
                        LoadingIndicator(Modifier.size(18.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "Loading full article…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = theme.muted,
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                }
                if (post.description.isNotBlank()) {
                    ArticleContent(
                        blocks = com.nightstand.app.data.ArticleFetcher.fallbackBlocks(post.description),
                        theme = theme,
                        scale = ServerConfig.rssFontScale,
                        serif = ServerConfig.rssSerif,
                    )
                } else {
                    Text(
                        "No article text is included in this feed. Open the original to read it.",
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontFamily = if (ServerConfig.rssSerif) FontFamily.Serif else MaterialTheme.typography.bodyLarge.fontFamily,
                            fontSize = (19 * ServerConfig.rssFontScale * ServerConfig.rssLineScale).sp,
                            lineHeight = (31 * ServerConfig.rssFontScale * ServerConfig.rssLineScale).sp,
                            color = theme.ink.copy(alpha = 0.92f),
                        ),
                        textAlign = TextAlign.Start,
                    )
                }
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
                                    .background(MaterialTheme.colorScheme.primary, ereaderAwareShape(RoundedCornerShape(50))),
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
                            shape = ereaderAwareShape(RoundedCornerShape(12.dp)),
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
                                contentDescription = null,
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
    var heightDp by remember(tex, display) { mutableStateOf(if (display) (56 + tex.length * 2).dp.coerceIn(64.dp, 220.dp) else 28.dp) }
    val html = remember(tex, display, inkHex) {
        val jsText = org.json.JSONObject.quote(tex)
        val htmlText = android.text.TextUtils.htmlEncode(tex)
        """<!DOCTYPE html><html><head><meta name="viewport" content="width=device-width, initial-scale=1">
<link rel="stylesheet" href="https://cdn.jsdelivr.net/npm/katex@0.16.11/dist/katex.min.css">
<style>body{margin:0;background:transparent;color:$inkHex;font-size:19px;text-align:${if (display) "center" else "left"}}.katex{color:$inkHex}.katex-display{overflow-x:auto;overflow-y:hidden;padding:0.2em 0}</style>
</head><body><span id="t">$htmlText</span>
<script src="https://cdn.jsdelivr.net/npm/katex@0.16.11/dist/katex.min.js"></script>
<script>try{katex.render($jsText,document.getElementById('t'),{displayMode:$display,throwOnError:false});}catch(e){}</script>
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
                        fun measure() {
                            view.evaluateJavascript("(document.getElementById('t')?.getBoundingClientRect()?.height ?: document.body?.scrollHeight ?: 0)") { result ->
                                val px = result?.toFloatOrNull() ?: 0f
                                if (px > 0f) {
                                    val dp = px / resources.displayMetrics.density
                                    heightDp = dp.dp.coerceIn(24.dp, 360.dp)
                                }
                            }
                        }
                        measure()
                        view.postDelayed({ measure() }, 300)
                        view.postDelayed({ measure() }, 700)
                        view.postDelayed({ measure() }, 1200)
                        view.postDelayed({ measure() }, 2000)
                        view.postDelayed({ measure() }, 3000)
                    }
                }
                loadDataWithBaseURL("https://cdn.jsdelivr.net/", html, "text/html", "UTF-8", null)
            }
        },
        modifier = (if (display) modifier.height(heightDp) else modifier)
            .semantics {
                contentDescription = "Math: $tex"
            },
    )
}

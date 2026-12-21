package com.nightstand.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nightstand.app.data.LibraryLayout
import com.nightstand.app.data.RssApi
import com.nightstand.app.data.RssFeed
import com.nightstand.app.data.RssPost
import com.nightstand.app.data.RssStore

private object FeedPostsCache {
    val posts = mutableMapOf<String, List<RssPost>>()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedPostsScreen(
    feedUrl: String,
    onBack: () -> Unit,
    onOpenArticle: (RssPost) -> Unit,
) {
    val feed: RssFeed? = RssStore.feeds.firstOrNull { it.url == feedUrl }
    val cachedPosts = FeedPostsCache.posts[feedUrl]
    var posts by remember(feedUrl) { mutableStateOf(cachedPosts ?: emptyList()) }
    var loading by remember(feedUrl) { mutableStateOf(false) }
    var failure by remember(feedUrl) { mutableStateOf<String?>(null) }
    var refreshKey by remember(feedUrl) { mutableStateOf(0) }

    LaunchedEffect(feedUrl, refreshKey) {
        if (refreshKey == 0 && cachedPosts != null) return@LaunchedEffect
        loading = true
        failure = null
        try {
            val (title, fetched) = RssApi.fetchFeed(feedUrl)
            val feedTitle = feed?.title?.ifBlank { title ?: feedUrl } ?: (title ?: feedUrl)
            if (!title.isNullOrBlank()) RssStore.rename(feedUrl, title)
            val mapped = fetched.map {
                it.copy(feedTitle = feedTitle, scrapeFull = feed?.scrapeFull ?: false)
            }
            posts = mapped
            FeedPostsCache.posts[feedUrl] = mapped
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = e.message ?: "could not load this feed"
        } finally {
            loading = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        feed?.title?.ifBlank { feedUrl } ?: feedUrl,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to feeds")
                    }
                },
                actions = {
                    IconButton(onClick = { refreshKey++ }, enabled = !loading) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh feed")
                    }
                },
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = loading,
            onRefresh = { refreshKey++ },
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            when {
                loading && posts.isEmpty() -> MangaSkeleton(LibraryLayout.List)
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
                else -> LazyColumn(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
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

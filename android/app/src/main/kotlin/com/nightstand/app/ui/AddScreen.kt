@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.nightstand.app.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LoadingIndicator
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
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.heightIn
import com.nightstand.app.data.Api
import com.nightstand.app.data.SearchResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun SearchBooksScreen(onBookAdded: () -> Unit) {
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<SearchResult>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var importingId by remember { mutableStateOf<String?>(null) }
    var importProgress by remember { mutableStateOf<Float?>(null) }
    var searchNonce by remember { mutableIntStateOf(0) }
    var page by remember { mutableIntStateOf(1) }
    var loadingMore by remember { mutableStateOf(false) }
    var hasMore by remember { mutableStateOf(true) }
    var moreFailure by remember { mutableStateOf<String?>(null) }

    fun runSearch() {
        val q = query.trim()
        if (q.isBlank() || loadingMore) return
        loading = true
        failure = null
        moreFailure = null
        hasMore = true
        keyboard?.hide()
        scope.launch {
            try {
                val (p, found) = Api.searchLibrary(q)
                page = p
                results = found.distinctBy { it.md5 + "|" + it.mirror }
                hasMore = found.isNotEmpty()
            } catch (e: Exception) {
                failure = e.message ?: "the search failed"
            } finally {
                loading = false
            }
        }
    }

    fun loadMore() {
        val q = query.trim()
        if (q.isBlank() || loading || loadingMore || !hasMore) return
        loadingMore = true
        moreFailure = null
        scope.launch {
            try {
                val (p, found) = Api.searchLibrary(q, page + 1)
                page = p
                if (found.isEmpty()) {
                    hasMore = false
                } else {
                    results = (results.orEmpty() + found).distinctBy { it.md5 + it.mirror }
                }
            } catch (e: Exception) {
                moreFailure = e.message ?: "could not load more results"
            } finally {
                loadingMore = false
            }
        }
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            ShelfSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = "Title, author, ISBN…",
                onSubmit = { searchNonce++; runSearch() },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        when {
            loading && results == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                LoadingIndicator(Modifier.size(40.dp))
            }
            failure != null && results == null -> Column(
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
                Text(
                    failure ?: "",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                OutlinedButton(onClick = { runSearch() }) { Text("Try again") }
            }
            results == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "Search Library Genesis",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            results!!.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "No results for that search.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> PullToRefreshBox(
                isRefreshing = loading,
                onRefresh = { runSearch() },
                modifier = Modifier.fillMaxSize(),
            ) {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (failure != null) {
                    item(key = "error") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                failure ?: "",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { failure = null }) { Text("Dismiss") }
                        }
                    }
                }
                itemsIndexed(
                    results!!,
                    key = { index, result -> "${result.md5}|${result.mirror}|$index" },
                ) { _, result ->
                    SearchResultRow(
                        result = result,
                        busy = importingId == result.md5,
                        progress = if (importingId == result.md5) importProgress else null,
                        enabled = importingId == null,
                        onImport = {
                            importingId = result.md5
                            importProgress = 0f
                            failure = null
                            scope.launch {
                                try {
                                    Api.importResult(result) { progress -> importProgress = progress }
                                    importingId = null
                                    importProgress = null
                                    onBookAdded()
                                } catch (e: Exception) {
                                    failure = e.message ?: "the import failed"
                                    importingId = null
                                    importProgress = null
                                }
                            }
                        },
                    )
                }
                item(key = "load-more") {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                    ) {
                        if (moreFailure != null) {
                            Text(
                                moreFailure ?: "",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                        when {
                            loadingMore -> LoadingIndicator(Modifier.size(32.dp))
                            hasMore -> FilledTonalButton(onClick = { loadMore() }) {
                                Text("Load more")
                            }
                            else -> Text(
                                "End of results",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun SearchResultRow(
    result: SearchResult,
    busy: Boolean,
    progress: Float?,
    enabled: Boolean,
    onImport: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                result.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val byline = listOfNotNull(
                result.author.ifBlank { null },
                result.year.ifBlank { null },
                result.format.uppercase().ifBlank { null },
                result.size.ifBlank { null },
                result.language.ifBlank { null },
            ).joinToString(" · ")
            if (byline.isNotBlank()) {
                Text(
                    byline,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        val canImport = enabled && result.mirror.isNotBlank() && result.md5.isNotBlank()
        OutlinedButton(
            onClick = { if (!busy && canImport) onImport() },
            enabled = canImport && !busy,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            modifier = Modifier.widthIn(min = 88.dp),
        ) {
            Box(
                modifier = Modifier.heightIn(min = 40.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (busy) {
                    val filled = (progress ?: 0f).coerceIn(0f, 1f)
                    if (filled > 0f) {
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
                        )
                    }
                    Text(
                        if (progress != null) "${(filled * 100).toInt()}%" else "Importing",
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                    )
                } else {
                    Text("Import", style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
            }
        }
    }
}

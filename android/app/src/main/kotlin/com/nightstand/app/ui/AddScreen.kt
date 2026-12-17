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
import com.nightstand.app.data.Api
import com.nightstand.app.data.SearchResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddScreen(onBookAdded: () -> Unit) {
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
    val tab = pagerState.currentPage
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize()) {
        TabRow(
            selectedTabIndex = tab,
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
            Tab(
                selected = tab == 0,
                onClick = { scope.launch { pagerState.animateScrollToPage(0) } },
                text = { Text("Upload") },
                selectedContentColor = MaterialTheme.colorScheme.primary,
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Tab(
                selected = tab == 1,
                onClick = { scope.launch { pagerState.animateScrollToPage(1) } },
                text = { Text("Search Library") },
                selectedContentColor = MaterialTheme.colorScheme.primary,
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            if (page == 0) {
                UploadTab(onBookAdded)
            } else {
                SearchTab(onBookAdded)
            }
        }
    }
}

@Composable
private fun UploadTab(onBookAdded: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var added by remember { mutableStateOf<String?>(null) }

    fun fileNameFor(uri: Uri): String {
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

    fun mimeFor(context: Context, uri: Uri, name: String): String {
        val resolved = context.contentResolver.getType(uri)
        if (!resolved.isNullOrBlank() && resolved != "application/octet-stream") return resolved
        return if (name.endsWith(".epub", ignoreCase = true)) "application/epub+zip" else "application/pdf"
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = true
            failure = null
            added = null
            scope.launch {
                val temp = File(context.cacheDir, "upload-${System.currentTimeMillis()}")
                try {
                    val book = withContext(Dispatchers.IO) {
                        val name = fileNameFor(uri)
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            temp.outputStream().use { output -> input.copyTo(output) }
                        } ?: error("could not read the selected file")
                        val mime = mimeFor(context, uri, name)
                        Api.uploadBook(temp, mime, name)
                    }
                    added = book.title
                } catch (e: Exception) {
                    failure = e.message ?: "the upload failed"
                } finally {
                    temp.delete()
                    busy = false
                }
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(24.dp)) {
        Text(
            "Add a book",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Pick a PDF or EPUB from the phone. It is sent to the Nightstand server and appears on the shelf.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = {
                launcher.launch(arrayOf("application/pdf", "application/epub+zip", "application/octet-stream"))
            },
            enabled = !busy,
        ) {
            Text(if (busy) "Uploading…" else "Choose a file")
        }
        if (busy) {
            Spacer(Modifier.height(20.dp))
            LoadingIndicator(Modifier.size(40.dp))
        }
        failure?.let {
            Spacer(Modifier.height(16.dp))
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
        added?.let { title ->
            Spacer(Modifier.height(16.dp))
            Text(
                "Added \"$title\"",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = onBookAdded) { Text("Go to the shelf") }
        }
    }
}

@Composable
private fun SearchTab(onBookAdded: () -> Unit) {
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<SearchResult>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var importingId by remember { mutableStateOf<String?>(null) }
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
                results = found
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

    Column(Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Title, author, ISBN…") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { searchNonce++; runSearch() }),
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = { searchNonce++; runSearch() },
                enabled = !loading,
            ) {
                Icon(Icons.Filled.Search, contentDescription = "Search")
            }
        }
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                LoadingIndicator(Modifier.size(40.dp))
            }
            failure != null -> Column(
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
                items(results!!, key = { it.md5 + it.mirror }) { result ->
                    SearchResultRow(
                        result = result,
                        busy = importingId == result.md5,
                        enabled = importingId == null,
                        onImport = {
                            importingId = result.md5
                            failure = null
                            scope.launch {
                                try {
                                    Api.importResult(result)
                                    importingId = null
                                    onBookAdded()
                                } catch (e: Exception) {
                                    failure = e.message ?: "the import failed"
                                    importingId = null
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
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = onImport,
            enabled = enabled && result.mirror.isNotBlank() && result.md5.isNotBlank(),
        ) {
            Text(if (busy) "Importing…" else "Import")
        }
    }
}

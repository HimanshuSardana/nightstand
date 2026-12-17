package com.nightstand.app.ui

import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nightstand.app.data.ArxivApi
import com.nightstand.app.data.ArxivPaper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun PapersScreen(onOpenPdf: (file: File, title: String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<ArxivPaper>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    val downloading = remember { mutableStateMapOf<String, Float?>() }

    fun runSearch() {
        val q = query.trim()
        if (q.isBlank()) return
        loading = true
        failure = null
        keyboard?.hide()
        scope.launch {
            try {
                results = ArxivApi.search(q)
            } catch (e: Exception) {
                failure = e.message ?: "the search failed"
            } finally {
                loading = false
            }
        }
    }

    fun openPaper(paper: ArxivPaper) {
        if (downloading.containsKey(paper.id)) return
        downloading[paper.id] = null
        scope.launch {
            try {
                val dir = File(context.filesDir, "papers")
                val dest = File(dir, "${paper.id.replace("/", "_")}.pdf")
                val file = withContext(Dispatchers.IO) {
                    ArxivApi.downloadPdf(paper, dest) { progress ->
                        scope.launch { downloading[paper.id] = progress }
                    }
                }
                onOpenPdf(file, paper.title)
            } catch (e: Exception) {
                failure = e.message ?: "the download failed"
            } finally {
                downloading.remove(paper.id)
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
                placeholder = { Text("Search arXiv") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { runSearch() }, enabled = !loading) {
                Icon(Icons.Filled.Search, contentDescription = "Search arXiv")
            }
        }
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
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
                Text(failure ?: "", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            results == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "Search arXiv for research papers",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            results!!.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "No papers found for that search.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> PullToRefreshBox(
                isRefreshing = loading,
                onRefresh = { if (query.isNotBlank()) runSearch() },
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
                items(results!!, key = { it.id }) { paper ->
                    PaperCard(
                        paper = paper,
                        downloadProgress = downloading[paper.id],
                        downloading = downloading.containsKey(paper.id),
                        onDownload = { openPaper(paper) },
                        onOpenExternal = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(paper.absUrl)))
                            }
                        },
                    )
                }
            }
            }
        }
    }
}

@Composable
private fun PaperCard(
    paper: ArxivPaper,
    downloadProgress: Float?,
    downloading: Boolean,
    onDownload: () -> Unit,
    onOpenExternal: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                paper.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            val byline = listOfNotNull(
                paper.authors.take(3).joinToString(", ").ifBlank { null },
                paper.published.ifBlank { null },
                paper.categories.firstOrNull(),
                "arXiv:${paper.id}",
            ).joinToString(" · ")
            Text(
                byline,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (paper.summary.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    paper.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = onDownload, enabled = !downloading) {
                    if (downloading) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            downloadProgress?.let { "${(it * 100).toInt()}%" } ?: "Downloading…",
                        )
                    } else {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Read PDF")
                    }
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onOpenExternal, enabled = paper.absUrl.isNotBlank()) {
                    Icon(Icons.Filled.OpenInNew, contentDescription = "Open on arXiv")
                }
            }
        }
    }
}

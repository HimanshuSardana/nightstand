@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.nightstand.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import com.nightstand.app.data.LibraryLayout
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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.semantics.Role
import com.nightstand.app.data.ArxivApi
import com.nightstand.app.data.ArxivPaper
import com.nightstand.app.data.PapersStore
import com.nightstand.app.data.SavedPaper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private object PapersCache {
    var synced = false
    var lastSubmitTick = 0
    var results: List<ArxivPaper>? = null
}

@Composable
fun PapersScreen(
    onOpenPdf: (file: File, title: String) -> Unit,
    query: String,
    onQueryChange: (String) -> Unit,
    submitTick: Int,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    var results by remember { mutableStateOf(PapersCache.results) }
    var loading by remember { mutableStateOf(false) }
    var refreshingSaved by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    val downloading = remember { mutableStateMapOf<String, Float?>() }
    var pendingDelete by remember { mutableStateOf<SavedPaper?>(null) }

    suspend fun syncSaved() {
        PapersStore.refresh()
        val missing = PapersStore.entries.filter { it.title == it.id }.map { it.id }
        if (missing.isNotEmpty()) {
            val papers = runCatching { ArxivApi.fetchByIds(missing) }.getOrDefault(emptyMap())
            papers.values.forEach { paper ->
                runCatching {
                    PapersStore.updateMeta(
                        paper.id,
                        paper.title,
                        paper.authors.take(3).joinToString(", "),
                        paper.published,
                    )
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        if (!PapersCache.synced) {
            PapersCache.synced = true
            syncSaved()
        }
    }

    fun runSearch() {
        val q = query.trim()
        if (q.isBlank()) return
        loading = true
        failure = null
        keyboard?.hide()
        scope.launch {
            try {
                results = ArxivApi.search(q)
                PapersCache.results = results
            } catch (e: Exception) {
                failure = e.message ?: "the search failed"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(submitTick) {
        if (submitTick > 0 && query.isNotBlank() && PapersCache.lastSubmitTick != submitTick) {
            PapersCache.lastSubmitTick = submitTick
            runSearch()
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
                PapersStore.save(paper, file)
                onOpenPdf(file, paper.title)
            } catch (e: Exception) {
                failure = e.message ?: "the download failed"
            } finally {
                downloading.remove(paper.id)
            }
        }
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        when {
            loading -> MangaSkeleton(LibraryLayout.List)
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
                Spacer(Modifier.height(16.dp))
                androidx.compose.material3.OutlinedButton(onClick = { if (query.isNotBlank()) runSearch() }) {
                    Text("Try again")
                }
            }
            results == null -> {
                val saved = PapersStore.entries
                if (saved.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            "Search arXiv for research papers",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    PullToRefreshBox(
                        isRefreshing = refreshingSaved,
                        onRefresh = {
                            scope.launch {
                                refreshingSaved = true
                                syncSaved()
                                refreshingSaved = false
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                        LazyColumn(
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxSize().widthIn(max = 680.dp),
                        ) {
                            item {
                                Text(
                                    "Saved papers",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(bottom = 2.dp),
                                )
                            }
                            items(saved, key = { it.id }) { entry ->
                                SavedPaperRow(
                                    entry = entry,
                                    onOpen = {
                                        if (!downloading.containsKey(entry.id)) {
                                            downloading[entry.id] = null
                                            scope.launch {
                                                try {
                                                    val file = PapersStore.ensureFile(entry)
                                                    onOpenPdf(file, entry.title)
                                                } catch (e: Exception) {
                                                    failure = e.message ?: "the download failed"
                                                } finally {
                                                    downloading.remove(entry.id)
                                                }
                                            }
                                        }
                                    },
                                    onDelete = { pendingDelete = entry },
                                )
                            }
                        }
                        }
                    }
                }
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
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize().widthIn(max = 680.dp),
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

    pendingDelete?.let { entry ->
        ConfirmDeleteDialog(
            title = "Remove saved paper?",
            body = entry.title,
            confirmLabel = "Remove",
            onConfirm = {
                pendingDelete = null
                scope.launch {
                    runCatching { PapersStore.remove(entry.id) }
                        .onFailure { failure = it.message ?: "could not remove the paper" }
                }
            },
            onDismiss = { pendingDelete = null },
        )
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
                .clickable(role = Role.Button, onClick = onDownload),
        ) {
            Text(
                paper.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val byline = listOfNotNull(
                paper.authors.take(3).joinToString(", ").ifBlank { null },
                paper.published.ifBlank { null },
                paper.categories.firstOrNull(),
                "arXiv:${paper.id}",
            ).joinToString(" · ")
            Spacer(Modifier.height(3.dp))
            Text(
                byline,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (paper.summary.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    paper.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            if (downloading) {
                LoadingIndicator(Modifier.size(22.dp))
                Spacer(Modifier.height(4.dp))
                Text(
                    downloadProgress?.let { "${(it * 100).toInt()}%" } ?: "…",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                IconButton(onClick = onDownload) {
                    Icon(
                        Icons.Filled.Download,
                        contentDescription = "Download and read",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            IconButton(onClick = onOpenExternal, enabled = paper.absUrl.isNotBlank()) {
                Icon(
                    Icons.Filled.OpenInNew,
                    contentDescription = "Open on arXiv",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}


@Composable
private fun SavedPaperRow(
    entry: SavedPaper,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
) {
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
                .clickable(role = Role.Button, onClick = onOpen),
        ) {
            Text(
                entry.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val byline = listOfNotNull(
                entry.authors.ifBlank { null },
                entry.published.ifBlank { null },
                "arXiv:${entry.id}",
            ).joinToString(" · ")
            Spacer(Modifier.height(3.dp))
            Text(
                byline,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onDelete) {
            Icon(
                Icons.Filled.Delete,
                contentDescription = "Remove saved paper",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

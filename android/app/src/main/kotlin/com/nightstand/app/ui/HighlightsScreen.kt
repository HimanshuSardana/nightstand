package com.nightstand.app.ui

import android.widget.Toast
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nightstand.app.data.Api
import com.nightstand.app.data.Book
import com.nightstand.app.data.Highlight
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

private data class BookHighlights(
    val book: Book,
    val highlights: List<Highlight>,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HighlightsScreen(
    onBack: () -> Unit,
    onOpenHighlight: (Book, Highlight) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val reducedMotion = rememberReducedMotion()
    var groups by remember { mutableStateOf<List<BookHighlights>?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var pendingDelete by remember { mutableStateOf<Highlight?>(null) }

    LaunchedEffect(reloadKey) {
        if (groups == null) failure = null
        val result = runCatching {
            val books = Api.listBooks()
            coroutineScope {
                books.map { book ->
                    async { BookHighlights(book, Api.listHighlights(book.id)) }
                }.awaitAll()
            }.filter { it.highlights.isNotEmpty() }
        }
        result
            .onSuccess { loaded ->
                groups = loaded
                failure = null
            }
            .onFailure { error ->
                val message = error.message ?: "the highlights could not be read"
                if (groups == null) {
                    failure = message
                } else {
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                }
            }
    }

    fun deleteHighlight(highlight: Highlight) {
        scope.launch {
            runCatching { Api.deleteHighlight(highlight.id) }
                .onSuccess {
                    groups = groups?.mapNotNull { group ->
                        if (group.book.id != highlight.bookId) {
                            group
                        } else {
                            val remaining = group.highlights.filterNot { it.id == highlight.id }
                            if (remaining.isEmpty()) null else group.copy(highlights = remaining)
                        }
                    }.orEmpty()
                }
                .onFailure { error ->
                    Toast.makeText(
                        context,
                        error.message ?: "could not delete the highlight",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Highlights") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { reloadKey++ }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh highlights")
                    }
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentAlignment = Alignment.TopCenter,
        ) {
            val loaded = groups
            when {
                failure != null && loaded == null -> {
                    CenteredHighlightsMessage(
                        title = "Highlights could not be loaded",
                        body = failure ?: "",
                        action = "Try again",
                        onAction = { reloadKey++ },
                    )
                }
                loaded == null -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        LoadingIndicator(Modifier.size(48.dp))
                    }
                }
                loaded.isEmpty() -> {
                    CenteredHighlightsMessage(
                        title = "No highlights yet",
                        body = "Select text in a PDF or EPUB and tap Highlight to keep a line here.",
                    )
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.responsiveListWidth(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        loaded.forEach { group ->
                            item(key = "book:${group.book.id}") {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 14.dp, bottom = 4.dp, start = 4.dp, end = 4.dp),
                                ) {
                                    Text(
                                        text = group.book.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = "${group.highlights.size} " +
                                            if (group.highlights.size == 1) "highlight" else "highlights",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            items(group.highlights, key = { "highlight:${it.id}" }) { highlight ->
                                HighlightRow(
                                    highlight = highlight,
                                    onClick = { onOpenHighlight(group.book, highlight) },
                                    onDelete = { pendingDelete = highlight },
                                    modifier = nightstandAnimateItem(reducedMotion),
                                )
                            }
                        }
                        item { Spacer(Modifier.height(16.dp)) }
                    }
                }
            }
        }
    }

    pendingDelete?.let { highlight ->
        ConfirmDeleteDialog(
            title = "Delete highlight?",
            body = highlight.text.ifBlank { "This highlight" }.take(180),
            confirmLabel = "Delete",
            onConfirm = {
                pendingDelete = null
                deleteHighlight(highlight)
            },
            onDismiss = { pendingDelete = null },
        )
    }
}

@Composable
private fun HighlightRow(
    highlight: Highlight,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.Top,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.Top,
            modifier = Modifier
                .weight(1f)
                .clip(ereaderAwareShape(RoundedCornerShape(12.dp)))
                .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick),
        ) {
        Box(
            modifier = Modifier
                .padding(top = 5.dp)
                .size(10.dp)
                .clip(CircleShape)
                .background(highlightColor(highlight.color))
                .semantics {
                    contentDescription = "${highlight.color.replaceFirstChar { it.uppercase() }} highlight"
                },
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = highlight.text.ifBlank { "Highlight" },
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            if (highlight.note.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = highlight.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        }
        IconButton(onClick = onDelete) {
            Icon(
                Icons.Filled.Delete,
                contentDescription = "Delete highlight",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun CenteredHighlightsMessage(
    title: String,
    body: String,
    action: String? = null,
    onAction: () -> Unit = {},
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (action != null) {
            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = onAction) { Text(action) }
        }
    }
}

package com.nightstand.app.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring

import androidx.compose.ui.text.style.TextAlign

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.LoadingIndicator
import com.nightstand.app.data.BookInfoData
import coil3.compose.AsyncImage
import com.nightstand.app.data.Api
import com.nightstand.app.data.Book
import com.nightstand.app.data.BooksStore
import com.nightstand.app.data.LibraryLayout
import com.nightstand.app.data.NetworkStatus
import com.nightstand.app.data.OfflineState
import com.nightstand.app.data.ServerConfig
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun ShelfScreen(
    onOpenBook: (Book) -> Unit,
    onAddBook: () -> Unit,
    onOpenSettings: () -> Unit = {},
    reloadKey: Int = 0,
    query: String = "",
    onQueryChange: (String) -> Unit = {},
) {
    val baseUrl = ServerConfig.baseUrl
    val offline = OfflineState.isOffline
    val context = LocalContext.current
    var books by remember {
        val initial = if (offline) BooksStore.downloadedCachedBooks() else BooksStore.cachedBooks()
        mutableStateOf<List<Book>?>(initial.ifEmpty { if (offline) emptyList() else null })
    }
    var failure by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<Book?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var selectedBook by remember { mutableStateOf<Book?>(null) }
    var infoBook by remember { mutableStateOf<Book?>(null) }
    var editingBook by remember { mutableStateOf<Book?>(null) }
    val scope = rememberCoroutineScope()
    val reducedMotion = rememberReducedMotion()

    suspend fun load() {
        val online = !ServerConfig.offlineMode && NetworkStatus.refresh(context)
        if (!online) {
            if (!NetworkStatus.connected) OfflineState.runtimeOffline = true
            books = BooksStore.downloadedCachedBooks()
            failure = null
            return
        }
        try {
            BooksStore.syncPending()
            val loaded = Api.listBooks()
            BooksStore.saveCachedBooks(loaded)
            OfflineState.runtimeOffline = false
            books = BooksStore.cachedBooks()
            failure = null
        } catch (e: Exception) {
            OfflineState.runtimeOffline = true
            val local = BooksStore.downloadedCachedBooks()
            books = local
            failure = if (local.isEmpty() && BooksStore.cachedBooks().isEmpty()) {
                e.message ?: "the shelf could not be read"
            } else {
                null
            }
        }
    }

    LaunchedEffect(baseUrl, reloadKey, ServerConfig.offlineMode) {
        load()
    }

    LaunchedEffect(offline) {
        if (offline) {
            books = BooksStore.downloadedCachedBooks()
            failure = null
        }
    }

    val visible = (books ?: emptyList())
        .filter { book ->
            query.isBlank() ||
                book.title.contains(query, ignoreCase = true) ||
                book.author.contains(query, ignoreCase = true)
        }
        .sortedByDescending { it.progress.updatedAt.orEmpty() }

    when {
        books == null && failure != null -> {
            val noServer = ServerConfig.baseUrl.isBlank() ||
                ServerConfig.baseUrl.contains("127.0.0.1") ||
                ServerConfig.baseUrl.contains("localhost")
            CenteredMessage(
                title = if (noServer) "No server reachable" else "The shelf could not be read",
                body = if (noServer) {
                    "The app is pointing at this phone (${ServerConfig.baseUrl.ifBlank { "no address set" }}). Set your Nightstand server's address in Settings."
                } else {
                    failure ?: ""
                },
                action = if (noServer) "Open Settings" else "Try again",
                onAction = {
                    if (noServer) onOpenSettings() else scope.launch { load() }
                },
            )
        }
        else -> AnimatedContent(
            targetState = books == null,
            transitionSpec = {
                fadeIn(tween(200, easing = NightstandMotion.EaseOut)) togetherWith
                    fadeOut(tween(140, easing = NightstandMotion.EaseOut))
            },
            label = "booksLoad",
        ) { loading ->
            if (loading) {
                BooksSkeleton(ServerConfig.booksLayout)
            } else if (books!!.isEmpty()) {
                if (OfflineState.isOffline) {
                    CenteredMessage(
                        title = "No downloaded books",
                        body = if (ServerConfig.offlineMode) {
                            "Turn off Offline mode and open a book once to keep it on this phone."
                        } else {
                            "Books you open while online are kept on this phone. Go online to read them offline."
                        },
                        action = if (ServerConfig.offlineMode) "Go online" else "Try again",
                        onAction = {
                            if (ServerConfig.offlineMode) {
                                ServerConfig.updateOfflineMode(false)
                            } else {
                                scope.launch {
                                    OfflineState.runtimeOffline = false
                                    load()
                                }
                            }
                        },
                    )
                } else {
                    CenteredMessage(
                        title = "Nothing on the shelf yet",
                        body = "Tap Add a book and it appears here, with the page you left it on.",
                        action = "Add a book",
                        onAction = onAddBook,
                    )
                }
            } else PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                scope.launch {
                    refreshing = true
                    load()
                    refreshing = false
                }
            },
            modifier = Modifier.fillMaxSize(),
        ) {
            if (ServerConfig.booksLayout == LibraryLayout.List) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.responsiveListWidth(),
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
                if (visible.isEmpty()) {
                    item {
                        Text(
                            "No books match that.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 24.dp),
                        )
                    }
                }
                items(visible, key = { it.id }) { book ->
                    BookRow(
                        book = book,
                        onClick = { onOpenBook(book) },
                        onLongClick = { selectedBook = book },
                        modifier = nightstandAnimateItem(reducedMotion),
                    )
                }
            }
            }
        } else LazyVerticalGrid(
            columns = GridCells.Fixed(responsiveGridColumns()),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (failure != null) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        failure ?: "",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            if (visible.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        "No books match that.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                }
            }
            items(visible, key = { it.id }) { book ->
                BookCard(
                    book = book,
                    onClick = { onOpenBook(book) },
                    onLongClick = { selectedBook = book },
                    modifier = nightstandAnimateItem(reducedMotion),
                )
            }
            }
            }
        }
    }

    selectedBook?.let { book ->
        BookActionsSheet(
            book = book,
            onDismiss = { selectedBook = null },
            onEdit = {
                selectedBook = null
                editingBook = book
            },
            onDelete = {
                selectedBook = null
                pendingDelete = book
            },
            onInfo = {
                selectedBook = null
                infoBook = book
            },
        )
    }

    infoBook?.let { book ->
        BookInfoSheet(
            book = book,
            onDismiss = { infoBook = null },
        )
    }

    editingBook?.let { book ->
        var title by remember(book.id) { mutableStateOf(book.title) }
        var saving by remember(book.id) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!saving) editingBook = null },
            title = { Text("Edit title") },
            text = {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !saving && title.isNotBlank(),
                    onClick = {
                        saving = true
                        scope.launch {
                            try {
                                val updated = Api.updateBook(book.id, title.trim(), book.author)
                                BooksStore.replaceCachedBook(updated)
                                books = BooksStore.cachedBooks()
                                editingBook = null
                            } catch (e: Exception) {
                                failure = e.message ?: "the title could not be saved"
                                editingBook = null
                            } finally {
                                saving = false
                            }
                        }
                    },
                ) { Text(if (saving) "Saving…" else "Save") }
            },
            dismissButton = {
                TextButton(onClick = { editingBook = null }, enabled = !saving) { Text("Cancel") }
            },
        )
    }

    pendingDelete?.let { book ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Remove book?") },
            text = {
                Text("Remove \"${book.title}\" from your shelf? It will be deleted from the server for every device.")
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    books = books?.filterNot { it.id == book.id }
                    BooksStore.removeCachedBook(book.id)
                    scope.launch {
                        try {
                            Api.deleteBook(book.id)
                            val cacheDir = File(context.filesDir, "books")
                            cacheDir.listFiles()
                                ?.filter { it.name.startsWith("${book.id}.") }
                                ?.forEach { it.delete() }
                            failure = null
                        } catch (e: Exception) {
                            failure = e.message ?: "the book could not be removed"
                            load()
                        }
                    }
                }) {
                    Text("Remove", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun CenteredMessage(
    title: String,
    body: String,
    action: String,
    onAction: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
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
        Spacer(Modifier.height(16.dp))
        OutlinedButton(onClick = onAction) { Text(action) }
    }
}

@Composable
private fun Cover(
    book: Book,
    modifier: Modifier = Modifier,
) {
    val cover = Api.absolute(book.coverUrl)
    Box(
        modifier = modifier
            .clip(ereaderAwareShape(RoundedCornerShape(10.dp)))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            book.title,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(10.dp),
        )
        if (cover != null) {
            AsyncImage(
                model = cover,
                contentDescription = book.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookCard(
    book: Book,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val percent = book.progress.displayPercent
    val haptics = LocalHapticFeedback.current
    Column(
        modifier = modifier
            .clip(ereaderAwareShape(RoundedCornerShape(10.dp)))
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClick()
                },
            ),
    ) {
        Cover(book, Modifier.fillMaxWidth().aspectRatio(2f / 3f))
        Spacer(Modifier.height(6.dp))
        Text(
            book.title,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            book.author.ifBlank { "Unknown author" },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            LinearProgressIndicator(
                progress = { (book.progress.percent).toFloat().coerceIn(0f, 1f) },
                modifier = Modifier.weight(1f).height(3.dp),
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                if (percent > 0) "$percent%" else "—",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookActionsSheet(
    book: Book,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onInfo: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(
                book.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button, onClick = onEdit)
                    .padding(horizontal = 8.dp, vertical = 14.dp),
            ) {
                Icon(Icons.Filled.Edit, contentDescription = null)
                Spacer(Modifier.width(16.dp))
                Text("Edit title", style = MaterialTheme.typography.bodyLarge)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button, onClick = onInfo)
                    .padding(horizontal = 8.dp, vertical = 14.dp),
            ) {
                Icon(Icons.Filled.Info, contentDescription = null)
                Spacer(Modifier.width(16.dp))
                Text("Book info", style = MaterialTheme.typography.bodyLarge)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button, onClick = onDelete)
                    .padding(horizontal = 8.dp, vertical = 14.dp),
            ) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.width(16.dp))
                Text(
                    "Delete from library",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}


@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookRow(
    book: Book,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val percent = book.progress.displayPercent
    val haptics = LocalHapticFeedback.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClick()
                },
            )
            .padding(vertical = 8.dp),
    ) {
        Cover(book, Modifier.width(52.dp).aspectRatio(2f / 3f))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                book.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                book.author.ifBlank { "Unknown author" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                LinearProgressIndicator(
                    progress = { (book.progress.percent).toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier.weight(1f).height(3.dp),
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    if (percent > 0) "$percent%" else "—",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BookInfoSheet(book: Book, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var retry by remember(book.id) { mutableIntStateOf(0) }
    var info by remember(book.id, retry) { mutableStateOf<BookInfoData?>(null) }
    var failure by remember(book.id, retry) { mutableStateOf<String?>(null) }

    LaunchedEffect(book.id, retry) {
        info = null
        failure = null
        runCatching { Api.bookInfo(book.id) }
            .onSuccess { info = it }
            .onFailure { failure = it.message ?: "lookup failed" }
    }

    fun openUrl(url: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .animateContentSize(
                    animationSpec = spring<androidx.compose.ui.unit.IntSize>(dampingRatio = 0.85f, stiffness = 300f),
                )
                .heightIn(max = 640.dp)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            when {
                failure != null -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                    ) {
                        Text(
                            "Couldn't find info for this book",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            failure ?: "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(16.dp))
                        OutlinedButton(onClick = { retry++ }) { Text("Try again") }
                    }
                }
                info == null -> {
                    Box(
                        Modifier.fillMaxWidth().height(240.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        LoadingIndicator(Modifier.size(48.dp))
                    }
                }
                else -> {
                    val data = info!!
                    Row(verticalAlignment = Alignment.Top) {
                        if (!data.thumbnailUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = data.thumbnailUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .width(72.dp)
                                    .aspectRatio(2f / 3f)
                                    .clip(ereaderAwareShape(RoundedCornerShape(8.dp)))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                            )
                        } else {
                            Cover(book, Modifier.width(72.dp).aspectRatio(2f / 3f))
                        }
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                data.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (data.authors.isNotBlank()) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    data.authors,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            val rating = data.averageRating
                            if (rating != null) {
                                Spacer(Modifier.height(6.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Filled.Star,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        "%.1f".format(rating) +
                                            (data.ratingsCount?.let { " · " + String.format(java.util.Locale.US, "%,d", it) + " ratings" } ?: ""),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    data.publishedYear?.let { InfoMetaRow("Published", it) }
                    data.publisher?.let { InfoMetaRow("Publisher", it) }
                    data.pageCount?.let { InfoMetaRow("Pages", it.toString()) }
                    data.isbn13?.let { InfoMetaRow("ISBN-13", it) }
                    data.isbn10?.let { InfoMetaRow("ISBN-10", it) }
                    if (data.categories.isNotEmpty()) {
                        InfoMetaRow("Categories", data.categories.joinToString(" · "))
                    }
                    val description = data.description
                    if (!description.isNullOrBlank()) {
                        Spacer(Modifier.height(14.dp))
                        Text("Synopsis", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        Text(description, style = MaterialTheme.typography.bodyMedium)
                    }
                    Spacer(Modifier.height(18.dp))
                    Text("More at", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = { openUrl(data.goodreadsUrl) }) { Text("Goodreads") }
                        data.googleBooksUrl?.let { url ->
                            OutlinedButton(onClick = { openUrl(url) }) { Text("Google Books") }
                        }
                        data.openLibraryUrl?.let { url ->
                            OutlinedButton(onClick = { openUrl(url) }) { Text("Open Library") }
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                }
            }
        }
    }
}

@Composable
private fun InfoMetaRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(96.dp),
        )
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

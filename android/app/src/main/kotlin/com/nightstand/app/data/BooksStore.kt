package com.nightstand.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object OfflineState {
    var runtimeOffline by mutableStateOf(false)
    val isOffline: Boolean get() = ServerConfig.offlineMode || runtimeOffline
}

object NetworkStatus {
    var connected by mutableStateOf(true)

    fun refresh(context: Context): Boolean {
        val ok = runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
            val network = cm?.activeNetwork
            val caps = if (network != null) cm?.getNetworkCapabilities(network) else null
            caps?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        }.getOrDefault(false)
        connected = ok
        return ok
    }
}

/**
 * Shelf books cached for offline reading, plus locally saved progress that is
 * pushed to the server once it is reachable again.
 */
object BooksStore {
    private lateinit var prefs: SharedPreferences
    private lateinit var booksDir: File
    private var cached: List<Book> = emptyList()
    private val pending = linkedMapOf<String, PendingProgress>()

    var pendingCount by mutableIntStateOf(0)
        private set

    private data class PendingProgress(val location: JSONObject, val percent: Double)

    fun init(context: Context) {
        prefs = context.getSharedPreferences("nightstand_books", Context.MODE_PRIVATE)
        booksDir = File(context.filesDir, "books")
        cached = decodeBooks(prefs.getString("cached_books", null))
        pending.clear()
        prefs.getString("pending_progress", null)?.let { raw ->
            runCatching {
                val root = JSONObject(raw)
                root.keys().forEach { id ->
                    val entry = root.optJSONObject(id) ?: return@forEach
                    val location = entry.optJSONObject("location") ?: return@forEach
                    pending[id] = PendingProgress(location, entry.optDouble("percent", 0.0))
                }
            }
        }
        pendingCount = pending.size
    }

    private fun decodeBooks(raw: String?): List<Book> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { Api.parseBook(arr.getJSONObject(it)) }
        }.getOrDefault(emptyList())
    }

    private fun encodeBooks(books: List<Book>): String {
        val arr = JSONArray()
        books.forEach { book ->
            val p = book.progress
            val progress = JSONObject().put("percent", p.percent)
            p.updatedAt?.let { progress.put("updatedAt", it) }
            val location = JSONObject()
            p.page?.let { location.put("page", it) }
            p.cfi?.let { location.put("cfi", it) }
            p.chapter?.let { location.put("chapter", it) }
            p.offset?.let { location.put("offset", it.toDouble()) }
            if (location.length() > 0) progress.put("location", location)
            arr.put(
                JSONObject()
                    .put("id", book.id)
                    .put("title", book.title)
                    .put("author", book.author)
                    .put("description", book.description)
                    .put("format", book.format)
                    .put("size", book.size)
                    .apply { book.coverUrl?.let { put("coverUrl", it) } }
                    .put("fileUrl", book.fileUrl)
                    .apply { book.updatedAt?.let { put("updatedAt", it) } }
                    .put("progress", progress),
            )
        }
        return arr.toString()
    }

    private fun persistBooks() {
        prefs.edit().putString("cached_books", encodeBooks(cached)).apply()
    }

    private fun persistPending() {
        val root = JSONObject()
        pending.forEach { (id, entry) ->
            root.put(id, JSONObject().put("location", entry.location).put("percent", entry.percent))
        }
        prefs.edit().putString("pending_progress", root.toString()).apply()
        pendingCount = pending.size
    }

    fun isDownloaded(book: Book): Boolean {
        val direct = File(booksDir, "${book.id}.${book.format}")
        if (direct.exists() && direct.length() > 0) return true
        return booksDir.listFiles()?.any { it.name.startsWith("${book.id}.") && it.length() > 0 } == true
    }

    private fun withLocalProgress(book: Book): Book {
        val entry = pending[book.id] ?: return book
        val loc = entry.location
        return book.copy(
            progress = Progress(
                percent = entry.percent,
                updatedAt = book.progress.updatedAt,
                page = if (loc.has("page")) loc.optInt("page") else book.progress.page,
                cfi = loc.optString("cfi").takeIf { it.isNotBlank() } ?: book.progress.cfi,
                chapter = if (loc.has("chapter")) loc.optInt("chapter") else book.progress.chapter,
                offset = if (loc.has("offset")) loc.optDouble("offset").toFloat() else book.progress.offset,
            ),
        )
    }

    fun cachedBooks(): List<Book> = cached.map(::withLocalProgress)

    fun downloadedCachedBooks(): List<Book> = cachedBooks().filter(::isDownloaded)

    fun saveCachedBooks(books: List<Book>) {
        cached = books
        persistBooks()
    }

    fun replaceCachedBook(book: Book) {
        cached = cached.map { if (it.id == book.id) book else it }
        persistBooks()
    }

    fun removeCachedBook(id: String) {
        cached = cached.filterNot { it.id == id }
        pending.remove(id)
        persistBooks()
        persistPending()
    }

    suspend fun saveProgress(bookId: String, location: JSONObject, percent: Double) {
        val entry = PendingProgress(location, percent)
        synchronized(this) {
            pending[bookId] = entry
            val updatedAt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).format(Date())
            cached = cached.map { book ->
                if (book.id != bookId) book
                else book.copy(
                    progress = Progress(
                        percent = percent,
                        updatedAt = updatedAt,
                        page = if (location.has("page")) location.optInt("page") else book.progress.page,
                        cfi = location.optString("cfi").takeIf { it.isNotBlank() } ?: book.progress.cfi,
                        chapter = if (location.has("chapter")) location.optInt("chapter") else book.progress.chapter,
                        offset = if (location.has("offset")) location.optDouble("offset").toFloat() else book.progress.offset,
                    ),
                )
            }
            persistBooks()
            persistPending()
        }
        if (!OfflineState.isOffline && NetworkStatus.connected) pushPending(bookId)
    }

    private suspend fun pushPending(bookId: String) {
        val entry = synchronized(this) { pending[bookId] } ?: return
        try {
            Api.saveBookProgress(bookId, entry.location, entry.percent)
            synchronized(this) {
                if (pending[bookId] == entry) {
                    pending.remove(bookId)
                    persistPending()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    suspend fun syncPending() {
        if (OfflineState.isOffline || !NetworkStatus.connected) return
        val snapshot = synchronized(this) { pending.toMap() }
        for ((bookId, entry) in snapshot) {
            try {
                Api.saveBookProgress(bookId, entry.location, entry.percent)
                synchronized(this) {
                    if (pending[bookId] == entry) {
                        pending.remove(bookId)
                        persistPending()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return
            }
        }
    }
}

package com.nightstand.app.data

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class ApiException(message: String) : Exception(message)

object Api {
    @Volatile
    private var baseUrl: String = ""

    fun updateBaseUrl(url: String) {
        baseUrl = url.trimEnd('/')
    }

    fun absolute(path: String?): String? {
        if (path.isNullOrBlank()) return null
        return if (path.startsWith("http://") || path.startsWith("https://")) path else baseUrl + path
    }

    private fun url(path: String): URL = URL(baseUrl + path)

    private sealed interface Body {
        data class Text(val value: String) : Body
        data class FilePart(
            val file: File,
            val mime: String,
            val fileName: String,
            val fields: Map<String, String> = emptyMap(),
        ) : Body
    }

    private suspend fun call(
        method: String,
        path: String,
        body: Body? = null,
        contentType: String = "application/json",
    ): String = withContext(Dispatchers.IO) {
        if (baseUrl.isBlank()) throw ApiException("No server address set")
        val conn = url(path).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 10_000
        conn.readTimeout = 60_000
        conn.setRequestProperty("Accept", "application/json")
        if (body != null) {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", contentType)
            when (body) {
                is Body.Text -> conn.outputStream.use { it.write(body.value.toByteArray()) }
                is Body.FilePart -> {
                    val boundary = "----NightstandBoundary${System.nanoTime()}"
                    conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                    conn.outputStream.use { out ->
                        body.fields.forEach { (key, value) ->
                            out.write("--$boundary\r\n".toByteArray())
                            out.write("Content-Disposition: form-data; name=\"$key\"\r\n\r\n".toByteArray())
                            out.write(value.toByteArray())
                            out.write("\r\n".toByteArray())
                        }
                        out.write("--$boundary\r\n".toByteArray())
                        out.write(
                            ("Content-Disposition: form-data; name=\"file\"; filename=\"${body.fileName}\"\r\n" +
                                "Content-Type: ${body.mime}\r\n\r\n").toByteArray(),
                        )
                        body.file.inputStream().use { it.copyTo(out) }
                        out.write("\r\n--$boundary--\r\n".toByteArray())
                    }
                }
            }
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val message = runCatching { JSONObject(text).optString("error") }
                    .getOrNull()?.takeIf { it.isNotBlank() } ?: "request failed ($code)"
                throw ApiException(message)
            }
            text
        } catch (e: ApiException) {
            throw e
        } catch (e: Exception) {
            throw ApiException(e.message ?: "could not reach the server")
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun get(path: String) = call("GET", path)

    private suspend fun send(method: String, path: String, json: JSONObject) =
        call(method, path, Body.Text(json.toString()))

    private fun enc(value: String) = URLEncoder.encode(value, Charsets.UTF_8.name())

    private fun parseProgress(o: JSONObject?): Progress {
        if (o == null) return Progress()
        val location = o.optJSONObject("location")
        return Progress(
            percent = o.optDouble("percent", 0.0),
            updatedAt = o.optString("updatedAt").ifBlank { null },
            page = location?.optInt("page")?.takeIf { location.has("page") },
            cfi = location?.optString("cfi")?.takeIf { it.isNotBlank() },
            chapter = location?.optInt("chapter")?.takeIf { location.has("chapter") },
            offset = location?.optDouble("offset")?.takeIf { location.has("offset") }?.toFloat(),
        )
    }

    internal fun parseBook(o: JSONObject) = Book(
        id = o.getString("id"),
        title = o.optString("title"),
        author = o.optString("author"),
        description = o.optString("description"),
        format = o.optString("format", "pdf"),
        size = o.optLong("size"),
        coverUrl = o.optString("coverUrl").ifBlank { null },
        fileUrl = o.optString("fileUrl"),
        updatedAt = o.optString("updatedAt").ifBlank { null },
        progress = parseProgress(o.optJSONObject("progress")),
    )

    private fun parseSeries(o: JSONObject): MangaSeries {
        val genres = o.optJSONArray("genres")?.let { arr ->
            List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }
        }.orEmpty()
        return MangaSeries(
            id = o.getString("id"),
            sourceId = o.optString("sourceId"),
            title = o.optString("title"),
            author = o.optString("author").ifBlank { null },
            description = o.optString("description").ifBlank { null },
            coverUrl = o.optString("coverUrl").ifBlank { null },
            following = o.optBoolean("following"),
            chapterCount = o.optInt("chapterCount"),
            status = o.optString("status").ifBlank { null },
            type = o.optString("type").ifBlank { null },
            genres = genres,
            lastReadAt = o.optString("lastReadAt").ifBlank { null },
            readChapters = o.optInt("readChapters"),
        )
    }

    private fun parseChapter(o: JSONObject) = MangaChapter(
        id = o.getString("id"),
        seriesId = o.optString("seriesId"),
        number = o.optDouble("number", 0.0),
        title = o.optString("title"),
        scanlator = o.optString("scanlator").ifBlank { null },
        lastPageRead = o.optInt("lastPageRead", -1),
        read = o.optBoolean("read"),
        dateUpload = o.optLong("dateUpload", 0),
    )

    suspend fun listBooks(): List<Book> {
        val arr = JSONArray(get("/api/books"))
        return List(arr.length()) { parseBook(arr.getJSONObject(it)) }
    }

    suspend fun getBook(id: String): Book = parseBook(JSONObject(get("/api/books/${enc(id)}")))

    suspend fun bookInfo(id: String): BookInfoData {
        val o = JSONObject(get("/api/books/${enc(id)}/info"))
        return BookInfoData(
            title = o.optString("title"),
            authors = o.optString("authors"),
            description = o.optString("description").ifBlank { null },
            publishedYear = o.optString("publishedYear").ifBlank { null },
            publisher = o.optString("publisher").ifBlank { null },
            pageCount = o.optInt("pageCount").takeIf { it > 0 },
            isbn10 = o.optString("isbn10").ifBlank { null },
            isbn13 = o.optString("isbn13").ifBlank { null },
            thumbnailUrl = o.optString("thumbnailUrl").ifBlank { null },
            averageRating = if (o.has("averageRating") && !o.isNull("averageRating")) o.optDouble("averageRating").toFloat() else null,
            ratingsCount = if (o.has("ratingsCount") && !o.isNull("ratingsCount")) o.optInt("ratingsCount") else null,
            categories = o.optJSONArray("categories")?.let { arr ->
                List(arr.length()) { arr.optString(it) }
            }.orEmpty(),
            goodreadsUrl = o.optString("goodreadsUrl"),
            googleBooksUrl = o.optString("googleBooksUrl").ifBlank { null },
            openLibraryUrl = o.optString("openLibraryUrl").ifBlank { null },
        )
    }

    suspend fun deleteBook(id: String) {
        call("DELETE", "/api/books/${enc(id)}")
    }

    suspend fun updateBook(id: String, title: String, author: String): Book {
        val body = JSONObject().put("title", title).put("author", author)
        return parseBook(JSONObject(send("PATCH", "/api/books/${enc(id)}", body)))
    }

    suspend fun uploadBook(file: File, mime: String, fileName: String = file.name): Book {
        val text = call("POST", "/api/books", Body.FilePart(file, mime, fileName))
        return parseBook(JSONObject(text))
    }

    private fun parseHighlight(o: JSONObject): Highlight {
        val anchor = o.optJSONObject("anchor")
        val rects = anchor?.optJSONArray("rects")?.let { arr ->
            List(arr.length()) { i ->
                val rect = arr.optJSONArray(i)
                if (rect == null) emptyList() else List(rect.length()) { j -> rect.optDouble(j, 0.0).toFloat() }
            }
        }.orEmpty()
        return Highlight(
            id = o.getString("id"),
            bookId = o.optString("bookId"),
            text = o.optString("text"),
            color = o.optString("color", "yellow"),
            note = o.optString("note"),
            page = anchor?.optInt("page")?.takeIf { anchor.has("page") },
            rects = rects,
            chapter = anchor?.optInt("chapter")?.takeIf { anchor.has("chapter") },
            block = anchor?.optInt("block")?.takeIf { anchor.has("block") },
            cfi = anchor?.optString("cfi")?.ifBlank { null },
            startOffset = anchor?.optInt("start")?.takeIf { anchor.has("start") },
            endOffset = anchor?.optInt("end")?.takeIf { anchor.has("end") },
        )
    }

    suspend fun listHighlights(bookId: String): List<Highlight> {
        val arr = JSONArray(get("/api/books/${enc(bookId)}/highlights"))
        return List(arr.length()) { parseHighlight(arr.getJSONObject(it)) }
    }

    suspend fun createHighlight(
        bookId: String,
        anchor: JSONObject,
        text: String,
        color: String,
    ): Highlight {
        val body = JSONObject()
            .put("anchor", anchor)
            .put("text", text)
            .put("color", color)
        return parseHighlight(JSONObject(send("POST", "/api/books/${enc(bookId)}/highlights", body)))
    }

    suspend fun updateHighlightColor(id: String, color: String): Highlight {
        val body = JSONObject().put("color", color)
        return parseHighlight(JSONObject(send("PATCH", "/api/highlights/${enc(id)}", body)))
    }

    suspend fun deleteHighlight(id: String) {
        call("DELETE", "/api/highlights/${enc(id)}")
    }

    suspend fun saveBookProgress(bookId: String, location: JSONObject, percent: Double) {
        val body = JSONObject().put("location", location).put("percent", percent)
        send("PUT", "/api/books/${enc(bookId)}/progress", body)
    }

    suspend fun syncStats(booksDelta: JSONObject, mangaDelta: JSONObject): JSONObject {
        val body = JSONObject()
            .put("books", booksDelta)
            .put("manga", mangaDelta)
        return JSONObject(send("POST", "/api/stats/sync", body))
    }

    private fun parsePaper(o: JSONObject): SavedPaper {
        val id = o.optString("id")
        return SavedPaper(
            id = id,
            title = o.optString("title"),
            authors = o.optString("authors"),
            published = o.optString("published"),
            absUrl = o.optString("absUrl"),
            fileName = id.replace("/", "_") + ".pdf",
            summary = o.optString("summary"),
        )
    }

    suspend fun listPapers(): List<SavedPaper> {
        val arr = JSONArray(get("/api/papers"))
        return List(arr.length()) { parsePaper(arr.getJSONObject(it)) }
    }

    suspend fun uploadPaper(
        paper: SavedPaper,
        file: File,
        pdfUrl: String = "",
    ): SavedPaper {
        val fields = mutableMapOf(
            "id" to paper.id,
            "title" to paper.title,
            "authors" to paper.authors,
            "published" to paper.published,
            "absUrl" to paper.absUrl,
        )
        if (paper.summary.isNotBlank()) fields["summary"] = paper.summary
        if (pdfUrl.isNotBlank()) fields["pdfUrl"] = pdfUrl
        val text = call("POST", "/api/papers", Body.FilePart(file, "application/pdf", file.name, fields))
        return parsePaper(JSONObject(text))
    }

    suspend fun updatePaperMeta(id: String, title: String, authors: String, published: String): SavedPaper {
        val body = JSONObject()
            .put("title", title)
            .put("authors", authors)
            .put("published", published)
        return parsePaper(JSONObject(send("PATCH", "/api/papers/${enc(id)}", body)))
    }

    suspend fun deletePaper(id: String) {
        call("DELETE", "/api/papers/${enc(id)}")
    }

    suspend fun downloadPaper(id: String, dest: File, onProgress: (Float?) -> Unit = {}): File =
        withContext(Dispatchers.IO) {
            if (dest.exists() && dest.length() > 0) return@withContext dest
            dest.parentFile?.mkdirs()
            val tmp = File(dest.parentFile, dest.name + ".part")
            val conn = url("/api/papers/${enc(id)}/file").openConnection() as HttpURLConnection
            conn.connectTimeout = 10_000
            conn.readTimeout = 120_000
            try {
                val code = conn.responseCode
                if (code !in 200..299) throw ApiException("download failed ($code)")
                val total = conn.contentLengthLong
                var read = 0L
                conn.inputStream.use { input ->
                    tmp.outputStream().use { output ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            read += n
                            onProgress(if (total > 0) read.toFloat() / total else null)
                        }
                    }
                }
                if (tmp.length() == 0L) throw ApiException("the paper file is empty")
                if (dest.exists()) dest.delete()
                if (!tmp.renameTo(dest)) {
                    tmp.copyTo(dest, overwrite = true)
                    tmp.delete()
                }
                dest
            } catch (e: ApiException) {
                tmp.delete()
                throw e
            } catch (e: Exception) {
                tmp.delete()
                throw ApiException(e.message ?: "could not download the paper")
            } finally {
                conn.disconnect()
            }
        }

    private fun parseFeed(o: JSONObject) = RssFeed(
        url = o.optString("url"),
        title = o.optString("title"),
        scrapeFull = o.optBoolean("scrapeFull", false),
    )

    suspend fun listFeeds(): List<RssFeed> {
        val arr = JSONArray(get("/api/feeds"))
        return List(arr.length()) { parseFeed(arr.getJSONObject(it)) }
    }

    suspend fun saveFeed(feed: RssFeed): RssFeed {
        val body = JSONObject()
            .put("url", feed.url)
            .put("title", feed.title)
            .put("scrapeFull", feed.scrapeFull)
        return parseFeed(JSONObject(send("POST", "/api/feeds", body)))
    }

    suspend fun deleteFeed(url: String) {
        call("DELETE", "/api/feeds?url=${enc(url)}")
    }

    private fun parseFeedReads(text: String): List<String> {
        val arr = JSONObject(text).optJSONArray("links") ?: JSONArray()
        return List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }
    }

    suspend fun listFeedReads(): List<String> = parseFeedReads(get("/api/feeds/read"))

    suspend fun markFeedsRead(links: Collection<String>): List<String> {
        val arr = JSONArray()
        links.forEach { arr.put(it) }
        return parseFeedReads(send("PUT", "/api/feeds/read", JSONObject().put("links", arr)))
    }

    suspend fun downloadBook(book: Book, dest: File, onProgress: (Float?) -> Unit): File = withContext(Dispatchers.IO) {
        if (dest.exists() && dest.length() > 0) return@withContext dest
        dest.parentFile?.mkdirs()
        val tmp = File(dest.parentFile, dest.name + ".part")
        val conn = url(book.fileUrl.ifBlank { "/api/books/${book.id}/file.${book.format}" })
            .openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 60_000
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw ApiException("download failed ($code)")
            val total = conn.contentLengthLong
            var read = 0L
            conn.inputStream.use { input ->
                tmp.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        read += n
                        onProgress(if (total > 0) (read.toFloat() / total) else null)
                    }
                }
            }
            if (tmp.length() == 0L) throw ApiException("the book file is empty")
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
            dest
        } catch (e: ApiException) {
            tmp.delete()
            throw e
        } catch (e: Exception) {
            tmp.delete()
            throw ApiException(e.message ?: "could not download the book")
        } finally {
            conn.disconnect()
        }
    }

    suspend fun searchLibrary(query: String, page: Int = 1): Pair<Int, List<SearchResult>> {
        val body = JSONObject(get("/api/search?q=${enc(query)}&page=$page"))
        val arr = body.optJSONArray("results") ?: JSONArray()
        val results = List(arr.length()) {
            val o = arr.getJSONObject(it)
            SearchResult(
                title = o.optString("title"),
                author = o.optString("author"),
                publisher = o.optString("publisher"),
                year = o.optString("year"),
                language = o.optString("language"),
                pages = o.optString("pages"),
                size = o.optString("size"),
                format = o.optString("format"),
                md5 = o.optString("md5"),
                mirror = o.optString("mirror"),
            )
        }
        return body.optInt("page", page) to results
    }

    suspend fun importResult(result: SearchResult, onProgress: (Float?) -> Unit = {}): Book =
        withContext(Dispatchers.IO) {
            if (baseUrl.isBlank()) throw ApiException("No server address set")
            val body = JSONObject()
                .put("mirror", result.mirror)
                .put("md5", result.md5)
                .put("title", result.title)
                .put("author", result.author)
                .put("format", result.format)
            val conn = url("/api/import/stream").openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = 10_000
            conn.readTimeout = 300_000
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "application/x-ndjson")
            try {
                conn.doOutput = true
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
                val code = conn.responseCode
                if (code !in 200..299) {
                    val text = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                    val message = runCatching { JSONObject(text).optString("error") }
                        .getOrNull()?.takeIf { it.isNotBlank() } ?: "request failed ($code)"
                    throw ApiException(message)
                }
                var book: Book? = null
                conn.inputStream.bufferedReader().use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isBlank()) continue
                        val event = JSONObject(line)
                        when (event.optString("type")) {
                            "progress" -> {
                                val total = event.optLong("total", -1L)
                                val loaded = event.optLong("loaded", 0L)
                                val fraction = if (total > 0L) {
                                    (loaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                } else {
                                    null
                                }
                                withContext(Dispatchers.Main) { onProgress(fraction) }
                            }
                            "done" -> book = parseBook(event.getJSONObject("book"))
                            "error" -> throw ApiException(
                                event.optString("message").ifBlank { "the import failed" },
                            )
                        }
                    }
                }
                book ?: throw ApiException("the import ended without a book")
            } catch (e: ApiException) {
                throw e
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                throw ApiException(e.message ?: "could not reach the server")
            } finally {
                conn.disconnect()
            }
        }

    private fun parseBrowse(text: String): BrowsePage {
        val body = JSONObject(text)
        val arr = body.optJSONArray("items") ?: JSONArray()
        val items = List(arr.length()) {
            val o = arr.getJSONObject(it)
            BrowseItem(
                id = o.optString("id"),
                title = o.optString("title"),
                thumbnailUrl = o.optString("thumbnailUrl").ifBlank { null },
            )
        }
        return BrowsePage(items, body.optBoolean("hasNext"))
    }

    suspend fun mangaPopular(page: Int = 1) = parseBrowse(get("/api/manga/popular?page=$page"))
    suspend fun mangaLatest(page: Int = 1) = parseBrowse(get("/api/manga/latest?page=$page"))
    suspend fun mangaSearch(query: String, page: Int = 1) =
        parseBrowse(get("/api/manga/search?q=${enc(query)}&page=$page"))

    suspend fun listSeries(followedOnly: Boolean = true): List<MangaSeries> {
        val arr = JSONArray(get("/api/manga/series" + if (followedOnly) "" else "?all=1"))
        return List(arr.length()) { parseSeries(arr.getJSONObject(it)) }
    }

    suspend fun getSeries(id: String, refresh: Boolean = false): MangaSeries =
        parseSeries(JSONObject(get("/api/manga/series/${enc(id)}" + if (refresh) "?refresh=1" else "")))

    suspend fun openSeries(sourceId: String): MangaSeries {
        val body = JSONObject().put("sourceId", sourceId).put("follow", false)
        return parseSeries(JSONObject(send("POST", "/api/manga/series", body)))
    }

    suspend fun followSeries(sourceId: String): MangaSeries {
        val body = JSONObject().put("sourceId", sourceId).put("follow", true)
        return parseSeries(JSONObject(send("POST", "/api/manga/series", body)))
    }

    suspend fun setFollowing(id: String, following: Boolean): MangaSeries {
        val body = JSONObject().put("following", following)
        return parseSeries(JSONObject(send("PATCH", "/api/manga/series/${enc(id)}", body)))
    }

    suspend fun deleteSeries(id: String) {
        call("DELETE", "/api/manga/series/${enc(id)}")
    }

    suspend fun listChapters(seriesId: String, refresh: Boolean = false): List<MangaChapter> {
        val arr = JSONArray(
            get("/api/manga/series/${enc(seriesId)}/chapters" + if (refresh) "?refresh=1" else ""),
        )
        return List(arr.length()) { parseChapter(arr.getJSONObject(it)) }
    }

    suspend fun continueSeries(seriesId: String): MangaChapter =
        parseChapter(JSONObject(get("/api/manga/series/${enc(seriesId)}/continue")))

    suspend fun getChapter(id: String): ChapterPage {
        val o = JSONObject(get("/api/manga/chapters/${enc(id)}"))
        val pagesArr = o.optJSONArray("pages") ?: JSONArray()
        val pages = List(pagesArr.length()) { pagesArr.optString(it) }
        return ChapterPage(
            chapter = parseChapter(o.getJSONObject("chapter")),
            series = parseSeries(o.getJSONObject("series")),
            pages = pages,
            pageCount = o.optInt("pageCount", pages.size),
        )
    }

    suspend fun saveChapterProgress(id: String, page: Int, pageCount: Int): MangaChapter {
        val body = JSONObject().put("page", page).put("pageCount", pageCount)
        return parseChapter(JSONObject(send("PUT", "/api/manga/chapters/${enc(id)}/progress", body)))
    }

    suspend fun setChapterRead(id: String, read: Boolean): MangaChapter {
        val body = JSONObject().put("read", read)
        return parseChapter(JSONObject(send("PATCH", "/api/manga/chapters/${enc(id)}", body)))
    }

    suspend fun setChaptersRead(seriesId: String, ids: List<String>, read: Boolean): MangaSeries {
        val arr = JSONArray()
        ids.forEach { arr.put(it) }
        val body = JSONObject().put("ids", arr).put("read", read)
        return parseSeries(JSONObject(send("PATCH", "/api/manga/series/${enc(seriesId)}/chapters/read", body)))
    }
}

enum class LibraryLayout(val label: String, val key: String) {
    Grid("Grid", "grid"),
    List("List", "list"),
}

enum class MangaReadingMode(val label: String, val description: String, val key: String) {
    PagedVertical(
        "One page · vertical",
        "Stacked vertically — swipe up a whole page for the next one",
        "paged_vertical",
    ),
    PagedHorizontal(
        "One page · left to right",
        "Swipe across a whole page for the next one",
        "paged_horizontal",
    ),
    LongStrip(
        "Long strip",
        "All pages stitched together vertically",
        "long_strip",
    ),
}

enum class PdfDirection(val label: String, val description: String, val key: String) {
    Horizontal("Left to right", "Swipe between PDF pages horizontally", "horizontal"),
    Vertical("Top to bottom", "Scroll PDF pages vertically", "vertical"),
}

object ServerConfig {
    private lateinit var prefs: SharedPreferences

    // Debug builds talk to the dev machine through `adb reverse`; release
    // builds have no such tunnel, so they start unset and the user sets
    // their server address in Settings.
    private val defaultBaseUrl: String =
        if (com.nightstand.app.BuildConfig.DEBUG) "http://127.0.0.1:8000" else ""

    var baseUrl by mutableStateOf(defaultBaseUrl)
        private set
    var dynamicColor by mutableStateOf(true)
        private set
    var pdfDirection by mutableStateOf(PdfDirection.Horizontal)
        private set
    var readerThemeKey by mutableStateOf("night")
        private set
    var readerFontScale by mutableFloatStateOf(1f)
        private set
    var readerPageWidthDp by mutableFloatStateOf(680f)
        private set
    var highlightColorName by mutableStateOf("yellow")
        private set
    var booksLayout by mutableStateOf(LibraryLayout.Grid)
        private set
    var mangaLayout by mutableStateOf(LibraryLayout.Grid)
        private set
    var mangaReadingMode by mutableStateOf(MangaReadingMode.LongStrip)
        private set
    var mangaFitWidth by mutableStateOf(true)
        private set
    var rssFontScale by mutableFloatStateOf(1f)
        private set
    var rssSerif by mutableStateOf(true)
        private set
    var rssLineScale by mutableFloatStateOf(1f)
        private set
    var ttsRate by mutableFloatStateOf(1f)
        private set
    var ttsVoiceName by mutableStateOf("")
        private set
    var ttsModelKey by mutableStateOf("system")
        private set
    var themeModeKey by mutableStateOf("system")
        private set
    var ereaderMode by mutableStateOf(false)
        private set
    var offlineMode by mutableStateOf(false)
        private set
    var appIconKey by mutableStateOf("owl")
        private set
    var diyOwlKey by mutableStateOf("purple")
        private set
    var diyBgKey by mutableStateOf("cream")
        private set
    var epubLineScale by mutableFloatStateOf(1f)
        private set
    var epubBold by mutableStateOf(false)
        private set

    fun init(context: android.content.Context) {
        if (::prefs.isInitialized) return
        prefs = context.getSharedPreferences("nightstand", android.content.Context.MODE_PRIVATE)
        baseUrl = prefs.getString("base_url", null) ?: defaultBaseUrl
        dynamicColor = prefs.getBoolean("dynamic_color", true)
        val directionKey = prefs.getString("pdf_direction", PdfDirection.Horizontal.key)
        pdfDirection = PdfDirection.entries.firstOrNull { it.key == directionKey } ?: PdfDirection.Horizontal
        readerThemeKey = prefs.getString("reader_theme", "night") ?: "night"
        readerFontScale = prefs.getFloat("reader_font_scale", 1f)
        readerPageWidthDp = prefs.getFloat("reader_page_width", 680f)
        highlightColorName = prefs.getString("highlight_color", "yellow") ?: "yellow"
        val booksKey = prefs.getString("books_layout", LibraryLayout.Grid.key)
        booksLayout = LibraryLayout.entries.firstOrNull { it.key == booksKey } ?: LibraryLayout.Grid
        val mangaKey = prefs.getString("manga_layout", LibraryLayout.Grid.key)
        mangaLayout = LibraryLayout.entries.firstOrNull { it.key == mangaKey } ?: LibraryLayout.Grid
        val mangaReadingKey = prefs.getString("manga_reading_mode", MangaReadingMode.LongStrip.key)
        mangaReadingMode = MangaReadingMode.entries.firstOrNull { it.key == mangaReadingKey } ?: MangaReadingMode.LongStrip
        mangaFitWidth = prefs.getBoolean("manga_fit_width", true)
        rssFontScale = prefs.getFloat("rss_font_scale", 1f)
        rssSerif = prefs.getBoolean("rss_serif", true)
        rssLineScale = prefs.getFloat("rss_line_scale", 1f)
        ttsRate = prefs.getFloat("tts_rate", 1f)
        ttsVoiceName = prefs.getString("tts_voice", "") ?: ""
        ttsModelKey = prefs.getString("tts_model", "system") ?: "system"
        themeModeKey = prefs.getString("theme_mode", "system") ?: "system"
        ereaderMode = prefs.getBoolean("ereader_mode", false)
        offlineMode = prefs.getBoolean("offline_mode", false)
        appIconKey = prefs.getString("app_icon", "owl") ?: "owl"
        diyOwlKey = prefs.getString("diy_owl", "purple") ?: "purple"
        diyBgKey = prefs.getString("diy_bg", "cream") ?: "cream"
        epubLineScale = prefs.getFloat("epub_line_scale", 1f)
        epubBold = prefs.getBoolean("epub_bold", false)
        Api.updateBaseUrl(baseUrl)
    }

    fun saveServer(base: String) {
        val cleanBase = base.trim().trimEnd('/')
        prefs.edit().putString("base_url", cleanBase).apply()
        baseUrl = cleanBase
        Api.updateBaseUrl(cleanBase)
    }

    fun updateDynamicColor(enabled: Boolean) {
        prefs.edit().putBoolean("dynamic_color", enabled).apply()
        dynamicColor = enabled
    }

    fun updatePdfDirection(direction: PdfDirection) {
        prefs.edit().putString("pdf_direction", direction.key).apply()
        pdfDirection = direction
    }

    fun updateReaderTheme(key: String) {
        prefs.edit().putString("reader_theme", key).apply()
        readerThemeKey = key
    }

    fun updateReaderFontScale(scale: Float) {
        prefs.edit().putFloat("reader_font_scale", scale).apply()
        readerFontScale = scale
    }

    fun updateReaderPageWidth(width: Float) {
        val clean = width.coerceIn(480f, 1100f)
        prefs.edit().putFloat("reader_page_width", clean).apply()
        readerPageWidthDp = clean
    }

    fun updateRssFontScale(scale: Float) {
        prefs.edit().putFloat("rss_font_scale", scale).apply()
        rssFontScale = scale
    }

    fun updateRssLineScale(scale: Float) {
        prefs.edit().putFloat("rss_line_scale", scale).apply()
        rssLineScale = scale
    }

    fun updateRssSerif(serif: Boolean) {
        prefs.edit().putBoolean("rss_serif", serif).apply()
        rssSerif = serif
    }

    fun updateBooksLayout(layout: LibraryLayout) {
        prefs.edit().putString("books_layout", layout.key).apply()
        booksLayout = layout
    }

    fun updateMangaLayout(layout: LibraryLayout) {
        prefs.edit().putString("manga_layout", layout.key).apply()
        mangaLayout = layout
    }

    fun updateMangaReadingMode(mode: MangaReadingMode) {
        prefs.edit().putString("manga_reading_mode", mode.key).apply()
        mangaReadingMode = mode
    }

    fun updateMangaFitWidth(enabled: Boolean) {
        prefs.edit().putBoolean("manga_fit_width", enabled).apply()
        mangaFitWidth = enabled
    }

    fun updateEpubLineScale(scale: Float) {
        val clean = scale.coerceIn(0.9f, 1.6f)
        prefs.edit().putFloat("epub_line_scale", clean).apply()
        epubLineScale = clean
    }

    fun updateEpubBold(enabled: Boolean) {
        prefs.edit().putBoolean("epub_bold", enabled).apply()
        epubBold = enabled
    }

    fun updateDiyIconColors(owlKey: String, bgKey: String) {
        prefs.edit().putString("diy_owl", owlKey).putString("diy_bg", bgKey).apply()
        diyOwlKey = owlKey
        diyBgKey = bgKey
    }

    fun updateAppIcon(key: String) {
        prefs.edit().putString("app_icon", key).apply()
        appIconKey = key
    }

    fun updateEreaderMode(enabled: Boolean) {
        prefs.edit().putBoolean("ereader_mode", enabled).apply()
        ereaderMode = enabled
    }

    fun updateOfflineMode(enabled: Boolean) {
        prefs.edit().putBoolean("offline_mode", enabled).apply()
        offlineMode = enabled
    }

    fun updateThemeMode(key: String) {
        prefs.edit().putString("theme_mode", key).apply()
        themeModeKey = key
    }

    fun updateTtsRate(rate: Float) {
        val clean = rate.coerceIn(0.5f, 2f)
        prefs.edit().putFloat("tts_rate", clean).apply()
        ttsRate = clean
    }

    fun updateTtsVoice(name: String) {
        prefs.edit().putString("tts_voice", name).apply()
        ttsVoiceName = name
    }

    fun updateTtsModel(key: String) {
        prefs.edit().putString("tts_model", key).apply()
        ttsModelKey = key
    }

    fun updateDefaultHighlightColor(color: String) {
        prefs.edit().putString("highlight_color", color).apply()
        highlightColorName = color
    }
}

package com.nightstand.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class BookInfoData(
    val title: String,
    val authors: String,
    val description: String? = null,
    val publishedYear: String? = null,
    val publisher: String? = null,
    val pageCount: Int? = null,
    val isbn10: String? = null,
    val isbn13: String? = null,
    val thumbnailUrl: String? = null,
    val averageRating: Float? = null,
    val ratingsCount: Int? = null,
    val categories: List<String> = emptyList(),
    val goodreadsUrl: String,
    val googleBooksUrl: String? = null,
    val openLibraryUrl: String? = null,
)

// Aggregates Google Books + Open Library metadata for a shelf book. Goodreads
// blocks automated scraping, so it is linked (search URL) rather than scraped;
// ratings/synopsis come from the other two sources.
suspend fun lookupBookInfo(book: Book): BookInfoData = withContext(Dispatchers.IO) {
    val cleanTitle = book.title
        .replace(Regex("\\s*\\([^)]*\\)\\s*$"), "")
        .replace(Regex("\\s*\\[[^\\]]*\\]\\s*$"), "")
        .trim()
        .ifBlank { book.title.trim() }
    val author = book.author.takeIf { it.isNotBlank() && !it.startsWith("Unknown", ignoreCase = true) } ?: ""
    val query = (cleanTitle + if (author.isNotBlank()) " $author" else "").trim()

    val goodreadsUrl = "https://www.goodreads.com/search?q=${enc(query)}"
    val fromGoogle = async { googleBooksInfo(cleanTitle, author) }
    val fromOpenLibrary = async { openLibraryInfo(cleanTitle, author) }
    val google = fromGoogle.await()
    val openLibrary = fromOpenLibrary.await()

    val merged = BookInfoData(
        title = google?.title ?: openLibrary?.title ?: cleanTitle,
        authors = google?.authors?.ifBlank { null } ?: openLibrary?.authors ?: author,
        description = google?.description ?: openLibrary?.description,
        publishedYear = google?.publishedYear ?: openLibrary?.publishedYear,
        publisher = google?.publisher ?: openLibrary?.publisher,
        pageCount = google?.pageCount ?: openLibrary?.pageCount,
        isbn10 = google?.isbn10 ?: openLibrary?.isbn10,
        isbn13 = google?.isbn13 ?: openLibrary?.isbn13,
        thumbnailUrl = google?.thumbnailUrl ?: openLibrary?.thumbnailUrl,
        averageRating = google?.averageRating ?: openLibrary?.averageRating,
        ratingsCount = google?.ratingsCount ?: openLibrary?.ratingsCount,
        categories = google?.categories?.ifEmpty { openLibrary?.categories } ?: openLibrary?.categories.orEmpty(),
        goodreadsUrl = goodreadsUrl,
        googleBooksUrl = google?.googleBooksUrl,
        openLibraryUrl = openLibrary?.openLibraryUrl,
    )
    if (google == null && openLibrary == null) {
        throw IllegalStateException("No match found for this book")
    }
    merged
}

private fun enc(value: String) = URLEncoder.encode(value, "UTF-8")

private fun getJson(url: String): JSONObject? {
    val conn = URL(url).openConnection() as HttpURLConnection
    conn.connectTimeout = 10_000
    conn.readTimeout = 15_000
    conn.setRequestProperty("Accept", "application/json")
    conn.setRequestProperty("User-Agent", "NightstandAndroid/0.1")
    return try {
        if (conn.responseCode !in 200..299) return null
        JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
    } catch (e: Exception) {
        null
    } finally {
        conn.disconnect()
    }
}

private fun scoreMatch(candidateTitle: String, candidateAuthor: String, wantedTitle: String, wantedAuthor: String): Int {
    var score = 0
    val ct = candidateTitle.lowercase()
    val wt = wantedTitle.lowercase()
    if (ct == wt) score += 3 else if (ct.contains(wt) || wt.contains(ct)) score += 2
    if (wantedAuthor.isNotBlank()) {
        val ca = candidateAuthor.lowercase()
        val wa = wantedAuthor.lowercase()
        if (ca.contains(wa) || wa.split(",").first().trim() in ca) score += 2
    }
    return score
}

private fun googleBooksInfo(title: String, author: String): BookInfoData? {
    val q = buildString {
        append("intitle:").append(title)
        if (author.isNotBlank()) append("+inauthor:").append(author)
    }
    val root = getJson("https://www.googleapis.com/books/v1/volumes?q=${enc(q)}&maxResults=5") ?: return null
    val items = root.optJSONArray("items") ?: return null
    var best: JSONObject? = null
    var bestScore = -1
    for (i in 0 until items.length()) {
        val info = items.optJSONObject(i)?.optJSONObject("volumeInfo") ?: continue
        val score = scoreMatch(info.optString("title"), info.optJSONArray("authors").stringsOrEmpty(), title, author)
        if (score > bestScore) {
            bestScore = score
            best = info
        }
    }
    val info = best ?: return null
    var isbn10: String? = null
    var isbn13: String? = null
    info.optJSONArray("industryIdentifiers")?.let { arr ->
        for (i in 0 until arr.length()) {
            val entry = arr.optJSONObject(i) ?: continue
            when (entry.optString("type")) {
                "ISBN_10" -> isbn10 = entry.optString("identifier")
                "ISBN_13" -> isbn13 = entry.optString("identifier")
            }
        }
    }
    val description = info.optString("description").stripHtml().ifBlank { null }
    return BookInfoData(
        title = info.optString("title").ifBlank { title },
        authors = info.optJSONArray("authors").stringsOrEmpty(),
        description = description,
        publishedYear = info.optString("publishedDate").take(4).takeIf { it.length == 4 && it.all(Char::isDigit) },
        publisher = info.optString("publisher").ifBlank { null },
        pageCount = info.optInt("pageCount").takeIf { it > 0 },
        isbn10 = isbn10,
        isbn13 = isbn13,
        thumbnailUrl = info.optJSONObject("imageLinks")?.optString("thumbnail")?.replace("http://", "https://"),
        averageRating = if (info.has("averageRating")) info.optDouble("averageRating").toFloat() else null,
        ratingsCount = if (info.has("ratingsCount")) info.optInt("ratingsCount") else null,
        categories = info.optJSONArray("categories")?.let { arr ->
            List(arr.length()) { arr.optString(it) }
        }.orEmpty(),
        goodreadsUrl = "",
        googleBooksUrl = info.optString("infoLink").ifBlank { null },
    )
}

private fun openLibraryInfo(title: String, author: String): BookInfoData? {
    val params = buildString {
        append("title=").append(enc(title))
        if (author.isNotBlank()) append("&author=").append(enc(author))
        append("&limit=5&fields=title,author_name,first_publish_year,cover_i,key,isbn,ratings_average,ratings_count,edition_key")
    }
    val root = getJson("https://openlibrary.org/search.json?$params") ?: return null
    val docs = root.optJSONArray("docs") ?: return null
    var best: JSONObject? = null
    var bestScore = -1
    for (i in 0 until docs.length()) {
        val doc = docs.optJSONObject(i) ?: continue
        val score = scoreMatch(
            doc.optString("title"),
            doc.optJSONArray("author_name").stringsOrEmpty(),
            title,
            author,
        )
        if (score > bestScore) {
            bestScore = score
            best = doc
        }
    }
    val doc = best ?: return null
    val workKey = doc.optString("key") // e.g. /works/OL123W
    var description: String? = null
    if (workKey.startsWith("/works/")) {
        val work = getJson("https://openlibrary.org$workKey.json")
        val desc = work?.opt("description")
        description = when (desc) {
            is String -> desc
            is JSONObject -> desc.optString("value").ifBlank { null }
            else -> null
        }
    }
    val isbns = doc.optJSONArray("isbn")
    val isbn13 = isbns?.let { arr ->
        (0 until arr.length()).firstNotNullOfOrNull { if (arr.optString(it).length == 13) arr.optString(it) else null }
    }
    val isbn10 = isbns?.let { arr ->
        (0 until arr.length()).firstNotNullOfOrNull { if (arr.optString(it).length == 10) arr.optString(it) else null }
    }
    return BookInfoData(
        title = doc.optString("title").ifBlank { title },
        authors = doc.optJSONArray("author_name").stringsOrEmpty(),
        description = description,
        publishedYear = doc.optInt("first_publish_year").takeIf { it > 0 }?.toString(),
        isbn10 = isbn10,
        isbn13 = isbn13,
        thumbnailUrl = doc.optInt("cover_i").takeIf { it > 0 }
            ?.let { "https://covers.openlibrary.org/b/id/$it-M.jpg" },
        averageRating = if (doc.has("ratings_average")) doc.optDouble("ratings_average").toFloat() else null,
        ratingsCount = if (doc.has("ratings_count")) doc.optInt("ratings_count") else null,
        goodreadsUrl = "",
        openLibraryUrl = workKey.takeIf { it.startsWith("/works/") }?.let { "https://openlibrary.org$it" },
    )
}

private fun String.stripHtml(): String =
    replace(Regex("<[^>]*>"), " ")
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace(Regex("\\s+"), " ")
        .trim()

private fun org.json.JSONArray?.stringsOrEmpty(): String {
    if (this == null) return ""
    return (0 until length()).joinToString(", ") { optString(it) }.trim()
}

package com.nightstand.app.data

import android.content.Context
import org.json.JSONObject

data class RecentBook(
    val id: String,
    val title: String,
    val author: String,
    val format: String,
    val coverUrl: String?,
) {
    fun toBook(): Book = Book(
        id = id,
        title = title,
        author = author,
        format = format,
        coverUrl = coverUrl,
    )
}

data class RecentManga(
    val seriesId: String,
    val seriesTitle: String,
    val coverUrl: String?,
    val chapterId: String,
    val chapterTitle: String,
)

object RecentReadingStore {
    private const val PREFS = "nightstand_recent"
    private const val KEY_BOOK = "last_book"
    private const val KEY_MANGA = "last_manga"

    fun recordBook(context: Context, book: Book) {
        val json = JSONObject()
            .put("id", book.id)
            .put("title", book.title)
            .put("author", book.author)
            .put("format", book.format)
            .put("coverUrl", book.coverUrl ?: JSONObject.NULL)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_BOOK, json.toString())
            .apply()
    }

    fun lastBook(context: Context): RecentBook? {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_BOOK, null) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            RecentBook(
                id = o.optString("id"),
                title = o.optString("title"),
                author = o.optString("author"),
                format = o.optString("format", "pdf"),
                coverUrl = if (o.isNull("coverUrl")) null else o.optString("coverUrl"),
            )
        }.getOrNull()?.takeIf { it.id.isNotBlank() }
    }

    fun recordManga(context: Context, series: MangaSeries, chapter: MangaChapter) {
        val json = JSONObject()
            .put("seriesId", series.id.ifBlank { chapter.seriesId })
            .put("seriesTitle", series.title)
            .put("coverUrl", series.coverUrl ?: JSONObject.NULL)
            .put("chapterId", chapter.id)
            .put("chapterTitle", chapter.title)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_MANGA, json.toString())
            .apply()
    }

    fun lastManga(context: Context): RecentManga? {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_MANGA, null) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            RecentManga(
                seriesId = o.optString("seriesId"),
                seriesTitle = o.optString("seriesTitle"),
                coverUrl = if (o.isNull("coverUrl")) null else o.optString("coverUrl"),
                chapterId = o.optString("chapterId"),
                chapterTitle = o.optString("chapterTitle"),
            )
        }.getOrNull()?.takeIf { it.seriesId.isNotBlank() && it.chapterId.isNotBlank() }
    }
}

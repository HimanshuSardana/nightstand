package com.nightstand.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

data class StarredChapter(
    val chapterId: String,
    val seriesId: String,
    val seriesTitle: String = "",
    val chapterNumber: Double = 0.0,
    val chapterTitle: String = "",
    val starredAt: Long = 0L,
) {
    val numberText: String
        get() = if (chapterNumber % 1.0 == 0.0) chapterNumber.toInt().toString() else chapterNumber.toString()
}

object MangaStarStore {
    private lateinit var prefs: SharedPreferences

    var starred by mutableStateOf<List<StarredChapter>>(emptyList())
        private set

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.getSharedPreferences("nightstand_manga_stars", Context.MODE_PRIVATE)
        val raw = prefs.getString("stars", null) ?: "[]"
        starred = runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) {
                val o = arr.getJSONObject(it)
                StarredChapter(
                    chapterId = o.optString("chapterId"),
                    seriesId = o.optString("seriesId"),
                    seriesTitle = o.optString("seriesTitle"),
                    chapterNumber = o.optDouble("chapterNumber", 0.0),
                    chapterTitle = o.optString("chapterTitle"),
                    starredAt = o.optLong("starredAt", 0L),
                )
            }.filter { it.chapterId.isNotBlank() }
        }.getOrDefault(emptyList()).sortedByDescending { it.starredAt }
    }

    fun isStarred(chapterId: String): Boolean =
        chapterId.isNotBlank() && starred.any { it.chapterId == chapterId }

    fun toggle(chapter: MangaChapter, series: MangaSeries?) {
        toggle(
            StarredChapter(
                chapterId = chapter.id,
                seriesId = chapter.seriesId.ifBlank { series?.id.orEmpty() },
                seriesTitle = series?.title.orEmpty(),
                chapterNumber = chapter.number,
                chapterTitle = chapter.title,
            ),
        )
    }

    fun toggle(item: StarredChapter) {
        if (item.chapterId.isBlank()) return
        starred = if (isStarred(item.chapterId)) {
            starred.filterNot { it.chapterId == item.chapterId }
        } else {
            listOf(item.copy(starredAt = if (item.starredAt > 0) item.starredAt else System.currentTimeMillis())) + starred
        }
        persist()
    }

    private fun persist() {
        val arr = JSONArray()
        starred.forEach { item ->
            arr.put(
                JSONObject()
                    .put("chapterId", item.chapterId)
                    .put("seriesId", item.seriesId)
                    .put("seriesTitle", item.seriesTitle)
                    .put("chapterNumber", item.chapterNumber)
                    .put("chapterTitle", item.chapterTitle)
                    .put("starredAt", item.starredAt),
            )
        }
        prefs.edit().putString("stars", arr.toString()).apply()
    }
}

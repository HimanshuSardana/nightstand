package com.nightstand.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

data class MangaDayReading(
    val epochDay: Long,
    val pages: Long,
    val millis: Long,
    val sessions: Int,
    val chapters: Int,
) {
    val isActive: Boolean get() = pages > 0 || millis >= 60_000
}

data class MangaSeriesStats(
    val seriesId: String,
    val title: String,
    val pages: Long,
    val millis: Long,
    val sessions: Int,
    val chapters: Int,
    val chapterCount: Int,
    val lastReadAt: Long,
)

data class MangaStatsSnapshot(
    val totalPages: Long,
    val totalMillis: Long,
    val totalSessions: Int,
    val totalChapters: Int,
    val readingDays: Int,
    val currentStreak: Int,
    val longestStreak: Int,
    val days: Map<Long, MangaDayReading>,
    val series: List<MangaSeriesStats>,
    val hourMillis: List<Long>,
) {
    val peakHour: Int?
        get() {
            val max = hourMillis.maxOrNull() ?: 0L
            if (max <= 0L) return null
            return hourMillis.indexOf(max)
        }
}

/** Local manga reading activity, twin of ReadingStatsStore (pages instead of words). */
object MangaStatsStore {
    private lateinit var prefs: SharedPreferences
    private val lock = Any()

    private class DayAccum(
        var pages: Long = 0L,
        var millis: Long = 0L,
        var sessions: Int = 0,
        var chapters: Int = 0,
    )

    private class SeriesAccum(
        var title: String,
        var pages: Long = 0L,
        var millis: Long = 0L,
        var sessions: Int = 0,
        var chapters: Int = 0,
        var chapterCount: Int = 0,
        var lastReadAt: Long = 0L,
    )

    private val days = mutableMapOf<Long, DayAccum>()
    private val series = mutableMapOf<String, SeriesAccum>()
    private val chapterFurthest = mutableMapOf<String, Int>()
    private val completedChapters = mutableSetOf<String>()
    private val hourMillis = LongArray(24)

    var revision by mutableIntStateOf(0)
        private set

    fun init(context: Context) {
        prefs = context.getSharedPreferences("nightstand_manga_stats", Context.MODE_PRIVATE)
        synchronized(lock) {
            days.clear()
            series.clear()
            chapterFurthest.clear()
            completedChapters.clear()
            hourMillis.fill(0L)
            val raw = prefs.getString("stats", null) ?: return
            runCatching {
                val root = JSONObject(raw)
                root.optJSONObject("days")?.let { daysObj ->
                    val keys = daysObj.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val day = key.toLongOrNull() ?: continue
                        val o = daysObj.optJSONObject(key) ?: continue
                        days[day] = DayAccum(
                            pages = o.optLong("pages", 0L),
                            millis = o.optLong("millis", 0L),
                            sessions = o.optInt("sessions", 0),
                            chapters = o.optInt("chapters", 0),
                        )
                    }
                }
                root.optJSONObject("series")?.let { seriesObj ->
                    val keys = seriesObj.keys()
                    while (keys.hasNext()) {
                        val id = keys.next()
                        val o = seriesObj.optJSONObject(id) ?: continue
                        series[id] = SeriesAccum(
                            title = o.optString("title"),
                            pages = o.optLong("pages", 0L),
                            millis = o.optLong("millis", 0L),
                            sessions = o.optInt("sessions", 0),
                            chapters = o.optInt("chapters", 0),
                            chapterCount = o.optInt("chapterCount", 0),
                            lastReadAt = o.optLong("lastReadAt", 0L),
                        )
                    }
                }
                root.optJSONObject("chapterFurthest")?.let { obj ->
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val id = keys.next()
                        chapterFurthest[id] = obj.optInt(id, -1)
                    }
                }
                root.optJSONArray("completedChapters")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val id = arr.optString(i)
                        if (id.isNotBlank()) completedChapters.add(id)
                    }
                }
                root.optJSONArray("hours")?.let { hours ->
                    for (i in 0 until minOf(24, hours.length())) {
                        hourMillis[i] = hours.optLong(i, 0L).coerceAtLeast(0L)
                    }
                }
            }
        }
    }

    private fun persistLocked() {
        val root = JSONObject()
        val daysObj = JSONObject()
        days.forEach { (day, entry) ->
            daysObj.put(
                day.toString(),
                JSONObject()
                    .put("pages", entry.pages)
                    .put("millis", entry.millis)
                    .put("sessions", entry.sessions)
                    .put("chapters", entry.chapters),
            )
        }
        root.put("days", daysObj)
        val seriesObj = JSONObject()
        series.forEach { (id, entry) ->
            seriesObj.put(
                id,
                JSONObject()
                    .put("title", entry.title)
                    .put("pages", entry.pages)
                    .put("millis", entry.millis)
                    .put("sessions", entry.sessions)
                    .put("chapters", entry.chapters)
                    .put("chapterCount", entry.chapterCount)
                    .put("lastReadAt", entry.lastReadAt),
            )
        }
        root.put("series", seriesObj)
        val furthestObj = JSONObject()
        chapterFurthest.forEach { (id, page) -> furthestObj.put(id, page) }
        root.put("chapterFurthest", furthestObj)
        val completed = JSONArray()
        completedChapters.forEach { completed.put(it) }
        root.put("completedChapters", completed)
        val hours = JSONArray()
        for (i in 0 until 24) hours.put(hourMillis[i])
        root.put("hours", hours)
        prefs.edit().putString("stats", root.toString()).apply()
    }

    private fun ensureSeries(seriesId: String, title: String, chapterCount: Int): SeriesAccum {
        val existing = series[seriesId]
        if (existing != null) {
            if (title.isNotBlank() && existing.title != title) existing.title = title
            if (chapterCount > existing.chapterCount) existing.chapterCount = chapterCount
            return existing
        }
        val cleanTitle = title.ifBlank { "Manga" }
        return SeriesAccum(cleanTitle, chapterCount = chapterCount.coerceAtLeast(0)).also {
            series[seriesId] = it
        }
    }

    fun recordPage(
        seriesId: String,
        seriesTitle: String,
        chapterId: String,
        seriesChapterCount: Int,
        pageIndex: Int,
    ) {
        if (pageIndex < 0) return
        val now = System.currentTimeMillis()
        val epochDay = LocalDate.now().toEpochDay()
        synchronized(lock) {
            val furthest = chapterFurthest[chapterId] ?: -1
            if (pageIndex <= furthest) {
                val existing = series[seriesId]
                if (existing != null) {
                    if (seriesTitle.isNotBlank() && existing.title != seriesTitle) existing.title = seriesTitle
                    if (seriesChapterCount > existing.chapterCount) existing.chapterCount = seriesChapterCount
                }
                return
            }
            val delta = (pageIndex - furthest).toLong()
            chapterFurthest[chapterId] = pageIndex
            val day = days.getOrPut(epochDay) { DayAccum() }
            day.pages += delta
            val entry = ensureSeries(seriesId, seriesTitle, seriesChapterCount)
            entry.pages += delta
            entry.lastReadAt = maxOf(entry.lastReadAt, now)
            persistLocked()
            revision++
        }
    }

    /** A slider jump skips directly to a page without counting the pages in between. */
    fun skipToPage(chapterId: String, pageIndex: Int) {
        if (pageIndex < 0) return
        synchronized(lock) {
            val furthest = chapterFurthest[chapterId] ?: -1
            if (pageIndex > furthest) {
                chapterFurthest[chapterId] = pageIndex
                persistLocked()
            }
        }
    }

    fun recordReadingTime(seriesId: String, title: String, millis: Long) {
        if (millis <= 0L) return
        val now = System.currentTimeMillis()
        val epochDay = LocalDate.now().toEpochDay()
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY).coerceIn(0, 23)
        synchronized(lock) {
            val day = days.getOrPut(epochDay) { DayAccum() }
            day.millis += millis
            val entry = ensureSeries(seriesId, title, 0)
            entry.millis += millis
            entry.lastReadAt = maxOf(entry.lastReadAt, now)
            hourMillis[hour] += millis
            persistLocked()
            revision++
        }
    }

    fun recordSession(seriesId: String, title: String) {
        val now = System.currentTimeMillis()
        val epochDay = LocalDate.now().toEpochDay()
        synchronized(lock) {
            val day = days.getOrPut(epochDay) { DayAccum() }
            day.sessions += 1
            val entry = ensureSeries(seriesId, title, 0)
            entry.sessions += 1
            entry.lastReadAt = maxOf(entry.lastReadAt, now)
            persistLocked()
            revision++
        }
    }

    fun markChapterCompleted(
        seriesId: String,
        seriesTitle: String,
        chapterId: String,
        seriesChapterCount: Int,
    ) {
        val now = System.currentTimeMillis()
        val epochDay = LocalDate.now().toEpochDay()
        synchronized(lock) {
            if (!completedChapters.add(chapterId)) return
            val day = days.getOrPut(epochDay) { DayAccum() }
            day.chapters += 1
            val entry = ensureSeries(seriesId, seriesTitle, seriesChapterCount)
            entry.chapters += 1
            entry.lastReadAt = maxOf(entry.lastReadAt, now)
            persistLocked()
            revision++
        }
    }

    fun snapshot(): MangaStatsSnapshot = synchronized(lock) {
        val dayCopy = days.mapValues { (day, entry) ->
            MangaDayReading(day, entry.pages, entry.millis, entry.sessions, entry.chapters)
        }
        val seriesCopy = series.map { (id, entry) ->
            MangaSeriesStats(
                seriesId = id,
                title = entry.title,
                pages = entry.pages,
                millis = entry.millis,
                sessions = entry.sessions,
                chapters = entry.chapters,
                chapterCount = entry.chapterCount,
                lastReadAt = entry.lastReadAt,
            )
        }.sortedWith(compareByDescending<MangaSeriesStats> { it.millis }.thenByDescending { it.lastReadAt })
        val activeDays = dayCopy.values.filter { it.isActive }.map { it.epochDay }.sorted()
        val activeSet = activeDays.toSet()
        val today = LocalDate.now().toEpochDay()
        var cursor = if (today in activeSet) today else today - 1
        var currentStreak = 0
        while (cursor in activeSet) {
            currentStreak++
            cursor--
        }
        var longestStreak = 0
        var run = 0
        var previous: Long? = null
        for (day in activeDays) {
            run = if (previous != null && day == previous + 1) run + 1 else 1
            if (run > longestStreak) longestStreak = run
            previous = day
        }
        MangaStatsSnapshot(
            totalPages = dayCopy.values.sumOf { it.pages },
            totalMillis = dayCopy.values.sumOf { it.millis },
            totalSessions = dayCopy.values.sumOf { it.sessions },
            totalChapters = dayCopy.values.sumOf { it.chapters },
            readingDays = activeSet.size,
            currentStreak = currentStreak,
            longestStreak = longestStreak,
            days = dayCopy,
            series = seriesCopy,
            hourMillis = hourMillis.toList(),
        )
    }
}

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

/** Local manga reading activity, synced with the server via additive deltas. */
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

    private val pendingDays = mutableMapOf<Long, DayAccum>()
    private val pendingSeries = mutableMapOf<String, SeriesAccum>()
    private val pendingChapterFurthest = mutableMapOf<String, Int>()
    private val pendingCompleted = mutableSetOf<String>()
    private val pendingHours = LongArray(24)

    var revision by mutableIntStateOf(0)
        private set

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.getSharedPreferences("nightstand_manga_stats", Context.MODE_PRIVATE)
        synchronized(lock) {
            days.clear()
            series.clear()
            chapterFurthest.clear()
            completedChapters.clear()
            hourMillis.fill(0L)
            pendingDays.clear()
            pendingSeries.clear()
            pendingChapterFurthest.clear()
            pendingCompleted.clear()
            pendingHours.fill(0L)
            parseInto(
                prefs.getString("stats", null),
                days,
                series,
                chapterFurthest,
                completedChapters,
                hourMillis,
            )
            parseInto(
                prefs.getString("pending", null),
                pendingDays,
                pendingSeries,
                pendingChapterFurthest,
                pendingCompleted,
                pendingHours,
            )
            if (!prefs.getBoolean("sync_seeded", false)) {
                copyDays(days, pendingDays)
                copySeries(series, pendingSeries)
                pendingChapterFurthest.putAll(chapterFurthest)
                pendingCompleted.addAll(completedChapters)
                hourMillis.copyInto(pendingHours)
                prefs.edit().putBoolean("sync_seeded", true).apply()
                persistPendingLocked()
            }
        }
    }

    private fun parseInto(
        raw: String?,
        targetDays: MutableMap<Long, DayAccum>,
        targetSeries: MutableMap<String, SeriesAccum>,
        targetFurthest: MutableMap<String, Int>,
        targetCompleted: MutableSet<String>,
        targetHours: LongArray,
    ) {
        if (raw.isNullOrBlank()) return
        runCatching {
            val root = JSONObject(raw)
            root.optJSONObject("days")?.let { daysObj ->
                val keys = daysObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val day = key.toLongOrNull() ?: continue
                    val o = daysObj.optJSONObject(key) ?: continue
                    targetDays[day] = DayAccum(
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
                    targetSeries[id] = SeriesAccum(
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
                    targetFurthest[id] = obj.optInt(id, -1)
                }
            }
            root.optJSONArray("completedChapters")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val id = arr.optString(i)
                    if (id.isNotBlank()) targetCompleted.add(id)
                }
            }
            root.optJSONArray("hours")?.let { hours ->
                for (i in 0 until minOf(24, hours.length())) {
                    targetHours[i] = hours.optLong(i, 0L).coerceAtLeast(0L)
                }
            }
        }
    }

    private fun copyDays(from: Map<Long, DayAccum>, to: MutableMap<Long, DayAccum>) {
        from.forEach { (day, entry) ->
            to[day] = DayAccum(entry.pages, entry.millis, entry.sessions, entry.chapters)
        }
    }

    private fun copySeries(from: Map<String, SeriesAccum>, to: MutableMap<String, SeriesAccum>) {
        from.forEach { (id, entry) ->
            to[id] = SeriesAccum(
                title = entry.title,
                pages = entry.pages,
                millis = entry.millis,
                sessions = entry.sessions,
                chapters = entry.chapters,
                chapterCount = entry.chapterCount,
                lastReadAt = entry.lastReadAt,
            )
        }
    }

    private fun encodeLocked(
        sourceDays: Map<Long, DayAccum>,
        sourceSeries: Map<String, SeriesAccum>,
        sourceFurthest: Map<String, Int>,
        sourceCompleted: Set<String>,
        sourceHours: LongArray,
    ): JSONObject {
        val root = JSONObject()
        val daysObj = JSONObject()
        sourceDays.forEach { (day, entry) ->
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
        sourceSeries.forEach { (id, entry) ->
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
        sourceFurthest.forEach { (id, page) -> furthestObj.put(id, page) }
        root.put("chapterFurthest", furthestObj)
        val completed = JSONArray()
        sourceCompleted.sorted().forEach { completed.put(it) }
        root.put("completedChapters", completed)
        val hours = JSONArray()
        for (i in 0 until 24) hours.put(sourceHours[i])
        root.put("hours", hours)
        return root
    }

    private fun persistLocked() {
        prefs.edit().putString(
            "stats",
            encodeLocked(
                days,
                series,
                chapterFurthest,
                completedChapters,
                hourMillis,
            ).toString(),
        ).apply()
    }

    private fun persistPendingLocked() {
        prefs.edit().putString(
            "pending",
            encodeLocked(
                pendingDays,
                pendingSeries,
                pendingChapterFurthest,
                pendingCompleted,
                pendingHours,
            ).toString(),
        ).apply()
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

    private fun ensurePendingSeries(seriesId: String, title: String, chapterCount: Int): SeriesAccum {
        val existing = pendingSeries[seriesId]
        if (existing != null) {
            if (title.isNotBlank() && existing.title != title) existing.title = title
            if (chapterCount > existing.chapterCount) existing.chapterCount = chapterCount
            return existing
        }
        val cleanTitle = title.ifBlank { "Manga" }
        return SeriesAccum(cleanTitle, chapterCount = chapterCount.coerceAtLeast(0)).also {
            pendingSeries[seriesId] = it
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

            val pendingFurthest = pendingChapterFurthest[chapterId] ?: -1
            if (pageIndex > pendingFurthest) pendingChapterFurthest[chapterId] = pageIndex
            val pday = pendingDays.getOrPut(epochDay) { DayAccum() }
            pday.pages += delta
            val pentry = ensurePendingSeries(seriesId, seriesTitle, seriesChapterCount)
            pentry.pages += delta
            pentry.lastReadAt = maxOf(pentry.lastReadAt, now)

            persistLocked()
            persistPendingLocked()
            revision++
        }
    }

    /** A slider jump skips directly to a page without counting the pages in between. */
    fun skipToPage(chapterId: String, pageIndex: Int) {
        if (pageIndex < 0) return
        synchronized(lock) {
            var localChanged = false
            var pendingChanged = false
            val furthest = chapterFurthest[chapterId] ?: -1
            if (pageIndex > furthest) {
                chapterFurthest[chapterId] = pageIndex
                localChanged = true
            }
            val pendingFurthest = pendingChapterFurthest[chapterId] ?: -1
            if (pageIndex > pendingFurthest) {
                pendingChapterFurthest[chapterId] = pageIndex
                pendingChanged = true
            }
            if (localChanged) persistLocked()
            if (pendingChanged) persistPendingLocked()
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

            val pday = pendingDays.getOrPut(epochDay) { DayAccum() }
            pday.millis += millis
            val pentry = ensurePendingSeries(seriesId, title, 0)
            pentry.millis += millis
            pentry.lastReadAt = maxOf(pentry.lastReadAt, now)
            pendingHours[hour] += millis

            persistLocked()
            persistPendingLocked()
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

            val pday = pendingDays.getOrPut(epochDay) { DayAccum() }
            pday.sessions += 1
            val pentry = ensurePendingSeries(seriesId, title, 0)
            pentry.sessions += 1
            pentry.lastReadAt = maxOf(pentry.lastReadAt, now)

            persistLocked()
            persistPendingLocked()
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

            val pday = pendingDays.getOrPut(epochDay) { DayAccum() }
            pday.chapters += 1
            val pentry = ensurePendingSeries(seriesId, seriesTitle, seriesChapterCount)
            pentry.chapters += 1
            pentry.lastReadAt = maxOf(pentry.lastReadAt, now)
            pendingCompleted.add(chapterId)

            persistLocked()
            persistPendingLocked()
            revision++
        }
    }

    fun pendingSnapshot(): JSONObject = synchronized(lock) {
        encodeLocked(
            pendingDays,
            pendingSeries,
            pendingChapterFurthest,
            pendingCompleted,
            pendingHours,
        )
    }

    fun applySynced(remote: JSONObject?, sent: JSONObject) {
        val sentDays = mutableMapOf<Long, DayAccum>()
        val sentSeries = mutableMapOf<String, SeriesAccum>()
        val sentFurthest = mutableMapOf<String, Int>()
        val sentCompleted = mutableSetOf<String>()
        val sentHours = LongArray(24)
        parseInto(sent.toString(), sentDays, sentSeries, sentFurthest, sentCompleted, sentHours)

        val remoteDays = mutableMapOf<Long, DayAccum>()
        val remoteSeries = mutableMapOf<String, SeriesAccum>()
        val remoteFurthest = mutableMapOf<String, Int>()
        val remoteCompleted = mutableSetOf<String>()
        val remoteHours = LongArray(24)
        parseInto(
            remote?.toString(),
            remoteDays,
            remoteSeries,
            remoteFurthest,
            remoteCompleted,
            remoteHours,
        )

        synchronized(lock) {
            val remainderDays = mutableMapOf<Long, DayAccum>()
            pendingDays.forEach { (day, current) ->
                val sentDay = sentDays[day]
                val pages = (current.pages - (sentDay?.pages ?: 0L)).coerceAtLeast(0L)
                val millis = (current.millis - (sentDay?.millis ?: 0L)).coerceAtLeast(0L)
                val sessions = (current.sessions - (sentDay?.sessions ?: 0)).coerceAtLeast(0)
                val chapters = (current.chapters - (sentDay?.chapters ?: 0)).coerceAtLeast(0)
                if (pages > 0L || millis > 0L || sessions > 0 || chapters > 0) {
                    remainderDays[day] = DayAccum(pages, millis, sessions, chapters)
                }
            }
            val remainderSeries = mutableMapOf<String, SeriesAccum>()
            pendingSeries.forEach { (id, current) ->
                val sentEntry = sentSeries[id]
                val pages = (current.pages - (sentEntry?.pages ?: 0L)).coerceAtLeast(0L)
                val millis = (current.millis - (sentEntry?.millis ?: 0L)).coerceAtLeast(0L)
                val sessions = (current.sessions - (sentEntry?.sessions ?: 0)).coerceAtLeast(0)
                val chapters = (current.chapters - (sentEntry?.chapters ?: 0)).coerceAtLeast(0)
                val lastReadAt = if (current.lastReadAt > (sentEntry?.lastReadAt ?: 0L)) {
                    current.lastReadAt
                } else {
                    0L
                }
                val chapterCount = if (current.chapterCount > (sentEntry?.chapterCount ?: 0)) {
                    current.chapterCount
                } else {
                    0
                }
                if (pages > 0L || millis > 0L || sessions > 0 || chapters > 0 ||
                    lastReadAt > 0L || chapterCount > 0
                ) {
                    remainderSeries[id] = SeriesAccum(
                        title = current.title,
                        pages = pages,
                        millis = millis,
                        sessions = sessions,
                        chapters = chapters,
                        chapterCount = chapterCount,
                        lastReadAt = lastReadAt,
                    )
                }
            }
            val remainderFurthest = mutableMapOf<String, Int>()
            pendingChapterFurthest.forEach { (id, page) ->
                val sentPage = sentFurthest[id]
                if (sentPage == null || page > sentPage) remainderFurthest[id] = page
            }
            val remainderCompleted = pendingCompleted.filterNot { it in sentCompleted }.toMutableSet()
            val remainderHours = LongArray(24) {
                (pendingHours[it] - sentHours[it]).coerceAtLeast(0L)
            }

            days.clear()
            series.clear()
            chapterFurthest.clear()
            completedChapters.clear()
            hourMillis.fill(0L)
            copyDays(remoteDays, days)
            copySeries(remoteSeries, series)
            chapterFurthest.putAll(remoteFurthest)
            completedChapters.addAll(remoteCompleted)
            remoteHours.copyInto(hourMillis)

            remainderDays.forEach { (day, add) ->
                val cur = days.getOrPut(day) { DayAccum() }
                cur.pages += add.pages
                cur.millis += add.millis
                cur.sessions += add.sessions
                cur.chapters += add.chapters
            }
            remainderSeries.forEach { (id, add) ->
                val cur = ensureSeries(id, add.title, add.chapterCount)
                if (add.title.isNotBlank()) cur.title = add.title
                cur.pages += add.pages
                cur.millis += add.millis
                cur.sessions += add.sessions
                cur.chapters += add.chapters
                if (add.chapterCount > cur.chapterCount) cur.chapterCount = add.chapterCount
                cur.lastReadAt = maxOf(cur.lastReadAt, add.lastReadAt)
            }
            remainderFurthest.forEach { (id, page) ->
                val cur = chapterFurthest[id] ?: -1
                if (page > cur) chapterFurthest[id] = page
            }
            completedChapters.addAll(remainderCompleted)
            for (i in 0 until 24) hourMillis[i] += remainderHours[i]

            pendingDays.clear()
            pendingSeries.clear()
            pendingChapterFurthest.clear()
            pendingCompleted.clear()
            pendingHours.fill(0L)
            copyDays(remainderDays, pendingDays)
            copySeries(remainderSeries, pendingSeries)
            pendingChapterFurthest.putAll(remainderFurthest)
            pendingCompleted.addAll(remainderCompleted)
            remainderHours.copyInto(pendingHours)

            persistLocked()
            persistPendingLocked()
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

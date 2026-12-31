package com.nightstand.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

data class DayReading(
    val epochDay: Long,
    val words: Long,
    val millis: Long,
    val sessions: Int,
) {
    val isActive: Boolean get() = words > 0 || millis >= 60_000
}

data class BookReadingStats(
    val bookId: String,
    val title: String,
    val words: Long,
    val millis: Long,
    val sessions: Int,
    val lastReadAt: Long,
)

data class ReadingStatsSnapshot(
    val totalWords: Long,
    val totalMillis: Long,
    val totalSessions: Int,
    val readingDays: Int,
    val currentStreak: Int,
    val longestStreak: Int,
    val days: Map<Long, DayReading>,
    val books: List<BookReadingStats>,
    val hourMillis: List<Long>,
) {
    val peakHour: Int?
        get() {
            val max = hourMillis.maxOrNull() ?: 0L
            if (max <= 0L) return null
            return hourMillis.indexOf(max)
        }
}

/**
 * Local reading activity: words read, time spent reading, sessions and the
 * daily/hourly buckets needed for the Statistics screen and wrapped-style
 * summaries. Stored on-device alongside the other reader preferences.
 */
object ReadingStatsStore {
    private lateinit var prefs: SharedPreferences
    private val lock = Any()

    private class DayAccum(var words: Long = 0L, var millis: Long = 0L, var sessions: Int = 0)
    private class BookAccum(var title: String, var words: Long = 0L, var millis: Long = 0L, var sessions: Int = 0, var lastReadAt: Long = 0L)

    private val days = mutableMapOf<Long, DayAccum>()
    private val books = mutableMapOf<String, BookAccum>()
    private val hourMillis = LongArray(24)

    var revision by mutableIntStateOf(0)
        private set

    fun init(context: Context) {
        prefs = context.getSharedPreferences("nightstand_reading_stats", Context.MODE_PRIVATE)
        synchronized(lock) {
            days.clear()
            books.clear()
            hourMillis.fill(0L)
            val raw = prefs.getString("stats", null) ?: return
            runCatching {
                val root = JSONObject(raw)
                val daysObj = root.optJSONObject("days")
                if (daysObj != null) {
                    val keys = daysObj.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val day = key.toLongOrNull() ?: continue
                        val o = daysObj.optJSONObject(key) ?: continue
                        days[day] = DayAccum(
                            words = o.optLong("words", 0L),
                            millis = o.optLong("millis", 0L),
                            sessions = o.optInt("sessions", 0),
                        )
                    }
                }
                val booksObj = root.optJSONObject("books")
                if (booksObj != null) {
                    val keys = booksObj.keys()
                    while (keys.hasNext()) {
                        val id = keys.next()
                        val o = booksObj.optJSONObject(id) ?: continue
                        books[id] = BookAccum(
                            title = o.optString("title"),
                            words = o.optLong("words", 0L),
                            millis = o.optLong("millis", 0L),
                            sessions = o.optInt("sessions", 0),
                            lastReadAt = o.optLong("lastReadAt", 0L),
                        )
                    }
                }
                val hours = root.optJSONArray("hours")
                if (hours != null) {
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
                    .put("words", entry.words)
                    .put("millis", entry.millis)
                    .put("sessions", entry.sessions),
            )
        }
        root.put("days", daysObj)
        val booksObj = JSONObject()
        books.forEach { (id, entry) ->
            booksObj.put(
                id,
                JSONObject()
                    .put("title", entry.title)
                    .put("words", entry.words)
                    .put("millis", entry.millis)
                    .put("sessions", entry.sessions)
                    .put("lastReadAt", entry.lastReadAt),
            )
        }
        root.put("books", booksObj)
        val hours = JSONArray()
        for (i in 0 until 24) hours.put(hourMillis[i])
        root.put("hours", hours)
        prefs.edit().putString("stats", root.toString()).apply()
    }

    private fun ensureBook(bookId: String, title: String): BookAccum {
        val existing = books[bookId]
        if (existing != null) {
            if (title.isNotBlank() && existing.title != title) existing.title = title
            return existing
        }
        val cleanTitle = title.ifBlank { "Untitled" }
        return BookAccum(cleanTitle).also { books[bookId] = it }
    }

    fun hasBook(bookId: String): Boolean = synchronized(lock) { books.containsKey(bookId) }

    fun addWords(bookId: String, title: String, words: Long) {
        if (words <= 0L) return
        val now = System.currentTimeMillis()
        val epochDay = LocalDate.now().toEpochDay()
        synchronized(lock) {
            val day = days.getOrPut(epochDay) { DayAccum() }
            day.words += words
            val book = ensureBook(bookId, title)
            book.words += words
            book.lastReadAt = maxOf(book.lastReadAt, now)
            persistLocked()
            revision++
        }
    }

    fun addReadingTime(bookId: String, title: String, millis: Long) {
        if (millis <= 0L) return
        val now = System.currentTimeMillis()
        val epochDay = LocalDate.now().toEpochDay()
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY).coerceIn(0, 23)
        synchronized(lock) {
            val day = days.getOrPut(epochDay) { DayAccum() }
            day.millis += millis
            val book = ensureBook(bookId, title)
            book.millis += millis
            book.lastReadAt = maxOf(book.lastReadAt, now)
            hourMillis[hour] += millis
            persistLocked()
            revision++
        }
    }

    fun addSession(bookId: String, title: String) {
        val now = System.currentTimeMillis()
        val epochDay = LocalDate.now().toEpochDay()
        synchronized(lock) {
            val day = days.getOrPut(epochDay) { DayAccum() }
            day.sessions += 1
            val book = ensureBook(bookId, title)
            book.sessions += 1
            book.lastReadAt = maxOf(book.lastReadAt, now)
            persistLocked()
            revision++
        }
    }

    fun snapshot(): ReadingStatsSnapshot = synchronized(lock) {
        val dayCopy = days.mapValues { (day, entry) ->
            DayReading(day, entry.words, entry.millis, entry.sessions)
        }
        val bookCopy = books.map { (id, entry) ->
            BookReadingStats(id, entry.title, entry.words, entry.millis, entry.sessions, entry.lastReadAt)
        }.sortedWith(compareByDescending<BookReadingStats> { it.millis }.thenByDescending { it.lastReadAt })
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
        ReadingStatsSnapshot(
            totalWords = dayCopy.values.sumOf { it.words },
            totalMillis = dayCopy.values.sumOf { it.millis },
            totalSessions = dayCopy.values.sumOf { it.sessions },
            readingDays = activeSet.size,
            currentStreak = currentStreak,
            longestStreak = longestStreak,
            days = dayCopy,
            books = bookCopy,
            hourMillis = hourMillis.toList(),
        )
    }
}

fun String.readingWordCount(): Int {
    var count = 0
    var inWord = false
    for (ch in this) {
        if (ch.isWhitespace()) {
            inWord = false
        } else if (!inWord) {
            count++
            inWord = true
        }
    }
    return count
}

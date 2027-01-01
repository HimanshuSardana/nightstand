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
 * Reading activity: words read, time spent reading, sessions and the
 * daily/hourly buckets needed for the Statistics screen and wrapped-style
 * summaries. Local state is merged with the server via additive deltas so
 * stats survive reinstalls and stay in sync across devices.
 */
object ReadingStatsStore {
    private lateinit var prefs: SharedPreferences
    private val lock = Any()

    private class DayAccum(var words: Long = 0L, var millis: Long = 0L, var sessions: Int = 0)
    private class BookAccum(
        var title: String,
        var words: Long = 0L,
        var millis: Long = 0L,
        var sessions: Int = 0,
        var lastReadAt: Long = 0L,
    )

    private val days = mutableMapOf<Long, DayAccum>()
    private val books = mutableMapOf<String, BookAccum>()
    private val hourMillis = LongArray(24)

    private val pendingDays = mutableMapOf<Long, DayAccum>()
    private val pendingBooks = mutableMapOf<String, BookAccum>()
    private val pendingHours = LongArray(24)

    var revision by mutableIntStateOf(0)
        private set

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.getSharedPreferences("nightstand_reading_stats", Context.MODE_PRIVATE)
        synchronized(lock) {
            days.clear()
            books.clear()
            hourMillis.fill(0L)
            pendingDays.clear()
            pendingBooks.clear()
            pendingHours.fill(0L)
            parseInto(prefs.getString("stats", null), days, books, hourMillis)
            parseInto(prefs.getString("pending", null), pendingDays, pendingBooks, pendingHours)
            if (!prefs.getBoolean("sync_seeded", false)) {
                copyDays(days, pendingDays)
                copyBooks(books, pendingBooks)
                hourMillis.copyInto(pendingHours)
                prefs.edit().putBoolean("sync_seeded", true).apply()
                persistPendingLocked()
            }
        }
    }

    private fun parseInto(
        raw: String?,
        targetDays: MutableMap<Long, DayAccum>,
        targetBooks: MutableMap<String, BookAccum>,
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
                        words = o.optLong("words", 0L),
                        millis = o.optLong("millis", 0L),
                        sessions = o.optInt("sessions", 0),
                    )
                }
            }
            root.optJSONObject("books")?.let { booksObj ->
                val keys = booksObj.keys()
                while (keys.hasNext()) {
                    val id = keys.next()
                    val o = booksObj.optJSONObject(id) ?: continue
                    targetBooks[id] = BookAccum(
                        title = o.optString("title"),
                        words = o.optLong("words", 0L),
                        millis = o.optLong("millis", 0L),
                        sessions = o.optInt("sessions", 0),
                        lastReadAt = o.optLong("lastReadAt", 0L),
                    )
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
            to[day] = DayAccum(entry.words, entry.millis, entry.sessions)
        }
    }

    private fun copyBooks(from: Map<String, BookAccum>, to: MutableMap<String, BookAccum>) {
        from.forEach { (id, entry) ->
            to[id] = BookAccum(
                title = entry.title,
                words = entry.words,
                millis = entry.millis,
                sessions = entry.sessions,
                lastReadAt = entry.lastReadAt,
            )
        }
    }

    private fun encode(
        sourceDays: Map<Long, DayAccum>,
        sourceBooks: Map<String, BookAccum>,
        sourceHours: LongArray,
    ): JSONObject {
        val root = JSONObject()
        val daysObj = JSONObject()
        sourceDays.forEach { (day, entry) ->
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
        sourceBooks.forEach { (id, entry) ->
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
        for (i in 0 until 24) hours.put(sourceHours[i])
        root.put("hours", hours)
        return root
    }

    private fun persistLocked() {
        prefs.edit().putString("stats", encode(days, books, hourMillis).toString()).apply()
    }

    private fun persistPendingLocked() {
        prefs.edit().putString("pending", encode(pendingDays, pendingBooks, pendingHours).toString()).apply()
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

    private fun ensurePendingBook(bookId: String, title: String): BookAccum {
        val existing = pendingBooks[bookId]
        if (existing != null) {
            if (title.isNotBlank() && existing.title != title) existing.title = title
            return existing
        }
        val cleanTitle = title.ifBlank { "Untitled" }
        return BookAccum(cleanTitle).also { pendingBooks[bookId] = it }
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

            val pday = pendingDays.getOrPut(epochDay) { DayAccum() }
            pday.words += words
            val pbook = ensurePendingBook(bookId, title)
            pbook.words += words
            pbook.lastReadAt = maxOf(pbook.lastReadAt, now)

            persistLocked()
            persistPendingLocked()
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

            val pday = pendingDays.getOrPut(epochDay) { DayAccum() }
            pday.millis += millis
            val pbook = ensurePendingBook(bookId, title)
            pbook.millis += millis
            pbook.lastReadAt = maxOf(pbook.lastReadAt, now)
            pendingHours[hour] += millis

            persistLocked()
            persistPendingLocked()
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

            val pday = pendingDays.getOrPut(epochDay) { DayAccum() }
            pday.sessions += 1
            val pbook = ensurePendingBook(bookId, title)
            pbook.sessions += 1
            pbook.lastReadAt = maxOf(pbook.lastReadAt, now)

            persistLocked()
            persistPendingLocked()
            revision++
        }
    }

    fun pendingSnapshot(): JSONObject = synchronized(lock) {
        encode(pendingDays, pendingBooks, pendingHours)
    }

    /**
     * Replaces local stats with the server's merged snapshot, then re-applies
     * any edits that happened while the sync request was in flight.
     */
    fun applySynced(remote: JSONObject?, sent: JSONObject) {
        val sentDays = mutableMapOf<Long, DayAccum>()
        val sentBooks = mutableMapOf<String, BookAccum>()
        val sentHours = LongArray(24)
        parseInto(sent.toString(), sentDays, sentBooks, sentHours)

        val remoteDays = mutableMapOf<Long, DayAccum>()
        val remoteBooks = mutableMapOf<String, BookAccum>()
        val remoteHours = LongArray(24)
        parseInto(remote?.toString(), remoteDays, remoteBooks, remoteHours)

        synchronized(lock) {
            val remainderDays = mutableMapOf<Long, DayAccum>()
            pendingDays.forEach { (day, current) ->
                val sentDay = sentDays[day]
                val words = (current.words - (sentDay?.words ?: 0L)).coerceAtLeast(0L)
                val millis = (current.millis - (sentDay?.millis ?: 0L)).coerceAtLeast(0L)
                val sessions = (current.sessions - (sentDay?.sessions ?: 0)).coerceAtLeast(0)
                if (words > 0L || millis > 0L || sessions > 0) {
                    remainderDays[day] = DayAccum(words, millis, sessions)
                }
            }
            val remainderBooks = mutableMapOf<String, BookAccum>()
            pendingBooks.forEach { (id, current) ->
                val sentBook = sentBooks[id]
                val words = (current.words - (sentBook?.words ?: 0L)).coerceAtLeast(0L)
                val millis = (current.millis - (sentBook?.millis ?: 0L)).coerceAtLeast(0L)
                val sessions = (current.sessions - (sentBook?.sessions ?: 0)).coerceAtLeast(0)
                val lastReadAt = if (current.lastReadAt > (sentBook?.lastReadAt ?: 0L)) {
                    current.lastReadAt
                } else {
                    0L
                }
                if (words > 0L || millis > 0L || sessions > 0 || lastReadAt > 0L) {
                    remainderBooks[id] = BookAccum(current.title, words, millis, sessions, lastReadAt)
                }
            }
            val remainderHours = LongArray(24) {
                (pendingHours[it] - sentHours[it]).coerceAtLeast(0L)
            }

            days.clear()
            books.clear()
            hourMillis.fill(0L)
            copyDays(remoteDays, days)
            copyBooks(remoteBooks, books)
            remoteHours.copyInto(hourMillis)
            remainderDays.forEach { (day, add) ->
                val cur = days.getOrPut(day) { DayAccum() }
                cur.words += add.words
                cur.millis += add.millis
                cur.sessions += add.sessions
            }
            remainderBooks.forEach { (id, add) ->
                val cur = ensureBook(id, add.title)
                if (add.title.isNotBlank()) cur.title = add.title
                cur.words += add.words
                cur.millis += add.millis
                cur.sessions += add.sessions
                cur.lastReadAt = maxOf(cur.lastReadAt, add.lastReadAt)
            }
            for (i in 0 until 24) hourMillis[i] += remainderHours[i]

            pendingDays.clear()
            pendingBooks.clear()
            pendingHours.fill(0L)
            copyDays(remainderDays, pendingDays)
            copyBooks(remainderBooks, pendingBooks)
            remainderHours.copyInto(pendingHours)

            persistLocked()
            persistPendingLocked()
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

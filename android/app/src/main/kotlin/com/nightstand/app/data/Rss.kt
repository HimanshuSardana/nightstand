package com.nightstand.app.data

import android.content.SharedPreferences
import android.text.Html
import android.util.Xml
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class RssFeed(
    val url: String,
    val title: String,
    val scrapeFull: Boolean = false,
)

data class RssPost(
    val title: String,
    val link: String,
    val description: String,
    val dateText: String,
    val author: String,
    val feedTitle: String,
    val scrapeFull: Boolean = false,
    val read: Boolean = false,
)

/**
 * Feed subscriptions, stored on the Nightstand server with a local cache so
 * the list still renders offline.
 */
object RssStore {
    private lateinit var prefs: SharedPreferences
    private var loaded = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    var feeds by mutableStateOf<List<RssFeed>>(emptyList())
        private set

    var readLinks by mutableStateOf<Set<String>>(emptySet())
        private set

    fun init(context: android.content.Context) {
        prefs = context.getSharedPreferences("nightstand_rss", android.content.Context.MODE_PRIVATE)
        val raw = prefs.getString("feeds", null) ?: "[]"
        feeds = runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) {
                val o = arr.getJSONObject(it)
                RssFeed(o.optString("url"), o.optString("title"), o.optBoolean("scrape", false))
            }.filter { it.url.isNotBlank() }
        }.getOrDefault(emptyList())
        val readRaw = prefs.getString("read_links", null) ?: "[]"
        readLinks = runCatching {
            val arr = JSONArray(readRaw)
            List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }.toSet()
        }.getOrDefault(emptySet())
    }

    fun isRead(link: String): Boolean = link.isNotBlank() && link in readLinks

    private fun applyReadLinks(links: Set<String>) {
        if (links == readLinks) return
        readLinks = links
        val arr = JSONArray()
        readLinks.forEach { arr.put(it) }
        prefs.edit().putString("read_links", arr.toString()).apply()
    }

    fun markRead(link: String) {
        if (link.isBlank() || link in readLinks) return
        applyReadLinks(readLinks + link)
        val snapshot = readLinks
        scope.launch {
            runCatching { Api.markFeedsRead(snapshot) }
        }
    }

    private suspend fun syncReadLinks() {
        try {
            val remote = withContext(Dispatchers.IO) { Api.listFeedReads() }.toSet()
            var merged = readLinks + remote
            if (!remote.containsAll(readLinks)) {
                val saved = withContext(Dispatchers.IO) { Api.markFeedsRead(merged) }.toSet()
                merged = readLinks + saved
            }
            applyReadLinks(readLinks + merged)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    private fun persist() {
        val arr = JSONArray()
        feeds.forEach { arr.put(JSONObject().put("url", it.url).put("title", it.title).put("scrape", it.scrapeFull)) }
        prefs.edit().putString("feeds", arr.toString()).apply()
    }

    suspend fun ensureLoaded() {
        if (loaded) return
        refresh()
        loaded = true
    }

    suspend fun refresh() {
        try {
            val migrated = prefs.getBoolean("synced", false)
            if (!migrated) {
                for (feed in feeds) {
                    withContext(Dispatchers.IO) { Api.saveFeed(feed) }
                }
            }
            val remote = withContext(Dispatchers.IO) { Api.listFeeds() }
            feeds = remote
            persist()
            if (!migrated) prefs.edit().putBoolean("synced", true).apply()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
        syncReadLinks()
    }

    suspend fun add(feed: RssFeed) {
        if (feeds.any { it.url == feed.url }) return
        val saved = withContext(Dispatchers.IO) { Api.saveFeed(feed) }
        feeds = feeds + saved
        persist()
    }

    suspend fun remove(url: String) {
        withContext(Dispatchers.IO) { Api.deleteFeed(url) }
        feeds = feeds.filterNot { it.url == url }
        persist()
    }

    suspend fun rename(url: String, title: String) {
        val existing = feeds.firstOrNull { it.url == url } ?: RssFeed(url, title)
        val saved = withContext(Dispatchers.IO) { Api.saveFeed(existing.copy(title = title)) }
        feeds = if (feeds.any { it.url == url }) {
            feeds.map { if (it.url == url) saved else it }
        } else {
            feeds + saved
        }
        persist()
    }
}

object RssApi {
    suspend fun fetchFeed(url: String): Pair<String?, List<RssPost>> = withContext(Dispatchers.IO) {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.setRequestProperty("User-Agent", "NightstandAndroid/0.1 (personal RSS reader)")
        conn.setRequestProperty("Accept", "application/rss+xml, application/atom+xml, application/xml, text/xml")
        try {
            if (conn.responseCode !in 200..299) throw ApiException("feed answered ${conn.responseCode}")
            conn.inputStream.use { input -> parse(input, url) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            throw e
        } catch (e: Exception) {
            throw ApiException(e.message ?: "could not load that feed")
        } finally {
            conn.disconnect()
        }
    }

    private fun parse(input: java.io.InputStream, feedUrl: String): Pair<String?, List<RssPost>> {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(input, null)
        var feedTitle: String? = null
        var inItem = false
        var sawChannelTitle = false
        var field = ""
        var curTitle = ""
        var curLink = ""
        var curDesc = ""
        var curContent = ""
        var curDate = ""
        var curAuthor = ""
        val posts = mutableListOf<RssPost>()
        var event = parser.eventType
        var guard = 0
        while (event != XmlPullParser.END_DOCUMENT) {
            if (++guard > 400_000) break
            if (event == XmlPullParser.START_TAG) {
                field = parser.name.substringAfter(':').lowercase()
                when (field) {
                    "item", "entry" -> {
                        inItem = true
                        curTitle = ""; curLink = ""; curDesc = ""; curContent = ""; curDate = ""; curAuthor = ""
                    }
                    "link" -> {
                        val href = parser.getAttributeValue(null, "href") ?: ""
                        val rel = parser.getAttributeValue(null, "rel") ?: ""
                        if (inItem && (rel.isBlank() || rel == "alternate") && href.isNotBlank()) {
                            curLink = href
                        }
                    }
                }
            } else if (event == XmlPullParser.TEXT) {
                val text = parser.text?.trim().orEmpty()
                if (text.isEmpty()) {
                    field = field
                } else if (!inItem) {
                    if (field == "title" && !sawChannelTitle) {
                        feedTitle = text.replace(Regex("\\s+"), " ")
                        sawChannelTitle = true
                    }
                } else {
                    when (field) {
                        "title" -> if (curTitle.isEmpty()) curTitle = text.replace(Regex("\\s+"), " ")
                        "link" -> if (curLink.isEmpty()) curLink = text
                        "description", "summary" -> if (curDesc.isEmpty()) curDesc = text
                        "encoded", "content" -> if (curContent.isEmpty()) curContent = text
                        "pubdate", "published", "updated", "date" -> if (curDate.isEmpty()) curDate = text
                        "creator", "author", "name" -> if (curAuthor.isEmpty()) curAuthor = text
                    }
                }
            } else if (event == XmlPullParser.END_TAG) {
                val name = parser.name.substringAfter(':').lowercase()
                if ((name == "item" || name == "entry") && inItem) {
                    val bodyHtml = curContent.ifBlank { curDesc }
                    posts.add(
                        RssPost(
                            title = curTitle.ifBlank { "Untitled post" },
                            link = curLink,
                            description = stripHtml(bodyHtml),
                            dateText = formatDate(curDate),
                            author = curAuthor,
                            feedTitle = "",
                        ),
                    )
                    inItem = false
                }
                field = ""
            }
            event = parser.next()
        }
        return feedTitle to posts
    }

    fun stripHtml(html: String): String {
        if (html.isBlank()) return ""
        val spaced = html
            .replace(Regex("(?i)<br[^>]*>"), "\n")
            .replace(Regex("(?i)</(p|div|li|h[1-6]|blockquote|tr)>"), "\n\n")
        val text = runCatching { Html.fromHtml(spaced, Html.FROM_HTML_MODE_COMPACT).toString() }
            .getOrDefault(spaced.replace(Regex("<[^>]+>"), " "))
        return text.replace(Regex("[\t ]+\n"), "\n").replace(Regex("\n{3,}"), "\n\n").trim()
    }

    private val datePatterns = listOf(
        "EEE, dd MMM yyyy HH:mm:ss Z",
        "EEE, dd MMM yyyy HH:mm:ss zzz",
        "yyyy-MM-dd'T'HH:mm:ss",
        "yyyy-MM-dd'T'HH:mm:ssZ",
        "yyyy-MM-dd HH:mm:ss",
        "yyyy-MM-dd",
    )

    private fun formatDate(raw: String): String {
        if (raw.isBlank()) return ""
        for (pattern in datePatterns) {
            val parsed = runCatching { SimpleDateFormat(pattern, Locale.US).parse(raw) }.getOrNull()
            if (parsed != null) {
                return SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(parsed as Date)
            }
        }
        return raw.take(16)
    }
}

fun normalizeFeedUrl(raw: String): String {
    val trimmed = raw.trim()
    return when {
        trimmed.startsWith("http://", ignoreCase = true) -> trimmed
        trimmed.startsWith("https://", ignoreCase = true) -> trimmed
        trimmed.startsWith("//") -> "https:$trimmed"
        else -> "https://$trimmed"
    }
}

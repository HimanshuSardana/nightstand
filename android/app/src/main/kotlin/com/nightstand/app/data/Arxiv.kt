package com.nightstand.app.data

import android.util.Xml
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ArxivPaper(
    val id: String,
    val title: String,
    val authors: List<String>,
    val summary: String,
    val published: String,
    val pdfUrl: String,
    val absUrl: String,
    val categories: List<String>,
)

object ArxivApi {
    private fun enc(value: String) = URLEncoder.encode(value, "UTF-8")

    suspend fun search(query: String, maxResults: Int = 20): List<ArxivPaper> = withContext(Dispatchers.IO) {
        val terms = query.trim().split(Regex("\\s+")).joinToString("+AND+") { "all:${enc(it)}" }
        val url = URL("https://export.arxiv.org/api/query?search_query=$terms&start=0&max_results=$maxResults&sortBy=relevance")
        val conn = url.openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        try {
            if (conn.responseCode !in 200..299) throw ApiException("arXiv answered ${conn.responseCode}")
            conn.inputStream.use { input -> parseFeed(input) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            throw e
        } catch (e: Exception) {
            throw ApiException(e.message ?: "could not reach arXiv")
        } finally {
            conn.disconnect()
        }
    }

    private fun parseFeed(input: java.io.InputStream): List<ArxivPaper> {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(input, null)
        val papers = mutableListOf<ArxivPaper>()
        var current: MutablePaper? = null
        var field = ""
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                field = parser.name.substringAfter(':').lowercase()
                when (field) {
                    "entry" -> current = MutablePaper()
                    "link" -> {
                        val href = parser.getAttributeValue(null, "href") ?: ""
                        val type = parser.getAttributeValue(null, "type") ?: ""
                        val rel = parser.getAttributeValue(null, "rel") ?: ""
                        current?.let { paper ->
                            if (type == "application/pdf" || href.contains("/pdf/")) paper.pdfUrl = href
                            if (rel == "alternate") paper.absUrl = href
                        }
                    }
                    "category" -> {
                        parser.getAttributeValue(null, "term")?.let { current?.categories?.add(it) }
                    }
                }
            } else if (event == XmlPullParser.TEXT) {
                val text = parser.text?.trim().orEmpty()
                if (text.isNotEmpty()) {
                    when (field) {
                        "id" -> current?.id = text
                        "title" -> current?.title = text.replace(Regex("\\s+"), " ")
                        "summary" -> current?.summary = text.replace(Regex("\\s+"), " ")
                        "published" -> current?.published = text
                        "name" -> current?.authors?.add(text)
                    }
                }
            } else if (event == XmlPullParser.END_TAG) {
                if (parser.name.substringAfter(':').lowercase() == "entry") {
                    current?.let { papers.add(it.toPaper()) }
                    current = null
                }
                field = ""
            }
            event = parser.next()
        }
        return papers
    }

    private class MutablePaper {
        var id: String = ""
        var title: String = ""
        var summary: String = ""
        var published: String = ""
        var pdfUrl: String = ""
        var absUrl: String = ""
        val authors = mutableListOf<String>()
        val categories = mutableListOf<String>()

        fun toPaper(): ArxivPaper {
            val bareId = id.substringAfterLast("/abs/").substringBefore("v").ifBlank { id }
            return ArxivPaper(
                id = bareId.ifBlank { pdfUrl.substringAfterLast("/pdf/").substringBefore(".pdf") },
                title = title.ifBlank { "Untitled paper" },
                authors = authors.toList(),
                summary = summary,
                published = formatDate(published),
                pdfUrl = pdfUrl,
                absUrl = absUrl.ifBlank { if (bareId.isNotBlank()) "https://arxiv.org/abs/$bareId" else "" },
                categories = categories.toList(),
            )
        }

        private fun formatDate(raw: String): String {
            if (raw.isBlank()) return ""
            val parsed = runCatching {
                SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).parse(raw)
            }.getOrNull() ?: return raw.take(10)
            return SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(parsed as Date)
        }
    }

    suspend fun fetchByIds(ids: List<String>): Map<String, ArxivPaper> = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext emptyMap()
        val url = URL("https://export.arxiv.org/api/query?id_list=" + ids.joinToString(",") { enc(it) })
        val conn = url.openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        try {
            if (conn.responseCode !in 200..299) return@withContext emptyMap()
            conn.inputStream.use { input -> parseFeed(input).associateBy { it.id } }
        } catch (e: Exception) {
            emptyMap()
        } finally {
            conn.disconnect()
        }
    }

    suspend fun downloadPdf(paper: ArxivPaper, dest: File, onProgress: (Float?) -> Unit): File =
        withContext(Dispatchers.IO) {
            if (dest.exists() && dest.length() > 0) return@withContext dest
            val url = paper.pdfUrl.ifBlank { "https://arxiv.org/pdf/${paper.id}.pdf" }
            dest.parentFile?.mkdirs()
            val tmp = File(dest.parentFile, dest.name + ".part")
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 15_000
            conn.readTimeout = 120_000
            conn.setRequestProperty("User-Agent", "NightstandAndroid/0.1 (personal library)")
            try {
                if (conn.responseCode !in 200..299) throw ApiException("download failed (${conn.responseCode})")
                val total = conn.contentLengthLong
                var read = 0L
                conn.inputStream.use { input ->
                    tmp.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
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
            } catch (e: CancellationException) {
                tmp.delete()
                throw e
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
}

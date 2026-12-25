package com.nightstand.app.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class MangaDownloadStatus { Queued, Downloading, Downloaded, Failed }

data class MangaDownloadItem(
    val chapterId: String,
    val seriesId: String,
    val seriesTitle: String,
    val chapterTitle: String,
    val chapterNumber: Double,
    val status: MangaDownloadStatus = MangaDownloadStatus.Queued,
    val progress: Float = 0f, // 0..1
    val error: String? = null,
)

object MangaDownloadStore {
    private lateinit var prefs: android.content.SharedPreferences
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var worker: Job? = null

    var queue by mutableStateOf<List<MangaDownloadItem>>(emptyList())
        private set

    var downloadedIds by mutableStateOf<Set<String>>(emptySet())
        private set

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.getSharedPreferences("manga_downloads", Context.MODE_PRIVATE)
        downloadedIds = prefs.getStringSet("downloaded_ids", emptySet())?.toSet() ?: emptySet()
        // Drop IDs whose PDFs are gone (pruned before we tracked downloads, etc).
        val dir = MangaPdfBuilder.chapterDir(context)
        val existing = downloadedIds.filter { File(dir, "$it.pdf").exists() }.toSet()
        if (existing != downloadedIds) {
            downloadedIds = existing
            prefs.edit().putStringSet("downloaded_ids", downloadedIds).apply()
        }
        queue = loadQueue().map {
            if (it.status == MangaDownloadStatus.Downloading) it.copy(status = MangaDownloadStatus.Queued, progress = 0f)
            else it
        }
        persistQueue()
    }

    fun isDownloaded(chapterId: String): Boolean = downloadedIds.contains(chapterId)

    fun isQueuedOrDownloading(chapterId: String): Boolean =
        queue.any { it.chapterId == chapterId && (it.status == MangaDownloadStatus.Queued || it.status == MangaDownloadStatus.Downloading) }

    fun progressFor(chapterId: String): Float? =
        queue.firstOrNull { it.chapterId == chapterId && (it.status == MangaDownloadStatus.Queued || it.status == MangaDownloadStatus.Downloading) }?.progress

    fun enqueue(context: Context, items: List<MangaDownloadItem>) {
        if (items.isEmpty()) return
        val existing = queue.map { it.chapterId }.toSet() + downloadedIds
        val fresh = items.filter { it.chapterId !in existing && it.chapterId.isNotBlank() }
        if (fresh.isEmpty()) return
        queue = queue + fresh.map { it.copy(status = MangaDownloadStatus.Queued, progress = 0f, error = null) }
        persistQueue()
        ensureWorker(context.applicationContext)
    }

    fun cancel(chapterId: String) {
        val item = queue.firstOrNull { it.chapterId == chapterId } ?: return
        if (item.status == MangaDownloadStatus.Downloading) return
        queue = queue.filterNot { it.chapterId == chapterId }
        persistQueue()
    }

    fun cancelAll() {
        queue = queue.filter { it.status == MangaDownloadStatus.Downloading }
        persistQueue()
    }

    fun retryFailed(context: Context) {
        val hasFailed = queue.any { it.status == MangaDownloadStatus.Failed }
        if (!hasFailed) return
        queue = queue.map { if (it.status == MangaDownloadStatus.Failed) it.copy(status = MangaDownloadStatus.Queued, progress = 0f, error = null) else it }
        persistQueue()
        ensureWorker(context.applicationContext)
    }

    fun removeDownloaded(context: Context, chapterId: String) {
        downloadedIds = downloadedIds - chapterId
        prefs.edit().putStringSet("downloaded_ids", downloadedIds).apply()
        val pdf = MangaPdfBuilder.chapterPdf(context, chapterId)
        if (pdf.exists()) pdf.delete()
    }

    private fun ensureWorker(appContext: Context) {
        if (worker?.isActive == true) return
        worker = scope.launch {
            val semaphore = Semaphore(1)
            while (true) {
                val next = queue.firstOrNull { it.status == MangaDownloadStatus.Queued } ?: break
                semaphore.withPermit {
                    downloadOne(appContext, next.chapterId)
                }
            }
        }
    }

    private suspend fun downloadOne(context: Context, chapterId: String) {
        updateItem(chapterId) { it.copy(status = MangaDownloadStatus.Downloading, progress = 0f, error = null) }
        try {
            val page = Api.getChapter(chapterId)
            val urls = page.pages.mapNotNull { Api.absolute(it) }
            if (urls.isEmpty()) throw IllegalStateException("No pages found")
            val pdfFile = MangaPdfBuilder.build(
                context = context,
                chapterId = chapterId,
                urls = urls,
                onProgress = { done, total ->
                    val p = if (total <= 0) 0f else done.toFloat() / total.toFloat()
                    updateItem(chapterId) { it.copy(progress = p.coerceIn(0f, 1f)) }
                },
                onSnapshot = { },
            )
            if (!pdfFile.exists() || pdfFile.length() == 0L) throw IllegalStateException("Download incomplete")
            downloadedIds = downloadedIds + chapterId
            prefs.edit().putStringSet("downloaded_ids", downloadedIds).apply()
            queue = queue.filterNot { it.chapterId == chapterId } // remove from queue when downloaded
            persistQueue()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            updateItem(chapterId) {
                it.copy(status = MangaDownloadStatus.Failed, error = e.message ?: "Download failed")
            }
            persistQueue()
        }
    }

    private fun updateItem(chapterId: String, transform: (MangaDownloadItem) -> MangaDownloadItem) {
        queue = queue.map { if (it.chapterId == chapterId) transform(it) else it }
    }

    private fun persistQueue() {
        if (!::prefs.isInitialized) return
        val arr = JSONArray()
        queue.forEach { item ->
            arr.put(JSONObject().apply {
                put("chapterId", item.chapterId)
                put("seriesId", item.seriesId)
                put("seriesTitle", item.seriesTitle)
                put("chapterTitle", item.chapterTitle)
                put("chapterNumber", item.chapterNumber)
                put("status", item.status.name)
                put("progress", item.progress.toDouble())
                put("error", item.error)
            })
        }
        prefs.edit().putString("queue", arr.toString()).apply()
    }

    private fun loadQueue(): List<MangaDownloadItem> {
        if (!::prefs.isInitialized) return emptyList()
        val raw = prefs.getString("queue", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                MangaDownloadItem(
                    chapterId = o.optString("chapterId"),
                    seriesId = o.optString("seriesId"),
                    seriesTitle = o.optString("seriesTitle"),
                    chapterTitle = o.optString("chapterTitle"),
                    chapterNumber = o.optDouble("chapterNumber"),
                    status = runCatching { MangaDownloadStatus.valueOf(o.optString("status")) }.getOrDefault(MangaDownloadStatus.Queued),
                    progress = o.optDouble("progress", 0.0).toFloat(),
                    error = o.optString("error").ifBlank { null },
                )
            }.filter { it.chapterId.isNotBlank() }
        }.getOrDefault(emptyList())
    }
}

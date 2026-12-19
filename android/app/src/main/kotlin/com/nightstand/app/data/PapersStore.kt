package com.nightstand.app.data

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class SavedPaper(
    val id: String,
    val title: String,
    val authors: String,
    val published: String,
    val absUrl: String,
    val fileName: String,
    val summary: String = "",
)

/**
 * Saved papers, backed by the Nightstand server. Metadata is cached locally so
 * the shelf is visible offline; PDFs stay in the files dir as a read cache.
 */
object PapersStore {
    private lateinit var prefs: SharedPreferences
    private lateinit var papersDir: File

    var entries by mutableStateOf<List<SavedPaper>>(emptyList())
        private set

    fun init(context: android.content.Context) {
        prefs = context.getSharedPreferences("nightstand_papers", android.content.Context.MODE_PRIVATE)
        papersDir = File(context.filesDir, "papers")
        val raw = prefs.getString("saved", null)
        val loaded = if (raw != null) {
            runCatching {
                val arr = JSONArray(raw)
                List(arr.length()) {
                    val o = arr.getJSONObject(it)
                    SavedPaper(
                        id = o.optString("id"),
                        title = o.optString("title"),
                        authors = o.optString("authors"),
                        published = o.optString("published"),
                        absUrl = o.optString("absUrl"),
                        fileName = o.optString("fileName"),
                        summary = o.optString("summary"),
                    )
                }.filter { it.id.isNotBlank() && it.fileName.isNotBlank() }
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val existingFiles = papersDir.listFiles { f -> f.name.endsWith(".pdf") }
            ?.map { it.name }?.toSet().orEmpty()
        val seeded = existingFiles
            .filter { name -> loaded.none { it.fileName == name } }
            .map { name ->
                val id = name.removeSuffix(".pdf")
                SavedPaper(
                    id = id,
                    title = id,
                    authors = "",
                    published = "",
                    absUrl = "https://arxiv.org/abs/$id",
                    fileName = name,
                )
            }
        entries = (loaded + seeded).distinctBy { it.id }
    }

    private fun persist() {
        val arr = JSONArray()
        entries.forEach {
            arr.put(
                JSONObject()
                    .put("id", it.id)
                    .put("title", it.title)
                    .put("authors", it.authors)
                    .put("published", it.published)
                    .put("absUrl", it.absUrl)
                    .put("fileName", it.fileName)
                    .put("summary", it.summary),
            )
        }
        prefs.edit().putString("saved", arr.toString()).apply()
    }

    suspend fun refresh() {
        try {
            var remote = withContext(Dispatchers.IO) { Api.listPapers() }
            val remoteIds = remote.map { it.id }.toSet()
            val localOnly = entries.filter { entry ->
                entry.id !in remoteIds && File(papersDir, entry.fileName).let { it.exists() && it.length() > 0 }
            }
            var uploaded = false
            for (entry in localOnly) {
                try {
                    withContext(Dispatchers.IO) {
                        Api.uploadPaper(entry, File(papersDir, entry.fileName))
                    }
                    uploaded = true
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
            if (uploaded) {
                remote = withContext(Dispatchers.IO) { Api.listPapers() }
            }
            entries = remote
            persist()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    suspend fun save(paper: ArxivPaper, file: File): SavedPaper {
        val draft = SavedPaper(
            id = paper.id,
            title = paper.title,
            authors = paper.authors.take(3).joinToString(", "),
            published = paper.published,
            absUrl = paper.absUrl,
            fileName = file.name,
            summary = paper.summary,
        )
        val saved = withContext(Dispatchers.IO) { Api.uploadPaper(draft, file, paper.pdfUrl) }
        entries = listOf(saved) + entries.filterNot { it.id == saved.id }
        persist()
        return saved
    }

    suspend fun updateMeta(id: String, title: String, authors: String, published: String) {
        val updated = withContext(Dispatchers.IO) {
            Api.updatePaperMeta(id, title, authors, published)
        }
        entries = entries.map { entry ->
            if (entry.id == id) updated.copy(summary = entry.summary.ifBlank { updated.summary }) else entry
        }
        persist()
    }

    suspend fun remove(id: String) {
        withContext(Dispatchers.IO) { Api.deletePaper(id) }
        val removed = entries.firstOrNull { it.id == id }
        if (removed != null) runCatching { File(papersDir, removed.fileName).delete() }
        entries = entries.filterNot { it.id == id }
        persist()
    }

    suspend fun ensureFile(entry: SavedPaper): File {
        val dest = File(papersDir, entry.fileName)
        if (dest.exists() && dest.length() > 0) return dest
        return Api.downloadPaper(entry.id, dest)
    }

    fun fileFor(entry: SavedPaper): File = File(papersDir, entry.fileName)
}

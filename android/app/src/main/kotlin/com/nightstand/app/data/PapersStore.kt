package com.nightstand.app.data

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
)

/**
 * Papers downloaded on this device, newest first. Persisted locally;
 * entries for files downloaded before this store existed are seeded
 * from the papers directory on first init.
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
        entries = (loaded.filter { it.fileName in existingFiles } + seeded)
            .distinctBy { it.id }
        persist()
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
                    .put("fileName", it.fileName),
            )
        }
        prefs.edit().putString("saved", arr.toString()).apply()
    }

    fun save(paper: ArxivPaper, fileName: String) {
        val entry = SavedPaper(
            id = paper.id,
            title = paper.title,
            authors = paper.authors.take(3).joinToString(", "),
            published = paper.published,
            absUrl = paper.absUrl,
            fileName = fileName,
        )
        entries = listOf(entry) + entries.filterNot { it.id == entry.id }
        persist()
    }

    fun updateMeta(id: String, title: String, authors: String, published: String) {
        entries = entries.map { entry ->
            if (entry.id == id) entry.copy(title = title, authors = authors, published = published) else entry
        }
        persist()
    }

    fun remove(id: String) {
        val removed = entries.firstOrNull { it.id == id } ?: return
        runCatching { File(papersDir, removed.fileName).delete() }
        entries = entries.filterNot { it.id == id }
        persist()
    }

    fun fileFor(entry: SavedPaper): File = File(papersDir, entry.fileName)
}

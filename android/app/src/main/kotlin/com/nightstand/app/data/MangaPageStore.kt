package com.nightstand.app.data

import java.io.File
import java.util.Collections

// Tracks the per-page JPEGs downloaded for a chapter while the placeholder PDF
// is open, so the overlay can draw loaded pages and spinners for the rest.
class MangaPageStore(val dir: File, val pageCount: Int) {
    private val loaded: MutableSet<Int> = Collections.synchronizedSet(LinkedHashSet())
    private val failed: MutableSet<Int> = Collections.synchronizedSet(LinkedHashSet())

    fun markLoaded(index: Int) {
        loaded.add(index)
    }

    fun markFailed(index: Int) {
        failed.add(index)
    }

    fun isLoaded(index: Int): Boolean = loaded.contains(index)

    fun isFailed(index: Int): Boolean = failed.contains(index)

    fun loadedCount(): Int = loaded.size

    fun isResolved(): Boolean = synchronized(loaded) {
        loaded.size + failed.size >= pageCount
    }

    val hasFailures: Boolean get() = failed.isNotEmpty()

    fun pageFile(index: Int): File = File(dir, "$index.jpg")
}

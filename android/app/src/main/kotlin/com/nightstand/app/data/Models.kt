package com.nightstand.app.data

data class Progress(
    val percent: Double = 0.0,
    val updatedAt: String? = null,
    val page: Int? = null,
    val cfi: String? = null,
    val chapter: Int? = null,
    val offset: Float? = null,
) {
    val displayPercent: Int get() = (percent * 100).toInt().coerceIn(0, 100)
}

data class Book(
    val id: String,
    val title: String,
    val author: String = "",
    val description: String = "",
    val format: String = "pdf",
    val size: Long = 0,
    val coverUrl: String? = null,
    val fileUrl: String = "",
    val updatedAt: String? = null,
    val progress: Progress = Progress(),
)

data class Highlight(
    val id: String,
    val bookId: String,
    val text: String,
    val color: String = "yellow",
    val note: String = "",
    val page: Int? = null,
    val rects: List<List<Float>> = emptyList(),
    val chapter: Int? = null,
    val block: Int? = null,
    val cfi: String? = null,
    val startOffset: Int? = null,
    val endOffset: Int? = null,
)

data class SearchResult(
    val title: String,
    val author: String,
    val publisher: String,
    val year: String,
    val language: String,
    val pages: String,
    val size: String,
    val format: String,
    val md5: String,
    val mirror: String,
)

data class MangaSeries(
    val id: String,
    val sourceId: String = "",
    val title: String,
    val author: String? = null,
    val description: String? = null,
    val coverUrl: String? = null,
    val following: Boolean = false,
    val chapterCount: Int = 0,
    val status: String? = null,
    val type: String? = null,
    val genres: List<String> = emptyList(),
    val lastReadAt: String? = null,
    val readChapters: Int = 0,
) {
    val progressFraction: Float
        get() = if (chapterCount > 0) (readChapters.toFloat() / chapterCount).coerceIn(0f, 1f) else 0f
    val progressPercent: Int
        get() = (progressFraction * 100).toInt().coerceIn(0, 100)
}

data class MangaChapter(
    val id: String,
    val seriesId: String,
    val number: Double,
    val title: String,
    val scanlator: String? = null,
    val lastPageRead: Int = -1,
    val read: Boolean = false,
    val dateUpload: Long = 0,
)

data class BrowseItem(
    val id: String,
    val title: String,
    val thumbnailUrl: String? = null,
)

data class BrowsePage(
    val items: List<BrowseItem>,
    val hasNext: Boolean,
)

data class ChapterPage(
    val chapter: MangaChapter,
    val series: MangaSeries,
    val pages: List<String>,
    val pageCount: Int,
)

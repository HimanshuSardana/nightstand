package com.nightstand.app.data

// Metadata for a shelf book, served by GET /api/books/{id}/info (the server
// aggregates Google Books + Open Library and caches the result).
data class BookInfoData(
    val title: String,
    val authors: String,
    val description: String? = null,
    val publishedYear: String? = null,
    val publisher: String? = null,
    val pageCount: Int? = null,
    val isbn10: String? = null,
    val isbn13: String? = null,
    val thumbnailUrl: String? = null,
    val averageRating: Float? = null,
    val ratingsCount: Int? = null,
    val categories: List<String> = emptyList(),
    val goodreadsUrl: String,
    val googleBooksUrl: String? = null,
    val openLibraryUrl: String? = null,
)

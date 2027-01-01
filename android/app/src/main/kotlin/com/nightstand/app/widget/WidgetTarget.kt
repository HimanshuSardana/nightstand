package com.nightstand.app.widget

import android.content.Intent

sealed interface WidgetTarget {
    data class Book(val bookId: String) : WidgetTarget
    data class Manga(val seriesId: String, val chapterId: String) : WidgetTarget

    companion object {
        const val EXTRA_TYPE = "com.nightstand.app.widget.TARGET_TYPE"
        const val EXTRA_BOOK_ID = "com.nightstand.app.widget.BOOK_ID"
        const val EXTRA_SERIES_ID = "com.nightstand.app.widget.SERIES_ID"
        const val EXTRA_CHAPTER_ID = "com.nightstand.app.widget.CHAPTER_ID"
        const val TYPE_BOOK = "book"
        const val TYPE_MANGA = "manga"

        fun fromIntent(intent: Intent?): WidgetTarget? {
            if (intent == null) return null
            return when (intent.getStringExtra(EXTRA_TYPE)) {
                TYPE_BOOK -> intent.getStringExtra(EXTRA_BOOK_ID)
                    ?.takeIf { it.isNotBlank() }
                    ?.let(::Book)
                TYPE_MANGA -> {
                    val seriesId = intent.getStringExtra(EXTRA_SERIES_ID)
                    val chapterId = intent.getStringExtra(EXTRA_CHAPTER_ID)
                    if (seriesId.isNullOrBlank() || chapterId.isNullOrBlank()) null
                    else Manga(seriesId, chapterId)
                }
                else -> null
            }
        }

        fun putExtras(intent: Intent, target: WidgetTarget): Intent = when (target) {
            is Book -> intent
                .putExtra(EXTRA_TYPE, TYPE_BOOK)
                .putExtra(EXTRA_BOOK_ID, target.bookId)
            is Manga -> intent
                .putExtra(EXTRA_TYPE, TYPE_MANGA)
                .putExtra(EXTRA_SERIES_ID, target.seriesId)
                .putExtra(EXTRA_CHAPTER_ID, target.chapterId)
        }
    }
}

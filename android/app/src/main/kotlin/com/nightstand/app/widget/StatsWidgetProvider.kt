package com.nightstand.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.widget.RemoteViews
import com.nightstand.app.MainActivity
import com.nightstand.app.R
import com.nightstand.app.data.Api
import com.nightstand.app.data.DayReading
import com.nightstand.app.data.MangaStatsStore
import com.nightstand.app.data.ReadingStatsStore
import com.nightstand.app.data.RecentReadingStore
import com.nightstand.app.data.ServerConfig
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

class StatsWidgetProvider : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            AppWidgetManager.ACTION_APPWIDGET_UPDATE -> {
                val ids = intent.getIntArrayExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS)
                if (ids == null || ids.isEmpty()) {
                    super.onReceive(context, intent)
                    return
                }
                val widgetIds = ids
                val pending = goAsync()
                Thread {
                    try {
                        updateWidgets(context, widgetIds)
                    } finally {
                        pending.finish()
                    }
                }.start()
            }
            AppWidgetManager.ACTION_APPWIDGET_OPTIONS_CHANGED -> {
                val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                if (id == AppWidgetManager.INVALID_APPWIDGET_ID) {
                    super.onReceive(context, intent)
                    return
                }
                val pending = goAsync()
                Thread {
                    try {
                        updateWidgets(context, intArrayOf(id))
                    } finally {
                        pending.finish()
                    }
                }.start()
            }
            else -> super.onReceive(context, intent)
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        if (appWidgetIds.isEmpty()) return
        Thread { updateWidgets(context, appWidgetIds) }.start()
    }

    companion object {
        private data class WidgetPalette(
            val surface: Int,
            val onSurface: Int,
            val muted: Int,
            val outline: Int,
            val emptyCell: Int,
            val levels: IntArray,
            val futureCell: Int,
            val placeholderBg: Int,
        )

        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, StatsWidgetProvider::class.java))
            if (ids.isEmpty()) return
            Thread { updateWidgets(context, ids) }.start()
        }

        private fun sysColor(context: Context, colorRes: Int, fallback: Int): Int =
            runCatching { context.getColor(colorRes) }.getOrDefault(fallback)

        private fun resolvePalette(context: Context): WidgetPalette {
            val dark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
            val surface = if (dark) {
                sysColor(context, android.R.color.system_neutral1_900, 0xFF1A1B20.toInt())
            } else {
                sysColor(context, android.R.color.system_neutral1_50, 0xFFF1F0F7.toInt())
            }
            val onSurface = if (dark) {
                sysColor(context, android.R.color.system_neutral1_50, 0xFFF1F0F7.toInt())
            } else {
                sysColor(context, android.R.color.system_neutral1_900, 0xFF1A1B20.toInt())
            }
            val muted = if (dark) {
                sysColor(context, android.R.color.system_neutral2_300, 0xFFABABB1.toInt())
            } else {
                sysColor(context, android.R.color.system_neutral2_600, 0xFF5D5E64.toInt())
            }
            val outline = if (dark) {
                sysColor(context, android.R.color.system_accent1_200, 0xFFB0C6FF.toInt())
            } else {
                sysColor(context, android.R.color.system_accent1_600, 0xFF475D92.toInt())
            }
            val emptyCell = if (dark) {
                sysColor(context, android.R.color.system_neutral2_800, 0xFF2F3036.toInt())
            } else {
                sysColor(context, android.R.color.system_neutral2_200, 0xFFC6C6CD.toInt())
            }
            val placeholderBg = if (dark) {
                sysColor(context, android.R.color.system_neutral2_700, 0xFF45464C.toInt())
            } else {
                sysColor(context, android.R.color.system_neutral2_100, 0xFFE2E2E9.toInt())
            }
            val levels = if (dark) {
                intArrayOf(
                    emptyCell,
                    sysColor(context, android.R.color.system_accent1_800, 0xFF152E60.toInt()),
                    sysColor(context, android.R.color.system_accent1_600, 0xFF475D92.toInt()),
                    sysColor(context, android.R.color.system_accent1_400, 0xFF7A90C8.toInt()),
                    sysColor(context, android.R.color.system_accent1_200, 0xFFB0C6FF.toInt()),
                )
            } else {
                intArrayOf(
                    emptyCell,
                    sysColor(context, android.R.color.system_accent1_200, 0xFFB0C6FF.toInt()),
                    sysColor(context, android.R.color.system_accent1_400, 0xFF7A90C8.toInt()),
                    sysColor(context, android.R.color.system_accent1_600, 0xFF475D92.toInt()),
                    sysColor(context, android.R.color.system_accent1_800, 0xFF152E60.toInt()),
                )
            }
            val futureCell = if (dark) 0xFF22221E.toInt() else 0xFFE6E5EC.toInt()
            return WidgetPalette(surface, onSurface, muted, outline, emptyCell, levels, futureCell, placeholderBg)
        }

        private fun updateWidgets(context: Context, ids: IntArray) {
            runCatching {
                ReadingStatsStore.init(context)
                MangaStatsStore.init(context)
                ServerConfig.init(context)
                val today = LocalDate.now()
                val todayEpoch = today.toEpochDay()
                val reading = ReadingStatsStore.snapshot()
                val manga = MangaStatsStore.snapshot()
                val todayWords = reading.days[todayEpoch]?.words ?: 0L
                val todayPages = manga.days[todayEpoch]?.pages ?: 0L
                val palette = resolvePalette(context)
                val recentBook = RecentReadingStore.lastBook(context)
                val recentManga = RecentReadingStore.lastManga(context)

                val density = context.resources.displayMetrics.density
                val heatmapWidth = (120f * density).toInt().coerceAtLeast(64)
                val heatmapHeight = (108f * density).toInt().coerceAtLeast(64)
                val coverWidth = (26f * density).toInt().coerceAtLeast(24)
                val coverHeight = (36f * density).toInt().coerceAtLeast(24)
                val monthLabel = today.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault()))

                val bookCover = renderCover(
                    context = context,
                    coverUrl = recentBook?.coverUrl?.let { Api.absolute(it) },
                    cacheKey = "book_${recentBook?.id?.hashCode() ?: 0}_${recentBook?.coverUrl?.hashCode() ?: 0}",
                    title = recentBook?.title.orEmpty(),
                    widthPx = coverWidth,
                    heightPx = coverHeight,
                    palette = palette,
                )
                val mangaCover = renderCover(
                    context = context,
                    coverUrl = recentManga?.coverUrl?.let { Api.absolute(it) },
                    cacheKey = "manga_${recentManga?.seriesId?.hashCode() ?: 0}_${recentManga?.coverUrl?.hashCode() ?: 0}",
                    title = recentManga?.seriesTitle.orEmpty(),
                    widthPx = coverWidth,
                    heightPx = coverHeight,
                    palette = palette,
                )

                val views = RemoteViews(context.packageName, R.layout.widget_stats)
                views.setInt(R.id.widget_bg, "setColorFilter", palette.surface)
                views.setTextColor(R.id.widget_month, palette.muted)
                views.setTextColor(R.id.widget_words_label, palette.muted)
                views.setTextColor(R.id.widget_pages_label, palette.muted)
                views.setTextColor(R.id.widget_words_value, palette.onSurface)
                views.setTextColor(R.id.widget_pages_value, palette.onSurface)
                views.setTextColor(R.id.widget_book_title, palette.muted)
                views.setTextColor(R.id.widget_manga_title, palette.muted)
                views.setTextViewText(R.id.widget_month, monthLabel)
                views.setTextViewText(R.id.widget_words_value, formatCount(todayWords))
                views.setTextViewText(R.id.widget_pages_value, formatCount(todayPages))
                views.setTextViewText(
                    R.id.widget_book_title,
                    recentBook?.title?.takeIf { it.isNotBlank() }
                        ?: context.getString(R.string.widget_no_recent_book),
                )
                views.setTextViewText(
                    R.id.widget_manga_title,
                    recentManga?.seriesTitle?.takeIf { it.isNotBlank() }
                        ?: context.getString(R.string.widget_no_recent_manga),
                )
                views.setImageViewBitmap(R.id.widget_book_cover, bookCover)
                views.setImageViewBitmap(R.id.widget_manga_cover, mangaCover)
                views.setContentDescription(
                    R.id.widget_book_cover,
                    recentBook?.title?.let { "Open last read book: $it" }
                        ?: context.getString(R.string.widget_open_book_desc),
                )
                views.setContentDescription(
                    R.id.widget_manga_cover,
                    recentManga?.seriesTitle?.let { "Open last read manga: $it" }
                        ?: context.getString(R.string.widget_open_manga_desc),
                )
                views.setImageViewBitmap(
                    R.id.widget_heatmap,
                    renderMonthHeatmap(reading.days, today, heatmapWidth, heatmapHeight, density, palette),
                )
                views.setContentDescription(R.id.widget_heatmap, "Reading heatmap for $monthLabel")
                val bookPending = openTargetIntent(
                    context = context,
                    requestCode = 101,
                    target = recentBook?.let { WidgetTarget.Book(it.id) },
                )
                views.setOnClickPendingIntent(R.id.widget_book_item, bookPending)
                views.setOnClickPendingIntent(R.id.widget_book_cover, bookPending)
                val mangaPending = openTargetIntent(
                    context = context,
                    requestCode = 102,
                    target = recentManga?.let { WidgetTarget.Manga(it.seriesId, it.chapterId) },
                )
                views.setOnClickPendingIntent(R.id.widget_manga_item, mangaPending)
                views.setOnClickPendingIntent(R.id.widget_manga_cover, mangaPending)
                val manager = AppWidgetManager.getInstance(context)
                ids.forEach { id -> manager.updateAppWidget(id, views) }
            }
        }

        private fun openTargetIntent(context: Context, requestCode: Int, target: WidgetTarget?): PendingIntent {
            val intent = (context.packageManager.getLaunchIntentForPackage(context.packageName)
                ?: Intent(context, MainActivity::class.java)).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                if (target != null) WidgetTarget.putExtras(this, target)
            }
            return PendingIntent.getActivity(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private fun renderCover(
            context: Context,
            coverUrl: String?,
            cacheKey: String,
            title: String,
            widthPx: Int,
            heightPx: Int,
            palette: WidgetPalette,
        ): Bitmap {
            val dir = File(context.filesDir, "widget_covers").apply { mkdirs() }
            val cacheFile = File(dir, "${cacheKey.hashCode()}.png")
            val source = if (cacheFile.exists() && cacheFile.length() > 0L) {
                BitmapFactory.decodeFile(cacheFile.absolutePath)
            } else {
                fetchCover(coverUrl, cacheFile)
            }
            return renderRoundedCover(source, title, widthPx, heightPx, palette)
        }

        private fun fetchCover(url: String?, dest: File): Bitmap? {
            if (url.isNullOrBlank()) return null
            return runCatching {
                val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 4000
                    readTimeout = 9000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "NightstandWidget/1.0")
                }
                val bytes = try {
                    connection.inputStream.use { it.readBytes() }
                } finally {
                    connection.disconnect()
                }
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 600 || bounds.outHeight / sample > 900) {
                    sample *= 2
                }
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
                if (bitmap.width > 0 && bitmap.height > 0) {
                    runCatching {
                        dest.outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
                    }
                }
                bitmap
            }.getOrNull()
        }

        private fun renderRoundedCover(
            source: Bitmap?,
            title: String,
            widthPx: Int,
            heightPx: Int,
            palette: WidgetPalette,
        ): Bitmap {
            val output = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(output)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val rect = RectF(0f, 0f, widthPx.toFloat(), heightPx.toFloat())
            val radius = minOf(widthPx, heightPx) * 0.16f
            val clip = Path().apply {
                addRoundRect(rect, radius, radius, Path.Direction.CW)
            }
            canvas.save()
            canvas.clipPath(clip)
            if (source != null && source.width > 0 && source.height > 0) {
                val scale = maxOf(widthPx.toFloat() / source.width, heightPx.toFloat() / source.height)
                val dstW = source.width * scale
                val dstH = source.height * scale
                val left = (widthPx - dstW) / 2f
                val top = (heightPx - dstH) / 2f
                canvas.drawBitmap(
                    source,
                    null,
                    RectF(left, top, left + dstW, top + dstH),
                    paint,
                )
            } else {
                paint.style = Paint.Style.FILL
                paint.color = palette.placeholderBg
                canvas.drawRect(rect, paint)
                val glyph = title.trim().firstOrNull()?.uppercaseChar()?.toString()
                    ?: "?"
                paint.color = palette.muted
                paint.textAlign = Paint.Align.CENTER
                paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                paint.textSize = heightPx * 0.38f
                val baseline = heightPx / 2f - (paint.ascent() + paint.descent()) / 2f
                canvas.drawText(glyph, widthPx / 2f, baseline, paint)
            }
            canvas.restore()
            return output
        }

        private fun renderMonthHeatmap(
            days: Map<Long, DayReading>,
            today: LocalDate,
            widthPx: Int,
            heightPx: Int,
            density: Float,
            palette: WidgetPalette,
        ): Bitmap {
            val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            val first = today.withDayOfMonth(1)
            val offset = first.dayOfWeek.value % 7
            val length = today.lengthOfMonth()
            val monthValues = (1..length).associateWith { day ->
                days[first.withDayOfMonth(day).toEpochDay()]?.words ?: 0L
            }
            val maxValue = monthValues.values.maxOrNull() ?: 0L
            val gap = 3.5f * density
            val cellFromWidth = (widthPx - gap * 6f) / 7f
            val cellFromHeight = (heightPx - gap * 5f) / 6f
            val cell = minOf(cellFromWidth, cellFromHeight).coerceAtLeast(4f)
            val gridWidth = cell * 7f + gap * 6f
            val gridHeight = cell * 6f + gap * 5f
            val startX = (widthPx - gridWidth) / 2f
            val startY = (heightPx - gridHeight) / 2f
            val radius = cell * 0.22f
            val rect = RectF()
            val todayEpoch = today.toEpochDay()
            for (day in 1..length) {
                val index = offset + day - 1
                val col = index % 7
                val row = index / 7
                if (row >= 6) continue
                val left = startX + col * (cell + gap)
                val top = startY + row * (cell + gap)
                rect.set(left, top, left + cell, top + cell)
                val epochDay = first.withDayOfMonth(day).toEpochDay()
                val value = monthValues[day] ?: 0L
                val color = when {
                    epochDay > todayEpoch -> palette.futureCell
                    value <= 0L || maxValue <= 0L -> palette.levels[0]
                    else -> {
                        val ratio = value.toDouble() / maxValue.toDouble()
                        when {
                            ratio <= 0.25 -> palette.levels[1]
                            ratio <= 0.5 -> palette.levels[2]
                            ratio <= 0.75 -> palette.levels[3]
                            else -> palette.levels[4]
                        }
                    }
                }
                paint.style = Paint.Style.FILL
                paint.color = color
                canvas.drawRoundRect(rect, radius, radius, paint)
                if (epochDay == todayEpoch) {
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 1.3f * density
                    paint.color = palette.outline
                    canvas.drawRoundRect(rect, radius, radius, paint)
                }
            }
            return bitmap
        }

        private fun formatCount(value: Long): String {
            if (value <= 0L) return "0"
            return when {
                value >= 1_000_000L -> String.format(Locale.getDefault(), "%.1fM", value / 1_000_000.0)
                value >= 10_000L -> String.format(Locale.getDefault(), "%.1fk", value / 1_000.0)
                else -> NumberFormat.getIntegerInstance().format(value)
            }
        }
    }
}

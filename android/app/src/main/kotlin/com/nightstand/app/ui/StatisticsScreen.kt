package com.nightstand.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nightstand.app.data.Book
import com.nightstand.app.data.BookReadingStats
import com.nightstand.app.data.BooksStore
import com.nightstand.app.data.ReadingStatsSnapshot
import com.nightstand.app.data.ReadingStatsStore
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private data class BookStatRow(
    val id: String,
    val title: String,
    val author: String,
    val percent: Float?,
    val lastReadAt: Long,
    val words: Long,
    val millis: Long,
)

@Composable
fun StatisticsScreen() {
    val revision = ReadingStatsStore.revision
    val snapshot = remember(revision) { ReadingStatsStore.snapshot() }
    val shelfBooks = remember(revision) { BooksStore.cachedBooks() }
    val today = remember { LocalDate.now() }
    var selectedDay by remember { mutableStateOf(today.toEpochDay()) }

    val bookRows = remember(snapshot, shelfBooks) {
        val statsById = snapshot.books.associateBy { it.bookId }
        val cachedIds = shelfBooks.map { it.id }.toSet()
        val fromShelf = shelfBooks.map { book ->
            bookStatRow(book, statsById[book.id])
        }
        val extras = snapshot.books
            .filter { it.bookId !in cachedIds }
            .map { stats ->
                BookStatRow(
                    id = stats.bookId,
                    title = stats.title,
                    author = "",
                    percent = null,
                    lastReadAt = stats.lastReadAt,
                    words = stats.words,
                    millis = stats.millis,
                )
            }
        (fromShelf + extras)
            .filter { (it.percent ?: 0f) > 0f || it.words > 0 || it.millis > 0 }
            .sortedByDescending { it.lastReadAt }
    }
    val finishedBooks = shelfBooks.count { it.progress.percent >= 0.995 }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            OverviewCard(
                snapshot = snapshot,
                finishedBooks = finishedBooks,
                shelfBooks = shelfBooks.size,
            )
        }
        item {
            HeatmapCard(
                snapshot = snapshot,
                today = today,
                selectedDay = selectedDay,
                onSelectDay = { selectedDay = it },
            )
        }
        item {
            ReadingTimesCard(snapshot)
        }
        item {
            SectionHeading("Reading progress")
        }
        if (bookRows.isEmpty()) {
            item {
                EmptyCard("Open a book and read a little — your progress and reading time will show up here.")
            }
        } else {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        bookRows.forEachIndexed { index, row ->
                            if (index > 0) {
                                Spacer(Modifier.height(10.dp))
                            }
                            BookProgressRow(row)
                            if (index < bookRows.lastIndex) {
                                Spacer(Modifier.height(10.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun bookStatRow(book: Book, stats: BookReadingStats?): BookStatRow = BookStatRow(
    id = book.id,
    title = book.title,
    author = book.author,
    percent = book.progress.percent.toFloat().coerceIn(0f, 1f),
    lastReadAt = stats?.lastReadAt ?: 0L,
    words = stats?.words ?: 0L,
    millis = stats?.millis ?: 0L,
)

@Composable
private fun SectionHeading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = 4.dp),
    )
}

@Composable
private fun OverviewCard(snapshot: ReadingStatsSnapshot, finishedBooks: Int, shelfBooks: Int) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column {
                Text(
                    "Total words read",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f),
                )
                Text(
                    formatCount(snapshot.totalWords),
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "${formatDuration(snapshot.totalMillis)} reading time",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile(
                    label = "Books finished",
                    value = if (shelfBooks > 0) "$finishedBooks / $shelfBooks" else "$finishedBooks",
                    modifier = Modifier.weight(1f),
                    container = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.10f),
                    content = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                StatTile(
                    label = "Current streak",
                    value = "${snapshot.currentStreak} ${if (snapshot.currentStreak == 1) "day" else "days"}",
                    subtitle = "Longest ${snapshot.longestStreak}",
                    modifier = Modifier.weight(1f),
                    container = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.10f),
                    content = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile(
                    label = "Sessions",
                    value = formatCount(snapshot.totalSessions.toLong()),
                    modifier = Modifier.weight(1f),
                    container = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.10f),
                    content = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                StatTile(
                    label = "Reading days",
                    value = formatCount(snapshot.readingDays.toLong()),
                    modifier = Modifier.weight(1f),
                    container = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.10f),
                    content = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }
}

@Composable
private fun StatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    content: Color = MaterialTheme.colorScheme.onSurface,
) {
    Column(
        modifier = modifier
            .clip(ereaderAwareShape(RoundedCornerShape(12.dp)))
            .background(container)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = content.copy(alpha = 0.72f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (subtitle != null) {
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = content.copy(alpha = 0.65f),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun HeatmapCard(
    snapshot: ReadingStatsSnapshot,
    today: LocalDate,
    selectedDay: Long,
    onSelectDay: (Long) -> Unit,
) {
    val weeks = 26
    val daysSinceSunday = today.dayOfWeek.value % 7
    val start = today.minusDays((daysSinceSunday + 7L * (weeks - 1)))
    val maxWords = remember(snapshot) { snapshot.days.values.maxOfOrNull { it.words } ?: 0L }
    val positive = remember(snapshot) {
        snapshot.days.values.map { it.words }.filter { it > 0L }.sorted()
    }
    val q1 = positive.getOrElse(positive.size / 4) { 1L }
    val q2 = positive.getOrElse(positive.size / 2) { 1L }
    val q3 = positive.getOrElse((positive.size * 3) / 4) { 1L }
    fun level(words: Long): Int = when {
        words <= 0L -> 0
        words <= q1 -> 1
        words <= q2 -> 2
        words <= q3 -> 3
        else -> 4
    }
    val primary = MaterialTheme.colorScheme.primary
    val emptyColor = MaterialTheme.colorScheme.surfaceVariant
    val levelColors = listOf(
        emptyColor,
        primary.copy(alpha = 0.25f),
        primary.copy(alpha = 0.48f),
        primary.copy(alpha = 0.72f),
        primary,
    )
    val selectedDate = LocalDate.ofEpochDay(selectedDay)
    val selectedStat = snapshot.days[selectedDay]
    val formatter = remember { DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.getDefault()) }
    val rangeFormatter = remember { DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()) }
    val rangeLabel = remember(start, today) {
        "${start.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault()))} – ${today.format(rangeFormatter)}"
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Words read each day",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        rangeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    if (maxWords > 0) "Best day ${formatCount(maxWords)}" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                "${selectedDate.format(formatter)} · ${formatCount(selectedStat?.words ?: 0L)} words · " +
                    formatDuration(selectedStat?.millis ?: 0L),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.fillMaxWidth()) {
                val weekdayLabels = listOf("", "Mon", "", "Wed", "", "Fri", "")
                Column(
                    modifier = Modifier.width(24.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    weekdayLabels.forEach { label ->
                        Box(Modifier.height(13.dp), contentAlignment = Alignment.CenterStart) {
                            if (label.isNotEmpty()) {
                                Text(
                                    label,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    for (week in 0 until weeks) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            for (weekday in 0 until 7) {
                                val date = start.plusDays((week * 7 + weekday).toLong())
                                val epochDay = date.toEpochDay()
                                val future = date.isAfter(today)
                                val stat = snapshot.days[epochDay]
                                val color = if (future) Color.Transparent else levelColors[level(stat?.words ?: 0L)]
                                Box(
                                    modifier = Modifier
                                        .size(13.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(color)
                                        .then(
                                            if (!future) {
                                                Modifier.clickable { onSelectDay(epochDay) }
                                            } else Modifier,
                                        ),
                                )
                            }
                        }
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    "Last 26 weeks",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text("Less", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                levelColors.forEach { color ->
                    Box(Modifier.size(11.dp).clip(RoundedCornerShape(2.dp)).background(color))
                }
                Text("More", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ReadingTimesCard(snapshot: ReadingStatsSnapshot) {
    val hours = snapshot.hourMillis
    val maxHour = hours.maxOrNull() ?: 0L
    val peak = snapshot.peakHour
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "When you read",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        if (peak != null) "Peak reading time: ${formatHour(peak)}" else "No reading time tracked yet",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    formatDuration(snapshot.totalMillis),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().height(54.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                hours.forEach { millis ->
                    val fraction = if (maxHour > 0L) (millis.toFloat() / maxHour).coerceIn(0f, 1f) else 0f
                    val height = if (millis > 0L) (6f + fraction * 48f).dp else 2.dp
                    Box(
                        Modifier
                            .weight(1f)
                            .height(height)
                            .clip(RoundedCornerShape(2.dp))
                            .background(
                                if (millis > 0L) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.35f + fraction * 0.65f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                            ),
                    )
                }
            }
            Row(Modifier.fillMaxWidth()) {
                listOf("12am", "6am", "12pm", "6pm", "12am").forEachIndexed { index, label ->
                    Text(
                        label,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                        textAlign = when (index) {
                            0 -> androidx.compose.ui.text.style.TextAlign.Start
                            4 -> androidx.compose.ui.text.style.TextAlign.End
                            else -> androidx.compose.ui.text.style.TextAlign.Center
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun BookProgressRow(row: BookStatRow) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    row.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (row.author.isNotBlank()) {
                    Text(
                        row.author,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            row.percent?.let { percent ->
                val pct = (percent * 100).roundToInt().coerceIn(0, 100)
                Text(
                    if (pct >= 100) "Finished" else "$pct%",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (pct >= 100) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        row.percent?.let { percent ->
            LinearProgressIndicator(
                progress = { percent.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(4.dp),
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
        }
        if (row.words > 0L || row.millis > 0L) {
            Text(
                listOfNotNull(
                    row.words.takeIf { it > 0L }?.let { "${formatCount(it)} words" },
                    row.millis.takeIf { it > 0L }?.let { formatDuration(it) },
                ).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun EmptyCard(text: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(16.dp),
        )
    }
}

private fun formatCount(value: Long): String {
    if (value <= 0L) return "0"
    return when {
        value >= 1_000_000L -> String.format(Locale.getDefault(), "%.1fM", value / 1_000_000.0)
        value >= 10_000L -> String.format(Locale.getDefault(), "%.1fk", value / 1_000.0)
        else -> NumberFormat.getIntegerInstance().format(value)
    }
}

private fun formatDuration(millis: Long): String {
    if (millis <= 0L) return "0m"
    val totalMinutes = millis / 60_000L
    if (totalMinutes <= 0L) return "<1m"
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return when {
        hours > 0L && minutes > 0L -> "${hours}h ${minutes}m"
        hours > 0L -> "${hours}h"
        else -> "${minutes}m"
    }
}

private fun formatHour(hour: Int): String {
    val normalized = ((hour % 24) + 24) % 24
    val display = when {
        normalized == 0 -> 12
        normalized > 12 -> normalized - 12
        else -> normalized
    }
    return "$display ${if (normalized < 12) "AM" else "PM"}"
}

package com.nightstand.app.ui

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nightstand.app.data.Api
import com.nightstand.app.data.Book
import java.io.File

enum class ReaderTheme(val label: String, val background: Color, val ink: Color, val muted: Color) {
    Paper("Paper", Color(0xFFF6F3EC), Color(0xFF211F1B), Color(0xFF6F6A60)),
    Sepia("Sepia", Color(0xFFF0E6D2), Color(0xFF3A2F22), Color(0xFF85745D)),
    Night("Night", Color(0xFF14130F), Color(0xFFDCD6C6), Color(0xFF938E82)),
}

internal sealed interface DownloadState {
    data class Loading(val progress: Float?) : DownloadState
    data class Ready(val file: File) : DownloadState
    data class Failed(val message: String) : DownloadState
}

@Composable
internal fun rememberDownloadedBook(book: Book, retryKey: Int): DownloadState {
    val context = LocalContext.current
    val main = remember { Handler(Looper.getMainLooper()) }
    var state by remember(book.id, retryKey) { mutableStateOf<DownloadState>(DownloadState.Loading(null)) }

    LaunchedEffect(book.id, retryKey) {
        state = DownloadState.Loading(null)
        val dest = File(File(context.filesDir, "books"), "${book.id}.${book.format}")
        try {
            val file = Api.downloadBook(book, dest) { progress ->
                main.post { state = DownloadState.Loading(progress) }
            }
            state = DownloadState.Ready(file)
        } catch (e: Exception) {
            state = DownloadState.Failed(e.message ?: "could not open the book")
        }
    }
    return state
}

@Composable
fun ReaderScreen(book: Book, onBack: () -> Unit) {
    when (book.format.lowercase()) {
        "epub" -> EpubReaderScreen(book, onBack)
        else -> PdfReaderScreen(book, onBack)
    }
}

@Composable
internal fun ReaderLoading(title: String, state: DownloadState, onBack: () -> Unit, onRetry: () -> Unit) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val theme = if (dark) ReaderTheme.Night else ReaderTheme.Paper
    Column(
        Modifier
            .fillMaxSize()
            .background(theme.background)
            .statusBarsPadding(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(4.dp),
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = theme.ink)
            }
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = theme.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (state is DownloadState.Failed) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
                    Text("This book could not be opened", color = theme.ink, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(6.dp))
                    Text(state.message, color = theme.muted, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(16.dp))
                    OutlinedButton(onClick = onRetry) { Text("Try again") }
                }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    LinearProgressIndicator(
                        progress = { (state as? DownloadState.Loading)?.progress ?: 0f },
                        modifier = Modifier.fillMaxWidth(0.5f).height(3.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        (state as? DownloadState.Loading)?.progress?.let { "${(it * 100).toInt()}%" } ?: "Opening…",
                        color = theme.muted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderTopBar(
    title: String,
    subtitle: String,
    overall: Float,
    theme: ReaderTheme,
    onBack: () -> Unit,
    onContents: (() -> Unit)?,
    onSettings: () -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    Column(
        Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(
                        theme.background.copy(alpha = 0.98f),
                        theme.background.copy(alpha = 0.88f),
                        theme.background.copy(alpha = 0f),
                    ),
                ),
            )
            .statusBarsPadding()
            .padding(top = 4.dp, bottom = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = theme.ink)
            }
            Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    color = theme.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = theme.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (onContents != null) {
                IconButton(onClick = onContents) {
                    Icon(Icons.Filled.List, "Contents", tint = theme.ink)
                }
            }
            IconButton(onClick = onSettings) {
                Icon(Icons.Filled.Settings, "Reader settings", tint = theme.ink)
            }
        }
        LinearProgressIndicator(
            progress = { overall.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(2.dp),
            color = accent,
            trackColor = theme.ink.copy(alpha = 0.15f),
        )
    }
}

@Composable
internal fun ReaderBottomBar(
    label: String,
    position: Float,
    theme: ReaderTheme,
    onPositionChange: (Float) -> Unit,
    onPositionChangeFinished: () -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    Column(
        Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(
                        theme.background.copy(alpha = 0f),
                        theme.background.copy(alpha = 0.88f),
                        theme.background,
                    ),
                ),
            )
            .navigationBarsPadding()
            .padding(top = 36.dp, bottom = 6.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Medium),
            color = theme.ink,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        Slider(
            value = position.coerceIn(0f, 1f),
            onValueChange = onPositionChange,
            onValueChangeFinished = onPositionChangeFinished,
            valueRange = 0f..1f,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = theme.ink.copy(alpha = 0.2f),
            ),
            modifier = Modifier.padding(horizontal = 20.dp),
        )
    }
}

@Composable
internal fun ReaderSettingsDialog(
    theme: ReaderTheme,
    fontScale: Float,
    onThemeChange: (ReaderTheme) -> Unit,
    onFontScaleChange: (Float) -> Unit,
    onDismiss: () -> Unit,
    showFontScale: Boolean = true,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Reading") },
        text = {
            Column {
                Row {
                    ReaderTheme.entries.forEach { option ->
                        FilterChip(
                            selected = theme == option,
                            onClick = { onThemeChange(option) },
                            label = { Text(option.label) },
                            modifier = Modifier.padding(end = 6.dp),
                        )
                    }
                }
                if (showFontScale) {
                    Spacer(Modifier.height(16.dp))
                    Text("Text size", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = fontScale,
                        onValueChange = onFontScaleChange,
                        valueRange = 0.85f..1.45f,
                    )
                    Text(
                        "${(fontScale * 17).toInt()} pt",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

@Composable
internal fun ToggleChromeOnTap(onTap: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.pointerInput(Unit) { detectTapGestures(onTap = { onTap() }) }) {
        content()
    }
}

@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package com.nightstand.app.ui

import android.os.Handler
import android.os.Looper
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nightstand.app.data.Api
import com.nightstand.app.data.Book
import com.nightstand.app.data.ServerConfig
import java.io.File

enum class ReaderTheme(val label: String, val background: Color, val ink: Color, val muted: Color) {
    Paper("Paper", Color(0xFFF6F3EC), Color(0xFF211F1B), Color(0xFF6F6A60)),
    Sepia("Sepia", Color(0xFFF0E6D2), Color(0xFF3A2F22), Color(0xFF85745D)),
    Night("Night", Color(0xFF14130F), Color(0xFFDCD6C6), Color(0xFF938E82)),
    EInkLight("E-ink Light", Color(0xFFFFFFFF), Color(0xFF000000), Color(0xFF555555)),
    EInkDark("E-ink Dark", Color(0xFF000000), Color(0xFFFFFFFF), Color(0xFFAAAAAA)),
}

val HighlightColors = listOf(
    "yellow" to Color(0xFFF5D76E),
    "green" to Color(0xFFB7DDA8),
    "blue" to Color(0xFFA9CBEC),
    "pink" to Color(0xFFF3BCC9),
    "purple" to Color(0xFFCDBCEC),
)

fun highlightColor(name: String): Color =
    HighlightColors.firstOrNull { it.first == name }?.second ?: HighlightColors.first().second

@Composable
fun currentReaderTheme(): ReaderTheme {
    if (ServerConfig.ereaderMode) {
        val dark = when (ServerConfig.themeModeKey) {
            "light" -> false
            "dark" -> true
            else -> androidx.compose.foundation.isSystemInDarkTheme()
        }
        return if (dark) ReaderTheme.EInkDark else ReaderTheme.EInkLight
    }
    val key = ServerConfig.readerThemeKey
    return ReaderTheme.entries.firstOrNull { it.name.equals(key, ignoreCase = true) } ?: ReaderTheme.Night
}

@Composable
internal fun HighlightColorDialog(
    preview: String?,
    currentColor: String? = null,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (onDelete == null) "Highlight" else "Highlight") },
        text = {
            Column {
                if (!preview.isNullOrBlank()) {
                    Text(
                        preview,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 5,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                currentColor?.let { highlightColor(it).copy(alpha = 0.35f) }
                                    ?: MaterialTheme.colorScheme.surfaceContainerHighest,
                                RoundedCornerShape(8.dp),
                            )
                            .padding(10.dp),
                    )
                    Spacer(Modifier.height(16.dp))
                }
                Text("Color", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    HighlightColors.forEach { (name, color) ->
                        val selected = name == currentColor
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(ereaderAwareShape(CircleShape))
                                .background(color)
                                .then(
                                    if (selected) {
                                        Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, ereaderAwareShape(CircleShape))
                                    } else {
                                        Modifier
                                    },
                                )
                                .clickable { onPick(name) },
                        ) {
                            if (selected) {
                                Icon(
                                    Icons.Filled.Check,
                                    contentDescription = "Selected",
                                    tint = Color(0xFF1F1F1C),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
                if (onDelete != null) {
                    Spacer(Modifier.height(16.dp))
                    TextButton(onClick = onDelete) {
                        Text("Delete highlight", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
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
                    LinearWavyProgressIndicator(
                        progress = { (state as? DownloadState.Loading)?.progress ?: 0f },
                        modifier = Modifier.fillMaxWidth(0.5f).height(16.dp),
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
    ttsPlaying: Boolean = false,
    onToggleTts: (() -> Unit)? = null,
    onLongClickTts: (() -> Unit)? = null,
    onFontSettings: (() -> Unit)? = null,
    onReaderSettings: (() -> Unit)? = null,
) {
    val accent = MaterialTheme.colorScheme.primary
    Column(
        Modifier
            .fillMaxWidth()
            .background(theme.background)
            .statusBarsPadding()
            .padding(top = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = theme.ink)
            }
            Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                Text(
                    title,
                    style = if (ServerConfig.ereaderMode) MaterialTheme.typography.titleSmall
                    else MaterialTheme.typography.titleMedium,
                    color = theme.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!ServerConfig.ereaderMode) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = theme.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (onFontSettings != null) {
                TextButton(onClick = onFontSettings) {
                    Text("Aa", style = MaterialTheme.typography.titleMedium, color = theme.ink)
                }
            }
            if (onToggleTts != null) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(40.dp)
                        .combinedClickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onToggleTts,
                            onLongClick = onLongClickTts,
                        ),
                ) {
                    Icon(
                        if (ttsPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        if (ttsPlaying) "Pause narration" else "Listen",
                        tint = theme.ink,
                    )
                }
            }
            if (onContents != null) {
                IconButton(onClick = onContents) {
                    Icon(Icons.AutoMirrored.Filled.List, "Contents", tint = theme.ink)
                }
            }
            if (onReaderSettings != null) {
                IconButton(onClick = onReaderSettings) {
                    Icon(
                        painterResource(com.nightstand.app.R.drawable.ic_lucide_settings),
                        "Reader settings",
                        tint = theme.ink,
                    )
                }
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
    val ereader = ServerConfig.ereaderMode
    Column(
        Modifier
            .fillMaxWidth()
            .background(theme.background)
            .navigationBarsPadding()
            .padding(top = if (ereader) 4.dp else 8.dp, bottom = if (ereader) 2.dp else 6.dp),
    ) {
        Text(
            label,
            style = if (ereader) MaterialTheme.typography.bodySmall
            else MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Medium),
            color = if (ereader) theme.muted else theme.ink,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        var dragging by remember { mutableStateOf(false) }
        val target = position.coerceIn(0f, 1f)
        val animatedPosition by animateFloatAsState(
            targetValue = target,
            animationSpec = if (dragging) androidx.compose.animation.core.snap() else spring(dampingRatio = 0.9f, stiffness = 500f),
            label = "readerSlider",
        )
        val interactionSource = remember { MutableInteractionSource() }
        Slider(
            value = if (dragging) target else animatedPosition,
            onValueChange = {
                dragging = true
                onPositionChange(it)
            },
            onValueChangeFinished = {
                dragging = false
                onPositionChangeFinished()
            },
            valueRange = 0f..1f,
            interactionSource = interactionSource,
            thumb = {
                Box(
                    Modifier
                        .size(20.dp)
                        .background(accent, CircleShape)
                )
            },
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = theme.ink.copy(alpha = 0.2f),
                inactiveTickColor = Color.Transparent,
                activeTickColor = Color.Transparent,
            ),
            modifier = Modifier.padding(horizontal = if (ereader) 16.dp else 20.dp),
        )
    }
}

@Composable
internal fun ToggleChromeOnTap(onTap: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.pointerInput(Unit) { detectTapGestures(onTap = { onTap() }) }) {
        content()
    }
}


@Composable
internal fun SlideDownOnVisible(visible: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val easeOut = NightstandMotion.EaseOut
    val reduced = rememberReducedMotion()
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = if (reduced) fadeIn(tween(120, easing = easeOut)) else
            fadeIn(tween(240, easing = easeOut)) +
                slideInVertically(initialOffsetY = { -it }, animationSpec = tween(240, easing = easeOut)),
        exit = if (reduced) fadeOut(tween(120, easing = easeOut)) else
            fadeOut(tween(160, easing = easeOut)) +
                slideOutVertically(targetOffsetY = { -it }, animationSpec = tween(160, easing = easeOut)),
    ) {
        content()
    }
}

@Composable
internal fun SlideUpOnVisible(visible: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val easeOut = NightstandMotion.EaseOut
    val reduced = rememberReducedMotion()
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = if (reduced) fadeIn(tween(120, easing = easeOut)) else
            fadeIn(tween(240, easing = easeOut)) +
                slideInVertically(initialOffsetY = { it }, animationSpec = tween(240, easing = easeOut)),
        exit = if (reduced) fadeOut(tween(120, easing = easeOut)) else
            fadeOut(tween(160, easing = easeOut)) +
                slideOutVertically(targetOffsetY = { it }, animationSpec = tween(160, easing = easeOut)),
    ) {
        content()
    }
}

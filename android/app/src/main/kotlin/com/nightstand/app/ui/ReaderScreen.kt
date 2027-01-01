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
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nightstand.app.data.Api
import com.nightstand.app.data.Book
import com.nightstand.app.data.Highlight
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

private fun contrastRatio(a: Color, b: Color): Float {
    val l1 = a.luminance()
    val l2 = b.luminance()
    val hi = maxOf(l1, l2)
    val lo = minOf(l1, l2)
    return (hi + 0.05f) / (lo + 0.05f)
}

@Composable
internal fun ReaderTheme.accentColor(): Color {
    val scheme = MaterialTheme.colorScheme
    val accent = listOf(scheme.primary, scheme.tertiary, scheme.primaryContainer)
        .maxByOrNull { contrastRatio(it, background) }
        ?: ink
    return if (accent != null && contrastRatio(accent, background) >= 4.5f) accent else ink
}

@Composable
internal fun HighlightColorDialog(
    preview: String?,
    currentColor: String? = null,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    var confirmDelete by remember { mutableStateOf(false) }
    if (confirmDelete && onDelete != null) {
        ConfirmDeleteDialog(
            title = "Delete highlight?",
            body = preview?.take(180) ?: "This highlight",
            confirmLabel = "Delete",
            onConfirm = {
                confirmDelete = false
                onDelete()
            },
            onDismiss = { confirmDelete = false },
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Highlight") },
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
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.selectableGroup(),
                ) {
                    HighlightColors.forEach { (name, color) ->
                        val selected = name == currentColor
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(ereaderAwareShape(CircleShape))
                                .selectable(
                                    selected = selected,
                                    role = Role.RadioButton,
                                    onClick = { onPick(name) },
                                )
                                .semantics {
                                    contentDescription = "${name.replaceFirstChar { it.uppercase() }} highlight"
                                },
                        ) {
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
                                    ),
                            ) {
                                if (selected) {
                                    Icon(
                                        Icons.Filled.Check,
                                        contentDescription = null,
                                        tint = Color(0xFF1F1F1C),
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                if (onDelete != null) {
                    Spacer(Modifier.height(16.dp))
                    TextButton(onClick = { confirmDelete = true }) {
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
fun ReaderScreen(book: Book, onBack: () -> Unit, initialHighlight: Highlight? = null) {
    when (book.format.lowercase()) {
        "epub" -> EpubReaderScreen(book, onBack, initialHighlight)
        else -> PdfReaderScreen(book, onBack, initialHighlight)
    }
}

@Composable
internal fun ReaderLoading(title: String, state: DownloadState, onBack: () -> Unit, onRetry: () -> Unit) {
    val theme = currentReaderTheme()
    val actionColors = ButtonDefaults.outlinedButtonColors(contentColor = theme.ink)
    val actionBorder = BorderStroke(1.dp, theme.ink.copy(alpha = 0.5f))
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
                    OutlinedButton(
                        onClick = onRetry,
                        colors = actionColors,
                        border = actionBorder,
                    ) { Text("Try again") }
                }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val progress = (state as? DownloadState.Loading)?.progress
                    if (progress == null) {
                        LinearWavyProgressIndicator(
                            modifier = Modifier.fillMaxWidth(0.5f).height(16.dp),
                        )
                    } else {
                        LinearWavyProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth(0.5f).height(16.dp),
                        )
                    }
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
    val accent = theme.accentColor()
    Column(
        Modifier
            .fillMaxWidth()
            .background(theme.background)
            .statusBarsPadding()
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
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
                    Text(
                        "Aa",
                        style = MaterialTheme.typography.titleMedium,
                        color = theme.ink,
                        modifier = Modifier.clearAndSetSemantics { contentDescription = "Font settings" },
                    )
                }
            }
            if (onToggleTts != null) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(48.dp)
                        .combinedClickable(
                            role = Role.Button,
                            onClickLabel = if (ttsPlaying) "Pause narration" else "Listen",
                            onLongClickLabel = "Narration settings",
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
            trackColor = theme.ink.copy(alpha = 0.30f),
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
    tickFractions: List<Float> = emptyList(),
) {
    val accent = theme.accentColor()
    val ereader = ServerConfig.ereaderMode
    Column(
        Modifier
            .fillMaxWidth()
            .background(theme.background)
            .navigationBarsPadding()
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            .padding(top = if (ereader) 4.dp else 8.dp, bottom = if (ereader) 2.dp else 6.dp),
    ) {
        Text(
            label,
            style = if (ereader) MaterialTheme.typography.bodySmall
            else MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Medium),
            color = if (ereader) theme.muted else theme.ink,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (ereader) 16.dp else 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Slider(
                value = position.coerceIn(0f, 1f),
                onValueChange = onPositionChange,
                onValueChangeFinished = onPositionChangeFinished,
                valueRange = 0f..1f,
                colors = SliderDefaults.colors(
                    thumbColor = accent,
                    activeTrackColor = accent,
                    inactiveTrackColor = theme.ink.copy(alpha = 0.35f),
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics {
                        contentDescription = "Reading position"
                        stateDescription = label
                    },
            )
            if (tickFractions.isNotEmpty()) {
                Canvas(Modifier.matchParentSize()) {
                    val tickHeight = 20.dp.toPx()
                    val stroke = 2.5.dp.toPx()
                    val centerY = size.height / 2f
                    val activeSeparator = theme.background
                    val inactiveSeparator = theme.ink.copy(alpha = 0.95f)
                    val thumbPosition = position.coerceIn(0f, 1f)
                    tickFractions.forEach { fraction ->
                        val x = size.width * fraction.coerceIn(0f, 1f)
                        drawLine(
                            color = if (fraction <= thumbPosition) activeSeparator else inactiveSeparator,
                            start = Offset(x, centerY - tickHeight / 2f),
                            end = Offset(x, centerY + tickHeight / 2f),
                            strokeWidth = stroke,
                            cap = StrokeCap.Round,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ToggleChromeOnTap(onTap: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier
            .pointerInput(Unit) { detectTapGestures(onTap = { onTap() }) }
            .semantics {
                onClick(label = "Show or hide reader controls") {
                    onTap()
                    true
                }
            },
    ) {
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

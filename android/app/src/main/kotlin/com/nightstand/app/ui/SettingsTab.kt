@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.nightstand.app.ui

import com.nightstand.app.R

import androidx.compose.ui.res.painterResource

import androidx.compose.ui.layout.ContentScale

import androidx.compose.foundation.Image
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi

import android.content.pm.PackageManager

import android.content.ComponentName

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FormatColorFill
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.RssFeed
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.ViewModule
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.material3.FilledTonalButton
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nightstand.app.data.LibraryLayout
import com.nightstand.app.data.BooksStore
import com.nightstand.app.data.MangaDownloadStore
import com.nightstand.app.data.MangaDownloadStatus
import com.nightstand.app.data.MangaDownloadItem
import com.nightstand.app.data.MangaReadingMode
import com.nightstand.app.data.NeuralTtsModel
import com.nightstand.app.data.NeuralTtsStore
import com.nightstand.app.data.PdfDirection
import com.nightstand.app.data.ServerConfig
import com.nightstand.app.data.TtsManager
import com.nightstand.app.data.TtsVoiceInfo
import kotlinx.coroutines.launch
import java.io.File

enum class SettingsPage(val pageTitle: String) {
    Books("Books Page"),
    Manga("Manga Page"),
    Feeds("Feeds Page"),
    AppIcon("App Icon"),
    DownloadQueue("Download queue"),
    Statistics("Statistics"),
}

@Composable
fun SettingsTab(page: SettingsPage?, onPageChange: (SettingsPage?) -> Unit) {
    val context = LocalContext.current
    var showPdfDir by remember { mutableStateOf(false) }
    var showTheme by remember { mutableStateOf(false) }
    var showTextSize by remember { mutableStateOf(false) }
    var showPageWidth by remember { mutableStateOf(false) }
    var showHighlightColor by remember { mutableStateOf(false) }
    var showBooksLayout by remember { mutableStateOf(false) }
    var showMangaLayout by remember { mutableStateOf(false) }
    var showMangaReadingMode by remember { mutableStateOf(false) }
    var scratchBase by remember { mutableStateOf(ServerConfig.baseUrl) }
    var showServer by remember { mutableStateOf(false) }
    var showClear by remember { mutableStateOf(false) }
    var showRssTextSize by remember { mutableStateOf(false) }
    var showRssFont by remember { mutableStateOf(false) }
    var showRssTheme by remember { mutableStateOf(false) }
    var showRssLine by remember { mutableStateOf(false) }
    var clearedMessage by remember { mutableStateOf<String?>(null) }
    var showTtsVoice by remember { mutableStateOf(false) }
    var showTtsSpeed by remember { mutableStateOf(false) }
    var showThemeMode by remember { mutableStateOf(false) }
    var showEpubLine by remember { mutableStateOf(false) }
    var downloadingModel by remember { mutableStateOf<String?>(null) }
    var downloadProgress by remember { mutableStateOf<Float?>(null) }
    var downloadError by remember { mutableStateOf<String?>(null) }
    var modelRevision by remember { mutableIntStateOf(0) }
    var pendingDeleteModel by remember { mutableStateOf<NeuralTtsModel?>(null) }
    val settingsScope = rememberCoroutineScope()
    val ttsManager = remember { TtsManager(context) }
    var ttsVoices by remember { mutableStateOf<List<TtsVoiceInfo>>(emptyList()) }
    DisposableEffect(Unit) {
        onDispose { ttsManager.shutdown() }
    }
    LaunchedEffect(Unit) {
        ttsManager.onReady = { ttsVoices = ttsManager.voices() }
        if (ttsManager.isReady) ttsVoices = ttsManager.voices()
    }
    val activeNeuralModel = remember(ServerConfig.ttsModelKey, modelRevision) {
        NeuralTtsModel.fromKey(ServerConfig.ttsModelKey)?.takeIf { NeuralTtsStore.isInstalled(context, it) }
    }

    fun startNeuralDownload(model: NeuralTtsModel) {
        if (downloadingModel != null) return
        downloadingModel = model.key
        downloadProgress = 0f
        downloadError = null
        settingsScope.launch {
            try {
                NeuralTtsStore.download(context, model) { progress -> downloadProgress = progress }
                modelRevision++
                ServerConfig.updateTtsModel(model.key)
                ttsManager.applySettings()
                showTtsVoice = false
            } catch (e: Exception) {
                downloadError = e.message ?: "could not download the voice"
            } finally {
                downloadingModel = null
                downloadProgress = null
            }
        }
    }

    androidx.activity.compose.BackHandler(enabled = page != null) {
        onPageChange(null)
    }

    val reducedMotion = rememberReducedMotion()
    AnimatedContent(
        targetState = page,
        transitionSpec = {
            val easeOut = NightstandMotion.EaseOut
            if (reducedMotion) {
                androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(120, easing = easeOut)) togetherWith
                    androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(120, easing = easeOut))
            } else {
                val forward = targetState != null
                val enter = if (forward) {
                    androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.tween(240, easing = easeOut)) { it } +
                        androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(240, easing = easeOut))
                } else {
                    androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.tween(240, easing = easeOut)) { -it / 4 } +
                        androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(240, easing = easeOut))
                }
                val exit = if (forward) {
                    androidx.compose.animation.slideOutHorizontally(androidx.compose.animation.core.tween(240, easing = easeOut)) { -it / 4 } +
                        androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(200, easing = easeOut))
                } else {
                    androidx.compose.animation.slideOutHorizontally(androidx.compose.animation.core.tween(240, easing = easeOut)) { it } +
                        androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(200, easing = easeOut))
                }
                enter.togetherWith(exit)
            }
        },
        label = "settingsPage",
    ) { page ->
    if (page == SettingsPage.DownloadQueue) {
        DownloadQueueScreen()
    } else if (page == SettingsPage.Statistics) {
        StatisticsScreen()
    } else
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        if (page == null) {
            SettingsSection(title = "Appearance") {
                SettingsRow(
                    icon = Icons.Filled.BrightnessAuto,
                    title = "Theme",
                    value = when (ServerConfig.themeModeKey) {
                        "light" -> "Light"
                        "dark" -> "Dark"
                        else -> "System"
                    },
                    onClick = { showThemeMode = true },
                )
                if (!ServerConfig.ereaderMode) {
                    SettingsRow(
                        icon = Icons.Filled.Wallpaper,
                        title = "Wallpaper colors",
                        subtitle = "Follow Material You",
                        toggleableValue = ServerConfig.dynamicColor,
                        onToggle = { ServerConfig.updateDynamicColor(it) },
                        trailing = {
                            Switch(
                                checked = ServerConfig.dynamicColor,
                                onCheckedChange = null,
                            )
                        },
                    )
                }
                SettingsRow(
                    icon = Icons.Filled.Star,
                    title = "App icon",
                    value = appIconLabel(ServerConfig.appIconKey),
                    onClick = { onPageChange(SettingsPage.AppIcon) },
                )
                SettingsRow(
                    icon = Icons.Filled.Contrast,
                    title = "E-reader mode",
                    subtitle = "Monochrome, no animations, page-turn flash — for e-ink screens",
                    toggleableValue = ServerConfig.ereaderMode,
                    onToggle = { ServerConfig.updateEreaderMode(it) },
                    trailing = {
                        Switch(
                            checked = ServerConfig.ereaderMode,
                            onCheckedChange = null,
                        )
                    },
                )
            }

            SettingsSection(title = "Library") {
                SettingsRow(
                    icon = Icons.Filled.LibraryBooks,
                    title = "Books Page",
                    value = ServerConfig.booksLayout.label,
                    onClick = { onPageChange(SettingsPage.Books) },
                )
                SettingsRow(
                    icon = Icons.AutoMirrored.Filled.MenuBook,
                    title = "Manga Page",
                    value = ServerConfig.mangaLayout.label,
                    onClick = { onPageChange(SettingsPage.Manga) },
                )
                SettingsRow(
                    icon = Icons.Filled.RssFeed,
                    title = "Feeds Page",
                    onClick = { onPageChange(SettingsPage.Feeds) },
                )
            }

            SettingsSection(title = "Offline") {
                SettingsRow(
                    icon = Icons.Filled.CloudOff,
                    title = "Offline mode",
                    subtitle = buildString {
                        append("Read downloaded books and manga only")
                        if (BooksStore.pendingCount > 0) {
                            append(" · ${BooksStore.pendingCount} progress waiting to sync")
                        }
                    },
                    toggleableValue = ServerConfig.offlineMode,
                    onToggle = { ServerConfig.updateOfflineMode(it) },
                    trailing = {
                        Switch(
                            checked = ServerConfig.offlineMode,
                            onCheckedChange = null,
                        )
                    },
                )
                SettingsRow(
                    icon = Icons.Filled.Download,
                    title = "Download queue",
                    value = if (MangaDownloadStore.queue.isEmpty()) "Empty" else "${MangaDownloadStore.queue.size}",
                    onClick = { onPageChange(SettingsPage.DownloadQueue) },
                )
            }

            SettingsSection(title = "Reading") {
                SettingsRow(
                    icon = Icons.Filled.BarChart,
                    title = "Statistics",
                    subtitle = "Books and manga progress, words, pages, time and daily activity",
                    onClick = { onPageChange(SettingsPage.Statistics) },
                )
                SettingsRow(
                    icon = Icons.AutoMirrored.Filled.MenuBook,
                    title = "PDF pages",
                    value = ServerConfig.pdfDirection.label,
                    onClick = { showPdfDir = true },
                )
                SettingsRow(
                    icon = Icons.Filled.Palette,
                    title = "Reader theme",
                    value = currentReaderTheme().label,
                    onClick = { showTheme = true },
                )
                SettingsRow(
                    icon = Icons.Filled.TextFields,
                    title = "Text size",
                    value = "${(ServerConfig.readerFontScale * 19).toInt()} sp",
                    onClick = { showTextSize = true },
                )
                SettingsRow(
                    icon = Icons.Filled.AspectRatio,
                    title = "Page width",
                    value = "${ServerConfig.readerPageWidthDp.toInt()} dp",
                    onClick = { showPageWidth = true },
                )
                SettingsRow(
                    icon = Icons.Filled.FormatColorFill,
                    title = "Line spacing",
                    value = "%.2fx".format(ServerConfig.epubLineScale),
                    onClick = { showEpubLine = true },
                )
                SettingsRow(
                    icon = Icons.Filled.FormatBold,
                    title = "Bold text",
                    toggleableValue = ServerConfig.epubBold,
                    onToggle = { ServerConfig.updateEpubBold(it) },
                    trailing = {
                        Switch(
                            checked = ServerConfig.epubBold,
                            onCheckedChange = null,
                        )
                    },
                )
            }

            SettingsSection(title = "Highlight options") {
                SettingsRow(
                    icon = Icons.Filled.FormatColorFill,
                    title = "Default color",
                    subtitle = "Applied when you tap Highlight",
                    onClick = { showHighlightColor = true },
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(22.dp)
                                    .clip(ereaderAwareShape(CircleShape))
                                    .background(highlightColor(ServerConfig.highlightColorName))
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, ereaderAwareShape(CircleShape)),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                ServerConfig.highlightColorName.replaceFirstChar { it.uppercase() },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                )
            }

            SettingsSection(title = "Narration") {
                SettingsRow(
                    icon = Icons.Filled.RecordVoiceOver,
                    title = "Voice",
                    value = activeNeuralModel?.label
                        ?: ttsVoices.firstOrNull { it.name == ServerConfig.ttsVoiceName }?.label
                        ?: ServerConfig.ttsVoiceName.ifBlank { "Default" },
                    onClick = {
                        downloadError = null
                        showTtsVoice = true
                    },
                )
                SettingsRow(
                    icon = Icons.Filled.Speed,
                    title = "Speed",
                    value = "%.2fx".format(ServerConfig.ttsRate),
                    onClick = { showTtsSpeed = true },
                )
            }

            SettingsSection(title = "Server") {
                SettingsRow(
                    icon = Icons.Filled.Dns,
                    title = "API URL",
                    value = ServerConfig.baseUrl.removePrefix("http://").removePrefix("https://").ifBlank { "Not set" },
                    onClick = {
                        scratchBase = ServerConfig.baseUrl
                        showServer = true
                    },
                )
            }

            SettingsSection(title = "Storage") {
                SettingsRow(
                    icon = Icons.Filled.Archive,
                    title = "Clear downloads",
                    subtitle = clearedMessage ?: "Cached book files on this phone",
                    onClick = { showClear = true },
                )
            }
        } else {
            when (page) {
                SettingsPage.Books -> {
                    SettingsSection(title = "Books") {
                        SettingsRow(
                            icon = Icons.Filled.ViewModule,
                            title = "Books view",
                            value = ServerConfig.booksLayout.label,
                            onClick = { showBooksLayout = true },
                        )
                    }
                }
                SettingsPage.Manga -> {
                    SettingsSection(title = "Manga") {
                        SettingsRow(
                            icon = Icons.Filled.ViewModule,
                            title = "Manga view",
                            value = ServerConfig.mangaLayout.label,
                            onClick = { showMangaLayout = true },
                        )
                        SettingsRow(
                            icon = Icons.AutoMirrored.Filled.MenuBook,
                            title = "Reading mode",
                            value = ServerConfig.mangaReadingMode.label,
                            onClick = { showMangaReadingMode = true },
                        )
                    }
                }
                SettingsPage.AppIcon -> {
                    SettingsSection(title = "Icon") {
                        AppIconVariantRow(
                            label = "Owl",
                            preview = {
                                Image(
                                    painterResource(R.drawable.ic_launcher_diy_purple_cream),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(48.dp).clip(ereaderAwareShape(RoundedCornerShape(12.dp))).background(Color(0xFFFBF5EA)),
                                )
                            },
                            selected = ServerConfig.appIconKey == "owl",
                            onClick = { applyAppIcon(context, "owl") },
                        )
                        AppIconVariantRow(
                            label = "Forest",
                            preview = {
                                Image(
                                    painterResource(R.drawable.ic_launcher_diy_white_forest),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(48.dp).clip(ereaderAwareShape(RoundedCornerShape(12.dp))),
                                )
                            },
                            selected = ServerConfig.appIconKey == "forest",
                            onClick = { applyAppIcon(context, "forest") },
                        )
                        AppIconVariantRow(
                            label = "Mono Dark",
                            preview = {
                                Image(
                                    painterResource(R.drawable.ic_launcher_diy_white_black),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(48.dp).clip(ereaderAwareShape(RoundedCornerShape(12.dp))),
                                )
                            },
                            selected = ServerConfig.appIconKey == "mono_dark",
                            onClick = { applyAppIcon(context, "mono_dark") },
                        )
                        AppIconVariantRow(
                            label = "Mono Light",
                            preview = {
                                Image(
                                    painterResource(R.drawable.ic_launcher_diy_black_white),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(48.dp).clip(ereaderAwareShape(RoundedCornerShape(12.dp))),
                                )
                            },
                            selected = ServerConfig.appIconKey == "mono_light",
                            onClick = { applyAppIcon(context, "mono_light") },
                        )
                        Text(
                            "With Themed icons enabled in your launcher, the Owl icon tints to your wallpaper automatically.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                    }

                    SettingsSection(title = "DIY") {
                        val owlOption = DiyOwlColors.firstOrNull { it.key == ServerConfig.diyOwlKey } ?: DiyOwlColors.first()
                        val bgOption = DiyBgColors.firstOrNull { it.key == ServerConfig.diyBgKey } ?: DiyBgColors.first()
                        val contrastOk = owlOption.key != bgOption.key
                        val diyPreviewRes = context.resources.getIdentifier(
                            "ic_launcher_diy_${owlOption.key}_${bgOption.key}",
                            "drawable",
                            context.packageName,
                        )
                        ListItem(
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            leadingContent = {
                                Box(
                                    Modifier
                                        .size(72.dp)
                                        .clip(ereaderAwareShape(RoundedCornerShape(16.dp)))
                                        .background(bgOption.color),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (diyPreviewRes != 0) {
                                        Image(
                                            painterResource(diyPreviewRes),
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else {
                                        Image(
                                            painterResource(R.drawable.ic_launcher_mono),
                                            contentDescription = null,
                                            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(owlOption.color),
                                            modifier = Modifier.fillMaxSize().padding(10.dp),
                                        )
                                    }
                                }
                            },
                            headlineContent = { Text("Custom") },
                            supportingContent = { Text("${owlOption.label} on ${bgOption.label}") },
                            trailingContent = if (ServerConfig.appIconKey == "diy") {
                                {
                                    Icon(
                                        Icons.Filled.Check,
                                        contentDescription = "Selected",
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            } else {
                                null
                            },
                        )
                        Spacer(Modifier.height(16.dp))
                        Text(
                            "Owl color",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                        Spacer(Modifier.height(8.dp))
                        androidx.compose.foundation.lazy.LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(DiyOwlColors, key = { "owl-" + it.key }) { option ->
                                IconColorSwatch(
                                    option = option,
                                    selected = ServerConfig.diyOwlKey == option.key,
                                    onClick = { ServerConfig.updateDiyIconColors(option.key, ServerConfig.diyBgKey) },
                                )
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(
                            "Background",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                        Spacer(Modifier.height(8.dp))
                        androidx.compose.foundation.lazy.LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(DiyBgColors, key = { "bg-" + it.key }) { option ->
                                IconColorSwatch(
                                    option = option,
                                    selected = ServerConfig.diyBgKey == option.key,
                                    onClick = { ServerConfig.updateDiyIconColors(ServerConfig.diyOwlKey, option.key) },
                                )
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(
                            "Theme",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(horizontal = 16.dp),
                        ) {
                            OutlinedButton(onClick = { ServerConfig.updateDiyIconColors("black", "cream") }) {
                                Text("Light")
                            }
                            OutlinedButton(onClick = { ServerConfig.updateDiyIconColors("white", "black") }) {
                                Text("Dark")
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        FilledTonalButton(
                            onClick = { applyAppIcon(context, "diy") },
                            enabled = contrastOk,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        ) {
                            Text("Use this icon")
                        }
                        if (!contrastOk) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "Pick contrasting owl and background colors.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
                SettingsPage.Feeds -> {
                    SettingsSection(title = "RSS reader") {
                        SettingsRow(
                            icon = Icons.Filled.Palette,
                            title = "Theme",
                            value = currentReaderTheme().label,
                            onClick = { showRssTheme = true },
                        )
                        SettingsRow(
                            icon = Icons.Filled.TextFields,
                            title = "Text size",
                            value = "${(ServerConfig.rssFontScale * 19).toInt()} pt",
                            onClick = { showRssTextSize = true },
                        )
                        SettingsRow(
                            icon = Icons.Filled.FormatColorFill,
                            title = "Line spacing",
                            value = "%.2fx".format(ServerConfig.rssLineScale),
                            onClick = { showRssLine = true },
                        )
                        SettingsRow(
                            icon = Icons.Filled.RssFeed,
                            title = "Font",
                            value = if (ServerConfig.rssSerif) "Serif" else "Sans-serif",
                            onClick = { showRssFont = true },
                        )
                    }
                }
            }
        }
    }
    }

    if (showPdfDir) {
        ChoiceDialog(
            title = "PDF pages",
            options = PdfDirection.entries.map { it.label to it.description },
            selectedIndex = PdfDirection.entries.indexOf(ServerConfig.pdfDirection),
            onPick = {
                ServerConfig.updatePdfDirection(PdfDirection.entries[it])
                showPdfDir = false
            },
            onDismiss = { showPdfDir = false },
        )
    }

    if (showTheme) {
        ChoiceDialog(
            title = "Reader theme",
            options = ReaderTheme.entries.map { it.label to null },
            selectedIndex = ReaderTheme.entries.indexOf(currentReaderTheme()),
            onPick = {
                ServerConfig.updateReaderTheme(ReaderTheme.entries[it].name.lowercase())
                showTheme = false
            },
            onDismiss = { showTheme = false },
        )
    }

    if (showTextSize) {
        AlertDialog(
            onDismissRequest = { showTextSize = false },
            title = { Text("Text size") },
            text = {
                Column {
                    Slider(
                        value = ServerConfig.readerFontScale,
                        onValueChange = { ServerConfig.updateReaderFontScale(it) },
                        valueRange = 0.8f..1.6f,
                        steps = 15,
                        modifier = Modifier.semantics {
                            contentDescription = "Text size"
                            stateDescription = "${(ServerConfig.readerFontScale * 19).toInt()} sp"
                        },
                    )
                    Text(
                        "${(ServerConfig.readerFontScale * 19).toInt()} sp",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showTextSize = false }) { Text("Done") } },
        )
    }

    if (showPageWidth) {
        AlertDialog(
            onDismissRequest = { showPageWidth = false },
            title = { Text("Page width") },
            text = {
                Column {
                    Slider(
                        value = ServerConfig.readerPageWidthDp,
                        onValueChange = { ServerConfig.updateReaderPageWidth(it) },
                        valueRange = 480f..1100f,
                        steps = 30,
                        modifier = Modifier.semantics {
                            contentDescription = "Page width"
                            stateDescription = "${ServerConfig.readerPageWidthDp.toInt()} dp"
                        },
                    )
                    Text(
                        "${ServerConfig.readerPageWidthDp.toInt()} dp",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showPageWidth = false }) { Text("Done") } },
        )
    }

    if (showHighlightColor) {
        AlertDialog(
            onDismissRequest = { showHighlightColor = false },
            title = { Text("Highlight options") },
            text = {
                Column {
                    Text(
                        "Default highlight color",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(HighlightColors, key = { it.first }) { (name, color) ->
                            FilterChip(
                                selected = ServerConfig.highlightColorName == name,
                                onClick = { ServerConfig.updateDefaultHighlightColor(name) },
                                label = { Text(name.replaceFirstChar { it.uppercase() }) },
                                leadingIcon = {
                                    Box(
                                        Modifier
                                            .size(18.dp)
                                            .clip(ereaderAwareShape(CircleShape))
                                            .background(color),
                                    )
                                },
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showHighlightColor = false }) { Text("Done") } },
        )
    }

    if (showBooksLayout) {
        ChoiceDialog(
            title = "Books view",
            options = LibraryLayout.entries.map { it.label to null },
            selectedIndex = LibraryLayout.entries.indexOf(ServerConfig.booksLayout),
            onPick = {
                ServerConfig.updateBooksLayout(LibraryLayout.entries[it])
                showBooksLayout = false
            },
            onDismiss = { showBooksLayout = false },
        )
    }

    if (showMangaLayout) {
        ChoiceDialog(
            title = "Manga view",
            options = LibraryLayout.entries.map { it.label to null },
            selectedIndex = LibraryLayout.entries.indexOf(ServerConfig.mangaLayout),
            onPick = {
                ServerConfig.updateMangaLayout(LibraryLayout.entries[it])
                showMangaLayout = false
            },
            onDismiss = { showMangaLayout = false },
        )
    }

    if (showMangaReadingMode) {
        ChoiceDialog(
            title = "Manga reading mode",
            options = MangaReadingMode.entries.map { it.label to it.description },
            selectedIndex = MangaReadingMode.entries.indexOf(ServerConfig.mangaReadingMode),
            onPick = {
                ServerConfig.updateMangaReadingMode(MangaReadingMode.entries[it])
                showMangaReadingMode = false
            },
            onDismiss = { showMangaReadingMode = false },
        )
    }

    if (showServer) {
        AlertDialog(
            onDismissRequest = { showServer = false },
            title = { Text("API URL") },
            text = {
                OutlinedTextField(
                    value = scratchBase,
                    onValueChange = { scratchBase = it },
                    label = { Text("Server address") },
                    supportingText = { Text("e.g. http://192.168.1.10:8000") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = scratchBase.isNotBlank(),
                    onClick = {
                        ServerConfig.saveServer(scratchBase)
                        showServer = false
                    },
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showServer = false }) { Text("Cancel") } },
        )
    }

    if (showClear) {
        AlertDialog(
            onDismissRequest = { showClear = false },
            title = { Text("Clear downloads?") },
            text = { Text("Downloaded book files on this phone will be deleted. Books stay on the server.") },
            confirmButton = {
                TextButton(onClick = {
                    val dir = File(context.filesDir, "books")
                    val files = dir.listFiles().orEmpty()
                    val count = files.size
                    files.forEach { it.deleteRecursively() }
                    clearedMessage = if (count == 0) "Nothing to clear" else "Cleared $count files"
                    showClear = false
                }) {
                    Text("Clear", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { showClear = false }) { Text("Cancel") } },
        )
    }

    if (showRssTextSize) {
        AlertDialog(
            onDismissRequest = { showRssTextSize = false },
            title = { Text("RSS text size") },
            text = {
                Column {
                    Slider(
                        value = ServerConfig.rssFontScale,
                        onValueChange = { ServerConfig.updateRssFontScale(it) },
                        valueRange = 0.8f..1.6f,
                        steps = 15,
                        modifier = Modifier.semantics {
                            contentDescription = "RSS text size"
                            stateDescription = "${(ServerConfig.rssFontScale * 19).toInt()} sp"
                        },
                    )
                    Text(
                        "${(ServerConfig.rssFontScale * 19).toInt()} sp",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showRssTextSize = false }) { Text("Done") } },
        )
    }

    if (showRssTheme) {
        ChoiceDialog(
            title = "RSS reader theme",
            options = ReaderTheme.entries.map { it.label to null },
            selectedIndex = ReaderTheme.entries.indexOf(currentReaderTheme()),
            onPick = {
                ServerConfig.updateReaderTheme(ReaderTheme.entries[it].name.lowercase())
                showRssTheme = false
            },
            onDismiss = { showRssTheme = false },
        )
    }

    if (showRssLine) {
        AlertDialog(
            onDismissRequest = { showRssLine = false },
            title = { Text("Line spacing") },
            text = {
                Column {
                    Slider(
                        value = ServerConfig.rssLineScale,
                        onValueChange = { ServerConfig.updateRssLineScale(it) },
                        valueRange = 1f..1.4f,
                        modifier = Modifier.semantics {
                            contentDescription = "RSS line spacing"
                            stateDescription = "%.2fx".format(ServerConfig.rssLineScale)
                        },
                    )
                    Text(
                        "%.2fx".format(ServerConfig.rssLineScale),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showRssLine = false }) { Text("Done") } },
        )
    }

    if (showEpubLine) {
        AlertDialog(
            onDismissRequest = { showEpubLine = false },
            title = { Text("Reader line spacing") },
            text = {
                Column {
                    Slider(
                        value = ServerConfig.epubLineScale,
                        onValueChange = { ServerConfig.updateEpubLineScale(it) },
                        valueRange = 0.9f..1.6f,
                        steps = 13,
                        modifier = Modifier.semantics {
                            contentDescription = "Reader line spacing"
                            stateDescription = "%.2fx".format(ServerConfig.epubLineScale)
                        },
                    )
                    Text(
                        "%.2fx".format(ServerConfig.epubLineScale),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showEpubLine = false }) { Text("Done") } },
        )
    }

    if (showRssFont) {
        ChoiceDialog(
            title = "RSS reader font",
            options = listOf(
                "Serif" to "Book-style serif for long reads",
                "Sans-serif" to "Clean sans for feeds",
            ),
            selectedIndex = if (ServerConfig.rssSerif) 0 else 1,
            onPick = {
                ServerConfig.updateRssSerif(it == 0)
                showRssFont = false
            },
            onDismiss = { showRssFont = false },
        )
    }

    if (showThemeMode) {
        ChoiceDialog(
            title = "Theme",
            options = listOf(
                "System" to "Follow the system setting",
                "Light" to "Always light",
                "Dark" to "Always dark",
            ),
            selectedIndex = listOf("system", "light", "dark").indexOf(ServerConfig.themeModeKey).coerceAtLeast(0),
            onPick = {
                ServerConfig.updateThemeMode(listOf("system", "light", "dark")[it])
                showThemeMode = false
            },
            onDismiss = { showThemeMode = false },
        )
    }

    if (showTtsSpeed) {
        AlertDialog(
            onDismissRequest = { showTtsSpeed = false },
            title = { Text("Narration speed") },
            text = {
                Column {
                    Slider(
                        value = ServerConfig.ttsRate,
                        onValueChange = { rate ->
                            ServerConfig.updateTtsRate(rate)
                            ttsManager.applySettings()
                        },
                        valueRange = 0.5f..2f,
                        steps = 29,
                        modifier = Modifier.semantics {
                            contentDescription = "Narration speed"
                            stateDescription = "%.2fx".format(ServerConfig.ttsRate)
                        },
                    )
                    Text(
                        "%.2fx".format(ServerConfig.ttsRate),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    OutlinedButton(onClick = { ttsManager.preview() }) {
                        Text("Preview")
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showTtsSpeed = false }) { Text("Done") } },
        )
    }

    if (showTtsVoice) {
        AlertDialog(
            onDismissRequest = { if (downloadingModel == null) showTtsVoice = false },
            title = { Text("Narration voice") },
            text = {
                val revision = modelRevision
                val usingSystemVoice = NeuralTtsModel.fromKey(ServerConfig.ttsModelKey) == null
                Column {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                        item(key = "neural-header") {
                            Text(
                                "On-device",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                            )
                        }
                        items(NeuralTtsModel.entries, key = { "model-" + it.key }) { model ->
                            val installed = remember(revision, model.key) {
                                NeuralTtsStore.isInstalled(context, model)
                            }
                            val downloading = downloadingModel == model.key
                            val selected = ServerConfig.ttsModelKey == model.key && installed
                            val canSelect = installed && downloadingModel == null && !downloading
                            ListItem(
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .selectable(
                                        selected = selected,
                                        enabled = canSelect,
                                        role = Role.RadioButton,
                                        onClick = {
                                            ServerConfig.updateTtsModel(model.key)
                                            ttsManager.applySettings()
                                            showTtsVoice = false
                                        },
                                    ),
                                leadingContent = {
                                    RadioButton(selected = selected, enabled = canSelect, onClick = null)
                                },
                                headlineContent = { Text(model.label) },
                                supportingContent = {
                                    Column {
                                        Text(
                                            when {
                                                downloading -> downloadProgress?.let {
                                                    "Downloading ${(it * 100).toInt()}%"
                                                } ?: "Downloading…"
                                                else -> "${model.description} · ${model.sizeLabel}"
                                            },
                                        )
                                        if (downloading) {
                                            Spacer(Modifier.height(6.dp))
                                            val progress = downloadProgress
                                            if (progress != null) {
                                                LinearProgressIndicator(
                                                    progress = { progress.coerceIn(0f, 1f) },
                                                    modifier = Modifier.fillMaxWidth().height(4.dp),
                                                )
                                            } else {
                                                LinearProgressIndicator(Modifier.fillMaxWidth().height(4.dp))
                                            }
                                        }
                                    }
                                },
                                trailingContent = when {
                                    downloading -> null
                                    installed -> {
                                        {
                                            IconButton(
                                                enabled = downloadingModel == null,
                                                onClick = { pendingDeleteModel = model },
                                            ) {
                                                Icon(
                                                    Icons.Filled.Delete,
                                                    contentDescription = "Delete ${model.label}",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    }
                                    else -> {
                                        {
                                            IconButton(
                                                onClick = { startNeuralDownload(model) },
                                                enabled = downloadingModel == null,
                                            ) {
                                                Icon(
                                                    Icons.Filled.Download,
                                                    contentDescription = "Download ${model.label}",
                                                )
                                            }
                                        }
                                    }
                                },
                            )
                        }
                        item(key = "system-header") {
                            Text(
                                "System",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                            )
                        }
                        if (ttsVoices.isEmpty() && !ttsManager.isReady) {
                            item(key = "voices-loading") {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(vertical = 8.dp),
                                ) {
                                    LoadingIndicator(Modifier.size(24.dp))
                                    Spacer(Modifier.width(12.dp))
                                    Text("Loading voices…")
                                }
                            }
                        } else {
                            item(key = "default-voice") {
                                VoiceRow(
                                    label = "Default",
                                    selected = usingSystemVoice && ServerConfig.ttsVoiceName.isBlank(),
                                    onClick = {
                                        ServerConfig.updateTtsModel("system")
                                        ServerConfig.updateTtsVoice("")
                                        ttsManager.applySettings()
                                        showTtsVoice = false
                                    },
                                )
                            }
                            items(ttsVoices, key = { it.name }) { voice ->
                                VoiceRow(
                                    label = voice.label,
                                    selected = usingSystemVoice && ServerConfig.ttsVoiceName == voice.name,
                                    onClick = {
                                        ServerConfig.updateTtsModel("system")
                                        ServerConfig.updateTtsVoice(voice.name)
                                        ttsManager.applySettings()
                                        showTtsVoice = false
                                    },
                                )
                            }
                        }
                    }
                    downloadError?.let { message ->
                        Text(
                            message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showTtsVoice = false },
                    enabled = downloadingModel == null,
                ) { Text("Done") }
            },
        )
    }

    pendingDeleteModel?.let { model ->
        val selected = ServerConfig.ttsModelKey == model.key
        ConfirmDeleteDialog(
            title = "Delete ${model.label}?",
            body = "The downloaded voice will be removed from this phone.",
            confirmLabel = "Delete",
            onConfirm = {
                pendingDeleteModel = null
                if (selected) {
                    ServerConfig.updateTtsModel("system")
                    ttsManager.applySettings()
                }
                NeuralTtsStore.delete(context, model)
                modelRevision++
            },
            onDismiss = { pendingDeleteModel = null },
        )
    }

}

@Composable
internal fun VoiceRow(label: String, selected: Boolean, onClick: () -> Unit) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier
            .fillMaxWidth()
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick,
            ),
        leadingContent = { RadioButton(selected = selected, onClick = null) },
        headlineContent = { Text(label) },
    )
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(start = 8.dp),
        )
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(vertical = 4.dp)) { content() }
        }
    }
}

@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    value: String? = null,
    onClick: (() -> Unit)? = null,
    toggleableValue: Boolean? = null,
    onToggle: ((Boolean) -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val trailingContent: (@Composable () -> Unit)? = when {
        trailing != null -> trailing
        value != null || onClick != null -> {
            {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!value.isNullOrBlank()) {
                        Text(
                            value,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.End,
                            modifier = Modifier.widthIn(max = 180.dp),
                        )
                    }
                    if (onClick != null) {
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        else -> null
    }
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier
            .fillMaxWidth()
            .then(
                when {
                    toggleableValue != null && onToggle != null -> Modifier.toggleable(
                        value = toggleableValue,
                        role = Role.Switch,
                        onValueChange = onToggle,
                    )
                    onClick != null -> Modifier.clickable(role = Role.Button, onClick = onClick)
                    else -> Modifier
                },
            ),
        leadingContent = {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
            )
        },
        headlineContent = {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        supportingContent = subtitle?.takeIf { it.isNotBlank() }?.let { text ->
            { Text(text) }
        },
        trailingContent = trailingContent,
    )
}

@Composable
private fun ChoiceDialog(
    title: String,
    options: List<Pair<String, String?>>,
    selectedIndex: Int,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                Modifier
                    .selectableGroup()
                    .verticalScroll(rememberScrollState()),
            ) {
                options.forEachIndexed { index, (label, description) ->
                    val selected = index == selectedIndex
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = selected,
                                onClick = { onPick(index) },
                                role = Role.RadioButton,
                            ),
                        leadingContent = { RadioButton(selected = selected, onClick = null) },
                        headlineContent = { Text(label) },
                        supportingContent = description?.takeIf { it.isNotBlank() }?.let { text ->
                            { Text(text) }
                        },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private fun appIconLabel(key: String): String = when (key) {
    "forest" -> "Forest"
    "mono_dark" -> "Mono Dark"
    "mono_light" -> "Mono Light"
    "diy" -> "DIY"
    else -> "Owl"
}

private data class IconColorOption(val key: String, val label: String, val color: androidx.compose.ui.graphics.Color)

private val DiyOwlColors = listOf(
    IconColorOption("black", "Black", androidx.compose.ui.graphics.Color(0xFF111111)),
    IconColorOption("white", "White", androidx.compose.ui.graphics.Color(0xFFFFFFFF)),
    IconColorOption("green", "Green", androidx.compose.ui.graphics.Color(0xFF7CB342)),
    IconColorOption("blue", "Blue", androidx.compose.ui.graphics.Color(0xFF42A5F5)),
    IconColorOption("purple", "Purple", androidx.compose.ui.graphics.Color(0xFF9575CD)),
    IconColorOption("red", "Red", androidx.compose.ui.graphics.Color(0xFFEF5350)),
    IconColorOption("orange", "Orange", androidx.compose.ui.graphics.Color(0xFFFFA726)),
    IconColorOption("teal", "Teal", androidx.compose.ui.graphics.Color(0xFF26A69A)),
)

private val DiyBgColors = listOf(
    IconColorOption("white", "White", androidx.compose.ui.graphics.Color(0xFFFFFFFF)),
    IconColorOption("black", "Black", androidx.compose.ui.graphics.Color(0xFF000000)),
    IconColorOption("cream", "Cream", androidx.compose.ui.graphics.Color(0xFFFBF5EA)),
    IconColorOption("forest", "Forest", androidx.compose.ui.graphics.Color(0xFF14261A)),
    IconColorOption("navy", "Navy", androidx.compose.ui.graphics.Color(0xFF16283F)),
)

private fun applyAppIcon(context: android.content.Context, key: String) {
    ServerConfig.updateAppIcon(key)
    val pm = context.packageManager
    val pkg = context.packageName
    val components = mutableListOf(
        "owl" to ComponentName(pkg, "$pkg.MainActivity"),
        "forest" to ComponentName(pkg, "$pkg.ForestIconActivity"),
        "mono_dark" to ComponentName(pkg, "$pkg.MonoDarkIconActivity"),
        "mono_light" to ComponentName(pkg, "$pkg.MonoLightIconActivity"),
    )
    for (owl in DiyOwlColors) {
        for (bg in DiyBgColors) {
            if (owl.key == bg.key) continue
            components += "diy/${owl.key}/${bg.key}" to
                ComponentName(pkg, "$pkg.Diy_${owl.key}_${bg.key}Activity")
        }
    }
    val targetKey = if (key == "diy") "diy/${ServerConfig.diyOwlKey}/${ServerConfig.diyBgKey}" else key
    components.forEach { (componentKey, component) ->
        pm.setComponentEnabledSetting(
            component,
            if (componentKey == targetKey) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )
    }
}

@Composable
private fun AppIconVariantRow(
    label: String,
    preview: @Composable () -> Unit,
    selected: Boolean,
    onClick: () -> Unit,
) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier
            .fillMaxWidth()
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick,
            ),
        leadingContent = { preview() },
        headlineContent = { Text(label) },
        trailingContent = { RadioButton(selected = selected, onClick = null) },
    )
}

@Composable
private fun IconColorSwatch(option: IconColorOption, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(option.label) },
        leadingIcon = {
            Box(
                Modifier
                    .size(18.dp)
                    .clip(ereaderAwareShape(CircleShape))
                    .background(option.color),
            )
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun DownloadQueueScreen() {
    val queue = MangaDownloadStore.queue
    val context = LocalContext.current
    val reducedMotion = rememberReducedMotion()
    var sheetItem by remember { mutableStateOf<MangaDownloadItem?>(null) }
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var confirmCancelAll by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        if (queue.isEmpty()) {
            Text(
                "No chapter downloads queued.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.Center),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
            ) {
                itemsIndexed(queue, key = { _, item -> item.chapterId }) { _, item ->
                    var rowHeightPx by remember(item.chapterId) { mutableIntStateOf(0) }
                    val progress by animateFloatAsState(
                        targetValue = item.progress.coerceIn(0f, 1f),
                        label = "dlProgress",
                    )
                    val isDragging = draggingId == item.chapterId
                    val dragModifier = Modifier.pointerInput(item.chapterId) {
                        detectDragGestures(
                            onDragStart = {
                                draggingId = item.chapterId
                                dragOffset = 0f
                            },
                            onDragEnd = {
                                draggingId = null
                                dragOffset = 0f
                            },
                            onDragCancel = {
                                draggingId = null
                                dragOffset = 0f
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                dragOffset += dragAmount.y
                                val h = rowHeightPx.coerceAtLeast(1)
                                val current = MangaDownloadStore.queue
                                val idx = current.indexOfFirst { it.chapterId == item.chapterId }
                                if (idx >= 0) {
                                    if (dragOffset > h * 0.5f && idx < current.lastIndex) {
                                        MangaDownloadStore.move(item.chapterId, idx + 1)
                                        dragOffset -= h
                                    } else if (dragOffset < -h * 0.5f && idx > 0) {
                                        MangaDownloadStore.move(item.chapterId, idx - 1)
                                        dragOffset += h
                                    }
                                }
                            },
                        )
                    }
                    QueueRow(
                        item = item,
                        progress = progress,
                        dragModifier = dragModifier,
                        onLongClick = { sheetItem = item },
                        modifier = nightstandAnimateItem(reducedMotion)
                            .graphicsLayer { translationY = if (isDragging) dragOffset else 0f }
                            .onSizeChanged { rowHeightPx = it.height },
                    )
                }
                item {
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        OutlinedButton(onClick = { confirmCancelAll = true }) {
                            Text("Cancel queued")
                        }
                    }
                }
            }
        }
    }

    sheetItem?.let { item ->
        ModalBottomSheet(
            onDismissRequest = { sheetItem = null },
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    item.chapterTitle.ifBlank { "Chapter ${formatChapterNumber(item.chapterNumber)}" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                )
                val currentQueue = MangaDownloadStore.queue
                val idx = currentQueue.indexOfFirst { it.chapterId == item.chapterId }
                if (idx > 0) {
                    QueueActionRow(
                        icon = { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null) },
                        label = "Move up",
                        onClick = {
                            MangaDownloadStore.move(item.chapterId, idx - 1)
                            sheetItem = currentQueue.getOrNull(idx - 1)
                        },
                    )
                }
                if (idx >= 0 && idx < currentQueue.lastIndex) {
                    QueueActionRow(
                        icon = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                        label = "Move down",
                        onClick = {
                            MangaDownloadStore.move(item.chapterId, idx + 1)
                            sheetItem = currentQueue.getOrNull(idx + 1)
                        },
                    )
                }
                val canRemove = item.status != MangaDownloadStatus.Downloading
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = canRemove, role = Role.Button) {
                            sheetItem = null
                            MangaDownloadStore.cancel(item.chapterId)
                        }
                        .padding(horizontal = 8.dp, vertical = 14.dp),
                ) {
                    val tint = if (canRemove) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    }
                    Icon(Icons.Filled.Delete, contentDescription = null, tint = tint)
                    Spacer(Modifier.width(16.dp))
                    Text(
                        if (canRemove) "Remove from queue" else "Downloading…",
                        style = MaterialTheme.typography.bodyLarge,
                        color = tint,
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    if (confirmCancelAll) {
        ConfirmDeleteDialog(
            title = "Cancel queued downloads?",
            body = "Queued chapters that haven't started will be removed from the queue.",
            confirmLabel = "Cancel queued",
            onConfirm = {
                confirmCancelAll = false
                MangaDownloadStore.cancelAll()
            },
            onDismiss = { confirmCancelAll = false },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QueueRow(
    item: MangaDownloadItem,
    progress: Float,
    dragModifier: Modifier,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .combinedClickable(
                onClick = onLongClick,
                onLongClick = onLongClick,
            )
            .padding(start = 8.dp, end = 16.dp),
    ) {
        Icon(
            Icons.Filled.DragHandle,
            contentDescription = "Reorder or open actions",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = dragModifier.size(48.dp).padding(8.dp),
        )
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Text(
                item.chapterTitle.ifBlank { "Chapter ${formatChapterNumber(item.chapterNumber)}" },
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row {
                Text(
                    buildString {
                        append(item.seriesTitle)
                        if (item.status == MangaDownloadStatus.Failed) {
                            append(" · Failed")
                        } else if (item.status == MangaDownloadStatus.Queued) {
                            append(" · Queued")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = if (item.status == MangaDownloadStatus.Failed) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            if (item.status == MangaDownloadStatus.Failed && !item.error.isNullOrBlank()) {
                Text(
                    item.error,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        if (item.status == MangaDownloadStatus.Failed) {
            TextButton(onClick = { MangaDownloadStore.retryFailed(context) }) {
                Text("Retry")
            }
        } else {
            FilledDownloadIndicator(
                progress = progress,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}

@Composable
private fun QueueActionRow(
    icon: @Composable () -> Unit,
    label: String,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 14.dp),
    ) {
        icon()
        Spacer(Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

private fun formatChapterNumber(number: Double): String =
    if (number % 1.0 == 0.0) number.toInt().toString() else number.toString()
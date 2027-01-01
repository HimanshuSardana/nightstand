@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package com.nightstand.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.nightstand.app.data.NeuralTtsModel
import com.nightstand.app.data.NeuralTtsStore
import com.nightstand.app.data.ServerConfig
import com.nightstand.app.data.TtsManager
import com.nightstand.app.data.TtsVoiceInfo
import kotlinx.coroutines.launch

@Composable
internal fun NarrationSettingsSheet(
    ttsManager: TtsManager,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var ttsVoices by remember { mutableStateOf<List<TtsVoiceInfo>>(emptyList()) }
    var downloadingModel by remember { mutableStateOf<String?>(null) }
    var downloadProgress by remember { mutableStateOf<Float?>(null) }
    var downloadError by remember { mutableStateOf<String?>(null) }
    var modelRevision by remember { mutableIntStateOf(0) }
    var pendingDeleteModel by remember { mutableStateOf<NeuralTtsModel?>(null) }

    DisposableEffect(ttsManager) {
        val previous = ttsManager.onReady
        ttsManager.onReady = { ttsVoices = ttsManager.voices() }
        if (ttsManager.isReady) ttsVoices = ttsManager.voices()
        onDispose { ttsManager.onReady = previous }
    }

    fun startNeuralDownload(model: NeuralTtsModel) {
        if (downloadingModel != null) return
        downloadingModel = model.key
        downloadProgress = 0f
        downloadError = null
        scope.launch {
            try {
                NeuralTtsStore.download(context, model) { progress -> downloadProgress = progress }
                modelRevision++
                ServerConfig.updateTtsModel(model.key)
                ttsManager.applySettings()
            } catch (e: Exception) {
                downloadError = e.message ?: "could not download the voice"
            } finally {
                downloadingModel = null
                downloadProgress = null
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item(key = "header") {
                Text(
                    "Narration settings",
                    style = MaterialTheme.typography.titleLarge,
                )
                Spacer(Modifier.height(16.dp))
            }
            item(key = "speed") {
                Text(
                    "Speed",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Slider(
                        value = ServerConfig.ttsRate,
                        onValueChange = { rate ->
                            ServerConfig.updateTtsRate(rate)
                            ttsManager.applySettings()
                        },
                        valueRange = 0.5f..2f,
                        steps = 29,
                        modifier = Modifier
                            .weight(1f)
                            .semantics {
                                contentDescription = "Narration speed"
                                stateDescription = "%.2fx".format(ServerConfig.ttsRate)
                            },
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "%.2fx".format(ServerConfig.ttsRate),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                OutlinedButton(onClick = { ttsManager.preview() }) {
                    Text("Preview")
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    "Voice",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
            }
            item(key = "neural-header") {
                Text(
                    "On-device",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                )
            }
            val revision = modelRevision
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
                            },
                        ),
                    leadingContent = {
                        RadioButton(
                            selected = selected,
                            enabled = canSelect,
                            onClick = null,
                        )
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
                                TextButton(
                                    onClick = { startNeuralDownload(model) },
                                    enabled = downloadingModel == null,
                                ) {
                                    Icon(
                                        Icons.Filled.Download,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text("Download")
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
            val usingSystemVoice = NeuralTtsModel.fromKey(ServerConfig.ttsModelKey) == null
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
                        },
                    )
                }
            }
            item(key = "error") {
                downloadError?.let { message ->
                    Text(
                        message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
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

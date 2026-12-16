package com.nightstand.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nightstand.app.data.PdfDirection
import com.nightstand.app.data.ServerConfig
import java.io.File

@Composable
fun SettingsTab() {
    val context = LocalContext.current
    var base by remember { mutableStateOf(ServerConfig.baseUrl) }
    var savedMessage by remember { mutableStateOf<String?>(null) }
    var clearedMessage by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SettingsSection(title = "Reading") {
            Text(
                "PDF pages",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(4.dp))
            Column(Modifier.selectableGroup()) {
                PdfDirection.entries.forEach { option ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = ServerConfig.pdfDirection == option,
                                onClick = { ServerConfig.updatePdfDirection(option) },
                                role = Role.RadioButton,
                            )
                            .padding(vertical = 6.dp),
                    ) {
                        RadioButton(
                            selected = ServerConfig.pdfDirection == option,
                            onClick = null,
                        )
                        Column(Modifier.padding(start = 10.dp)) {
                            Text(option.label, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                option.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        SettingsSection(title = "Reader appearance") {
            Text(
                "Theme",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReaderTheme.entries.forEach { option ->
                    val key = option.name.lowercase()
                    FilterChip(
                        selected = ServerConfig.readerThemeKey == key,
                        onClick = { ServerConfig.updateReaderTheme(key) },
                        label = { Text(option.label) },
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                "Text size",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
            )
            Slider(
                value = ServerConfig.readerFontScale,
                onValueChange = { ServerConfig.updateReaderFontScale(it) },
                valueRange = 0.85f..1.45f,
            )
            Text(
                "${(ServerConfig.readerFontScale * 17).toInt()} pt",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SettingsSection(title = "Highlight options") {
            Text(
                "Default color",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Applied when you tap Highlight in the selection toolbar.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                HighlightColors.forEach { (name, color) ->
                    val selected = ServerConfig.highlightColorName == name
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(color)
                            .then(
                                if (selected) {
                                    Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                } else {
                                    Modifier
                                },
                            )
                            .clickable { ServerConfig.updateDefaultHighlightColor(name) },
                    ) {
                        if (selected) {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = "$name selected",
                                tint = Color(0xFF1F1F1C),
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                ServerConfig.highlightColorName.replaceFirstChar { it.uppercase() },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SettingsSection(title = "Appearance") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Wallpaper colors",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "Follow the Material You color scheme",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = ServerConfig.dynamicColor,
                    onCheckedChange = { ServerConfig.updateDynamicColor(it) },
                )
            }
        }

        SettingsSection(title = "Server") {
            OutlinedTextField(
                value = base,
                onValueChange = {
                    base = it
                    savedMessage = null
                },
                label = { Text("API URL") },
                supportingText = { Text("e.g. http://192.168.1.10:8000") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = {
                    ServerConfig.saveServer(base)
                    base = ServerConfig.baseUrl
                    savedMessage = "Saved"
                }) { Text("Save") }
                if (savedMessage != null) {
                    Spacer(Modifier.weight(1f))
                    Text(
                        savedMessage ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        SettingsSection(title = "Storage") {
            Text(
                "Downloaded books are kept on this phone so they open quickly.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = {
                    val dir = File(context.filesDir, "books")
                    val files = dir.listFiles().orEmpty()
                    val count = files.size
                    files.forEach { it.deleteRecursively() }
                    clearedMessage = if (count == 0) "Nothing to clear" else "Cleared $count files"
                }) { Text("Clear downloads") }
                if (clearedMessage != null) {
                    Spacer(Modifier.weight(1f))
                    Text(
                        clearedMessage ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable () -> Unit,
) {
    Column {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
        )
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp)) { content() }
        }
    }
}

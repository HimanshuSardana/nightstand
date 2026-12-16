package com.nightstand.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import com.nightstand.app.data.Book
import com.nightstand.app.data.ServerConfig

private sealed interface Route {
    data object Home : Route
    data class Reader(val book: Book) : Route
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NightstandApp() {
    var route by remember { mutableStateOf<Route>(Route.Home) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var settingsOpen by remember { mutableStateOf(false) }

    BackHandler(enabled = route != Route.Home) { route = Route.Home }

    when (val current = route) {
        is Route.Reader -> ReaderScreen(
            book = current.book,
            onBack = { route = Route.Home },
        )
        Route.Home -> Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text("Nightstand", fontWeight = FontWeight.SemiBold)
                    },
                    actions = {
                        TextButton(onClick = { settingsOpen = true }) { Text("Server") }
                    },
                )
            },
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(
                        selected = tab == 0,
                        onClick = { tab = 0 },
                        icon = { Text("Shelf") },
                        label = { Text("Shelf") },
                    )
                    NavigationBarItem(
                        selected = tab == 1,
                        onClick = { tab = 1 },
                        icon = { Text("Manga") },
                        label = { Text("Manga") },
                    )
                    NavigationBarItem(
                        selected = tab == 2,
                        onClick = { tab = 2 },
                        icon = { Text("Add") },
                        label = { Text("Add") },
                    )
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                when (tab) {
                    0 -> ShelfScreen(
                        onOpenBook = { route = Route.Reader(it) },
                        onAddBook = { tab = 2 },
                    )
                    1 -> Placeholder("Manga")
                    else -> Placeholder("Add a book")
                }
            }
        }
    }

    if (settingsOpen) {
        ServerSettingsDialog(onDismiss = { settingsOpen = false })
    }
}

@Composable
private fun Placeholder(title: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
        Text(title, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

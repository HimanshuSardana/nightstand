package com.nightstand.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.nightstand.app.data.ServerConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Short full-screen flash shown between page turns in e-reader mode, mimicking
 * the full-screen refresh e-ink panels use to clear ghosting.
 */
@Stable
internal class EInkPageFlashState(private val scope: CoroutineScope) {
    var visible by mutableStateOf(false)
        private set

    private var job: Job? = null

    fun trigger() {
        if (!ServerConfig.ereaderMode) return
        job?.cancel()
        visible = true
        job = scope.launch {
            delay(FLASH_DURATION_MS)
            visible = false
        }
    }

    private companion object {
        const val FLASH_DURATION_MS = 100L
    }
}

@Composable
internal fun rememberEInkPageFlash(): EInkPageFlashState {
    val scope = rememberCoroutineScope()
    return remember(scope) { EInkPageFlashState(scope) }
}

@Composable
internal fun EInkPageFlashOverlay(
    state: EInkPageFlashState,
    theme: ReaderTheme,
    modifier: Modifier = Modifier,
) {
    if (!ServerConfig.ereaderMode || !state.visible) return
    Box(modifier.fillMaxSize().background(theme.ink))
}

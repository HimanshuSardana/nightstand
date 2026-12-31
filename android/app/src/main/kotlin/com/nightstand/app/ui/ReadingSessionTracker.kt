package com.nightstand.app.ui

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nightstand.app.data.MangaStatsStore
import com.nightstand.app.data.ReadingStatsStore
import kotlinx.coroutines.delay

@Composable
private fun ReadingSessionTrackerCore(
    sessionKey: Any?,
    onTime: (Long) -> Unit,
    onSession: () -> Unit,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnTime by rememberUpdatedState(onTime)
    val currentOnSession by rememberUpdatedState(onSession)
    var resumed by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> resumed = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> resumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(sessionKey, resumed) {
        if (!resumed) return@LaunchedEffect
        var last = SystemClock.elapsedRealtime()
        var sessionMillis = 0L
        var sessionCounted = false
        fun flush() {
            val now = SystemClock.elapsedRealtime()
            val elapsed = (now - last).coerceIn(0L, 60_000L)
            last = now
            if (elapsed <= 0L) return
            sessionMillis += elapsed
            currentOnTime(elapsed)
            if (!sessionCounted && sessionMillis >= 10_000L) {
                sessionCounted = true
                currentOnSession()
            }
        }
        try {
            while (true) {
                delay(15_000L)
                flush()
            }
        } finally {
            flush()
        }
    }
}

@Composable
fun ReadingSessionTracker(bookId: String, title: String) {
    ReadingSessionTrackerCore(
        sessionKey = bookId,
        onTime = { ReadingStatsStore.addReadingTime(bookId, title, it) },
        onSession = { ReadingStatsStore.addSession(bookId, title) },
    )
}

@Composable
fun MangaReadingSessionTracker(seriesId: String, title: String) {
    ReadingSessionTrackerCore(
        sessionKey = seriesId,
        onTime = { MangaStatsStore.recordReadingTime(seriesId, title, it) },
        onSession = { MangaStatsStore.recordSession(seriesId, title) },
    )
}

package com.nightstand.app.ui

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nightstand.app.data.ReadingStatsStore
import kotlinx.coroutines.delay

@Composable
fun ReadingSessionTracker(bookId: String, title: String) {
    val lifecycleOwner = LocalLifecycleOwner.current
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
    LaunchedEffect(bookId, title, resumed) {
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
            ReadingStatsStore.addReadingTime(bookId, title, elapsed)
            if (!sessionCounted && sessionMillis >= 10_000L) {
                sessionCounted = true
                ReadingStatsStore.addSession(bookId, title)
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

package com.nightstand.app.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp

// ~118dp per column, clamped to 2..6: phones keep 3, tablets get 5-6
// instead of three enormous cells.
@Composable
fun responsiveGridColumns(): Int {
    val widthDp = LocalConfiguration.current.screenWidthDp.toFloat()
    return (widthDp / 118f).toInt().coerceIn(2, 6)
}

// Caps list content at a readable width on wide screens; pair with a
// TopCenter-aligned parent Box so the column centers instead of stretching.
fun Modifier.responsiveListWidth(): Modifier =
    widthIn(max = 680.dp).fillMaxSize()

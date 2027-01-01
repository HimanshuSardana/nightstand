package com.nightstand.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

@Composable
fun FilledDownloadIndicator(
    progress: Float,
    modifier: Modifier = Modifier,
) {
    val color = MaterialTheme.colorScheme.primary
    val track = color.copy(alpha = 0.25f)
    val clamped = progress.coerceIn(0f, 1f)
    Canvas(
        modifier.semantics {
            contentDescription = "Download progress"
            progressBarRangeInfo = ProgressBarRangeInfo(clamped, 0f..1f)
        },
    ) {
        val strokeWidth = 2.dp.toPx()
        val radius = (size.minDimension - strokeWidth) / 2f
        val center = Offset(size.width / 2f, size.height / 2f)
        drawCircle(color = color, radius = radius, style = Stroke(strokeWidth), center = center)
        val inset = strokeWidth * 1.8f
        val arcSize = Size(
            (size.width - inset * 2f).coerceAtLeast(0f),
            (size.height - inset * 2f).coerceAtLeast(0f),
        )
        val topLeft = Offset(inset, inset)
        if (progress <= 0f) {
            drawCircle(color = track, radius = arcSize.width / 2f, center = center)
        } else {
            drawArc(
                color = color,
                startAngle = -90f,
                sweepAngle = 360f * progress.coerceIn(0f, 1f),
                useCenter = true,
                topLeft = topLeft,
                size = arcSize,
            )
        }
    }
}

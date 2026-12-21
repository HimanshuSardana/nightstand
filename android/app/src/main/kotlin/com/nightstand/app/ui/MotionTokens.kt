package com.nightstand.app.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.ui.Modifier

object NightstandMotion {
    /** Strong ease-out for UI entrances/exits. */
    val EaseOut = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)

    /** App-wide expressive spatial spring (tab pill, FAB rotation). */
    val Spring = spring<Float>(dampingRatio = 0.8f, stiffness = 380f)
}

fun LazyItemScope.nightstandAnimateItem(reducedMotion: Boolean): Modifier =
    if (reducedMotion) {
        Modifier
    } else {
        Modifier.animateItem(
            fadeInSpec = tween(220, easing = NightstandMotion.EaseOut),
            placementSpec = spring(dampingRatio = 0.8f, stiffness = 380f),
            fadeOutSpec = tween(160, easing = NightstandMotion.EaseOut),
        )
    }

fun LazyGridItemScope.nightstandAnimateItem(reducedMotion: Boolean): Modifier =
    if (reducedMotion) {
        Modifier
    } else {
        Modifier.animateItem(
            fadeInSpec = tween(220, easing = NightstandMotion.EaseOut),
            placementSpec = spring(dampingRatio = 0.8f, stiffness = 380f),
            fadeOutSpec = tween(160, easing = NightstandMotion.EaseOut),
        )
    }

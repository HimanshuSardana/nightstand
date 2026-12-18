package com.nightstand.app.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring

object NightstandMotion {
    /** Strong ease-out for UI entrances/exits. */
    val EaseOut = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)

    /** App-wide expressive spatial spring (tab pill, FAB rotation). */
    val Spring = spring<Float>(dampingRatio = 0.8f, stiffness = 380f)
}

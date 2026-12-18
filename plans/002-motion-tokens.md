# 002 — Consolidate motion tokens and explicit ease-out; trim 300ms transitions

- **Status**: DONE
- **Commit**: e8e020a
- **Severity**: MEDIUM
- **Category**: Cohesion & tokens / Easing & duration
- **Estimated scope**: 4 files, ~40 line edits

## Problem

The strong ease-out curve `CubicBezierEasing(0.23f, 1f, 0.32f, 1f)` is
hand-typed 8 times (`ui/App.kt` ×6, `ui/ReaderScreen.kt` ×2,
`ui/SettingsTab.kt` ×1 — grep `CubicBezierEasing(0.23`), while several
entrances/exits silently use the weaker default easing (no `easing=` arg):
FAB menu enter (`ui/App.kt:468-484`), reader chrome exits
(`ui/ReaderScreen.kt:375,389`), route/settings fade exits. Route and Settings
sub-page slides run at 300ms — the very top of the UI budget (<300ms);
frequent navigation should sit at 240ms.

## Target

One token file `ui/MotionTokens.kt`:

```kotlin
package com.nightstand.app.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring

object NightstandMotion {
    /** Strong ease-out for UI entrances/exits (Emil Kowalski curve). */
    val EaseOut = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)
    /** App-wide expressive spatial spring (tab pill, FAB rotation). */
    val Spring = spring<Float>(dampingRatio = 0.8f, stiffness = 380f)
}
```

Every hand-typed `CubicBezierEasing(0.23f, 1f, 0.32f, 1f)` becomes
`NightstandMotion.EaseOut`; every `spring<Float>(dampingRatio = 0.8f, stiffness = 380f)`
becomes `NightstandMotion.Spring`; default-easing tweens listed below gain
`easing = NightstandMotion.EaseOut`; route + Settings sub-page slide durations
300 → 240 (fade stays 240/200 as-is).

## Repo conventions to follow

- One-helper-per-file with a doc comment: `ui/ResponsiveLayout.kt` is the
  exemplar (`responsiveGridColumns`, `responsiveListWidth`).
- The curve being tokenized is already the house curve — see
  `ui/ReaderScreen.kt:369`. Do not change its control points.

## Steps

1. Create `ui/MotionTokens.kt` exactly as in Target above.
2. Replace all 8 `CubicBezierEasing(0.23f, 1f, 0.32f, 1f)` occurrences
   (fully-qualified variants included) with `NightstandMotion.EaseOut`:
   `ui/App.kt` (route spec, 3× search-field anims), `ui/ReaderScreen.kt`
   (SlideDown/SlideUp), `ui/SettingsTab.kt` (sub-page spec).
3. Replace `spring<Float>(dampingRatio = 0.8f, stiffness = 380f)` with
   `NightstandMotion.Spring` at `ui/App.kt:499` (FAB rotation) and
   `ui/App.kt:614` (tab indicator selected branch). Do not touch the
   asymmetric exit `tween(120)` next to it — that asymmetry is a documented
   deliberate tradeoff (comment above NightstandNavigationBar).
4. Add `easing = NightstandMotion.EaseOut` to these default-easing tweens:
   - `ui/App.kt:468-470` FAB menu Search row enter (fadeIn tween(140),
     slideInVertically tween(180)); `:483-484` Upload row enter.
   - `ui/App.kt:319-322` search-field exit fadeOut/shrink tween(140) —
     exit only; keep durations.
   - `ui/ReaderScreen.kt:375,389` chrome exits `fadeOut(tween(160))` and
     `slideOutVertically(..., tween(160))` (both SlideDown and SlideUp).
   - `ui/SettingsTab.kt` sub-page spec fadeOut exits `tween(200)` ×2.
   - Route spec exits in `ui/App.kt` `fadeOut(tween(200))` ×2.
5. Route slide durations: in `ui/App.kt` route transitionSpec change the two
   `slideInHorizontally(tween(300, ...))` and two
   `slideOutHorizontally(tween(300, ...))` to `tween(240, ...)`. In
   `ui/SettingsTab.kt` sub-page spec change its 300ms slides to 240ms.
   Leave all fade durations unchanged.

## Boundaries

- Do NOT change any duration other than the 300→240 trims in step 5.
- Do NOT touch Material-internal animations (PullToRefresh, sheets, switches).
- Do NOT rename the curve in `ui/ReaderScreen.kt` slide *enter* specs beyond
  the token swap — behavior must be identical there.
- If a step doesn't match the code you find (drift since the commit stamp),
  STOP and report instead of improvising.

## Verification

- **Mechanical**: `grep -rn "CubicBezierEasing(0.23" android/app/src/main/kotlin` → 0 hits;
  `cd android && JAVA_HOME=/usr/lib/jvm/java-17-openjdk ./gradlew :app:assembleDebug` → BUILD SUCCESSFUL.
- **Feel check** (real device): open/close the Books FAB menu — items should
  arrive with the same confident ease-out as the reader chrome (compare
  against reader chrome toggle, they should now match). Navigate route →
  Reader and back: noticeably snappier than before, still spatial.
  Spam the FAB toggle 5× fast: rotation retargets mid-flight, never restarts.
- **Done when**: one definition of the house curve exists; no bare-default
  efficacy tweens remain in the listed spots; navigation slides feel ≤240ms.

# 001 — Honor the reduced-motion system setting

- **Status**: DONE
- **Commit**: e8e020a
- **Severity**: MEDIUM
- **Category**: Accessibility
- **Estimated scope**: 4 files, ~60 lines

## Problem

The app has zero reduced-motion handling (no `ANIMATOR_DURATION_SCALE` read
anywhere, verified by grep). Users who turn off animations / remove animations
in Android Developer options still get full slide/fade travel on route
transitions (`ui/App.kt:213-233`), Settings sub-page slides
(`ui/SettingsTab.kt` AnimatedContent), reader chrome slides
(`ui/ReaderScreen.kt:369-395`), and the infinite skeleton pulse
(`ui/SkeletonLoaders.kt:39-52`). Reduced motion should keep opacity/color
feedback that aids comprehension and drop movement — not nuke all feedback.

## Target

A shared `rememberReducedMotion()` that reads
`Settings.Global.ANIMATOR_DURATION_SCALE`; when it is `0`, transitions become
short opacity-only crossfades (120ms), and the skeleton pulse becomes static.

## Repo conventions to follow

- Shared reader chrome helpers already centralize reader animation in
  `ui/ReaderScreen.kt` (`SlideDownOnVisible`/`SlideUpOnVisible` at line 369) —
  put the helper there or in a new `ui/ReducedMotion.kt`; prefer the new file
  next to `ResponsiveLayout.kt` (same one-helper-per-file pattern already used).
- Strong ease-out curve already used app-wide:
  `CubicBezierEasing(0.23f, 1f, 0.32f, 1f)` (see `ui/ReaderScreen.kt:369`).

## Steps

1. Create `android/app/src/main/kotlin/com/nightstand/app/ui/ReducedMotion.kt`:

   ```kotlin
   package com.nightstand.app.ui

   import android.provider.Settings
   import androidx.compose.runtime.Composable
   import androidx.compose.runtime.remember
   import androidx.compose.ui.platform.LocalContext

   @Composable
   fun rememberReducedMotion(): Boolean {
       val context = LocalContext.current
       return remember {
           Settings.Global.getFloat(
               context.contentResolver,
               Settings.Global.ANIMATOR_DURATION_SCALE,
               1f,
           ) == 0f
       }
   }
   ```

2. `ui/App.kt` route `AnimatedContent` transitionSpec (line ~213): at the top
   of the spec block add `val reduced = rememberReducedMotion()` — wait, hooks
   can't be called inside `transitionSpec` lambda. Instead read it in the
   `NightstandApp` body before the `AnimatedContent`:
   `val reducedMotion = rememberReducedMotion()`, then in the spec:
   `val enter = if (reducedMotion) fadeIn(tween(120, easing = easeOut)) else { ...existing... }`
   and similarly `exit = if (reducedMotion) fadeOut(tween(120, easing = easeOut)) else { ...existing... }`.
3. `ui/ReaderScreen.kt` `SlideDownOnVisible`/`SlideUpOnVisible`: add
   `val reduced = rememberReducedMotion()` at function top; when reduced use
   `enter = fadeIn(tween(120, easing = easeOut))`, `exit = fadeOut(tween(120, easing = easeOut))`
   (drop the slide parts); keep existing specs otherwise.
4. `ui/SettingsTab.kt` sub-page `AnimatedContent`: same pattern as step 2
   (read `rememberReducedMotion()` in `SettingsTab` body, branch in spec).
5. `ui/SkeletonLoaders.kt` `skeletonAlpha()`: if `rememberReducedMotion()`
   return `0.75f` before creating the infinite transition.

## Boundaries

- Do NOT touch the tab-bar indicator spring (documented tradeoff in code at
  `ui/App.kt` NightstandNavigationBar) or Material component-internal
  animations (sheets, dialogs, switches, sliders).
- Do NOT add a settings toggle for this — it follows the system setting only.
- If a step doesn't match the code you find (drift since the commit stamp),
  STOP and report instead of improvising.

## Verification

- **Mechanical**: `cd android && JAVA_HOME=/usr/lib/jvm/java-17-openjdk ./gradlew :app:assembleDebug` → BUILD SUCCESSFUL.
- **Feel check** (real device):
  - Developer options → Animator duration scale → Off. Open a book, toggle reader chrome, switch Settings sub-pages: only short fades, no sliding; skeleton screens are static (no pulse).
  - Set animator scale back to 1×: all sliding animations return unchanged.
- **Done when**: with animator scale off, no element in the app translates position during transitions, but opacity feedback (chrome show/hide, route changes) still occurs over ~120ms.

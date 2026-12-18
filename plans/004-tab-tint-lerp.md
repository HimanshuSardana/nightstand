# 004 — Lerp tab icon/text tint with the indicator spring

- **Status**: DONE
- **Commit**: e8e020a
- **Severity**: LOW
- **Category**: Cohesion (color transition lagging shape transition)
- **Estimated scope**: 1 file, ~6 lines

## Problem

In `NightstandNavigationBar` (`ui/App.kt:620-671`) the selected pill animates
with a spring (`progress` 0→1, stiffness 380 damping 0.8) but the icon and
label tint snap instantly:

```kotlin
val iconTint = if (selected) MaterialTheme.colorScheme.onSurface
else MaterialTheme.colorScheme.onSurfaceVariant
```

The eye catches the color pop arriving ~150ms before the pill settles —
shape and color appear to be two unrelated animations.

## Target

Tint derived from the existing `progress` float so color and shape move as
one: `val iconTint = lerp(onSurfaceVariant, onSurface, progress)` with
`androidx.compose.ui.graphics.lerp`. No new animation specs; the spring
already driving `progress` is the single source of truth.

## Repo conventions to follow

- The asymmetric spring setup (selected: spring 380/0.8, unselected: tween
  120ms) is a documented deliberate tradeoff — see the comment above
  `NightstandNavigationBar`. Do not alter those specs; only derive tint from
  the resulting `progress`.

## Steps

1. `ui/App.kt` in `NightstandNavigationBar`, replace the `iconTint` val
   (line ~620) with:

   ```kotlin
   val iconTint = androidx.compose.ui.graphics.lerp(
       MaterialTheme.colorScheme.onSurfaceVariant,
       MaterialTheme.colorScheme.onSurface,
       progress,
   )
   ```

   (`progress` is the existing `animateFloatAsState` value in the same scope;
   the label `color = iconTint` and icon `tint = iconTint` usages stay.)

## Boundaries

- Do NOT touch the pill background, scale, or spring/tween specs.
- Do NOT add a separate color animation — reuse `progress` only.
- If a step doesn't match the code you find (drift since the commit stamp),
  STOP and report instead of improvising.

## Verification

- **Mechanical**: `cd android && JAVA_HOME=/usr/lib/jvm/java-17-openjdk ./gradlew :app:assembleDebug` → BUILD SUCCESSFUL.
- **Feel check** (real device): tap between distant tabs (Books ↔ Settings)
  repeatedly: icon/label color now sweeps in sync with the pill instead of
  snapping at tap time. Spam two tabs alternately — tint retargets
  mid-flight smoothly (interruptible by construction).
- **Done when**: no visible color pop precedes the pill motion on tab switch.

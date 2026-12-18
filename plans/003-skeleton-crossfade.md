# 003 — Crossfade skeleton → content on Books/Manga load

- **Status**: DONE
- **Commit**: e8e020a
- **Severity**: MEDIUM
- **Category**: Missed opportunities (jarring state change)
- **Estimated scope**: 2 files, ~30 lines

## Problem

When data arrives, the pulsing skeleton is replaced instantaneously by real
content: `ui/ShelfScreen.kt:140` (`books == null -> BooksSkeleton(...)` in a
`when` branch) and `ui/MangaScreen.kt:264` (same pattern inside the pager
page `when`). The swap teleports — layout jumps from grey blocks to covers
with no transition, which reads as a glitch even though timings match.

## Target

The loading and loaded states crossfade over 200ms with the house strong
ease-out `cubic-bezier(0.23, 1, 0.32, 1)` (via `NightstandMotion.EaseOut` if
plan 002 has landed; otherwise inline `CubicBezierEasing(0.23f, 1f, 0.32f, 1f)`).
Exit is faster than enter per asymmetric timing: enter 200ms, exit 140ms,
both opacity-only (no movement — content positions already match skeleton
positions by design, since skeletons mirror the real layouts).

## Repo conventions to follow

- Crossfade pattern already in use: `AnimatedContent` with fadeIn/fadeOut in
  `ui/App.kt` route transitions (line ~215) — copy that spec shape.
- Skeleton layouts mirror real layouts (`ui/SkeletonLoaders.kt`
  BooksSkeleton/MangaSkeleton) — that's what makes a pure opacity crossfade
  safe here; do not add movement.

## Steps

1. `ui/ShelfScreen.kt` around line 140: wrap the `books == null` branch and
   the following content branches so only the null→non-null swap animates.
   Minimal approach: replace the single `when` branch
   `books == null -> BooksSkeleton(...)` with an `AnimatedContent` keyed on
   `books == null` placed where the skeleton currently renders, keeping the
   empty/error branches outside it. Concretely, structure as:

   ```kotlin
   if (books == null) {
       AnimatedContent(
           targetState = booksLoaded, // Boolean state mirroring books != null
           transitionSpec = {
               (fadeIn(tween(200, easing = easeOut)) togetherWith
                   fadeOut(tween(140, easing = easeOut)))
           },
           label = "booksLoad",
       ) { loaded ->
           if (loaded) { /* existing empty/content branches */ }
           else BooksSkeleton(ServerConfig.booksLayout)
       }
   }
   ```

   Simpler equivalent if restructuring the `when` proves messy: keep the
   `when`, but render the skeleton branch as
   `AnimatedVisibility(visible = books == null, ...) { BooksSkeleton(...) }`
   overlaid above content — only do this if the content branch can render
   underneath simultaneously (it cannot today; books==null gates it).
   Prefer the AnimatedContent restructure; preserve branch order/semantics
   for empty and error states exactly.
2. `ui/MangaScreen.kt` around line 264: same treatment for the
   `MangaSkeleton` branch inside the pager page `when`
   (key: the same loading condition that currently selects the skeleton).
   Apply to all three pager pages via the single shared branch.

## Boundaries

- Do NOT animate item-level entrances (no per-cell stagger in this plan —
  grids can hold hundreds of items; keep it to the container crossfade).
- Do NOT change skeleton visuals or timings (850ms pulse stays).
- Pull-to-refresh spinner behavior unchanged.
- If a step doesn't match the code you find (drift since the commit stamp),
  STOP and report instead of improvising.

## Verification

- **Mechanical**: `cd android && JAVA_HOME=/usr/lib/jvm/java-17-openjdk ./gradlew :app:assembleDebug` → BUILD SUCCESSFUL.
- **Feel check** (real device): cold-open Books with network throttling
  (Developer options → network slow): skeleton pulses, then covers fade in
  over it without layout jump; positions of covers land where skeletons were.
  Repeat on Manga tab. Confirm exit (skeleton fade-out at 140ms) feels
  snappier than the 200ms content fade-in.
- **Done when**: no instantaneous skeleton→content swap is observable on
  Books or Manga; empty-library and error states look/behave as before.

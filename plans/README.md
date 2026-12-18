# Animation improvement plans — Nightstand Android

Audit of the Compose motion surface (Emil Kowalski framework), written against
commit `e8e020a`. Severity ordered by leverage (impact ÷ effort).

| # | Title | Severity | Status |
| --- | --- | --- | --- |
| 001 | Honor reduced-motion system setting | MEDIUM | DONE |
| 002 | Consolidate motion tokens; explicit strong ease-out everywhere; trim 300ms transitions to 240ms | MEDIUM | DONE |
| 003 | Crossfade skeleton → content on Books/Manga load | MEDIUM | DONE |
| 004 | Lerp tab icon/text tint with the indicator spring | LOW | DONE |

Recommended order: 001 → 002 → 003 → 004. No dependencies between plans;
002 and 004 both touch `App.kt` but in disjoint regions (route/FAB vs tab bar).

Cleared (verified, no action): tab-bar asymmetric spring (documented tradeoff
in code), reader chrome enter (240ms strong ease-out), skeleton pulse
(linear reverse is correct for loading), settings sub-page slide, FAB menu
stagger (50ms), tab content instant swap (correct at this frequency),
Material default sheet/dialog animations.

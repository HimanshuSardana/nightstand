import { flushSync } from "react-dom";

let timer: ReturnType<typeof setTimeout> | undefined;

/* Theme switch as a simultaneous crossfade: every element transitions its
   colors together over a short window while the theme flips underneath.
   Instant under reduced motion. */
export function animateThemeSwitch(_x: number, _y: number, apply: () => void) {
  const reduceMotion = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
  if (reduceMotion) {
    apply();
    return;
  }

  const root = document.documentElement;
  root.classList.add("theme-switching");
  // Commit the transition registration before the theme values change.
  void root.offsetHeight;
  flushSync(apply);

  clearTimeout(timer);
  timer = setTimeout(() => root.classList.remove("theme-switching"), 450);
}

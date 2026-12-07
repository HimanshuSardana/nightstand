import type { HighlightColor } from "@/lib/api";

// The tint a palette name paints, per light and dark. Names, not hex, are what
// the api stores.
const TINTS: Record<HighlightColor, { light: string; dark: string }> = {
  yellow: { light: "#f5d76e", dark: "#6f5c22" },
  green: { light: "#b7dda8", dark: "#3d6238" },
  blue: { light: "#a9cbec", dark: "#35536f" },
  pink: { light: "#f3bcc9", dark: "#6f3a4a" },
  purple: { light: "#cdbcec", dark: "#514470" },
};

export function highlightTint(color: HighlightColor): string {
  return TINTS[color]?.light ?? TINTS.yellow.light;
}

// A mark's fill, matching the appearance the page is drawn in.
export function markFill(color: HighlightColor): string {
  const dark =
    typeof window !== "undefined" && window.matchMedia("(prefers-color-scheme: dark)").matches;
  return dark ? TINTS[color]?.dark : TINTS[color]?.light;
}

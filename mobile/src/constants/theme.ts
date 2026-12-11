import { Platform } from "react-native";

// The shelf's palette, the same warm paper and ink the web app uses.
export const Colors = {
  light: {
    background: "#fcfbf8",
    surface: "#ffffff",
    text: "#1b1a17",
    muted: "#6f6a60",
    line: "#e4dfd4",
    progress: "#3c382f",
    accent: "#211f1b",
    onAccent: "#fbfaf6",
  },
  dark: {
    background: "#121211",
    surface: "#1c1b19",
    text: "#ece7dd",
    muted: "#9c958a",
    line: "#2c2a26",
    progress: "#d8d1c2",
    accent: "#ece7dd",
    onAccent: "#161513",
  },
} as const;

export type ThemeColor = keyof typeof Colors.light;

export const Spacing = {
  xs: 4,
  sm: 8,
  md: 12,
  lg: 16,
  xl: 24,
  xxl: 32,
} as const;

export const Radius = { sm: 6, md: 10, lg: 14 } as const;

// General Sans, bundled for the chrome; book text stays the platform's serif.
export const Fonts = {
  regular: "GeneralSans-Regular",
  medium: "GeneralSans-Medium",
  semibold: "GeneralSans-Semibold",
  serif: Platform.select({ ios: "Georgia", android: "serif", default: "Georgia" }),
} as const;

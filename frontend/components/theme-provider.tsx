"use client";

import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useState,
  type ReactNode,
} from "react";

export type ThemeChoice = "light" | "dark" | "system";

type ThemeContextValue = {
  theme: ThemeChoice;
  setTheme: (theme: ThemeChoice) => void;
  resolvedTheme: "light" | "dark";
  systemTheme: "light" | "dark";
  themes: ThemeChoice[];
};

const STORAGE_KEY = "theme";

const ThemeContext = createContext<ThemeContextValue>({
  theme: "system",
  setTheme: () => {},
  resolvedTheme: "light",
  systemTheme: "light",
  themes: ["light", "dark", "system"],
});

function systemIsDark() {
  return window.matchMedia("(prefers-color-scheme: dark)").matches;
}

function apply(resolved: "light" | "dark") {
  document.documentElement.classList.toggle("dark", resolved === "dark");
  document.documentElement.style.colorScheme = resolved;
}

// Appearance is a class on <html>; a blocking script in the root layout sets
// it before paint so a dark choice never flashes white. This provider owns
// every later change — no raw <script> in the React tree.
export function ThemeProvider({ children }: { children: ReactNode }) {
  const [theme, setThemeState] = useState<ThemeChoice>("system");
  const [systemTheme, setSystemTheme] = useState<"light" | "dark">("light");
  const [mounted, setMounted] = useState(false);

  // The stored choice and the OS preference only exist on the client, so they
  // are adopted once on mount (the blocking script in the layout already
  // painted the right class; this adopts it into React state).
  useEffect(() => {
    /* eslint-disable react-hooks/set-state-in-effect -- hydrating client-only storage */
    let initial: ThemeChoice = "system";
    try {
      const stored = localStorage.getItem(STORAGE_KEY);
      if (stored === "light" || stored === "dark" || stored === "system") initial = stored;
    } catch {
      /* private mode keeps the default */
    }
    setThemeState(initial);
    const dark = systemIsDark();
    setSystemTheme(dark ? "dark" : "light");
    apply(initial === "system" ? (dark ? "dark" : "light") : initial);
    setMounted(true);

    const media = window.matchMedia("(prefers-color-scheme: dark)");
    const onMedia = (event: MediaQueryListEvent) =>
      setSystemTheme(event.matches ? "dark" : "light");
    media.addEventListener("change", onMedia);
    const onStorage = (event: StorageEvent) => {
      if (event.key !== STORAGE_KEY) return;
      const value = event.newValue;
      if (value === "light" || value === "dark" || value === "system") setThemeState(value);
    };
    window.addEventListener("storage", onStorage);
    /* eslint-enable react-hooks/set-state-in-effect */
    return () => {
      media.removeEventListener("change", onMedia);
      window.removeEventListener("storage", onStorage);
    };
  }, []);

  const setTheme = useCallback((next: ThemeChoice) => {
    setThemeState(next);
    try {
      localStorage.setItem(STORAGE_KEY, next);
    } catch {
      /* private mode: apply without persisting */
    }
    const resolved: "light" | "dark" =
      next === "system" ? (systemIsDark() ? "dark" : "light") : next;
    apply(resolved);
  }, []);

  // Follow the OS while the choice is "system".
  useEffect(() => {
    if (!mounted || theme !== "system") return;
    apply(systemTheme);
  }, [mounted, theme, systemTheme]);

  const value = useMemo<ThemeContextValue>(() => {
    const resolved = theme === "system" ? systemTheme : theme;
    return { theme, setTheme, resolvedTheme: resolved, systemTheme, themes: ["light", "dark", "system"] };
  }, [theme, setTheme, systemTheme]);

  return <ThemeContext.Provider value={value}>{children}</ThemeContext.Provider>;
}

export function useTheme() {
  return useContext(ThemeContext);
}

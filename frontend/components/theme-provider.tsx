"use client";

import type { ReactNode } from "react";
import { ThemeProvider as NextThemes } from "next-themes";

// Appearance is a class on <html>; next-themes writes it before paint so a dark
// choice never flashes white.
export function ThemeProvider({ children }: { children: ReactNode }) {
  return (
    <NextThemes attribute="class" defaultTheme="system" enableSystem disableTransitionOnChange>
      {children}
    </NextThemes>
  );
}

"use client";

import { useEffect, useState } from "react";
import { useTheme } from "@/components/theme-provider";
import { Monitor, Moon, Sun } from "lucide-react";

import { Button } from "@/components/ui/button";
import { animateThemeSwitch } from "@/lib/theme-transition";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";

const OPTIONS = [
  { value: "light", label: "Light", icon: Sun },
  { value: "dark", label: "Dark", icon: Moon },
  { value: "system", label: "System", icon: Monitor },
] as const;

export function ThemeToggle({ className }: { className?: string }) {
  const { theme, setTheme } = useTheme();
  const [mounted, setMounted] = useState(false);

  // The theme is only known on the client, so the icon settles after mount.
  useEffect(() => setMounted(true), []);
  const current = OPTIONS.find((option) => option.value === theme) ?? OPTIONS[2];
  const Icon = mounted ? current.icon : Monitor;

  return (
    <DropdownMenu>
      <DropdownMenuTrigger
        render={
          <Button variant="ghost" size="icon" className={className} aria-label={`Appearance: ${mounted ? current.label : OPTIONS[2].label}`}>
            <Icon />
          </Button>
        }
      />
      <DropdownMenuContent align="end">
        {OPTIONS.map((option) => (
          <DropdownMenuItem
            key={option.value}
            onClick={(event) => {
              const rect = event.currentTarget.getBoundingClientRect();
              animateThemeSwitch(rect.left + rect.width / 2, rect.top + rect.height / 2, () =>
                setTheme(option.value),
              );
            }}
          >
            <option.icon />
            {option.label}
          </DropdownMenuItem>
        ))}
      </DropdownMenuContent>
    </DropdownMenu>
  );
}

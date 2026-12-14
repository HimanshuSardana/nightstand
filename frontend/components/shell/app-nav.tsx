"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { BookOpen, LibraryBig, Plus, type LucideIcon } from "lucide-react";

import { motion, useReducedMotion } from "motion/react";

import { navRowClass } from "@/components/shell/nav-row";

const ITEMS: { href: string; label: string; icon: LucideIcon; match: (path: string) => boolean }[] = [
  { href: "/", label: "Shelf", icon: LibraryBig, match: (p) => p === "/" },
  { href: "/manga", label: "Manga", icon: BookOpen, match: (p) => p.startsWith("/manga") },
  { href: "/add", label: "Add a book", icon: Plus, match: (p) => p.startsWith("/add") },
];

/* The quiet left rail for pages that have no shelf views of their own: the
   three rooms of the app, with the theme toggle at the foot. */
export function AppNav() {
  const pathname = usePathname();
  const reduceMotion = useReducedMotion();
  return (
    <aside className="hidden w-60 shrink-0 flex-col gap-5 overflow-y-auto px-4 pt-1 pb-4 lg:flex">
      <motion.nav layout aria-label="App" className="flex flex-col gap-0.5">
        {ITEMS.map((item) => {
          const active = item.match(pathname);
          const Icon = item.icon;
          return (
            <motion.div key={item.href} layout transition={reduceMotion ? { duration: 0 } : { type: "spring", duration: 0.28, bounce: 0 }}>
            <Link
              href={item.href}
              aria-current={active ? "page" : undefined}
              className={navRowClass(active)}
            >
              {active ? (
                <motion.span
                  layoutId="sidebar-active-pill"
                  aria-hidden
                  className="absolute inset-0 rounded-lg bg-black/10 dark:bg-white/10"
                  transition={reduceMotion ? { duration: 0 } : { type: "spring", duration: 0.32, bounce: 0 }}
                />
              ) : null}
              <Icon className="relative z-10 size-4 shrink-0" />
              <span className="relative z-10 truncate">{item.label}</span>
            </Link>
            </motion.div>
          );
        })}
      </motion.nav>

    </aside>
  );
}

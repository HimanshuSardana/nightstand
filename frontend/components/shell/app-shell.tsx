"use client";

import { useEffect, useState, type DragEventHandler, type ReactNode } from "react";
import Link from "next/link";
import { PanelLeftClose, PanelLeftOpen, Plus, Search } from "lucide-react";
import { motion, useReducedMotion } from "motion/react";

import { Logo } from "@/components/logo";
import { Button } from "@/components/ui/button";
import { cn } from "@/lib/utils";

export const CHROME = "var(--chrome)";

const PANEL =
  "relative flex min-h-0 flex-col overflow-y-auto rounded-[24px] bg-card text-card-foreground ring-1 ring-black/10 dark:ring-white/10";

type SearchProps = {
  value: string;
  onChange: (value: string) => void;
  /** Callback ref for the search input (not named *Ref so it stays a plain prop). */
  attachInput?: (element: HTMLInputElement | null) => void;
  onPalette?: () => void;
};

/* The app frame every page sits in: black chrome, a top bar with the wordmark,
   the search pill and the one white action, and paper panels — sidebar rail,
   main panel, optional right rail — floating on the chrome. */
export function AppShell({
  children,
  sidebar,
  rail,
  search,
  actions,
  mainLabel,
  onDragOver,
  onDragLeave,
  onDrop,
}: {
  children: ReactNode;
  sidebar?: ReactNode;
  rail?: ReactNode;
  search?: SearchProps;
  actions?: ReactNode;
  mainLabel?: string;
  onDragOver?: DragEventHandler<HTMLDivElement>;
  onDragLeave?: DragEventHandler<HTMLDivElement>;
  onDrop?: DragEventHandler<HTMLDivElement>;
}) {
  const [sidebarOpen, setSidebarOpen] = useState(true);
  // Destructured once: the search props are read as plain values in the bar,
  // never through a member expression React might treat as a ref.
  const { value: searchValue, onChange: onSearchChange, attachInput, onPalette: onSearchPalette } =
    search ?? { value: "", onChange: () => {}, attachInput: undefined, onPalette: undefined };
  const reduceMotion = useReducedMotion();

  useEffect(() => {
    function onKey(event: KeyboardEvent) {
      if (event.key.toLowerCase() === "b" && (event.ctrlKey || event.metaKey)) {
        event.preventDefault();
        setSidebarOpen((open) => !open);
      }
    }
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, []);
  return (
    <div
      className="flex min-h-dvh flex-col gap-3 p-2 text-foreground sm:p-3 lg:h-dvh lg:overflow-hidden"
      style={{ backgroundColor: CHROME }}
      onDragOver={onDragOver}
      onDragLeave={onDragLeave}
      onDrop={onDrop}
    >
      <header className="flex min-h-10 flex-wrap items-center gap-3 pr-2 pl-4 pt-1 sm:flex-nowrap sm:pr-3">
        <button
          type="button"
          onClick={() => setSidebarOpen((open) => !open)}
          aria-expanded={sidebarOpen}
          aria-keyshortcuts="Control+B"
          aria-label={sidebarOpen ? "Collapse sidebar" : "Expand sidebar"}
          className="group flex shrink-0 items-center gap-2.5 focus-visible:ring-2 focus-visible:ring-black/35 focus-visible:outline-none dark:focus-visible:ring-white/40"
        >
          <span className="relative grid size-7 place-items-center transition-transform duration-150 ease-out group-active:scale-[0.97] motion-reduce:transition-none">
            <span className="transition-[opacity,transform,filter] duration-150 group-hover:scale-95 group-hover:opacity-0 group-hover:blur-[2px] motion-reduce:transition-none">
              <Logo className="size-7" />
            </span>
            {sidebarOpen ? (
              <PanelLeftClose className="absolute size-5 scale-95 opacity-0 blur-[2px] transition-[opacity,transform,filter] duration-150 group-hover:scale-100 group-hover:opacity-100 group-hover:blur-0 motion-reduce:transition-none" />
            ) : (
              <PanelLeftOpen className="absolute size-5 scale-95 opacity-0 blur-[2px] transition-[opacity,transform,filter] duration-150 group-hover:scale-100 group-hover:opacity-100 group-hover:blur-0 motion-reduce:transition-none" />
            )}
          </span>
          <span className="text-[15px] font-semibold tracking-tight">nightstand</span>
        </button>

        {search ? (
          <div className="relative order-3 w-full sm:order-none sm:mx-auto sm:w-full sm:max-w-[440px]">
            <Search className="pointer-events-none absolute top-1/2 left-3.5 size-4 -translate-y-1/2 text-zinc-500" />
            <input
              ref={attachInput}
              value={searchValue}
              onChange={(event) => onSearchChange(event.target.value)}
              placeholder="Search books, authors…"
              aria-label="Search the shelf"
              className="h-10 w-full rounded-full bg-black/[0.06] pr-14 pl-9 text-sm placeholder:text-zinc-500 focus-visible:ring-2 focus-visible:ring-black/35 focus-visible:outline-none dark:bg-white/[0.07] dark:focus-visible:ring-black/35 dark:focus-visible:ring-white/40"
            />
            {onSearchPalette ? (
              <button
                type="button"
                onClick={onSearchPalette}
                aria-keyshortcuts="Meta+K"
                aria-label="Open the command palette"
                className="absolute top-1/2 right-2 -translate-y-1/2 rounded-md bg-black/[0.06] px-1.5 py-0.5 text-[11px] font-medium text-zinc-500 transition-colors hover:text-zinc-800 focus-visible:ring-2 focus-visible:ring-black/35 focus-visible:outline-none motion-reduce:transition-none dark:bg-white/[0.08] dark:text-zinc-400 dark:hover:text-zinc-100 dark:focus-visible:ring-black/35 dark:focus-visible:ring-white/40"
              >
                ⌘K
              </button>
            ) : null}
          </div>
        ) : (
          <div
            aria-hidden
            className="relative order-3 w-full sm:order-none sm:mx-auto sm:w-full sm:max-w-[440px] invisible"
          >
            <div className="h-10" />
          </div>
        )}

        <div className="ml-auto flex items-center gap-1.5 sm:ml-0">
          {actions ?? (
            <>
              <Button
                nativeButton={false}
                variant="outline"
                size="sm"
                className="hidden border-black/15 bg-transparent hover:bg-black/5 sm:inline-flex dark:border-white/15 dark:text-zinc-100 dark:hover:bg-white/10 dark:hover:text-white"
                render={<Link href="/manga" />}
              >
                Manga
              </Button>
              <Button
                nativeButton={false}
                size="sm"
                className="rounded-full bg-foreground text-background hover:bg-foreground/85"
                render={<Link href="/add" />}
              >
                <Plus />
                Add a book
              </Button>
            </>
          )}
        </div>
      </header>

      <div className="flex min-h-0 flex-1 flex-col gap-3 lg:flex-row">
        {sidebar ? (
          <motion.div
            className="hidden shrink-0 overflow-hidden lg:block"
            animate={{ width: sidebarOpen ? 240 : 0 }}
            transition={
              reduceMotion
                ? { duration: 0 }
                : { type: "spring", duration: sidebarOpen ? 0.3 : 0.24, bounce: 0 }
            }
            aria-hidden={!sidebarOpen}
            inert={!sidebarOpen}
          >
            <motion.div
              className="h-full w-60"
              animate={{
                opacity: sidebarOpen ? 1 : 0,
                x: sidebarOpen ? 0 : -12,
              }}
              transition={
                reduceMotion
                  ? { duration: 0 }
                  : { type: "spring", duration: sidebarOpen ? 0.3 : 0.24, bounce: 0 }
              }
            >
              {sidebar}
            </motion.div>
          </motion.div>
        ) : null}

        <main
          id="main"
          aria-label={mainLabel}
          className={cn(PANEL, "flex-1 px-4 py-5 sm:px-7 sm:py-6")}
        >
          {children}
        </main>

        {rail ? (
          <aside aria-label="Up next" className={cn(PANEL, "shrink-0 xl:w-[320px]")}>
            {rail}
          </aside>
        ) : null}
      </div>
    </div>
  );
}

/* The reader variant of the frame: chrome padding around one paper panel, no
   top bar — the reader brings its own header inside the panel. Bare (focus
   mode) it drops the frame entirely. */
export function PanelFrame({
  children,
  bare = false,
}: {
  children: ReactNode;
  bare?: boolean;
}) {
  if (bare) return <>{children}</>;
  return (
    <div
      className="flex h-dvh flex-col p-2 text-foreground sm:p-3"
      style={{ backgroundColor: CHROME }}
    >
      <div className="flex min-h-0 flex-1 flex-col overflow-hidden rounded-[24px] bg-card text-card-foreground ring-1 ring-black/10 dark:ring-white/10">
        {children}
      </div>
    </div>
  );
}

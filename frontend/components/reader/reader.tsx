"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import Link from "next/link";
import { ArrowLeft, Bookmark, ChevronLeft, ChevronRight, ListTree, Maximize2, Minimize2 } from "lucide-react";
import { toast } from "sonner";

import { EpubView } from "@/components/reader/epub-view";
import { HighlightSheet } from "@/components/reader/highlight-sheet";
import { HighlightsPanel } from "@/components/reader/highlights-panel";
import { PdfView } from "@/components/reader/pdf-view";
import type { ReaderControls } from "@/components/reader/types";
import { ThemeToggle } from "@/components/theme-toggle";
import { Button } from "@/components/ui/button";
import {
  createHighlight,
  listHighlights,
  saveProgress,
  type Book,
  type Highlight,
} from "@/lib/api";
import { cn } from "@/lib/utils";

export function Reader({ book }: { book: Book }) {
  const [highlights, setHighlights] = useState<Highlight[]>([]);
  const [percent, setPercent] = useState(book.progress?.percent ?? 0);
  const [version, setVersion] = useState(0);
  const [editing, setEditing] = useState<Highlight | null>(null);
  const [panelOpen, setPanelOpen] = useState(false);
  const [focused, setFocused] = useState(false);
  const controls = useRef<ReaderControls>({});
  const saveTimer = useRef<ReturnType<typeof setTimeout> | null>(null);
  const pending = useRef<{ location: Record<string, unknown>; percent: number } | null>(null);

  useEffect(() => {
    listHighlights(book.id)
      .then(setHighlights)
      .catch((error: unknown) => console.warn("could not load highlights", error));
  }, [book.id]);

  const flush = useCallback(async () => {
    const body = pending.current;
    pending.current = null;
    if (!body) return;
    try {
      await saveProgress(book.id, body.location, body.percent);
    } catch (error) {
      console.warn("could not save progress", error);
    }
  }, [book.id]);

  useEffect(() => {
    function onHide() {
      if (document.hidden) void flush();
    }
    document.addEventListener("visibilitychange", onHide);
    window.addEventListener("pagehide", () => void flush());
    return () => document.removeEventListener("visibilitychange", onHide);
  }, [flush]);

  // Reading keys: turn pages with the arrows, Escape or F leaves focus.
  useEffect(() => {
    function onKey(event: KeyboardEvent) {
      const target = event.target as HTMLElement | null;
      if (target?.closest("input, textarea, [contenteditable=true]")) return;
      if (event.key === "ArrowLeft" || event.key === "PageUp") {
        event.preventDefault();
        controls.current.previous?.();
      } else if (event.key === "ArrowRight" || event.key === "PageDown" || event.key === " ") {
        event.preventDefault();
        controls.current.next?.();
      } else if (event.key === "Escape" && focused) {
        setFocused(false);
      } else if (event.key.toLowerCase() === "f" && !event.metaKey && !event.ctrlKey) {
        setFocused((value) => !value);
      }
    }
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [focused]);

  function onProgress(location: Record<string, unknown>, next: number) {
    setPercent(next);
    pending.current = { location, percent: next };
    if (saveTimer.current) clearTimeout(saveTimer.current);
    saveTimer.current = setTimeout(() => void flush(), 800);
  }

  async function onSelected(anchor: Record<string, unknown>, text: string) {
    try {
      const created = await createHighlight(book.id, anchor, text);
      setHighlights((current) => [...current, created]);
      setVersion((value) => value + 1);
    } catch (error) {
      toast.error(error instanceof Error ? error.message : "the highlight was not saved");
    }
  }

  function apply(updated: Highlight) {
    setHighlights((current) => current.map((item) => (item.id === updated.id ? updated : item)));
    setVersion((value) => value + 1);
  }

  function remove(deleted: Highlight) {
    setHighlights((current) => current.filter((item) => item.id !== deleted.id));
    setVersion((value) => value + 1);
  }

  const View = book.format === "epub" ? EpubView : PdfView;

  return (
    <div className="flex h-dvh flex-col bg-background">
      <header
        className={cn(
          "flex items-center gap-2 border-b border-border/70 px-3 py-2 transition-[opacity,height] duration-200 sm:px-4",
          focused && "sr-only",
        )}
      >
        <Button
          variant="ghost"
          size="icon"
          aria-label="Back to the shelf"
          render={<Link href="/" aria-label="Back to the shelf" />}
        >
          <ArrowLeft />
        </Button>

        <div className="min-w-0 flex-1">
          <p className="truncate text-sm font-medium leading-tight tracking-tight">{book.title}</p>
          <p className="truncate text-xs text-muted-foreground">
            {book.author || "Unknown author"}
          </p>
        </div>

        <div className="hidden items-center gap-2 sm:flex">
          <div className="h-[3px] w-32 overflow-hidden rounded-full bg-border">
            <div
              className="h-full rounded-full bg-foreground/60 transition-[width] duration-500 motion-reduce:transition-none"
              style={{ width: `${Math.round(percent * 100)}%` }}
            />
          </div>
          <span className="w-9 text-right text-xs tabular-nums text-muted-foreground">
            {Math.round(percent * 100)}%
          </span>
        </div>

        <div className="flex items-center gap-0.5">
          <Button
            variant="ghost"
            size="icon"
            aria-label="Previous page"
            onClick={() => controls.current.previous?.()}
          >
            <ChevronLeft />
          </Button>
          <Button
            variant="ghost"
            size="icon"
            aria-label="Next page"
            onClick={() => controls.current.next?.()}
          >
            <ChevronRight />
          </Button>
          {book.format === "epub" ? (
            <Button
              variant="ghost"
              size="icon"
              aria-label="Contents"
              onClick={() => controls.current.contents?.()}
            >
              <ListTree />
            </Button>
          ) : null}
          <Button
            variant="ghost"
            size="icon"
            aria-label="Highlights"
            onClick={() => setPanelOpen(true)}
          >
            <Bookmark />
          </Button>
          <ThemeToggle />
          <Button
            variant="ghost"
            size="icon"
            aria-label={focused ? "Leave focus mode" : "Focus mode"}
            onClick={() => setFocused((value) => !value)}
          >
            {focused ? <Minimize2 /> : <Maximize2 />}
          </Button>
        </div>
      </header>

      <main
        className={cn(
          "mx-auto flex min-h-0 w-full flex-1 flex-col transition-[padding] duration-200",
          focused ? "max-w-3xl p-0" : "max-w-5xl p-2 sm:p-4",
        )}
      >
        <View
          book={book}
          highlights={highlights}
          version={version}
          onProgress={onProgress}
          onSelected={(anchor, text) => void onSelected(anchor, text)}
          onPick={(highlight) => setEditing(highlight)}
          controls={controls}
        />
      </main>

      {focused ? (
        <p className="pointer-events-none fixed bottom-3 left-1/2 -translate-x-1/2 rounded-full bg-foreground/80 px-3 py-1 text-[0.7rem] text-background opacity-70">
          Esc leaves focus
        </p>
      ) : null}

      <HighlightSheet
        highlight={editing}
        onOpenChange={(open) => !open && setEditing(null)}
        onChanged={apply}
        onDeleted={remove}
      />
      <HighlightsPanel
        open={panelOpen}
        onOpenChange={setPanelOpen}
        highlights={highlights}
        onJump={(highlight) => controls.current.jump?.(highlight)}
        onDeleted={remove}
      />
    </div>
  );
}

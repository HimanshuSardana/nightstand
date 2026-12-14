"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import Link from "next/link";
import {
  BookOpen,
  Bookmark,
  ChevronLeft,
  ChevronRight,
  FileText,
  Maximize2,
  Minimize2,
  PanelLeft,
  PanelLeftOpen,
} from "lucide-react";

import { Collapsible, CollapsibleContent, CollapsibleTrigger } from "@/components/ui/collapsible";
import { toast } from "sonner";

import { EpubView } from "@/components/reader/epub-view";
import { HighlightSheet } from "@/components/reader/highlight-sheet";
import { HighlightsPanel } from "@/components/reader/highlights-panel";
import { PdfView } from "@/components/reader/pdf-view";
import { ReaderPalette } from "@/components/reader/reader-palette";
import type { ReaderControls, TocEntry } from "@/components/reader/types";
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
import { PanelFrame } from "@/components/shell/app-shell";

export function Reader({ book }: { book: Book }) {
  const [highlights, setHighlights] = useState<Highlight[]>([]);
  const [percent, setPercent] = useState(book.progress?.percent ?? 0);
  const [version, setVersion] = useState(0);
  const [editing, setEditing] = useState<Highlight | null>(null);
  const [panelOpen, setPanelOpen] = useState(false);
  const [focused, setFocused] = useState(false);
  const [toc, setToc] = useState<TocEntry[]>([]);
  const [railOpen, setRailOpen] = useState(true);
  // Every group starts closed: the outline of a technical book is deeper than
  // the rail is tall, so opening one is the reader's choice.
  const [openGroups, setOpenGroups] = useState<string[]>([]);
  const [paletteOpen, setPaletteOpen] = useState(false);
  const [location, setLocation] = useState<Record<string, unknown>>(book.progress.location ?? {});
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

  // Reading keys: turn pages with the arrows, Escape or F leaves focus. The
  // same handler serves the page and the keys an EPUB's iframe forwards.
  const handleKey = useCallback(
    (key: string) => {
      if (key === "ArrowLeft" || key === "PageUp") {
        controls.current.previous?.();
      } else if (key === "ArrowRight" || key === "PageDown" || key === " ") {
        controls.current.next?.();
      } else if (key === "Escape") {
        setFocused(false);
      } else if (key === "+" || key === "=") {
        controls.current.zoomIn?.();
      } else if (key === "-" || key === "_") {
        controls.current.zoomOut?.();
      } else if (key === "0") {
        controls.current.zoomFit?.();
      } else if (key.toLowerCase() === "f") {
        setFocused((value) => !value);
      }
    },
    [],
  );

  useEffect(() => {
    function onKey(event: KeyboardEvent) {
      const target = event.target as HTMLElement | null;
      // ⌘K is the palette; a field of the book's own must keep its keys.
      if (event.key.toLowerCase() === "k" && (event.metaKey || event.ctrlKey)) {
        event.preventDefault();
        setPaletteOpen((open) => !open);
        return;
      }
      if (target?.closest("input, textarea, [contenteditable=true]")) return;
      if (["ArrowLeft", "ArrowRight", "PageUp", "PageDown", " "].includes(event.key)) {
        event.preventDefault();
      }
      if (event.metaKey || event.ctrlKey) return;
      handleKey(event.key);
    }
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [handleKey]);

  function onProgress(location: Record<string, unknown>, next: number) {
    setPercent(next);
    setLocation(location);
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

  const page = Number(location.page) || 0;
  const activeKey = (() => {
    if (book.format !== "pdf" || !page) return toc.find((entry) => entry.href && entry.href === location.cfi)?.key;
    let best: TocEntry | undefined;
    for (const entry of toc) {
      if (entry.page && entry.page <= page) best = entry;
    }
    return best?.key;
  })();

  const tree = buildTocTree(toc);
  const toggleGroup = (key: string) =>
    setOpenGroups((current) =>
      current.includes(key) ? current.filter((item) => item !== key) : [...current, key],
    );

  const View = book.format === "epub" ? EpubView : PdfView;
  const viewer = (props: Parameters<typeof EpubView>[0]) => <View {...props} />;

  return (
    <PanelFrame bare={focused}>
      <div className="flex h-full min-h-0">
        {focused || !railOpen ? null : (
          <aside className="flex w-64 shrink-0 flex-col border-r border-border/70">
            <Link
              href="/"
              className="flex items-center gap-2 px-3 py-2.5 focus-visible:ring-2 focus-visible:ring-ring/60 focus-visible:outline-none"
            >
              <span className="grid size-7 shrink-0 place-items-center rounded-md bg-secondary">
                <BookOpen className="size-4" />
              </span>
              <span className="min-w-0 truncate text-sm font-medium" title={book.title}>
                {book.title}
              </span>
            </Link>

            <div className="min-h-0 flex-1 overflow-y-auto px-2 pb-3">
              <p className="px-2 pt-2 pb-1.5 text-xs font-medium text-muted-foreground">
                Contents
              </p>
              {toc.length === 0 ? (
                <p className="flex items-center gap-2 px-2 py-1.5 text-sm text-muted-foreground">
                  <FileText className="size-4 shrink-0" />
                  Reading…
                </p>
              ) : (
                <nav aria-label="Contents" className="flex flex-col gap-0.5">
                  <TocRows
                    nodes={tree}
                    activeKey={activeKey}
                    openGroups={openGroups}
                    onToggle={toggleGroup}
                    onJump={(entry) => controls.current.jumpTo?.(entry)}
                  />
                </nav>
              )}
            </div>

            <div className="flex flex-col gap-0.5 border-t border-border/70 p-2">
              <button
                type="button"
                onClick={() => setPanelOpen(true)}
                className="flex w-full items-center gap-2.5 rounded-lg px-2.5 py-[7px] text-left text-sm text-foreground transition-colors hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring/60 focus-visible:outline-none motion-reduce:transition-none"
              >
                <Bookmark className="size-4 shrink-0" />
                <span className="truncate">Highlights</span>
              </button>
              <Link
                href="/"
                className="flex w-full items-center gap-2.5 rounded-lg px-2.5 py-[7px] text-left text-sm text-foreground transition-colors hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring/60 focus-visible:outline-none motion-reduce:transition-none"
              >
                <PanelLeft className="size-4 shrink-0 rotate-180" />
                <span className="truncate">The shelf</span>
              </Link>
            </div>
          </aside>
        )}

        <div className="flex h-full min-h-0 min-w-0 flex-1 flex-col">
      <header
        className={cn(
          "flex items-center gap-2 border-b border-border/70 px-3 py-2 transition-opacity duration-150 sm:px-4",
          focused && "sr-only",
        )}
      >
        <div className="min-w-0 flex-1">
          <p className="truncate text-sm font-medium leading-tight tracking-tight">{book.title}</p>
          <p className="truncate text-xs text-muted-foreground">
            {book.author || "Unknown author"}
          </p>
        </div>

        <div className="hidden items-center gap-2 sm:flex">
          <div className="h-[3px] w-32 overflow-hidden rounded-full bg-border">
            <div
              className="h-full w-full origin-left rounded-full bg-foreground/60 transition-transform duration-200 ease-out motion-reduce:transition-none"
              style={{ transform: `scaleX(${percent})` }}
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
            className="mr-1"
            aria-label={railOpen ? "Hide contents" : "Show contents"}
            aria-expanded={railOpen}
            onClick={() => setRailOpen((open) => !open)}
          >
            <PanelLeftOpen className={cn(!railOpen && "rotate-180")} />
          </Button>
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
          "mx-auto flex min-h-0 w-full flex-1 flex-col",
          focused ? "max-w-3xl p-0" : "max-w-5xl p-2 sm:p-4",
        )}
      >
        {viewer({
          book,
          highlights,
          version,
          onProgress,
          onSelected: (anchor, text) => void onSelected(anchor, text),
          onPick: (highlight) => setEditing(highlight),
          onContents: setToc,
          onKey: handleKey,
          controls,
        })}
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
      <ReaderPalette
        open={paletteOpen}
        onOpenChange={setPaletteOpen}
        toc={toc}
        highlights={highlights}
        onJumpChapter={(entry) => controls.current.jumpTo?.(entry)}
        onJumpHighlight={(highlight) => controls.current.jump?.(highlight)}
        onShowHighlights={() => setPanelOpen(true)}
        onToggleFocus={() => setFocused((value) => !value)}
        onToggleContents={() => setRailOpen((open) => !open)}
      />

      <HighlightsPanel
        open={panelOpen}
        onOpenChange={setPanelOpen}
        highlights={highlights}
        onJump={(highlight) => controls.current.jump?.(highlight)}
        onDeleted={remove}
      />
        </div>
      </div>
    </PanelFrame>
  );
}
type TocNode = TocEntry & { children: TocNode[] };

// buildTocTree turns the flat depth-tagged entries into groups: a PDF's parts
// with their chapters, an EPUB's sections with their pages.
function buildTocTree(entries: TocEntry[]): TocNode[] {
  const roots: TocNode[] = [];
  const stack: TocNode[] = [];
  for (const entry of entries) {
    const node: TocNode = { ...entry, children: [] };
    while (stack.length > 0 && stack[stack.length - 1].depth >= node.depth) stack.pop();
    if (stack.length > 0) stack[stack.length - 1].children.push(node);
    else roots.push(node);
    stack.push(node);
  }
  return roots;
}

function TocRows({
  nodes,
  activeKey,
  openGroups,
  onToggle,
  onJump,
  depth = 0,
}: {
  nodes: TocNode[];
  activeKey?: string;
  openGroups: string[];
  onToggle: (key: string) => void;
  onJump: (entry: TocEntry) => void;
  depth?: number;
}) {
  return (
    <>
      {nodes.map((node) => {
        const hasChildren = node.children.length > 0;
        const open = openGroups.includes(node.key);
        const active = node.key === activeKey;

        const rowClass = cn(
          "flex w-full items-center gap-2 rounded-lg py-[7px] pr-2 text-left text-sm transition-colors focus-visible:ring-2 focus-visible:ring-ring/60 focus-visible:outline-none motion-reduce:transition-none",
          active
            ? "bg-muted font-medium text-foreground"
            : "text-muted-foreground hover:bg-muted/60 hover:text-foreground",
        );
        const indent = { paddingLeft: `${10 + depth * 14}px` };

        const label = (
          <>
            {hasChildren ? (
              <ChevronRight
                className={cn(
                  "size-3.5 shrink-0 transition-transform duration-200 ease-[cubic-bezier(0.23,1,0.32,1)] motion-reduce:transition-none",
                  open && "rotate-90",
                )}
              />
            ) : (
              <FileText className="size-3.5 shrink-0" />
            )}
            <span className="truncate">{node.title}</span>
          </>
        );

        if (!hasChildren) {
          return (
            <button
              key={node.key}
              type="button"
              onClick={() => onJump(node)}
              aria-current={active ? "location" : undefined}
              title={node.title}
              className={rowClass}
              style={indent}
            >
              {label}
            </button>
          );
        }

        return (
          <Collapsible key={node.key} open={open} onOpenChange={() => onToggle(node.key)}>
            <CollapsibleTrigger className={rowClass} style={indent} title={node.title}>
              {label}
            </CollapsibleTrigger>
            <CollapsibleContent className="flex flex-col gap-0.5">
              <TocRows
                nodes={node.children}
                activeKey={activeKey}
                openGroups={openGroups}
                onToggle={onToggle}
                onJump={onJump}
                depth={depth + 1}
              />
            </CollapsibleContent>
          </Collapsible>
        );
      })}
    </>
  );
}

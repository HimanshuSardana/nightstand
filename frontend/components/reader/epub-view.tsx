"use client";

import { useEffect, useRef, useState } from "react";

import { ScrollArea } from "@/components/ui/scroll-area";
import { Sheet, SheetContent, SheetHeader, SheetTitle } from "@/components/ui/sheet";
import { loadScript } from "@/lib/load-script";
import { markFill } from "@/lib/highlight-tint";
import type { Highlight } from "@/lib/api";
import type { ViewerProps } from "./types";

type TocEntry = { label: string; href: string; subitems?: TocEntry[] };

type EpubContents = { range: (cfi: string) => Range | null };

type EpubView = {
  contents: EpubContents | null;
  highlight: (
    cfi: string,
    data: Record<string, unknown>,
    cb: (() => void) | null,
    className: string,
    styles: Record<string, string>,
  ) => void;
  unhighlight: (cfi: string) => void;
};

type Rendition = {
  display: (target?: string) => Promise<void>;
  prev: () => Promise<void>;
  next: () => Promise<void>;
  on: (event: string, handler: (...args: never[]) => void) => void;
  hooks: { content: { register: (handler: () => void) => void } };
  views: () => { forEach: (visit: (view: EpubView) => void) => void };
  themes: {
    register: (name: string, rules: Record<string, unknown>) => void;
    select: (name: string) => void;
  };
  getContents: () => EpubContents | EpubContents[];
  getRange: (cfi: string) => Range | null;
  destroy: () => void;
};

type EpubBook = {
  ready: Promise<void>;
  renderTo: (element: HTMLElement, options: Record<string, unknown>) => Rendition;
  locations: {
    generate: (span: number) => Promise<unknown>;
    percentageFromCfi: (cfi: string) => number;
  };
  spine: { length: number };
  loaded: { navigation: Promise<{ toc: TocEntry[] }> };
  destroy: () => void;
};

export function EpubView({
  book,
  highlights,
  version,
  onProgress,
  onSelected,
  onPick,
  controls,
}: ViewerProps) {
  const container = useRef<HTMLDivElement>(null);
  const rendition = useRef<Rendition | null>(null);
  const repaint = useRef<(marks: Highlight[]) => void>(() => {});
  const latest = useRef({ highlights, onProgress, onSelected, onPick });
  latest.current = { highlights, onProgress, onSelected, onPick };
  const [toc, setToc] = useState<TocEntry[]>([]);
  const [tocOpen, setTocOpen] = useState(false);

  const startCfi = (book.progress.location as { cfi?: string } | undefined)?.cfi;

  useEffect(() => {
    let cancelled = false;
    let epub: EpubBook | null = null;
    const dark = window.matchMedia("(prefers-color-scheme: dark)");

    async function boot() {
      await loadScript("/vendor/epubjs/jszip.min.js");
      await loadScript("/vendor/epubjs/epub.min.js");
      if (cancelled || !container.current) return;

      const epubFactory = (window as unknown as { ePub?: (url: string) => EpubBook }).ePub;
      if (!epubFactory) throw new Error("the epub reader did not load");

      const opened = epubFactory(book.fileUrl);
      epub = opened;
      const view = opened.renderTo(container.current, {
        width: "100%",
        height: "100%",
        flow: "paginated",
        spread: "none",
        allowScriptedContent: false,
      });
      rendition.current = view;

      view.themes.register("nightstand", {
        body: {
          color: dark.matches ? "#e9e4d8" : "#211f1b",
          background: "transparent",
          "font-family": "Georgia, 'Iowan Old Style', 'Times New Roman', serif",
          "font-size": "1.075rem",
          "line-height": "1.7",
        },
        p: { margin: "0 0 1.05em" },
        a: { color: dark.matches ? "#d99a78" : "#9a3f2b" },
        "h1, h2, h3, h4, h5, h6": {
          color: dark.matches ? "#f4efe3" : "#17150f",
          "font-family": "'General Sans', ui-sans-serif, system-ui, sans-serif",
          "letter-spacing": "-0.01em",
        },
      });
      view.themes.select("nightstand");

      let locationsReady = false;
      opened.ready
        .then(() => opened.locations.generate(1600))
        .then(() => {
          locationsReady = true;
        })
        .catch(() => {});

      function percentFor(cfi: string, spineIndex: number) {
        if (locationsReady && cfi) {
          const percent = opened.locations.percentageFromCfi(cfi);
          if (Number.isFinite(percent)) return percent;
        }
        return Math.min(Math.max((spineIndex + 1) / (opened.spine.length || 1), 0), 1);
      }

      view.on("relocated", (location: unknown) => {
        const at = location as { start?: { cfi?: string; index?: number } };
        const cfi = at.start?.cfi ?? "";
        latest.current.onProgress({ cfi }, percentFor(cfi, at.start?.index ?? 0));
      });

      function views() {
        const list: EpubView[] = [];
        view.views()?.forEach?.((item) => list.push(item));
        return list;
      }

      repaint.current = (marks: Highlight[]) => {
        const targets = views();
        for (const mark of marks) {
          const cfi = (mark.anchor as { cfi?: string }).cfi;
          if (!cfi) continue;
          for (const target of targets) {
            try {
              target.unhighlight(cfi);
            } catch {
              /* not in this section */
            }
          }
          for (const target of targets) {
            try {
              if (!target.contents?.range(cfi)) continue;
              target.highlight(
                cfi,
                { id: mark.id },
                () => latest.current.onPick(mark),
                "nightstand-hl",
                {
                  fill: markFill(mark.color),
                  "fill-opacity": "0.35",
                  "mix-blend-mode": dark.matches ? "screen" : "multiply",
                },
              );
            } catch {
              /* a section that cannot place the mark is skipped */
            }
          }
        }
      };

      // A section rendered later gets the marks that live in it.
      view.hooks.content.register(() => repaint.current(latest.current.highlights));
      dark.addEventListener("change", () => repaint.current(latest.current.highlights));

      view.on("selected", (cfiRange: unknown) => {
        const cfi = String(cfiRange ?? "");
        if (!cfi) return;
        const text = (view.getRange(cfi)?.toString() ?? "").replace(/\s+/g, " ").trim();
        if (!text) return;
        latest.current.onSelected({ cfi }, text);
        window.getSelection()?.removeAllRanges();
      });

      controls.current.jump = (highlight) => {
        const cfi = (highlight.anchor as { cfi?: string }).cfi;
        if (cfi) void view.display(cfi);
      };
      controls.current.contents = () => setTocOpen(true);
      controls.current.previous = () => void view.prev();
      controls.current.next = () => void view.next();

      await view.display(startCfi || undefined);
      repaint.current(latest.current.highlights);

      opened.loaded.navigation
        .then((navigation) => setToc(navigation.toc ?? []))
        .catch(() => {});
    }

    boot().catch((error: unknown) => console.error(error));

    return () => {
      cancelled = true;
      rendition.current?.destroy();
      epub?.destroy();
      rendition.current = null;
      repaint.current = () => {};
    };
  }, [book.fileUrl, controls, startCfi]);

  // Any change to a mark redraws them all; the reader keeps a highlight's
  // identity, so this is cheap and idempotent.
  useEffect(() => {
    repaint.current(highlights);
  }, [version, highlights]);

  return (
    <>
      <div ref={container} className="epub-view" />
      <Sheet open={tocOpen} onOpenChange={setTocOpen}>
        <SheetContent className="w-full sm:max-w-xs">
          <SheetHeader>
            <SheetTitle>Contents</SheetTitle>
          </SheetHeader>
          <ScrollArea className="flex-1 px-4">
            <TocList
              entries={toc}
              onPick={(href) => {
                setTocOpen(false);
                void rendition.current?.display(href);
              }}
            />
          </ScrollArea>
        </SheetContent>
      </Sheet>
    </>
  );
}

function TocList({ entries, onPick }: { entries: TocEntry[]; onPick: (href: string) => void }) {
  if (!entries.length) {
    return <p className="py-4 text-sm text-muted-foreground">No contents.</p>;
  }
  return (
    <ol className="flex flex-col gap-1 py-2">
      {entries.map((entry, index) => (
        <li key={`${entry.href}-${index}`}>
          <button
            type="button"
            className="w-full truncate rounded px-2 py-1.5 text-left text-sm hover:bg-muted"
            onClick={() => onPick(entry.href)}
          >
            {entry.label || "Untitled"}
          </button>
          {entry.subitems?.length ? (
            <div className="ml-3">
              <TocList entries={entry.subitems} onPick={onPick} />
            </div>
          ) : null}
        </li>
      ))}
    </ol>
  );
}

"use client";

import { useEffect, useRef, useState } from "react";
import { useTheme } from "@/components/theme-provider";

import { loadScript } from "@/lib/load-script";
import { markFill } from "@/lib/highlight-tint";
import type { Highlight } from "@/lib/api";
import type { TocEntry, ViewerProps } from "./types";

type NavigationEntry = { label: string; href: string; subitems?: NavigationEntry[] };

function isDarkApp() {
  return document.documentElement.classList.contains("dark");
}

function themeRules(dark: boolean): Record<string, unknown> {
  const page = dark ? "#1d1a16" : "#fdfcf9";
  return {
    html: { background: page },
    body: {
      color: dark ? "#e9e4d8" : "#211f1b",
      background: page,
      "font-family": "Georgia, 'Iowan Old Style', 'Times New Roman', serif",
      "font-size": "1.075rem",
      "line-height": "1.7",
    },
    p: { margin: "0 0 1.05em" },
    a: { color: dark ? "#d99a78" : "#9a3f2b" },
    "h1, h2, h3, h4, h5, h6": {
      color: dark ? "#f4efe3" : "#17150f",
      "font-family": "'General Sans', ui-sans-serif, system-ui, sans-serif",
      "letter-spacing": "-0.01em",
    },
  };
}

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
  resize: (width?: number, height?: number) => void;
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
  loaded: { navigation: Promise<{ toc: NavigationEntry[] }> };
  destroy: () => void;
};


export function EpubView({
  book,
  highlights,
  version,
  onProgress,
  onSelected,
  onPick,
  onContents,
  onKey,
  controls,
}: ViewerProps) {
  const container = useRef<HTMLDivElement>(null);
  const rendition = useRef<Rendition | null>(null);
  const repaint = useRef<(marks: Highlight[]) => void>(() => {});
  const latest = useRef({ highlights, onProgress, onSelected, onPick, onKey });
  latest.current = { highlights, onProgress, onSelected, onPick, onKey };

  const startCfi = (book.progress.location as { cfi?: string } | undefined)?.cfi;
  const { resolvedTheme } = useTheme();

  useEffect(() => {
    let cancelled = false;
    let epub: EpubBook | null = null;
    let cleanupResize: (() => void) | undefined;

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

      view.themes.register("nightstand", themeRules(isDarkApp()));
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
                  "mix-blend-mode": isDarkApp() ? "screen" : "multiply",
                },
              );
            } catch {
              /* a section that cannot place the mark is skipped */
            }
          }
        }
      };

      // A section rendered later gets the marks that live in it, and its keys.
      view.hooks.content.register((contents?: { document?: Document }) => {
        repaint.current(latest.current.highlights);
        const document = contents?.document;
        if (!document) return;
        document.addEventListener("keydown", (event: KeyboardEvent) => {
          if (!["ArrowLeft", "ArrowRight", "PageUp", "PageDown", " "].includes(event.key)) return;
          event.preventDefault();
          latest.current.onKey(event.key);
        });
      });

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
      controls.current.jumpTo = (target) => {
        if (target.href) void view.display(target.href);
      };
      controls.current.previous = () => void view.prev();
      controls.current.next = () => void view.next();

      await view.display(startCfi || undefined);
      repaint.current(latest.current.highlights);

      // The column offset goes stale when the layout around the reader
      // changes (sidebar toggle, window resize): resize once it settles.
      let resizeTimer: ReturnType<typeof setTimeout> | undefined;
      const observer = new ResizeObserver(() => {
        clearTimeout(resizeTimer);
        resizeTimer = setTimeout(() => {
          const el = container.current;
          if (!el) return;
          const cs = getComputedStyle(el);
          const w = el.clientWidth - parseFloat(cs.paddingLeft) - parseFloat(cs.paddingRight);
          const h = el.clientHeight - parseFloat(cs.paddingTop) - parseFloat(cs.paddingBottom);
          if (w > 0 && h > 0) view.resize(w, h);
        }, 160);
      });
      if (container.current) observer.observe(container.current);
      cleanupResize = () => { observer.disconnect(); clearTimeout(resizeTimer); };

      opened.loaded.navigation
        .then((navigation) => {
          const entries: TocEntry[] = [];
          const add = (items: NavigationEntry[], depth: number) => {
            for (const item of items) {
              entries.push({
                key: `toc-${entries.length}`,
                title: (item.label || "").trim() || "Untitled",
                depth,
                href: item.href,
              });
              if (item.subitems?.length) add(item.subitems, depth + 1);
            }
          };
          add(navigation.toc ?? [], 0);
          onContents(entries);
        })
        .catch(() => onContents([]));
    }

    boot().catch((error: unknown) => console.error(error));

    return () => {
      cancelled = true;
      cleanupResize?.();
      rendition.current?.destroy();
      epub?.destroy();
      rendition.current = null;
      repaint.current = () => {};
    };
  }, [book.fileUrl, controls, startCfi, onContents]);

  // Re-skin the rendition when the app theme flips (not the OS preference).
  useEffect(() => {
    const view = rendition.current;
    if (!view) return;
    view.themes.register("nightstand", themeRules(resolvedTheme === "dark"));
    view.themes.select("nightstand");
    repaint.current(latest.current.highlights);
  }, [resolvedTheme]);

  // Any change to a mark redraws them all; the reader keeps a highlight's
  // identity, so this is cheap and idempotent.
  useEffect(() => {
    repaint.current(highlights);
  }, [version, highlights]);

  return <div ref={container} className="epub-host" />;
}

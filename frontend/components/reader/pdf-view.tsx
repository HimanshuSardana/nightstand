"use client";

import { useEffect, useRef, useState } from "react";

import { Minus, Plus, Scan } from "lucide-react";

import { Button } from "@/components/ui/button";
import { markFill } from "@/lib/highlight-tint";
import type { TocEntry, ViewerProps } from "./types";

type Rect = [number, number, number, number];

type PdfPage = {
  getViewport: (options: { scale: number }) => { width: number; height: number; scale: number };
  render: (options: { canvasContext: CanvasRenderingContext2D; viewport: unknown }) => {
    promise: Promise<void>;
  };
  getTextContent: () => Promise<unknown>;
};

type PdfOutlineItem = { title: string; dest: unknown; items?: PdfOutlineItem[] };

type PdfDocument = {
  numPages: number;
  getPage: (page: number) => Promise<PdfPage>;
  getOutline: () => Promise<PdfOutlineItem[] | null>;
  getDestination: (name: string) => Promise<unknown>;
  getPageIndex: (ref: unknown) => Promise<number>;
  destroy: () => void;
};

type PdfJs = {
  GlobalWorkerOptions: { workerSrc: string };
  getDocument: (options: { url: string; isEvalSupported?: boolean }) => { promise: Promise<PdfDocument> };
  TextLayer: new (options: {
    textContentSource: unknown;
    container: HTMLElement;
    viewport: unknown;
  }) => { render: () => Promise<void> };
};

// The vendored pdf.js is an ES module served as-is; importing it by url keeps
// it out of the bundler, the same way the old page did.
const importByUrl = new Function("url", "return import(url)") as (url: string) => Promise<PdfJs>;

function clampRect([x, y, width, height]: Rect): Rect {
  const left = Math.min(Math.max(x, 0), 1);
  const top = Math.min(Math.max(y, 0), 1);
  return [left, top, Math.min(Math.max(width, 0.001), 1 - left), Math.min(Math.max(height, 0.001), 1 - top)];
}

export function PdfView({
  book,
  highlights,
  version,
  onProgress,
  onSelected,
  onPick,
  onContents,
  controls,
}: ViewerProps) {
  const [pdf, setPdf] = useState<PdfJs | null>(null);
  const holder = useRef<HTMLDivElement>(null);
  const pageElement = useRef<HTMLDivElement>(null);
  const canvas = useRef<HTMLCanvasElement>(null);
  const textLayer = useRef<HTMLDivElement>(null);
  const markLayer = useRef<HTMLDivElement>(null);
  const doc = useRef<PdfDocument | null>(null);
  const token = useRef(0);
  const [page, setPage] = useState(
    Math.max(Number((book.progress.location as { page?: number } | undefined)?.page) || 1, 1),
  );
  // 1 is fit-to-window; the buttons multiply that, so a resize keeps the fit.
  const [zoom, setZoom] = useState(1);
  const [draftPage, setDraftPage] = useState("");
  const latest = useRef({ highlights, onProgress, onSelected, onPick });
  latest.current = { highlights, onProgress, onSelected, onPick };
  const [pageCount, setPageCount] = useState(0);

  // Load pdf.js and the document once.
  useEffect(() => {
    let cancelled = false;
    importByUrl("/vendor/pdfjs/pdf.min.mjs")
      .then((module) => {
        if (cancelled) return;
        module.GlobalWorkerOptions.workerSrc = "/vendor/pdfjs/pdf.worker.min.mjs";
        setPdf(module);
        return module.getDocument({ url: book.fileUrl, isEvalSupported: false }).promise;
      })
      .then(async (loaded) => {
        if (cancelled || !loaded) return;
        const document = loaded;
        doc.current = document;
        setPageCount(document.numPages);
        setPage((current) => Math.min(Math.max(current, 1), document.numPages));

        // The document's own outline, resolved to page numbers; a PDF without
        // one still gets a page list so the rail is never empty.
        async function pageOf(dest: unknown): Promise<number | undefined> {
          let target = dest;
          if (typeof target === "string") target = await document.getDestination(target).catch(() => null);
          if (!Array.isArray(target) || target.length === 0) return undefined;
          try {
            return (await document.getPageIndex(target[0])) + 1;
          } catch {
            return undefined;
          }
        }

        const entries: TocEntry[] = [];
        async function walk(items: PdfOutlineItem[], depth: number) {
          for (const item of items) {
            const page = await pageOf(item.dest);
            entries.push({
              key: `toc-${entries.length}`,
              title: item.title?.trim() || "Untitled",
              depth,
              page,
            });
            if (item.items?.length) await walk(item.items, depth + 1);
          }
        }

        const outline = await document.getOutline().catch(() => null);
        if (outline?.length) {
          await walk(outline, 0);
        } else {
          const limit = Math.min(document.numPages, 500);
          for (let number = 1; number <= limit; number += 1) {
            entries.push({ key: `page-${number}`, title: `Page ${number}`, depth: 0, page: number });
          }
        }
        if (!cancelled) onContents(entries);
      })
      .catch((error: unknown) => console.error(error));
    return () => {
      cancelled = true;
      doc.current = null;
    };
  }, [book.fileUrl]);

  function drawMarks() {
    const layer = markLayer.current;
    const box = pageElement.current;
    if (!layer || !box) return;
    layer.replaceChildren();
    for (const highlight of latest.current.highlights) {
      const anchor = highlight.anchor as { page?: number | string; rects?: Rect[] };
      // Anchors written by an older client may carry the page as text.
      if (Number(anchor.page) !== page) continue;
      for (const raw of anchor.rects ?? []) {
        const rect = clampRect(raw);
        const mark = document.createElement("button");
        mark.type = "button";
        mark.className = "highlight-mark";
        mark.style.left = `${rect[0] * 100}%`;
        mark.style.top = `${rect[1] * 100}%`;
        mark.style.width = `${rect[2] * 100}%`;
        mark.style.height = `${rect[3] * 100}%`;
        mark.style.background = markFill(highlight.color);
        mark.setAttribute("aria-label", `Highlight: ${highlight.text}`);
        mark.addEventListener("click", () => latest.current.onPick(highlight));
        layer.append(mark);
      }
    }
  }

  // Render the current page: canvas, text layer, marks.
  useEffect(() => {
    if (!pdf) return;
    const lib = pdf;
    const current = ++token.current;

    async function render() {
      const loaded = doc.current;
      const box = pageElement.current;
      const sheet = canvas.current;
      const text = textLayer.current;
      if (!loaded || !box || !sheet || !text) return;

      const pdfPage = await loaded.getPage(page);
      if (current !== token.current) return;

      const unscaled = pdfPage.getViewport({ scale: 1 });
      const availableWidth = Math.max((holder.current?.clientWidth ?? 800) - 32, 240);
      const availableHeight = Math.max((holder.current?.clientHeight ?? 800) - 32, 240);
      let scale = Math.min(availableWidth / unscaled.width, availableHeight / unscaled.height, 2.5);
      if (scale < 0.5) scale = Math.min(availableWidth / unscaled.width, 2.5);
      scale *= zoom;
      const viewport = pdfPage.getViewport({ scale });
      const context = sheet.getContext("2d");
      if (!context) return;

      const ratio = Math.min(window.devicePixelRatio || 1, 2);
      sheet.width = Math.floor(viewport.width * ratio);
      sheet.height = Math.floor(viewport.height * ratio);
      sheet.style.width = `${Math.floor(viewport.width)}px`;
      box.style.width = `${Math.floor(viewport.width)}px`;
      box.style.height = `${Math.floor(viewport.height)}px`;
      context.setTransform(ratio, 0, 0, ratio, 0, 0);
      await pdfPage.render({ canvasContext: context, viewport }).promise;
      if (current !== token.current) return;

      text.replaceChildren();
      text.style.setProperty("--scale-factor", String(viewport.scale));
      try {
        const layer = new lib.TextLayer({
          textContentSource: await pdfPage.getTextContent(),
          container: text,
          viewport,
        });
        await layer.render();
      } catch (error) {
        console.warn("no text layer for this page", error);
      }
      if (current !== token.current) return;

      drawMarks();
      latest.current.onProgress({ page }, page / loaded.numPages);
    }

    void render();
    // pageCount changes once the document is ready, which is what a render
    // started before it must be retried with.
  }, [pdf, page, pageCount, zoom]);

  // Redraw marks whenever the marks or the page change, without re-rendering
  // the page: a mark that exists on this page must be drawn even if the page's
  // own render was superseded by a fast turn.
  useEffect(() => {
    drawMarks();
    // Once more after layout settles: a page that was still being measured when
    // the first call ran would otherwise leave its marks unsized.
    const frame = requestAnimationFrame(drawMarks);
    return () => cancelAnimationFrame(frame);
  }, [version, highlights, page, pageCount]);

  function turn(delta: number) {
    const count = doc.current?.numPages ?? 0;
    setPage((current) => {
      const next = Math.min(Math.max(current + delta, 1), count || current);
      if (next !== current && holder.current) holder.current.scrollTop = 0;
      return next;
    });
  }

  // Re-point the header's controls on every render, so they never close over a
  // stale page.
  useEffect(() => {
    controls.current.previous = () => turn(-1);
    controls.current.next = () => turn(1);
    controls.current.jumpTo = (entry) => {
      if (entry.page) setPage(entry.page);
    };
    controls.current.zoomIn = () => setZoom((value) => Math.min(3, Math.round((value + 0.25) * 100) / 100));
    controls.current.zoomOut = () => setZoom((value) => Math.max(0.5, Math.round((value - 0.25) * 100) / 100));
    controls.current.zoomFit = () => setZoom(1);
    controls.current.jump = (highlight) => {
      const target = Number((highlight.anchor as { page?: number }).page);
      if (target) setPage(target);
    };
  });

  // Selecting text in the layer stores a highlight at once.
  useEffect(() => {
    const box = pageElement.current;
    if (!box) return;
    async function onRelease() {
      await new Promise((resolve) => setTimeout(resolve, 0));
      const selection = window.getSelection();
      if (!selection || selection.isCollapsed || !selection.rangeCount) return;
      const range = selection.getRangeAt(0);
      const text = selection.toString().replace(/\s+/g, " ").trim();
      if (!text || !pageElement.current) return;
      const bounds = pageElement.current.getBoundingClientRect();
      const rects: Rect[] = [];
      for (const rect of range.getClientRects()) {
        if (rect.width < 1 || rect.height < 1) continue;
        if (rect.bottom < bounds.top || rect.top > bounds.bottom) continue;
        rects.push(
          clampRect([
            (rect.left - bounds.left) / bounds.width,
            (rect.top - bounds.top) / bounds.height,
            rect.width / bounds.width,
            rect.height / bounds.height,
          ]),
        );
      }
      if (!rects.length) return;
      latest.current.onSelected({ page, rects }, text);
      selection.removeAllRanges();
    }
    box.addEventListener("mouseup", onRelease);
    return () => box.removeEventListener("mouseup", onRelease);
  }, []);

  const paged = doc.current;
  const count = paged?.numPages ?? pageCount;

  return (
    <div className="relative flex flex-1 flex-col min-h-0">
      <div
        ref={holder}
        className="relative flex flex-1 items-start justify-center overflow-auto bg-muted/40 p-4"
      >
        <div ref={pageElement} className="pdf-page" style={{ position: "relative" }}>
          <canvas ref={canvas} />
          <div ref={markLayer} className="highlight-layer" />
          <div ref={textLayer} className="textLayer" />
        </div>

      </div>
      {/* Zoom floats over the page, where the eye already is. */}
      <div className="absolute right-4 bottom-16 z-20 flex flex-col items-center gap-0.5 rounded-full border border-border/70 bg-background/85 p-1 shadow-lg backdrop-blur">
        <Button
          variant="ghost"
          size="icon-sm"
          aria-label="Zoom in"
          onClick={() => controls.current.zoomIn?.()}
          className="transition-[transform,background-color] duration-150 ease-[cubic-bezier(0.23,1,0.32,1)] active:scale-[0.96] motion-reduce:transition-none"
        >
          <Plus />
        </Button>
        <span className="px-1 text-[0.65rem] tabular-nums text-muted-foreground">
          {Math.round(zoom * 100)}%
        </span>
        <Button
          variant="ghost"
          size="icon-sm"
          aria-label="Zoom out"
          onClick={() => controls.current.zoomOut?.()}
          className="transition-[transform,background-color] duration-150 ease-[cubic-bezier(0.23,1,0.32,1)] active:scale-[0.96] motion-reduce:transition-none"
        >
          <Minus />
        </Button>
        <Button
          variant="ghost"
          size="icon-sm"
          aria-label="Fit the page"
          onClick={() => controls.current.zoomFit?.()}
          className="transition-[transform,background-color] duration-150 ease-[cubic-bezier(0.23,1,0.32,1)] active:scale-[0.96] motion-reduce:transition-none"
        >
          <Scan />
        </Button>
      </div>

      <div className="flex items-center justify-center gap-3 border-t px-4 py-2">
        <Button variant="outline" size="sm" onClick={() => turn(-1)} disabled={page <= 1}>
          Previous
        </Button>
        <form
          className="flex items-center gap-1.5 text-sm text-muted-foreground"
          onSubmit={(event) => {
            event.preventDefault();
            const target = Number(draftPage);
            if (Number.isFinite(target) && target >= 1) {
              setPage(Math.min(Math.max(Math.round(target), 1), Math.max(count, 1)));
            }
            setDraftPage("");
          }}
        >
          <input
            value={draftPage}
            onChange={(event) => setDraftPage(event.target.value.replace(/[^0-9]/g, ""))}
            placeholder={String(page)}
            inputMode="numeric"
            aria-label="Go to page"
            className="w-11 rounded border border-transparent bg-transparent px-1 py-0.5 text-center tabular-nums text-foreground transition-colors hover:border-border focus:border-ring focus:outline-none"
          />
          <span className="tabular-nums" data-page={page}>
            / {count} · {Math.round((page / Math.max(count, 1)) * 100)}%
          </span>
        </form>
        <Button
          variant="outline"
          size="sm"
          onClick={() => turn(1)}
          disabled={count > 0 && page >= count}
        >
          Next
        </Button>
      </div>
    </div>
  );
}

"use client";

import { useEffect, useRef, useState } from "react";

import { Button } from "@/components/ui/button";
import { markFill } from "@/lib/highlight-tint";
import type { ViewerProps } from "./types";

type Rect = [number, number, number, number];

type PdfPage = {
  getViewport: (options: { scale: number }) => { width: number; height: number; scale: number };
  render: (options: { canvasContext: CanvasRenderingContext2D; viewport: unknown }) => {
    promise: Promise<void>;
  };
  getTextContent: () => Promise<unknown>;
};

type PdfDocument = {
  numPages: number;
  getPage: (page: number) => Promise<PdfPage>;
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
  controls,
}: ViewerProps) {
  const [pdf, setPdf] = useState<PdfJs | null>(null);
  const holder = useRef<HTMLDivElement>(null);
  const pageElement = useRef<HTMLDivElement>(null);
  const canvas = useRef<HTMLCanvasElement>(null);
  const textLayer = useRef<HTMLDivElement>(null);
  const markLayer = useRef<HTMLDivElement>(null);
  const doc = useRef<PdfDocument | null>(null);
  const page = useRef(Number((book.progress.location as { page?: number } | undefined)?.page) || 1);
  const token = useRef(0);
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
      .then((loaded) => {
        if (cancelled || !loaded) return;
        doc.current = loaded;
        page.current = Math.min(Math.max(page.current, 1), loaded.numPages);
        setPageCount(loaded.numPages);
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
      const anchor = highlight.anchor as { page?: number; rects?: Rect[] };
      if (anchor.page !== page.current) continue;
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

      const pdfPage = await loaded.getPage(page.current);
      if (current !== token.current) return;

      const unscaled = pdfPage.getViewport({ scale: 1 });
      const availableWidth = Math.max((holder.current?.clientWidth ?? 800) - 32, 240);
      const availableHeight = Math.max((holder.current?.clientHeight ?? 800) - 32, 240);
      let scale = Math.min(availableWidth / unscaled.width, availableHeight / unscaled.height, 2.5);
      if (scale < 0.5) scale = Math.min(availableWidth / unscaled.width, 2.5);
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
      latest.current.onProgress({ page: page.current }, page.current / loaded.numPages);
    }

    void render();
  }, [pdf, pageCount]);

  // Redraw marks when they change, without re-rendering the page.
  useEffect(() => {
    drawMarks();
  }, [version, highlights, pageCount]);

  function turn(delta: number) {
    const count = doc.current?.numPages ?? 0;
    const next = Math.min(Math.max(page.current + delta, 1), count);
    if (next === page.current) return;
    page.current = next;
    if (holder.current) holder.current.scrollTop = 0;
    // A state bump re-runs the page effect for the new number.
    setPageCount(count);
  }

  useEffect(() => {
    controls.current.previous = () => turn(-1);
    controls.current.next = () => turn(1);
    controls.current.jump = (highlight) => {
      const target = Number((highlight.anchor as { page?: number }).page);
      if (!target || target === page.current) return;
      page.current = target;
      setPageCount(doc.current?.numPages ?? pageCount);
    };
  }, [controls, pageCount]);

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
      latest.current.onSelected({ page: page.current, rects }, text);
      selection.removeAllRanges();
    }
    box.addEventListener("mouseup", onRelease);
    return () => box.removeEventListener("mouseup", onRelease);
  }, []);

  const paged = doc.current;
  const count = paged?.numPages ?? pageCount;

  return (
    <div className="flex flex-1 flex-col min-h-0">
      <div ref={holder} className="flex flex-1 items-start justify-center overflow-auto bg-muted/40 p-4">
        <div ref={pageElement} className="pdf-page" style={{ position: "relative" }}>
          <canvas ref={canvas} />
          <div ref={markLayer} className="highlight-layer" />
          <div ref={textLayer} className="textLayer" />
        </div>
      </div>
      <div className="flex items-center justify-center gap-3 border-t px-4 py-2">
        <Button variant="outline" size="sm" onClick={() => turn(-1)} disabled={page.current <= 1}>
          Previous
        </Button>
        <span className="text-sm tabular-nums text-muted-foreground" data-page={page.current}>
          {Math.round(((page.current || 1) / Math.max(count, 1)) * 100)}% · page {page.current} of{" "}
          {count}
        </span>
        <Button
          variant="outline"
          size="sm"
          onClick={() => turn(1)}
          disabled={count > 0 && page.current >= count}
        >
          Next
        </Button>
      </div>
    </div>
  );
}

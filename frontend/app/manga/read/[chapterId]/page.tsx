"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import Link from "next/link";
import { useParams, useRouter } from "next/navigation";
import { ChevronLeft, Columns2, Maximize2, Minimize2, Rows2 } from "lucide-react";

import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { ThemeToggle } from "@/components/theme-toggle";
import { getChapter, saveChapterProgress, type ChapterPage } from "@/lib/api";
import { PanelFrame } from "@/components/shell/app-shell";
import { cn } from "@/lib/utils";

type Mode = "paged" | "webtoon";

export default function ChapterReaderPage() {
  const { chapterId } = useParams<{ chapterId: string }>();
  const router = useRouter();
  const [data, setData] = useState<ChapterPage | null>(null);
  const [failure, setFailure] = useState<string | null>(null);
  const [page, setPage] = useState(0);
  const [mode, setMode] = useState<Mode>("paged");
  const [focused, setFocused] = useState(false);
  const saveTimer = useRef<ReturnType<typeof setTimeout> | null>(null);

  useEffect(() => {
    if (!chapterId) return;
    getChapter(chapterId)
      .then((loaded) => {
        setData(loaded);
        setPage(Math.max(loaded.chapter.lastPageRead, 0));
      })
      .catch((error: unknown) =>
        setFailure(error instanceof Error ? error.message : "the chapter could not be loaded"),
      );
  }, [chapterId]);

  const persist = useCallback(
    (nextPage: number) => {
      if (!data) return;
      if (saveTimer.current) clearTimeout(saveTimer.current);
      saveTimer.current = setTimeout(() => {
        void saveChapterProgress(data.chapter.id, nextPage, data.pageCount).catch(() => undefined);
      }, 400);
    },
    [data],
  );

  const go = useCallback(
    (next: number) => {
      if (!data) return;
      const clamped = Math.min(Math.max(next, 0), Math.max(data.pageCount - 1, 0));
      setPage(clamped);
      persist(clamped);
      if (mode === "webtoon") {
        document.getElementById(`manga-page-${clamped}`)?.scrollIntoView({ block: "start" });
      }
    },
    [data, mode, persist],
  );

  // Prev/next chapter browsing is by chapter-number order on the series page;
  // here arrows only turn pages (the header links back).
  useEffect(() => {
    function onKey(event: KeyboardEvent) {
      const target = event.target as HTMLElement | null;
      if (target?.closest("input, textarea, [contenteditable=true]")) return;
      if (event.key === "ArrowRight" || event.key === "PageDown" || event.key === " ") {
        event.preventDefault();
        go(page + 1);
      } else if (event.key === "ArrowLeft" || event.key === "PageUp") {
        event.preventDefault();
        go(page - 1);
      } else if (event.key === "Escape") {
        setFocused(false);
      } else if (event.key.toLowerCase() === "f") {
        setFocused((value) => !value);
      }
    }
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [go, page]);

  // Webtoon mode: the page nearest the viewport top is the saved position.
  useEffect(() => {
    if (mode !== "webtoon" || !data) return;
    const observer = new IntersectionObserver(
      (entries) => {
        for (const entry of entries) {
          if (entry.isIntersecting) {
            const index = Number(entry.target.id.replace("manga-page-", ""));
            if (Number.isFinite(index)) {
              setPage(index);
              persist(index);
            }
          }
        }
      },
      { rootMargin: "-40% 0px -55% 0px" },
    );
    data.pages.forEach((_, i) => {
      const el = document.getElementById(`manga-page-${i}`);
      if (el) observer.observe(el);
    });
    return () => observer.disconnect();
  }, [mode, data, persist]);

  if (failure) {
    return (
      <PanelFrame>
        <div className="flex flex-1 flex-col items-center justify-center gap-4 p-8 text-center">
          <p className="text-lg font-medium">This chapter could not be opened</p>
          <p className="text-sm text-muted-foreground">{failure}</p>
          <Button nativeButton={false} variant="outline" render={<Link href="/manga" />}>
            Back to manga
          </Button>
        </div>
      </PanelFrame>
    );
  }

  if (!data) {
    return (
      <PanelFrame>
        <div className="flex flex-col gap-4 p-6">
          <Skeleton className="h-8 w-64" />
          <Skeleton className="h-[70vh] w-full" />
        </div>
      </PanelFrame>
    );
  }

  const { chapter, series, pages, pageCount } = data;
  const percent = pageCount > 0 ? ((page + 1) / pageCount) * 100 : 0;

  return (
    <PanelFrame bare={focused}>
    <div className={focused ? "flex h-dvh flex-col overflow-hidden" : "flex h-full min-h-0 flex-1 flex-col overflow-hidden"}>
      <header
        className={cn(
          "flex items-center gap-2 border-b border-border/70 px-3 py-2 sm:px-4",
          focused && "sr-only",
        )}
      >
        <Button
          variant="ghost"
          size="icon"
          aria-label="Back to series"
          onClick={() => router.push(`/manga/${series.id}`)}
        >
          <ChevronLeft />
        </Button>
        <div className="min-w-0 flex-1">
          <p className="truncate text-sm font-medium leading-tight tracking-tight">{series.title}</p>
          <p className="truncate text-xs text-muted-foreground">
            {chapter.title || `Chapter ${chapter.number}`}
            {chapter.scanlator ? ` · ${chapter.scanlator}` : ""}
          </p>
        </div>

        <div className="hidden items-center gap-2 sm:flex">
          <div className="h-[3px] w-32 overflow-hidden rounded-full bg-border">
            <div
              className="h-full w-full origin-left rounded-full bg-foreground/60 transition-transform duration-200 ease-out motion-reduce:transition-none"
              style={{ transform: `scaleX(${percent / 100})` }}
            />
          </div>
          <span className="w-16 text-right text-xs tabular-nums text-muted-foreground">
            {page + 1} / {pageCount}
          </span>
        </div>

        <div className="flex items-center gap-0.5">
          <Button
            variant="ghost"
            size="icon"
            aria-label={mode === "webtoon" ? "Paged view" : "Webtoon view"}
            onClick={() => setMode((value) => (value === "webtoon" ? "paged" : "webtoon"))}
          >
            {mode === "webtoon" ? <Columns2 /> : <Rows2 />}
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

      <main className="min-h-0 flex-1 overflow-hidden">
        {mode === "paged" ? (
          <div className="flex h-full flex-col">
            <div className="flex min-h-0 flex-1 items-center justify-center overflow-auto bg-muted/40 p-4">
              {pages[page] ? (
                // eslint-disable-next-line @next/next/no-img-element
                <img
                  key={pages[page]}
                  src={pages[page]}
                  alt={`Page ${page + 1}`}
                  className="max-h-full max-w-full object-contain shadow-lg"
                  draggable={false}
                />
              ) : (
                <p className="text-sm text-muted-foreground">No pages in this chapter.</p>
              )}
            </div>
            <div className="flex items-center justify-center gap-3 border-t px-4 py-2">
              <Button variant="outline" size="sm" onClick={() => go(page - 1)} disabled={page <= 0}>
                Previous
              </Button>
              <span className="text-sm tabular-nums text-muted-foreground">
                {page + 1} / {pageCount} · {Math.round(percent)}%
              </span>
              <Button
                variant="outline"
                size="sm"
                onClick={() => go(page + 1)}
                disabled={pageCount > 0 && page >= pageCount - 1}
              >
                Next
              </Button>
            </div>
          </div>
        ) : (
          <div className="h-full overflow-y-auto bg-muted/40">
            <div className="mx-auto flex w-full max-w-3xl flex-col">
              {pages.map((src, i) => (
                // eslint-disable-next-line @next/next/no-img-element
                <img
                  key={`${src}-${i}`}
                  id={`manga-page-${i}`}
                  src={src}
                  alt={`Page ${i + 1}`}
                  className="w-full"
                  loading={i < 3 ? "eager" : "lazy"}
                  draggable={false}
                />
              ))}
            </div>
          </div>
        )}
      </main>

      {focused ? (
        <p className="pointer-events-none fixed bottom-3 left-1/2 -translate-x-1/2 rounded-full bg-foreground/80 px-3 py-1 text-[0.7rem] text-background opacity-70">
          Esc leaves focus · ← → turn pages
        </p>
      ) : null}
    </div>
    </PanelFrame>
  );
}

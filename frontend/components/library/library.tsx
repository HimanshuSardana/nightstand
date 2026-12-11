"use client";

import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import Link from "next/link";
import { Search } from "lucide-react";
import { toast } from "sonner";

import { BookCard } from "@/components/library/book-card";
import { CommandPalette } from "@/components/library/command-palette";
import { ContinueReading } from "@/components/library/continue-reading";
import { ThemeToggle } from "@/components/theme-toggle";
import { DeleteBookAlert } from "@/components/library/delete-book-alert";
import { Logo } from "@/components/logo";
import { EditBookDialog } from "@/components/library/edit-book-dialog";
import { SeriesCard } from "@/components/manga/series-card";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Skeleton } from "@/components/ui/skeleton";
import {
  ApiError,
  listBooks,
  listMangaSeries,
  readingPercent,
  uploadBook,
  type Book,
  type MangaSeries,
} from "@/lib/api";
import { ensurePdfCover } from "@/lib/pdf-thumbnail";

export function Library() {
  const [books, setBooks] = useState<Book[] | null>(null);
  const [manga, setManga] = useState<MangaSeries[]>([]);
  const [failure, setFailure] = useState<string | null>(null);
  const [editing, setEditing] = useState<Book | null>(null);
  const [deleting, setDeleting] = useState<Book | null>(null);
  const [uploading, setUploading] = useState(0);
  const [paletteOpen, setPaletteOpen] = useState(false);
  const [query, setQuery] = useState("");
  const [dragging, setDragging] = useState(false);
  const fileInput = useRef<HTMLInputElement>(null);
  const searchInput = useRef<HTMLInputElement>(null);
  // PDFs have no cover of their own: their first page is drawn once, here, and
  // stored, so every visit after this one is a plain image.
  const coverJobs = useRef(new Set<string>());

  const refresh = useCallback(async () => {
    try {
      setBooks(await listBooks());
      setFailure(null);
    } catch (error) {
      setFailure(error instanceof Error ? error.message : "the library could not be read");
    }
    // Manga is a second shelf; a failure there must not blank the books.
    listMangaSeries()
      .then(setManga)
      .catch(() => setManga([]));
  }, []);

  useEffect(() => {
    void refresh();
  }, [refresh]);

  useEffect(() => {
    if (!books) return;
    const pending = books.filter(
      (book) => book.format === "pdf" && !book.coverUrl && !coverJobs.current.has(book.id),
    );
    if (!pending.length) return;
    for (const book of pending) coverJobs.current.add(book.id);

    let cancelled = false;
    void (async () => {
      let added = 0;
      for (const book of pending) {
        try {
          if (await ensurePdfCover(book)) added += 1;
        } catch (error) {
          console.warn("could not draw a cover for", book.title, error);
        }
      }
      if (!cancelled && added > 0) await refresh();
    })();

    return () => {
      cancelled = true;
    };
  }, [books, refresh]);

  useEffect(() => {
    function onKey(event: KeyboardEvent) {
      if (event.key === "k" && (event.metaKey || event.ctrlKey)) {
        event.preventDefault();
        setPaletteOpen((open) => !open);
      }
      if (event.key === "/" && document.activeElement?.tagName !== "INPUT") {
        event.preventDefault();
        searchInput.current?.focus();
      }
    }
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, []);

  const inProgress = useMemo(
    () =>
      (books ?? [])
        .filter((book) => readingPercent(book) > 0 && readingPercent(book) < 100)
        .sort((a, b) => (b.progress.updatedAt ?? "").localeCompare(a.progress.updatedAt ?? ""))
        .slice(0, 3),
    [books],
  );

  const shown = useMemo(() => {
    const needle = query.trim().toLowerCase();
    if (!needle) return books ?? [];
    return (books ?? []).filter((book) =>
      `${book.title} ${book.author}`.toLowerCase().includes(needle),
    );
  }, [books, query]);

  const shownManga = useMemo(() => {
    const needle = query.trim().toLowerCase();
    if (!needle) return manga;
    return manga.filter((series) =>
      `${series.title} ${series.author ?? ""}`.toLowerCase().includes(needle),
    );
  }, [manga, query]);

  const shelfEmpty = (books?.length ?? 0) === 0 && manga.length === 0;

  async function addFiles(files: FileList | File[] | null) {
    if (!files?.length) return;
    const chosen = [...files];
    setUploading(chosen.length);
    for (const file of chosen) {
      try {
        const book = await uploadBook(file);
        toast.success(`Added ${book.title}`);
      } catch (error) {
        const message = error instanceof ApiError ? error.message : "the upload failed";
        toast.error(`${file.name}: ${message}`);
      }
    }
    setUploading(0);
    if (fileInput.current) fileInput.current.value = "";
    await refresh();
  }

  return (
    <div className="flex min-h-dvh flex-col">
      <header className="sticky top-0 z-20 border-b border-border/70 bg-background/85 backdrop-blur">
        <div className="mx-auto flex w-full max-w-6xl items-center gap-4 px-6 py-3">
          <Link href="/" aria-label="nightstand — the shelf">
            <Logo className="size-8" />
          </Link>

          <div className="relative ml-auto hidden w-64 sm:block">
            <Search className="pointer-events-none absolute top-1/2 left-2.5 size-4 -translate-y-1/2 text-muted-foreground" />
            <Input
              ref={searchInput}
              value={query}
              onChange={(event) => setQuery(event.target.value)}
              placeholder="Search the shelf"
              aria-label="Search the shelf"
              className="h-8 pl-8"
            />
          </div>

          <ThemeToggle />

          <Button variant="ghost" size="sm" onClick={() => setPaletteOpen(true)} aria-keyshortcuts="Meta+K">
            <span className="text-muted-foreground">⌘K</span>
          </Button>

          <Button size="sm" render={<Link href="/add" />}>
            Add a book
          </Button>
          <Button variant="outline" size="sm" render={<Link href="/manga" />}>
            Manga
          </Button>
        </div>
      </header>

      <input
        ref={fileInput}
        type="file"
        accept=".pdf,.epub,application/pdf,application/epub+zip"
        multiple
        hidden
        onChange={(event) => void addFiles(event.target.files)}
      />

      <main
        className="relative mx-auto flex w-full max-w-6xl flex-1 flex-col gap-10 px-6 py-8"
        onDragOver={(event) => {
          event.preventDefault();
          setDragging(true);
        }}
        onDragLeave={() => setDragging(false)}
        onDrop={(event) => {
          event.preventDefault();
          setDragging(false);
          void addFiles(event.dataTransfer.files);
        }}
      >
        {dragging ? (
          <div className="pointer-events-none absolute inset-3 z-10 grid place-items-center rounded-lg border-2 border-dashed border-foreground/30 bg-background/80 backdrop-blur-sm">
            <p className="text-sm font-medium">Drop a PDF or an EPUB</p>
          </div>
        ) : null}

        {failure ? (
          <div className="grid flex-1 place-items-center rounded-md border border-dashed py-20 text-center">
            <div className="flex flex-col items-center gap-2">
              <p className="font-medium">The shelf could not be read</p>
              <p className="text-sm text-muted-foreground">{failure}</p>
              <Button className="mt-2" variant="outline" onClick={() => void refresh()}>
                Try again
              </Button>
            </div>
          </div>
        ) : books === null ? (
          <div className="grid grid-cols-2 gap-x-6 gap-y-10 sm:grid-cols-3 lg:grid-cols-4 xl:grid-cols-5">
            {Array.from({ length: 5 }).map((_, index) => (
              <div key={index} className="flex flex-col gap-3">
                <Skeleton className="aspect-[2/3] w-full rounded-md" />
                <Skeleton className="h-3.5 w-2/3" />
                <Skeleton className="h-3 w-1/3" />
              </div>
            ))}
          </div>
        ) : shelfEmpty ? (
          <div className="flex flex-1 flex-col items-center justify-center gap-3 py-24 text-center">
            <p className="max-w-sm text-balance text-lg font-medium">Nothing on the shelf yet</p>
            <p className="max-w-sm text-sm text-muted-foreground">
              Add a PDF or an EPUB, or drop one anywhere on this page. The page or chapter you stop
              at is kept. Manga follows from Weeb Central in the Manga tab.
            </p>
            <Button className="mt-1" render={<Link href="/add" />}>
              Add a book
            </Button>
          </div>
        ) : (
          <>
            <ContinueReading books={inProgress} />

            <section aria-labelledby="shelf-heading" className="flex flex-col gap-4">
              <div className="flex items-baseline justify-between gap-4">
                <h2
                  id="shelf-heading"
                  className="text-xs font-medium uppercase tracking-[0.14em] text-muted-foreground"
                >
                  {query.trim() ? `“${query.trim()}”` : "The shelf"}
                </h2>
                <p className="text-xs tabular-nums text-muted-foreground">
                  {shown.length} {shown.length === 1 ? "book" : "books"}
                </p>
              </div>

              {shown.length === 0 && shownManga.length === 0 ? (
                <p className="py-16 text-center text-sm text-muted-foreground">
                  Nothing matches “{query.trim()}”.
                </p>
              ) : shown.length > 0 ? (
                <div className="grid grid-cols-2 gap-x-6 gap-y-10 sm:grid-cols-3 lg:grid-cols-4 xl:grid-cols-5">
                  {shown.map((book) => (
                    <BookCard
                      key={book.id}
                      book={book}
                      onEdit={() => setEditing(book)}
                      onDelete={() => setDeleting(book)}
                    />
                  ))}
                </div>
              ) : null}
            </section>

            {shownManga.length > 0 ? (
              <section aria-labelledby="manga-heading" className="flex flex-col gap-4">
                <div className="flex items-baseline justify-between gap-4">
                  <h2
                    id="manga-heading"
                    className="text-xs font-medium uppercase tracking-[0.14em] text-muted-foreground"
                  >
                    Manga
                  </h2>
                  <p className="text-xs tabular-nums text-muted-foreground">
                    {shownManga.length} {shownManga.length === 1 ? "series" : "series"}
                  </p>
                </div>
                <div className="grid grid-cols-2 gap-x-6 gap-y-10 sm:grid-cols-3 lg:grid-cols-4 xl:grid-cols-5">
                  {shownManga.map((series) => (
                    <SeriesCard key={series.id} series={series} />
                  ))}
                </div>
              </section>
            ) : null}
          </>
        )}
      </main>

      <CommandPalette
        open={paletteOpen}
        onOpenChange={setPaletteOpen}
        books={books}
        onAddBook={() => window.location.assign("/add")}
        onRefresh={() => void refresh()}
      />

      <EditBookDialog
        book={editing}
        onOpenChange={(open) => !open && setEditing(null)}
        onSaved={(book) => {
          setBooks((current) => current?.map((item) => (item.id === book.id ? book : item)) ?? null);
        }}
      />

      <DeleteBookAlert
        book={deleting}
        onOpenChange={(open) => !open && setDeleting(null)}
        onDeleted={(id) => {
          setBooks((current) => current?.filter((book) => book.id !== id) ?? null);
        }}
      />
    </div>
  );
}

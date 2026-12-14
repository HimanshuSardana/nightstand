"use client";

import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { Plus } from "lucide-react";
import { toast } from "sonner";

import { BookCard } from "@/components/library/book-card";
import { CommandPalette } from "@/components/library/command-palette";
import { ThemeToggle } from "@/components/theme-toggle";
import { DeleteBookAlert } from "@/components/library/delete-book-alert";
import { EditBookDialog } from "@/components/library/edit-book-dialog";
import { Sidebar, type ShelfView } from "@/components/library/sidebar";
import { AppShell } from "@/components/shell/app-shell";
import { SeriesCard } from "@/components/manga/series-card";
import { Button } from "@/components/ui/button";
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
import { cn } from "@/lib/utils";

export function Library() {
  const router = useRouter();
  const [books, setBooks] = useState<Book[] | null>(null);
  const [manga, setManga] = useState<MangaSeries[]>([]);
  const [failure, setFailure] = useState<string | null>(null);
  const [editing, setEditing] = useState<Book | null>(null);
  const [deleting, setDeleting] = useState<Book | null>(null);
  const [paletteOpen, setPaletteOpen] = useState(false);
  const [query, setQuery] = useState("");
  const [view, setView] = useState<ShelfView>("all");
  const [dragging, setDragging] = useState(false);
  const fileInput = useRef<HTMLInputElement>(null);
  const searchInput = useRef<HTMLInputElement>(null);
  const setSearchInput = useCallback((element: HTMLInputElement | null) => {
    searchInput.current = element;
  }, []);
  const coverJobs = useRef(new Set<string>());

  const refresh = useCallback(async () => {
    try {
      setBooks(await listBooks());
      setFailure(null);
    } catch (error) {
      setFailure(error instanceof Error ? error.message : "the library could not be read");
    }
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
      const tag = document.activeElement?.tagName;
      if (event.key === "/" && tag !== "INPUT" && tag !== "TEXTAREA") {
        event.preventDefault();
        searchInput.current?.focus();
      }
    }
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, []);


  const filterByView = useCallback(
    (book: Book) => {
      const percent = readingPercent(book);
      switch (view) {
        case "progress":
          return percent > 0 && percent < 100;
        case "finished":
          return percent >= 100;
        case "pdf":
          return book.format === "pdf";
        case "epub":
          return book.format === "epub";
        default:
          return true;
      }
    },
    [view],
  );

  const shown = useMemo(() => {
    const needle = query.trim().toLowerCase();
    return (books ?? []).filter(
      (book) =>
        filterByView(book) &&
        (!needle || `${book.title} ${book.author}`.toLowerCase().includes(needle)),
    );
  }, [books, query, filterByView]);

  const shownManga = useMemo(() => {
    if (view !== "all" && view !== "manga") return [];
    const needle = query.trim().toLowerCase();
    if (!needle) return manga;
    return manga.filter((series) =>
      `${series.title} ${series.author ?? ""}`.toLowerCase().includes(needle),
    );
  }, [manga, query, view]);


  const shelfEmpty = (books?.length ?? 0) === 0 && manga.length === 0;

  async function addFiles(files: FileList | File[] | null) {
    if (!files?.length) return;
    const chosen = [...files];
    for (const file of chosen) {
      try {
        const book = await uploadBook(file);
        toast.success(`Added ${book.title}`);
      } catch (error) {
        const message = error instanceof ApiError ? error.message : "the upload failed";
        toast.error(`${file.name}: ${message}`);
      }
    }
    if (fileInput.current) fileInput.current.value = "";
    await refresh();
  }

  return (
    <>
    <AppShell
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
      search={{
        value: query,
        onChange: setQuery,
        attachInput: setSearchInput,
        onPalette: () => setPaletteOpen(true),
      }}
      actions={
        <>
          <span className="lg:hidden">
            <ThemeToggle className="hover:bg-black/5 hover:text-foreground dark:text-zinc-300 dark:hover:bg-white/10 dark:hover:text-white" />
          </span>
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
            size="sm"
            className="rounded-full bg-foreground text-background hover:bg-foreground/85"
            onClick={() => fileInput.current?.click()}
          >
            <Plus />
            Add a book
          </Button>
        </>
      }
      sidebar={
<Sidebar
          view={view}
          onView={setView}
          books={books ?? []}
          manga={manga}
          onAddBook={() => fileInput.current?.click()}
        />
      }
      mainLabel="Library"
    >
          {dragging ? (
            <div className="pointer-events-none absolute inset-3 z-10 grid place-items-center rounded-2xl border-2 border-dashed border-foreground/30 bg-background/80 backdrop-blur-sm">
              <p className="text-sm font-medium">Drop a PDF or an EPUB</p>
            </div>
          ) : null}

          <div className="flex flex-wrap items-start justify-between gap-3">
            <div>
              <h1 className="text-[26px] leading-tight font-semibold tracking-tight sm:text-[30px]">
                {query.trim() ? `“${query.trim()}”` : "Library"}
              </h1>
            </div>
            <div className="flex gap-1 lg:hidden" role="group" aria-label="Shelf views">
              {(["all", "progress", "pdf", "epub", "finished", "manga"] as ShelfView[]).map(
                (item) => (
                  <button
                    key={item}
                    type="button"
                    onClick={() => setView(item)}
                    aria-pressed={view === item}
                    className={cn(
                      "rounded-full px-2.5 py-1 text-[13px] font-medium transition-colors focus-visible:ring-2 focus-visible:ring-ring/60 focus-visible:outline-none motion-reduce:transition-none",
                      view === item
                        ? "bg-foreground text-background"
                        : "bg-muted text-muted-foreground hover:text-foreground",
                    )}
                  >
                    {item === "all"
                      ? "All"
                      : item === "progress"
                        ? "Reading"
                        : item === "pdf"
                          ? "PDF"
                          : item === "epub"
                            ? "EPUB"
                            : item === "finished"
                              ? "Done"
                              : "Manga"}
                  </button>
                ),
              )}
            </div>
          </div>

          {failure ? (
            <div className="grid flex-1 place-items-center py-20 text-center">
              <div className="flex flex-col items-center gap-2">
                <p className="font-medium">The shelf could not be read</p>
                <p className="text-sm text-muted-foreground">{failure}</p>
                <Button className="mt-2" variant="outline" onClick={() => void refresh()}>
                  Try again
                </Button>
              </div>
            </div>
          ) : books === null ? (
            <div className="mt-8 grid grid-cols-2 gap-x-6 gap-y-10 sm:grid-cols-3 lg:grid-cols-4 xl:grid-cols-5">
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
                Add a PDF or an EPUB, or drop one anywhere on this page. The page or chapter you
                stop at is kept. Manga follows from Weeb Central in the Manga tab.
              </p>
              <Button nativeButton={false} className="mt-1 rounded-full" render={<Link href="/add" />}>
                Add a book
              </Button>
            </div>
          ) : (
            <div className="mt-6 flex flex-col gap-8">
              {shown.length === 0 && shownManga.length === 0 ? (
                <p className="py-10 text-center text-sm text-muted-foreground">
                  Nothing matches{query.trim() ? ` “${query.trim()}”` : " this view"}.
                </p>
              ) : shown.length > 0 ? (
                <section aria-labelledby="shelf-heading" className="flex flex-col gap-4">
                  <div className="flex items-baseline justify-between gap-4">
                    <h2 id="shelf-heading" className="text-[13px] font-medium text-muted-foreground">
                      {view === "all" && !query.trim() ? "The shelf" : "Books"}
                    </h2>
                    <p className="text-[13px] tabular-nums text-muted-foreground">
                      {shown.length} {shown.length === 1 ? "book" : "books"}
                    </p>
                  </div>
                  <div className="grid grid-cols-[repeat(auto-fill,minmax(150px,190px))] gap-x-6 gap-y-10">
                    {shown.map((book) => (
                      <BookCard
                        key={book.id}
                        book={book}
                        onEdit={() => setEditing(book)}
                        onDelete={() => setDeleting(book)}
                      />
                    ))}
                  </div>
                </section>
              ) : null}

              {shownManga.length > 0 ? (
                <section aria-labelledby="manga-heading" className="flex flex-col gap-4">
                  <div className="flex items-baseline justify-between gap-4">
                    <h2 id="manga-heading" className="text-[13px] font-medium text-muted-foreground">
                      Manga
                    </h2>
                    <Link
                      href="/manga"
                      className="text-[13px] font-medium text-muted-foreground hover:text-foreground hover:underline focus-visible:ring-2 focus-visible:ring-ring/60 focus-visible:outline-none"
                    >
                      Browse Weeb Central
                    </Link>
                  </div>
                  <div className="grid grid-cols-[repeat(auto-fill,minmax(150px,190px))] gap-x-6 gap-y-10">
                    {shownManga.map((series) => (
                      <SeriesCard key={series.id} series={series} />
                    ))}
                  </div>
                </section>
              ) : null}
            </div>
          )}
    </AppShell>

      <CommandPalette
        open={paletteOpen}
        onOpenChange={setPaletteOpen}
        books={books}
        onAddBook={() => router.push("/add")}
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
    </>
  );
}

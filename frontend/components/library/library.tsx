"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { toast } from "sonner";

import { BookCard } from "@/components/library/book-card";
import { CommandPalette } from "@/components/library/command-palette";
import { DeleteBookAlert } from "@/components/library/delete-book-alert";
import { EditBookDialog } from "@/components/library/edit-book-dialog";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { ApiError, listBooks, uploadBook, type Book } from "@/lib/api";

export function Library() {
  const [books, setBooks] = useState<Book[] | null>(null);
  const [failure, setFailure] = useState<string | null>(null);
  const [editing, setEditing] = useState<Book | null>(null);
  const [deleting, setDeleting] = useState<Book | null>(null);
  const [uploading, setUploading] = useState(0);
  const [paletteOpen, setPaletteOpen] = useState(false);
  const fileInput = useRef<HTMLInputElement>(null);

  const refresh = useCallback(async () => {
    try {
      setBooks(await listBooks());
      setFailure(null);
    } catch (error) {
      setFailure(error instanceof Error ? error.message : "the library could not be read");
    }
  }, []);

  useEffect(() => {
    void refresh();
  }, [refresh]);

  useEffect(() => {
    function onKey(event: KeyboardEvent) {
      if (event.key === "k" && (event.metaKey || event.ctrlKey)) {
        event.preventDefault();
        setPaletteOpen((open) => !open);
      }
    }
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, []);

  async function addFiles(files: FileList | null) {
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
    <div className="mx-auto flex w-full max-w-6xl flex-1 flex-col gap-6 px-6 py-8">
      <header className="flex items-center justify-between gap-4">
        <div>
          <h1 className="text-2xl font-semibold tracking-tight">nightstand</h1>
          <p className="text-sm text-muted-foreground">
            {books === null
              ? "Reading the shelf…"
              : books.length === 0
                ? "Nothing on the shelf yet"
                : `${books.length} ${books.length === 1 ? "book" : "books"}`}
          </p>
        </div>
        <div className="flex items-center gap-2">
          <Button
            variant="outline"
            onClick={() => setPaletteOpen(true)}
            aria-label="Search books"
            aria-keyshortcuts="Meta+K"
          >
            Search
            <kbd className="ml-1 rounded border bg-muted px-1 text-[10px] text-muted-foreground">
              ⌘K
            </kbd>
          </Button>
          <Button
            variant="outline"
            onClick={() => void refresh()}
            disabled={uploading > 0}
            aria-label="Refresh the shelf"
          >
            Refresh
          </Button>
          <Button onClick={() => fileInput.current?.click()} disabled={uploading > 0}>
            {uploading > 0 ? `Adding ${uploading}…` : "Add a book"}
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

      {failure ? (
        <div className="rounded-lg border border-dashed p-8 text-center">
          <p className="font-medium">The shelf could not be read</p>
          <p className="mt-1 text-sm text-muted-foreground">{failure}</p>
          <Button className="mt-4" variant="outline" onClick={() => void refresh()}>
            Try again
          </Button>
        </div>
      ) : books === null ? (
        <div className="grid grid-cols-2 gap-6 sm:grid-cols-3 lg:grid-cols-4 xl:grid-cols-5">
          {Array.from({ length: 5 }).map((_, index) => (
            <div key={index} className="flex flex-col gap-3">
              <Skeleton className="aspect-[2/3] w-full rounded-lg" />
              <Skeleton className="h-4 w-2/3" />
            </div>
          ))}
        </div>
      ) : books.length === 0 ? (
        <div className="flex flex-1 flex-col items-center justify-center gap-3 rounded-lg border border-dashed p-16 text-center">
          <p className="text-lg font-medium">No books yet</p>
          <p className="max-w-sm text-sm text-muted-foreground">
            Add a PDF or an EPUB and it appears here, with the page or chapter you last read.
          </p>
          <Button onClick={() => fileInput.current?.click()} disabled={uploading > 0}>
            Add a book
          </Button>
        </div>
      ) : (
        <div className="grid grid-cols-2 gap-6 sm:grid-cols-3 lg:grid-cols-4 xl:grid-cols-5">
          {books.map((book) => (
            <BookCard
              key={book.id}
              book={book}
              onEdit={() => setEditing(book)}
              onDelete={() => setDeleting(book)}
            />
          ))}
        </div>
      )}

      <CommandPalette
        open={paletteOpen}
        onOpenChange={setPaletteOpen}
        books={books}
        onAddBook={() => fileInput.current?.click()}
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

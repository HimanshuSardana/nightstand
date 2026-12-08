"use client";

import { useRef, useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { ArrowLeft, Check, FileUp, Loader2, Plus, Search as SearchIcon } from "lucide-react";
import { toast } from "sonner";

import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import {
  ApiError,
  importResult,
  searchLibrary,
  uploadBook,
  type Book,
  type SearchResult,
} from "@/lib/api";
import { cn } from "@/lib/utils";

type Upload = { name: string; state: "working" | "done" | "failed"; message?: string };

export default function AddBookPage() {
  return (
    <div className="mx-auto flex w-full max-w-3xl flex-col gap-8 px-6 py-8">
      <header className="flex items-center gap-2">
        <Button
          variant="ghost"
          size="icon"
          aria-label="Back to the shelf"
          render={<Link href="/" aria-label="Back to the shelf" />}
        >
          <ArrowLeft />
        </Button>
        <div>
          <h1 className="text-xl font-semibold tracking-tight">Add a book</h1>
          <p className="text-sm text-muted-foreground">
            Upload a file you have, or search the library.
          </p>
        </div>
      </header>

      <Tabs defaultValue="upload" className="gap-6">
        <TabsList>
          <TabsTrigger value="upload">
            <FileUp /> Upload
          </TabsTrigger>
          <TabsTrigger value="search">
            <SearchIcon /> Search
          </TabsTrigger>
        </TabsList>

        <TabsContent value="upload">
          <UploadPanel />
        </TabsContent>
        <TabsContent value="search">
          <SearchPanel />
        </TabsContent>
      </Tabs>
    </div>
  );
}

function UploadPanel() {
  const router = useRouter();
  const input = useRef<HTMLInputElement>(null);
  const [dragging, setDragging] = useState(false);
  const [uploads, setUploads] = useState<Upload[]>([]);
  const [added, setAdded] = useState<Book[]>([]);

  async function add(files: FileList | File[] | null) {
    if (!files?.length) return;
    const chosen = [...files].filter((file) => /\.(pdf|epub)$/i.test(file.name));
    if (chosen.length !== files.length) toast.error("Only PDF and EPUB files can be added");
    if (!chosen.length) return;

    setUploads((current) => [...current, ...chosen.map((file) => ({ name: file.name, state: "working" as const }))]);
    for (const file of chosen) {
      try {
        const book = await uploadBook(file);
        setUploads((current) =>
          current.map((item) => (item.name === file.name ? { ...item, state: "done" } : item)),
        );
        setAdded((current) => [...current, book]);
        toast.success(`Added ${book.title}`);
      } catch (error) {
        const message = error instanceof ApiError ? error.message : "the upload failed";
        setUploads((current) =>
          current.map((item) =>
            item.name === file.name ? { ...item, state: "failed", message } : item,
          ),
        );
        toast.error(`${file.name}: ${message}`);
      }
    }
    if (input.current) input.current.value = "";
  }

  return (
    <div className="flex flex-col gap-4">
      <div
        role="button"
        tabIndex={0}
        onClick={() => input.current?.click()}
        onKeyDown={(event) => {
          if (event.key === "Enter" || event.key === " ") input.current?.click();
        }}
        onDragOver={(event) => {
          event.preventDefault();
          setDragging(true);
        }}
        onDragLeave={() => setDragging(false)}
        onDrop={(event) => {
          event.preventDefault();
          setDragging(false);
          void add(event.dataTransfer.files);
        }}
        className={cn(
          "flex flex-col items-center justify-center gap-2 rounded-md border border-dashed border-border px-6 py-14 text-center transition",
          dragging && "border-foreground/40 bg-accent/40",
        )}
      >
        <FileUp className="size-5 text-muted-foreground" />
        <p className="text-sm font-medium">Drop a PDF or an EPUB here</p>
        <p className="text-xs text-muted-foreground">or click to choose a file</p>
      </div>

      <input
        ref={input}
        type="file"
        accept=".pdf,.epub,application/pdf,application/epub+zip"
        multiple
        hidden
        onChange={(event) => void add(event.target.files)}
      />

      {uploads.length > 0 ? (
        <ul className="divide-y rounded-md border">
          {uploads.map((upload) => (
            <li key={upload.name} className="flex items-center gap-3 px-3 py-2 text-sm">
              <span className="text-muted-foreground">
                {upload.state === "working" ? (
                  <Loader2 className="size-4 animate-spin" />
                ) : upload.state === "done" ? (
                  <Check className="size-4" />
                ) : (
                  <Plus className="size-4 rotate-45" />
                )}
              </span>
              <span className="min-w-0 flex-1 truncate">{upload.name}</span>
              <span className="text-xs text-muted-foreground">
                {upload.state === "working" ? "Adding…" : upload.state === "done" ? "Added" : upload.message}
              </span>
            </li>
          ))}
        </ul>
      ) : null}

      {added.length > 0 ? (
        <div className="flex items-center justify-between gap-3 rounded-md border bg-card px-3 py-2">
          <p className="text-sm">
            {added.length === 1 ? `“${added[0].title}” is on the shelf.` : `${added.length} books are on the shelf.`}
          </p>
          <div className="flex gap-2">
            <Button variant="outline" size="sm" onClick={() => router.push(`/book/${added[0].id}`)}>
              Read it
            </Button>
            <Button size="sm" onClick={() => router.push("/")}>
              Back to the shelf
            </Button>
          </div>
        </div>
      ) : null}
    </div>
  );
}

function SearchPanel() {
  const router = useRouter();
  const [query, setQuery] = useState("");
  const [results, setResults] = useState<SearchResult[]>([]);
  const [page, setPage] = useState(1);
  const [searching, setSearching] = useState(false);
  const [searched, setSearched] = useState(false);
  const [failure, setFailure] = useState<string | null>(null);
  const [importing, setImporting] = useState<string | null>(null);
  const [imported, setImported] = useState<Record<string, Book>>({});

  async function run(next = 1, append = false) {
    const trimmed = query.trim();
    if (trimmed.length < 3) {
      toast.error("Search for at least three characters");
      return;
    }
    setSearching(true);
    setFailure(null);
    try {
      const answer = await searchLibrary(trimmed, next);
      setResults((current) => (append ? [...current, ...answer.results] : answer.results));
      setPage(next);
      setSearched(true);
    } catch (error) {
      setFailure(error instanceof Error ? error.message : "the library could not be searched");
    } finally {
      setSearching(false);
    }
  }

  async function add(result: SearchResult) {
    const key = result.md5 || result.title;
    setImporting(key);
    try {
      const book = await importResult(result);
      setImported((current) => ({ ...current, [key]: book }));
      toast.success(`Added ${book.title}`);
    } catch (error) {
      toast.error(error instanceof Error ? error.message : "the book was not added");
    } finally {
      setImporting(null);
    }
  }

  return (
    <div className="flex flex-col gap-5">
      <form
        className="flex gap-2"
        onSubmit={(event) => {
          event.preventDefault();
          void run(1, false);
        }}
      >
        <div className="relative flex-1">
          <SearchIcon className="pointer-events-none absolute top-1/2 left-2.5 size-4 -translate-y-1/2 text-muted-foreground" />
          <Input
            value={query}
            onChange={(event) => setQuery(event.target.value)}
            placeholder="Title, author or ISBN"
            aria-label="Search the library"
            className="pl-8"
            autoFocus
          />
        </div>
        <Button type="submit" disabled={searching}>
          {searching ? <Loader2 className="animate-spin" /> : null}
          Search
        </Button>
      </form>

      {failure ? (
        <p className="rounded-md border border-dashed px-3 py-2 text-sm text-muted-foreground">
          {failure}
        </p>
      ) : null}

      {searched && !searching && results.length === 0 && !failure ? (
        <p className="rounded-md border border-dashed px-3 py-10 text-center text-sm text-muted-foreground">
          Nothing found for “{query.trim()}”.
        </p>
      ) : null}

      {results.length > 0 ? (
        <ul className="divide-y rounded-md border">
          {results.map((result, index) => {
            const key = result.md5 || result.title;
            const rowKey = `${key}-${index}`;
            const book = imported[key];
            return (
              <li key={rowKey} className="flex items-start gap-3 px-3 py-3">
                <div className="min-w-0 flex-1">
                  <p className="truncate text-sm font-medium">{result.title}</p>
                  <p className="truncate text-xs text-muted-foreground">
                    {[result.author, result.year, result.publisher].filter(Boolean).join(" · ") ||
                      "Unknown author"}
                  </p>
                  <div className="mt-1.5 flex flex-wrap items-center gap-2 text-xs text-muted-foreground">
                    <Badge variant="secondary" className="uppercase">
                      {result.format}
                    </Badge>
                    {result.size ? <span>{result.size}</span> : null}
                    {result.pages ? <span>{result.pages} pages</span> : null}
                    {result.language ? <span>{result.language}</span> : null}
                  </div>
                </div>
                {book ? (
                  <Button variant="outline" size="sm" onClick={() => router.push(`/book/${book.id}`)}>
                    <Check /> Read
                  </Button>
                ) : (
                  <Button
                    size="sm"
                    onClick={() => void add(result)}
                    disabled={importing === key}
                    aria-label={`Add ${result.title}`}
                  >
                    {importing === key ? <Loader2 className="animate-spin" /> : null}
                    {importing === key ? "Adding…" : "Add"}
                  </Button>
                )}
              </li>
            );
          })}
        </ul>
      ) : null}

      {results.length > 0 ? (
        <Button
          variant="outline"
          className="self-center"
          onClick={() => void run(page + 1, true)}
          disabled={searching}
        >
          {searching ? "Loading…" : "More results"}
        </Button>
      ) : null}

      <p className="text-center text-xs text-muted-foreground">
        Results come from Library Genesis mirrors. A book is fetched by this server and kept on your
        disk.
      </p>
    </div>
  );
}

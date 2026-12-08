// The Go api's client. Every call goes through Next's rewrite, so the browser
// talks to this origin and the server talks to the api.

export type Progress = {
  location?: Record<string, unknown>;
  percent: number;
  updatedAt?: string;
};

export type Book = {
  id: string;
  title: string;
  author: string;
  description: string;
  format: "pdf" | "epub";
  size: number;
  coverUrl?: string;
  fileUrl: string;
  createdAt: string;
  updatedAt: string;
  progress: Progress;
};

export type Highlight = {
  id: string;
  bookId: string;
  anchor: Record<string, unknown>;
  text: string;
  color: HighlightColor;
  note: string;
  createdAt: string;
  updatedAt: string;
};

export const HIGHLIGHT_COLORS = ["yellow", "green", "blue", "pink", "purple"] as const;
export type HighlightColor = (typeof HIGHLIGHT_COLORS)[number];

export class ApiError extends Error {
  status: number;
  constructor(status: number, message: string) {
    super(message);
    this.status = status;
  }
}

async function json<T>(response: Response): Promise<T> {
  if (response.status === 204) return undefined as T;
  const body = await response.json().catch(() => null);
  if (!response.ok) {
    throw new ApiError(response.status, body?.error ?? `request failed (${response.status})`);
  }
  return body as T;
}

export function listBooks(): Promise<Book[]> {
  return fetch("/api/books", { cache: "no-store" }).then(json<Book[]>);
}

export function getBook(id: string): Promise<Book> {
  return fetch(`/api/books/${encodeURIComponent(id)}`, { cache: "no-store" }).then(json<Book>);
}

export function uploadBook(file: File): Promise<Book> {
  const form = new FormData();
  form.append("file", file);
  return fetch("/api/books", { method: "POST", body: form }).then(json<Book>);
}

export function updateBook(
  id: string,
  changes: { title?: string; author?: string; description?: string },
): Promise<Book> {
  return fetch(`/api/books/${encodeURIComponent(id)}`, {
    method: "PATCH",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(changes),
  }).then(json<Book>);
}

export function putCover(id: string, image: Blob): Promise<Book> {
  return fetch(`/api/books/${encodeURIComponent(id)}/cover`, {
    method: "PUT",
    headers: { "Content-Type": image.type || "image/png" },
    body: image,
  }).then(json<Book>);
}

export function deleteBook(id: string): Promise<void> {
  return fetch(`/api/books/${encodeURIComponent(id)}`, { method: "DELETE" }).then(json<void>);
}

export function saveProgress(
  id: string,
  location: Record<string, unknown>,
  percent: number,
): Promise<Progress> {
  return fetch(`/api/books/${encodeURIComponent(id)}/progress`, {
    method: "PUT",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ location, percent }),
    keepalive: true,
  }).then(json<Progress>);
}

export function listHighlights(bookId: string): Promise<Highlight[]> {
  return fetch(`/api/books/${encodeURIComponent(bookId)}/highlights`, { cache: "no-store" }).then(
    json<Highlight[]>,
  );
}

export function createHighlight(
  bookId: string,
  anchor: Record<string, unknown>,
  text: string,
  color: HighlightColor = "yellow",
): Promise<Highlight> {
  return fetch(`/api/books/${encodeURIComponent(bookId)}/highlights`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ anchor, text, color }),
  }).then(json<Highlight>);
}

export function updateHighlight(
  id: string,
  changes: { color?: HighlightColor; note?: string },
): Promise<Highlight> {
  return fetch(`/api/highlights/${encodeURIComponent(id)}`, {
    method: "PATCH",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(changes),
  }).then(json<Highlight>);
}

export function deleteHighlight(id: string): Promise<void> {
  return fetch(`/api/highlights/${encodeURIComponent(id)}`, { method: "DELETE" }).then(json<void>);
}

export type SearchResult = {
  title: string;
  author: string;
  publisher: string;
  year: string;
  language: string;
  pages: string;
  size: string;
  format: string;
  md5: string;
  mirror: string;
};

export function searchLibrary(
  query: string,
  page = 1,
): Promise<{ page: number; results: SearchResult[] }> {
  const params = new URLSearchParams({ q: query, page: String(page) });
  return fetch(`/api/search?${params}`, { cache: "no-store" }).then(
    json<{ page: number; results: SearchResult[] }>,
  );
}

export function importResult(result: SearchResult): Promise<Book> {
  return fetch("/api/import", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      mirror: result.mirror,
      md5: result.md5,
      title: result.title,
      author: result.author,
      format: result.format,
    }),
  }).then(json<Book>);
}

export function formatBytes(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${Math.round(bytes / 1024)} KB`;
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`;
}

export function readingPercent(book: Book): number {
  return Math.round((book.progress?.percent ?? 0) * 100);
}

import { Platform } from "react-native";

// Where the Go api lives. A device cannot see the laptop's localhost, so a real
// run sets EXPO_PUBLIC_API_URL to the machine's address.
const DEFAULT_API = Platform.select({
  android: "http://10.0.2.2:8000",
  default: "http://localhost:8000",
});

export const API_URL = (process.env.EXPO_PUBLIC_API_URL ?? DEFAULT_API).replace(/\/$/, "");

// The reader page is the web app; a phone shows it in a web view.
export const READER_URL = (
  process.env.EXPO_PUBLIC_READER_URL ?? API_URL.replace(/:\d+$/, ":3000")
).replace(/\/$/, "");

export type Progress = {
  location?: { page?: number; cfi?: string } & Record<string, unknown>;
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
  color: "yellow" | "green" | "blue" | "pink" | "purple";
  note: string;
};

async function json<T>(response: Response): Promise<T> {
  if (response.status === 204) return undefined as T;
  const body = await response.json().catch(() => null);
  if (!response.ok) {
    throw new Error(body?.error ?? `request failed (${response.status})`);
  }
  return body as T;
}

export function coverURL(book: Book): string | undefined {
  return book.coverUrl ? `${API_URL}${book.coverUrl}` : undefined;
}

export function listBooks(): Promise<Book[]> {
  return fetch(`${API_URL}/api/books`).then(json<Book[]>);
}

export function getBook(id: string): Promise<Book> {
  return fetch(`${API_URL}/api/books/${encodeURIComponent(id)}`).then(json<Book>);
}

export function saveProgress(
  id: string,
  location: Record<string, unknown>,
  percent: number,
): Promise<Progress> {
  return fetch(`${API_URL}/api/books/${encodeURIComponent(id)}/progress`, {
    method: "PUT",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ location, percent }),
  }).then(json<Progress>);
}

export function readingPercent(book: Book): number {
  return Math.round((book.progress?.percent ?? 0) * 100);
}

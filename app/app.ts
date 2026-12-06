import type { Answer, Result, Sources } from './app.contract.d.ts';

// The server's address: a public setting, defaulting to the local one
// `bun exact.mjs test` and `bun exact.mjs web` start (see README).
const BUILT = import.meta.env.API_BASE_URL ?? '';
const API = BUILT.trim() || 'http://127.0.0.1:8000';

// A scheme grant, because the server's address is a setting the build cannot
// read into a constant: the app is self-hosted and has no credentials.
export const grants = ['net.fetch http:', 'fs.read app:/tmp/picked'].join('\n');

const TIMEOUT = 15000;

type BookBody = {
  id: string;
  title: string;
  author: string;
  description: string;
  format: string;
  size: number;
  coverUrl?: string;
  progress?: { location?: unknown; percent?: number };
};

function isBook(value: unknown): value is BookBody {
  if (value === null || typeof value !== 'object') return false;
  const b = value as Record<string, unknown>;
  return typeof b.id === 'string' && typeof b.title === 'string' && typeof b.author === 'string' &&
    typeof b.description === 'string' && typeof b.format === 'string' && typeof b.size === 'number' &&
    (b.coverUrl === undefined || typeof b.coverUrl === 'string') && (b.progress === undefined || typeof b.progress === 'object');
}

type ChapterBody = { index: number; title: string; markdown: string };
type ContentBody = { format: string; chapters: ChapterBody[] };

function isChapter(value: unknown): value is ChapterBody {
  if (value === null || typeof value !== 'object') return false;
  const c = value as Record<string, unknown>;
  return typeof c.index === 'number' && typeof c.title === 'string' && typeof c.markdown === 'string';
}

function isContent(value: unknown): value is ContentBody {
  if (value === null || typeof value !== 'object') return false;
  const c = value as Record<string, unknown>;
  return typeof c.format === 'string' && Array.isArray(c.chapters) && c.chapters.every(isChapter);
}

function sizeText(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${Math.round(bytes / 1024)} KB`;
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`;
}

function chapterOf(location: unknown): number {
  if (location === null || typeof location !== 'object') return 0;
  const chapter = (location as { chapter?: unknown }).chapter;
  return typeof chapter === 'number' && Number.isFinite(chapter) ? Math.max(0, Math.round(chapter)) : 0;
}

function toBook(body: BookBody): Result<'loadBooks'>[number] {
  const cover = typeof body.coverUrl === 'string' ? body.coverUrl : '';
  return {
    id: body.id,
    title: body.title,
    author: body.author,
    description: body.description,
    format: body.format,
    sizeText: sizeText(body.size),
    coverUrl: cover ? `${API}${cover}` : '',
    viewerUrl: `${API}/pdf.html?id=${encodeURIComponent(body.id)}`,
    percent: typeof body.progress?.percent === 'number' ? body.progress.percent : 0,
    chapter: chapterOf(body.progress?.location),
  };
}

async function failure(response: Response, fallback: string): Promise<string> {
  const body = (await response.json().catch(() => ({}))) as { error?: unknown };
  return typeof body.error === 'string' ? body.error : fallback;
}

const saved = { ok: true, error: '' };

const sources: Sources = {
  loadBooks: async (): Promise<Result<'loadBooks'>> => {
    const response = await fetch(`${API}/api/books`, { exactTimeout: TIMEOUT });
    if (!response.ok) throw new Error('the library request failed');
    const body: unknown = await response.json();
    if (!Array.isArray(body) || !body.every(isBook)) throw new Error('the library answered with something other than books');
    return body.map(toBook);
  },

  loadContent: async ([id]): Promise<Result<'loadContent'>> => {
    const response = await fetch(`${API}/api/books/${encodeURIComponent(id)}/content`, { exactTimeout: TIMEOUT });
    if (!response.ok) throw new Error(`the book could not be read (${response.status})`);
    const body: unknown = await response.json();
    if (!isContent(body)) throw new Error('the book answered with something other than chapters');
    return { format: body.format, chapters: body.chapters.map((c) => ({ index: c.index, title: c.title, markdown: c.markdown })) };
  },

  // The picked copy is streamed from disk as the request goes out, so a 200 MB
  // book costs the answer's step nothing.
  uploadBook: async ([path, name, type]): Promise<Result<'uploadBook'>> => {
    const response = await fetch(`${API}/api/books`, {
      method: 'POST',
      headers: { 'content-type': type || 'application/octet-stream', 'x-filename': name },
      exactBodyFrom: path,
      exactTimeout: 300000,
    });
    if (response.ok) return saved;
    if (response.status === 409) return { ok: false, error: 'This book is already on the shelf.' };
    if (response.status === 415) return { ok: false, error: 'Only PDF and EPUB files can be added.' };
    if (response.status === 413) return { ok: false, error: 'This file is too large for the shelf.' };
    return { ok: false, error: await failure(response, 'The book could not be added.') };
  },

  updateBook: async ([id, title, author, description]): Promise<Result<'updateBook'>> => {
    const response = await fetch(`${API}/api/books/${encodeURIComponent(id)}`, {
      method: 'PATCH',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ title, author, description }),
      exactTimeout: TIMEOUT,
    });
    if (response.ok) return saved;
    return { ok: false, error: await failure(response, 'The details could not be saved.') };
  },

  removeBook: async ([id]): Promise<Result<'removeBook'>> => {
    const response = await fetch(`${API}/api/books/${encodeURIComponent(id)}`, { method: 'DELETE', exactTimeout: TIMEOUT });
    if (response.ok) return saved;
    return { ok: false, error: await failure(response, 'The book could not be deleted.') };
  },

  saveProgress: async ([id, chapter, percent]): Promise<Result<'saveProgress'>> => {
    const response = await fetch(`${API}/api/books/${encodeURIComponent(id)}/progress`, {
      method: 'PUT',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ location: { chapter }, percent }),
      exactTimeout: TIMEOUT,
    });
    if (response.ok) return saved;
    return { ok: false, error: await failure(response, 'The reading position could not be saved.') };
  },
};

export const answer: Answer = (source, args, store, storage, native) => sources[source](args, store, storage, native);

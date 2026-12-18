<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="assets/logo-dark.png">
    <img src="assets/logo-light.png" alt="Nightstand logo" width="140">
  </picture>
</p>

# nightstand

A single-user ebook and manga reader: a Go server keeps the library, progress,
and highlights in SQLite, a web app in the browser, and a native Android app
(Kotlin/Jetpack Compose) reading on your phone.

```bash
go build -o nightstand ./backend && ./nightstand   # server + web app on :8000
```

One binary, no database server, no accounts, no cloud.

## Features

- **Library**: upload PDFs and EPUBs (format detected from file contents,
  SHA-256 dedupe, EPUB metadata and covers extracted server-side, PDF covers
  drawn from the first page), with live search, sort, and reading progress.
- **Web readers**: the static frontend is embedded in the binary (vendored
  pdf.js/epub.js) and served at `/`: paginated EPUBs resumable by CFI, PDF
  pages fitted to the viewport, and highlights (CFI ranges for EPUB, page
  rectangles for PDFs) in five tints.
- **Android app** (`android/`): native shelf, PDF reader on AndroidX PdfView,
  a hand-written EPUB reader, synced progress and highlights, manga chapters
  streamed as progressively built PDFs, Papers (arXiv), Feeds (RSS with
  article scraping and KaTeX math), TTS narration with word highlighting in
  both book readers, and an e-reader mode (monochrome, square, unanimated,
  Kindle-style tap zones).
- **Manga**: Popular/Latest/search and per-chapter progress from Weeb Central,
  scraped by a Go port of the Keiyoushi Mihon extension
  (`backend/internal/weebcentral`); page images are proxied by the server.
- **Search and import**: Library Genesis search behind `/api/search`, resolved
  and fetched server-side by `POST /api/import`.
- **Book info**: `GET /api/books/{id}/info` aggregates Google Books and Open
  Library (year, publisher, pages, ISBNs, ratings, synopsis), cached in memory
  for 24 hours; the Android long-press sheet shows it and links out to
  Goodreads, Google Books, and Open Library.
- **Deploy by push**: GitHub Actions tests the Go code, builds the release APK
  on changes under `android/`, and deploys the backend to a VPS on push to
  `main` (`.github/workflows/deploy.yml`).

## Requirements

Go 1.27.3 for the server (SQLite is compiled in via `modernc.org/sqlite`, so
`CGO_ENABLED=0` works). Node 22 for the Next.js frontend in `frontend/app`
(development only; production serves the embedded static app). JDK 17 and the
Android SDK for `android/` (minSdk 31). Node for the Expo app in `mobile/`.

## Usage

### Server

```bash
./nightstand -addr :8000 -data ./data -max-upload-mb 200
```

| Flag | Default | Meaning |
| --- | --- | --- |
| `-addr` | `:8000` | listen address |
| `-data` | `./data` | directory for `nightstand.db`, `books/`, and `covers/` |
| `-max-upload-mb` | `200` | upload ceiling in megabytes |

Open `http://localhost:8000` (or your deployed domain) for the web app.

> [!WARNING]
> Single-user and unauthenticated by design: anyone who can reach the port can
> read, upload, and delete. Put it behind a tunnel or your own auth if it is
> network-exposed.

### Web frontend (development)

Production serves the embedded static app in `frontend/` (the `.html`/`.js`
files at its root). The Next.js app under `frontend/app/` is the development
rewrite: `npm run dev`, reaching the api through `API_ORIGIN` (default
`http://127.0.0.1:8000`).

### Android app

```bash
cd android
./gradlew :app:assembleRelease   # or :app:installDebug for a dev build
```

Then set the server address in Settings (for example
`https://nightstand-server.himanshu.co`). Wireless debugging and Compose hot
reload instructions are in [`android/README.md`](android/README.md). The Expo
app in `mobile/` predates the native Android app; see `mobile/README.md`.

### API

All routes are under `/api`; errors are `{"error": "..."}`.

| Route | Purpose |
| --- | --- |
| `GET /api/books` | list books with progress |
| `POST /api/books` | multipart upload, field `file` |
| `GET/PATCH/DELETE /api/books/{id}` | one book; update `title`/`author`/`description`; delete book, file, cover, marks |
| `GET /api/books/{id}/file.epub` (also `.pdf`, `/file`) | ranged book file |
| `GET/PUT /api/books/{id}/cover` | book cover image |
| `GET /api/books/{id}/info` | aggregated Google Books + Open Library metadata (cached 24h) |
| `GET/PUT /api/books/{id}/progress` | reading position (`{"location": {...}, "percent": 0.31}`) |
| `GET/POST /api/books/{id}/highlights` | list / add a highlight (`anchor`, `text`, `color`, `note`) |
| `PATCH /api/highlights/{id}` | change `color` and/or `note` |
| `DELETE /api/highlights/{id}` | delete a highlight |
| `GET /api/search?q=...&page=` | search Library Genesis |
| `POST /api/import` | fetch a search result into the library |
| `GET /api/manga/popular\|latest\|search` | Weeb Central browse (`?page=`, `?q=`) |
| `GET /api/manga/series` | followed series (`?all=1` for all cached) |
| `POST /api/manga/series` | `{"sourceId": "...", "follow": bool}` fetch/store/follow |
| `GET/PATCH/DELETE /api/manga/series/{id}` | one series; set `following`; delete series + chapters + cover |
| `GET /api/manga/series/{id}/cover` | series cover downloaded at follow time |
| `GET /api/manga/series/{id}/chapters` | chapter list (`?refresh=1` refetches) |
| `GET /api/manga/series/{id}/continue` | chapter to resume |
| `GET /api/manga/chapters/{id}` | chapter with proxied page URLs |
| `PUT /api/manga/chapters/{id}/progress` | `{"page": 3, "pageCount": 20}` |
| `PATCH /api/manga/chapters/{id}` | `{"read": bool}` |
| `GET /api/manga/chapters/{id}/pages/{index}` | one proxied page image |

```bash
curl -F file=@piranesi.epub localhost:8000/api/books
curl localhost:8000/api/books
```

## Tests

```bash
go test ./...
cd android && ./gradlew :app:testDebugUnitTest
```

Go tests cover format detection and metadata extraction, the SQLite store
(uploads, dedupe, progress, highlights, schema migration, delete, reopen),
the HTTP API end to end with `httptest` (including range requests, highlight
validation, and the book-info merge against fake upstreams), and the Weeb
Central client against a fake upstream. The Android unit tests cover the
streaming PDF writer; the readers themselves are checked by hand on a device.

## Notes and limitations

- One reading position per book, last write wins across web and Android.
- PDF metadata is not parsed: titles start as filenames and covers are drawn
  placeholders until edited. EPUB covers are whatever the package declares.
- Highlights are the only annotation (no bookmarks, search-in-book, or
  export); an EPUB highlight cannot span chapters. Scanned PDFs have no text
  layer, so they cannot be highlighted or narrated.
- Manga page images are proxied on demand (the Android app caches built
  chapter PDFs on-device under a 150 MB cap), so reading needs the network.
- The schema is versioned with `PRAGMA user_version` (currently 3: books,
  highlights, manga series/chapters).

# nightstand

A single-user ebook reader for PDFs and EPUBs. A Go api keeps the books, their
metadata, reading positions and highlights in SQLite on disk; a Next.js app is
the shelf and the readers; an Expo app is the shelf on a phone.

```bash
go build -o nightstand ./backend && ./nightstand    # api on :8000
cd frontend && npm install && npm run dev           # the app on :3000
```

No database server, no accounts, no cloud. The Go binary has SQLite compiled in
and needs nothing beside it.

## Layout

- `backend/` the Go api: library, uploads, progress, highlights, and the Library
  Genesis search behind `/api/search` and `/api/import`.
- `frontend/` the Next.js app: shelf, add-a-book page, and the PDF and EPUB
  readers. It reaches the api through a rewrite, so the browser stays on one
  origin (`API_ORIGIN`, default `http://127.0.0.1:8000`).
- `mobile/` the Expo app: a native shelf; a book opens the web reader in a web
  view. See `mobile/README.md`.

## Features

- **Library** with covers, authors, a hairline of progress, live search and a
  continue-reading row. A PDF with no cover of its own gets its first page drawn
  once and kept.
- **Upload** a PDF or EPUB from the browser. Format is detected from the file
  contents, metadata comes from the EPUB package document, and duplicate files
  are rejected by SHA-256 hash.
- **PDF reader** built on pdf.js: page-at-a-time, fitted to the viewport,
  arrow-key navigation, resumes on the last page.
- **EPUB reader** built on epub.js: paginated, resumable by CFI, with a table of
  contents drawn from the book navigation and a reading percentage from
  generated locations.
- **Editable metadata**: title, author and description can be corrected from the
  library grid, which matters because many PDFs carry no metadata at all.
- **Progress that follows you**: each book stores one position (page for PDF,
  CFI for EPUB) plus a derived percentage, updated as you read and written back
  last-write-wins.
- **Highlights**: select text and it is kept at once in yellow; tap the mark for
  five tints, a note, or delete. An EPUB mark is a CFI range, a PDF mark is a
  page plus rectangles, so both survive a resize. Scanned PDFs have no text layer
  and so cannot be highlighted.
- **Search and import**: `/add` also searches Library Genesis through the Go
  api, which resolves and fetches the file server-side, so no mirror traffic
  passes through the browser.
- **A shelf in your pocket**: `mobile/` shows the same books on a phone.

## Requirements

Go 1.27.3 for the api (`modernc.org/sqlite` is a pure Go build, so
`CGO_ENABLED=0` works). Node 22 and Bun or npm for the Next app, and Node for
the Expo app.

## Install

```bash
git clone <repo> nightstand && cd nightstand
go build -o nightstand ./backend
(cd frontend && npm install)
(cd mobile && npm install)
```

## Usage

### Server

```bash
./nightstand -addr :8000 -data ./data -max-upload-mb 200
```

| Flag | Default | Meaning |
| --- | --- | --- |
| `-addr` | `:8000` | listen address |
| `-data` | `./data` | directory for `nightstand.db`, `books/` and `covers/` |
| `-max-upload-mb` | `200` | upload ceiling in megabytes |

Open `http://localhost:8000`, click **Add a book**, and the library appears.
Everything is single-user and unauthenticated: anyone who can reach the port can
read, upload and delete.

### API

All routes live under `/api`. Errors are `{"error": "..."}`.

| Route | Purpose |
| --- | --- |
| `GET /api/books` | list books with progress |
| `POST /api/books` | multipart upload, field `file` |
| `GET /api/books/{id}` | one book |
| `PATCH /api/books/{id}` | update `title`, `author`, `description` |
| `DELETE /api/books/{id}` | delete the row, the file, the cover and the marks |
| `GET /api/books/{id}/file.epub` | ranged book file (also `file.pdf`, and `/file`) |
| `GET /api/books/{id}/cover` | extracted EPUB cover, 404 when absent |
| `PUT /api/books/{id}/cover` | store a cover image (a PDF's first page, drawn by the client) |
| `GET /api/books/{id}/progress` | current `location` and `percent` |
| `PUT /api/books/{id}/progress` | `{"location": {...}, "percent": 0.31}` |
| `GET /api/books/{id}/highlights` | the book's highlights, oldest first |
| `POST /api/books/{id}/highlights` | `{"anchor": {...}, "text": "…", "color": "yellow", "note": ""}` |
| `PATCH /api/highlights/{id}` | change `color` and/or `note` |
| `DELETE /api/highlights/{id}` | delete one highlight |
| `GET /api/search?q=…&page=` | search Library Genesis for PDFs and EPUBs |
| `POST /api/import` | resolve a search result and fetch it into the library |

`location` is opaque JSON that the reader owns: `{"page": 42}` for PDFs,
`{"cfi": "epubcfi(/6/8!/4/2)"}` for EPUBs. A highlight's `anchor` is the same
idea: `{"cfi": "epubcfi(…)"}` for an EPUB range and
`{"page": 3, "rects": [[0.1, 0.2, 0.4, 0.02], …]}` for a PDF, with rectangles as
fractions of the page. Colours are the palette `yellow`, `green`, `blue`, `pink`,
`purple`; the server refuses anything else, and an EPUB range that starts in one
chapter and ends in another.

```bash
curl -F file=@piranesi.epub localhost:8000/api/books
curl localhost:8000/api/books
```

## Tests

```bash
go test ./...
```

Covers EPUB/PDF detection and metadata extraction, the SQLite store (uploads,
dedupe, progress, highlights, the schema migration, delete, reopen) and the HTTP
API end to end with `httptest`, including range requests and highlight
validation. The readers themselves are not under test; they were checked by hand
in Chromium, including selecting text in both formats and reloading.

## Notes and limitations

- Metadata for PDFs is not parsed, so the title starts as the filename and the
  cover is a drawn placeholder. Edit the details if you care.
- EPUB covers are whatever the package document declares. If there is no cover
  image, the card falls back to the title.
- One position per book, not per device. Two open tabs overwrite each other and
  the last write wins.
- Highlights are the only annotation: no bookmarks, no in-book search, and no
  export. A note is text, not Markdown.
- A highlight cannot span two EPUB chapters; a drag across a page turn is
  refused rather than stored. There is a table of contents for EPUBs and nothing
  equivalent for PDFs.
- pdf.js and epub.js fetch the book in ranges but keep what they have read in
  memory, so very large books are heavy in the browser.
- The schema is versioned with `PRAGMA user_version` but version 1 is the only
  version, so there are no migrations to run yet.

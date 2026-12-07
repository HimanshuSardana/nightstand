# nightstand

A single-user ebook reader for PDFs and EPUBs. One Go binary serves a library
page and an in-browser reader on port 8000; books and reading progress stay on
your disk.

```bash
go build -o nightstand ./backend
./nightstand            # http://localhost:8000, data in ./data
```

No database server, no Node build step, no accounts. SQLite is compiled in and
the frontend ships inside the binary: `frontend/` is embedded by the
`nightstand/frontend` package, `backend/` is the server. One module at the root
holds both.

## Features

- **App shell**: a dark icon rail for the sections (all books, reading, finished,
  add a book) and a tab strip above the panes. Opening a book adds a tab, tabs
  survive a reload, and a book's tab closes when the book is deleted.
- **Library** with covers, authors, file size and a reading progress bar.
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
  five tints, a note, or delete. The Highlights button lists a book's marks and
  jumps to one. An EPUB mark is a CFI range, a PDF mark is a page plus
  rectangles, so both survive a resize. Scanned PDFs have no text layer and so
  cannot be highlighted.

## Requirements

Go 1.27.3 or newer. Nothing else at runtime: `modernc.org/sqlite` is a pure Go
build, so `CGO_ENABLED=0` works.

## Install

```bash
git clone <repo> nightstand && cd nightstand
go build -o nightstand ./backend
```

Editing `frontend/` needs no rebuild of anything else; editing Go needs the
build again because the assets are compiled in.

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
| `DELETE /api/books/{id}` | delete the row, the file and the cover |
| `GET /api/books/{id}/file.epub` | ranged book file (also `file.pdf`, and `/file`) |
| `GET /api/books/{id}/cover` | extracted EPUB cover, 404 when absent |
| `GET /api/books/{id}/progress` | current `location` and `percent` |
| `PUT /api/books/{id}/progress` | `{"location": {...}, "percent": 0.31}` |
| `GET /api/books/{id}/highlights` | the book's highlights, oldest first |
| `POST /api/books/{id}/highlights` | `{"anchor": {...}, "text": "…", "color": "yellow", "note": ""}` |
| `PATCH /api/highlights/{id}` | change `color` and/or `note` |
| `DELETE /api/highlights/{id}` | delete one highlight |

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

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="assets/logo-dark.png">
    <img src="assets/logo-light.png" alt="Nightstand logo" width="140">
  </picture>
</p>

# nightstand

A single-user ebook and manga reader: a Go server with SQLite, a web app
embedded in the binary, and a native Kotlin Android app.

```bash
go build -o nightstand ./backend && ./nightstand   # server + web app on :8000
```

One binary. No database server, no accounts, no cloud.

## Features

- **Library**: upload PDFs/EPUBs (content-detected, SHA-256 deduped, EPUB
  metadata/covers extracted, PDF covers drawn from page one), progress and
  highlights in SQLite.
- **Web readers**: vendored pdf.js/epub.js in the embedded static frontend;
  highlights as CFI ranges (EPUB) or page rectangles (PDF).
- **Android app** (`android/`): native shelf, AndroidX PdfView PDF reader,
  hand-written EPUB reader, synced progress/highlights, TTS narration with
  word highlighting and downloadable on-device neural voices, manga chapters streamed as progressively built PDFs,
  saved arXiv Papers and RSS subscriptions (both persisted server-side), with
  article scraping and KaTeX math. Includes an e-reader mode (monochrome,
  square, unanimated, Kindle-style tap zones, page-turn flash).
- **Desktop TUI** (`tui/`): terminal UI (Go + tcell) for books, followed manga,
  arXiv papers, and RSS/Atom feeds, opening everything in zathura. PDFs open
  directly, EPUBs and feed articles convert with pandoc + typst, and manga pages
  are bound into a PDF locally. See [`tui/README.md`](tui/README.md).
- **Manga**: Weeb Central browse/search/progress via a Go port of the Keiyoushi
  Mihon extension (`backend/internal/weebcentral`); pages proxied server-side.
- **Search, import, info**: Library Genesis search/import server-side, and
  `GET /api/books/{id}/info` aggregating Google Books + Open Library (cached).
- **Deploy by push**: tests, release APK builds, and VPS backend deploys run
  in GitHub Actions (`.github/workflows/`).

## Requirements

Go 1.27.3 for the server. JDK 17 and the Android SDK for `android/` (minSdk
31). Node 22 only for developing the Next.js frontend rewrite in
`frontend/app/`; production serves the embedded static app.

## Running it

```bash
./nightstand -addr :8000 -data ./data -max-upload-mb 200   # flags shown are the defaults
```

Open `http://localhost:8000`, add a book, start reading. For the terminal:

```bash
make tui && ./nightstand-tui   # needs zathura, pandoc, typst (see tui/README.md)
```

For the phone:

```bash
cd android && ./gradlew :app:assembleRelease   # APK lands in app/build/outputs/apk/release/
```

Install it, then set the server address in Settings (for example
`https://nightstand-server.himanshu.co`). Wireless debugging and hot reload:
see [`android/README.md`](android/README.md).

> [!WARNING]
> Single-user and unauthenticated by design: anyone who can reach the port can
> read, upload, and delete.

Full route list and data shapes: [`docs/API.md`](docs/API.md).

## Tests

```bash
go test ./...        # includes tui/
cd android && ./gradlew :app:testDebugUnitTest
make bench           # backend API benchmarks; before/after numbers in docs/BENCHMARKS.md
```

Go tests cover the store, HTTP API (including the book-info merge against fake
upstreams), format detection, and the Weeb Central client. Readers are checked
by hand on a device.

## Notes and limitations

- One reading position per book; last write wins across web and Android.
- PDF metadata is not parsed (title starts as the filename); highlights are
  the only annotation, and scanned PDFs have no text layer to highlight or
  narrate.
- Manga is streamed, not downloaded (the Android app caches built chapter
  PDFs on-device under a 150 MB cap), so reading needs the network.
- Schema is versioned with `PRAGMA user_version` (currently 8).

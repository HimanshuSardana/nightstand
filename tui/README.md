# nightstand-tui

A terminal UI (Go + tcell) for the Nightstand server. It lists your books,
followed manga, arXiv papers, and RSS/Atom feeds, and hands everything to
**zathura** as a PDF.

```bash
make tui                  # builds ./nightstand-tui
./nightstand-tui          # defaults to http://127.0.0.1:8000
./nightstand-tui -server https://nightstand-server.himanshu.co
```

Or run it straight from the repo: `go run ./tui`.

## Requirements

- `zathura` (PDF plugin, e.g. `pdf-mupdf` or `pdf-poppler`)
- `pandoc` and `typst` for EPUB → PDF and feed article → PDF conversion
- `magick` (ImageMagick) only when a manga page is not already a JPEG

## Keys

| Key | Action |
| --- | --- |
| `↑`/`↓`, `j`/`k`, PgUp/PgDn, Home/End | Move through the list |
| `Enter` | Open the selection in zathura, or enter a manga series |
| `Tab` / `Shift-Tab`, `1`–`4` | Switch Books, Manga, Papers, Feeds |
| `/` | Filter the current list; on Papers, search arXiv |
| `Esc` | Clear a filter, or go back from chapters to series |
| `r` | Refresh the current section |
| `a` | Add an RSS/Atom feed (Feeds tab) |
| `q` / `Ctrl-C` | Quit |

## How things open in zathura

- **PDF books** download to `~/.cache/nightstand-tui/books/` and open at the
  saved page from Nightstand progress.
- **EPUB books** download, convert with `pandoc --pdf-engine=typst`, and open
  as PDF. EPUB reading position stays with the mobile/web readers for now.
- **Manga chapters** fetch page images concurrently, bind them into a PDF with
  a small built-in PDF writer, and open at the last page read. Non-JPEG pages
  are converted with ImageMagick.
- **Papers** are listed from the server; `/` searches the public arXiv API,
  and opening a result downloads its PDF, saves it to the server, and opens it.
- **Feeds** are stored on the server and synced across clients. An article is
  rendered to PDF with `pandoc --pdf-engine=typst`, then opened.

Zathura is launched with `--fork`, so the TUI stays open while you read and can
open the next item.

## Config and cache

`~/.config/nightstand-tui/config.json`:

```json
{
  "server_url": "http://127.0.0.1:8000"
}
```

Older configs with a `feeds` list are migrated to the server on next start.

Precedence for the server address: `-server` flag, `NIGHTSTAND_URL` env var,
`server_url` in the config, then `http://127.0.0.1:8000`. Use `-zathura` or
`NIGHTSTAND_ZATHURA` to point at a different zathura binary.

Downloaded and converted files live under `~/.cache/nightstand-tui/` and are
reused on later opens. Use `-cache` / `-config` to relocate them.

Tests: `go test ./tui`.

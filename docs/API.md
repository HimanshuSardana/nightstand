# Nightstand API

All routes live under `/api`. Errors are `{"error": "..."}`. The server is
single-user and unauthenticated.

## Books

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
| `GET /api/books/{id}/info` | aggregated Google Books + Open Library metadata (cached 24h in SQLite and memory; concurrent misses coalesced) |
| `GET /api/books/{id}/progress` | current `location` and `percent` |
| `PUT /api/books/{id}/progress` | `{"location": {...}, "percent": 0.31}` |
| `GET /api/books/{id}/highlights` | the book's highlights, oldest first |
| `POST /api/books/{id}/highlights` | `{"anchor": {...}, "text": "...", "color": "yellow", "note": ""}` |
| `PATCH /api/highlights/{id}` | change `color` and/or `note` |
| `DELETE /api/highlights/{id}` | delete a highlight |

## Statistics

| Route | Purpose |
| --- | --- |
| `GET /api/stats` | merged book and manga reading statistics |
| `POST /api/stats/sync` | merge additive book/manga activity deltas and return the merged stats |

## Search and import

| Route | Purpose |
| --- | --- |
| `GET /api/search?q=...&page=` | search Library Genesis for PDFs and EPUBs (cached 10m) |
| `POST /api/import` | resolve a search result and fetch it into the library |
| `POST /api/import/stream` | same import, streaming NDJSON `progress` / `done` / `error` events |

## Papers

| Route | Purpose |
| --- | --- |
| `GET /api/papers` | saved arXiv papers, newest first |
| `POST /api/papers` | multipart PDF upload with `id`, `title`, `authors`, `summary`, `published`, `absUrl`, `pdfUrl` fields and `file` |
| `GET /api/papers/{id}` | one saved paper |
| `PATCH /api/papers/{id}` | update paper metadata |
| `DELETE /api/papers/{id}` | delete the paper row and PDF |
| `GET /api/papers/{id}/file` | the stored PDF |

## Feeds

| Route | Purpose |
| --- | --- |
| `GET /api/feeds` | subscribed RSS/Atom feeds, oldest first |
| `GET /api/feeds/read` | read RSS post keys, oldest first |
| `PUT /api/feeds/read` | mark posts read: `{"links": ["..."]}` (idempotent merge, returns all read keys) |
| `POST /api/feeds` | upsert `{"url": "...", "title": "...", "scrapeFull": false}` |
| `PATCH /api/feeds` | update `title` / `scrapeFull` for `{"url": "..."}` |
| `DELETE /api/feeds?url=...` | unsubscribe a feed |

## Manga

| Route | Purpose |
| --- | --- |
| `GET /api/manga/popular?page=` | Weeb Central popular manga (cached 10m) |
| `GET /api/manga/latest?page=` | Weeb Central latest updates (cached 10m) |
| `GET /api/manga/search?q=...&page=` | search Weeb Central (cached 10m) |
| `GET /api/manga/series` | followed manga series (`?all=1` for every cached one) |
| `POST /api/manga/series` | `{"sourceId": "...", "follow": true}`: fetch, store and follow |
| `GET /api/manga/series/{id}` | one series (detail cached 30m; `?refresh=1` refetches) |
| `PATCH /api/manga/series/{id}` | `{"following": bool}` |
| `DELETE /api/manga/series/{id}` | delete the series, its chapters and cover |
| `GET /api/manga/series/{id}/cover` | the series cover downloaded at follow time |
| `GET /api/manga/series/{id}/chapters` | chapter list (cached 10m; `?refresh=1` refetches) |
| `GET /api/manga/series/{id}/continue` | the chapter to resume |
| `GET /api/manga/chapters/{id}` | a chapter with its proxied page urls |
| `PUT /api/manga/chapters/{id}/progress` | `{"page": 3, "pageCount": 20}` |
| `PATCH /api/manga/chapters/{id}` | `{"read": bool}` |
| `GET /api/manga/chapters/{id}/pages/{index}` | one proxied page image (cached on disk) |

## Data shapes

`location` is opaque JSON owned by the reader: `{"page": 42}` for PDFs,
`{"cfi": "epubcfi(/6/8!/4/2)"}` for EPUBs. A highlight `anchor` is the same
idea: `{"cfi": "..."}` for an EPUB range and
`{"page": 3, "rects": [[0.1, 0.2, 0.4, 0.02], ...]}` for a PDF, with rectangles
as fractions of the page. Colors are `yellow`, `green`, `blue`, `pink`,
`purple`; anything else is refused, as is an EPUB range spanning chapters.

```bash
curl -F file=@piranesi.epub localhost:8000/api/books
curl localhost:8000/api/books
curl localhost:8000/api/books/<id>/info
```

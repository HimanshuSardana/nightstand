# Backend API benchmarks

Measured with Go 1.27.5 on linux/amd64 (AMD EPYC, 4 CPUs), `-cpu=1`, using the
in-process HTTP handler benchmarks in `backend/internal/api/bench_test.go`.
Each operation sends a real `net/http` request through the full router and
handler stack; the response body is discarded so the numbers measure backend
work rather than test-harness copies.

- **Warm** = repeat GET with the same server; the optimized build serves this
  from its version-stamped response cache.
- **Cold** = cache miss (a unique ignored query parameter forces a fresh
  response); for the optimized build this is the first GET after startup or a
  write.
- Medians of 3 runs (`-benchtime=200x`) for reads; medians of 5 runs
  (`-benchtime=500x`) for writes. The shared host is noisy, so expect variance,
  but the read-cache rankings are stable.

```bash
# Reproduce after the change:
make bench
# or the exact runs used below:
go test ./backend/internal/api -run '^$' -bench . -benchtime=200x -cpu=1 -count=3
```

## Results

### Warm reads (repeat GETs)

| Benchmark | Before | After | Speedup | B/op before → after |
| --- | ---: | ---: | ---: | ---: |
| `BooksListWarm` (500 books) | 4.64 ms | 20.5 µs | **226×** | 833,574 → 6,611 |
| `HighlightsListWarm` (1,000 highlights) | 6.14 ms | 28.9 µs | **213×** | 976,326 → 7,671 |
| `SeriesListWarm` (200 series × 100 chapters) | 77.64 ms | 12.6 µs | **6,175×** | 535,517 → 4,092 |
| `BookGetWarm` (single book) | 89.5 µs | 2.5 µs | **36×** | 2,993 → 512 |

### Cold reads (cache miss / first fetch)

| Benchmark | Before | After | Speedup |
| --- | ---: | ---: | ---: |
| `BooksListCold` (500 books) | 5.56 ms | 5.53 ms | 1.0× |
| `BookGetCold` (single book) | 80.5 µs | 58.4 µs | 1.4× |
| `HighlightsListCold` (1,000 highlights) | 12.09 ms | 6.13 ms | 2.0× |
| `SeriesListCold` (200 series × 100 chapters) | 95.51 ms | 1.95 ms | **49×** |

Cold book lists are bounded by SQLite row decoding and JSON serialization, so
the first load is roughly flat; the large manga list gets its 49× cold win from
removing the N+1 chapter-count queries and correlated subqueries (the old query
also used two correlated `max(last_read_at)` scans per series).

### Writes

| Benchmark | Before | After | Speedup |
| --- | ---: | ---: | ---: |
| `PutProgress` | 79.9 µs | 45.6 µs | 1.75× |
| `AddHighlight` | 221.0 µs | 142.9 µs | 1.55× |

Writes are dominated by SQLite commits and are not expected to hit 100×; they
benefit from `synchronous=NORMAL` under WAL, cached prepared statements, and
the cheaper response encoding.

## What changed

1. **Version-stamped response cache** for JSON metadata GETs (`books`, `papers`,
   `feeds`, and stored `manga` metadata). Every store write increments an
   atomic version; cached entries are valid only at their version, so
   mutations (including direct store writes) invalidate reads automatically.
2. **Denormalized manga summaries** (`chapter_count`, `read_chapters`,
   `last_read_at`) maintained by the store, eliminating the N+1 chapter-count
   query in `ListSeries` and the correlated subqueries in `selectSeries`.
3. **Cached prepared statements** in the store, removing repeated SQL parsing
   by modernc SQLite.
4. **`synchronous=NORMAL`** in WAL mode, plus `json.Marshal` instead of
   `json.Encoder` for response bodies.

## External-source caching and scoped invalidation

These benchmarks use local fake upstreams (Weeb Central, Libgen, and a proxied
page image) so they measure server work and cache effectiveness rather than
internet latency. Before = uncached external requests / one global store
version invalidating every response-cache entry; after = TTL caches with
singleflight for browse/detail/chapter lists/search, an on-disk page-image
cache, and per-domain store versions. Medians of 3 runs (`-benchtime=50x`,
`-cpu=1`), ~Intel i5-8250U:

```bash
go test ./backend/internal/api -run '^$' \
  -bench 'Benchmark(MangaSearchWarm|MangaPopularWarm|LibgenSearchWarm|ChapterPageWarm|SeriesListWarmWhileBookProgressChanges)' \
  -benchmem -cpu=1 -benchtime=50x -count=3
```

| Benchmark | Before | After | Speedup | B/op before → after |
| --- | ---: | ---: | ---: | ---: |
| `MangaSearchWarm` | 954 µs | 16.4 µs | **58×** | 22,364 → 3,382 |
| `MangaPopularWarm` | 1.06 ms | 13.9 µs | **76×** | 21,734 → 2,774 |
| `LibgenSearchWarm` | 924 µs | 18.2 µs | **51×** | 23,265 → 2,917 |
| `ChapterPageWarm` (proxied image) | 1.15 ms | 83.0 µs | **14×** | 45,683 → 7,990 |
| `SeriesListWarmWhileBookProgressChanges` (PUT+GET pair) | 8.71 ms | 37.6 µs | **232×** | 523,538 → 12,790 |

The last row alternates a book progress write with a manga series list read:
with one global version every progress write invalidated the series cache, so
the list was rebuilt every time; with per-domain versions a book write leaves
manga, papers, feeds, and highlight caches warm.

Additional cache behaviour covered by tests: explicit `refresh=1` bypasses and
updates the Weeb Central detail/chapter caches; concurrent misses coalesce via
singleflight (libgen search, Weeb Central browse, book info); book info is
persisted in SQLite (`cache_entries`) across restarts with a short negative
cache for failed lookups; proxied page images are stored under
`<data>/cache/` and survive a new handler/store instance; Android article
blocks persist in `cacheDir/articles`.

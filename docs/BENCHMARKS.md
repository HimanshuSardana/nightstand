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

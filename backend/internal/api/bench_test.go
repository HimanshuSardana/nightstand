package api

import (
	"context"
	"encoding/json"
	"fmt"
	"net/http"
	"net/http/httptest"
	"strconv"
	"strings"
	"testing"

	"nightstand/backend/internal/store"
	"nightstand/frontend"
)

// benchWriter discards the body while still checking that the handler wrote a
// successful response, so benchmarks measure server work rather than the test
// harness copying large JSON payloads.
type benchWriter struct {
	header http.Header
	status int
	n      int
}

func newBenchWriter() *benchWriter {
	return &benchWriter{header: make(http.Header)}
}

func (w *benchWriter) Header() http.Header { return w.header }

func (w *benchWriter) WriteHeader(status int) { w.status = status }

func (w *benchWriter) Write(p []byte) (int, error) {
	if w.status == 0 {
		w.status = http.StatusOK
	}
	w.n += len(p)
	return len(p), nil
}

type benchEnv struct {
	st      *store.Store
	handler http.Handler
	bookID  string
}

func newBenchEnv(b *testing.B, books, highlights, series, chapters int, options ...Option) *benchEnv {
	b.Helper()
	st, err := store.Open(b.TempDir())
	if err != nil {
		b.Fatalf("store.Open: %v", err)
	}
	b.Cleanup(func() { _ = st.Close() })
	ctx := context.Background()

	var bookID string
	for i := 0; i < books; i++ {
		bk := &store.Book{
			ID:          fmt.Sprintf("book%06d", i),
			Title:       "The Book of Something Long Enough",
			Author:      "Some Author",
			Description: strings.Repeat("desc ", 20),
			Format:      "pdf",
			Size:        1234567,
			Hash:        fmt.Sprintf("hash%d", i),
		}
		if err := st.Add(ctx, bk); err != nil {
			b.Fatal(err)
		}
		if i == 0 {
			bookID = bk.ID
		}
	}
	if bookID == "" {
		bk := &store.Book{ID: "book000000", Title: "The Book", Format: "pdf", Size: 1, Hash: "hash0"}
		if err := st.Add(ctx, bk); err != nil {
			b.Fatal(err)
		}
		bookID = bk.ID
	}
	for i := 0; i < highlights; i++ {
		h := &store.Highlight{
			ID:     fmt.Sprintf("hl%06d", i),
			BookID: bookID,
			Anchor: `{"page":1,"rects":[[0.1,0.2,0.3,0.4]]}`,
			Text:   "some highlighted text",
			Color:  "yellow",
		}
		if err := st.AddHighlight(ctx, h); err != nil {
			b.Fatal(err)
		}
	}
	for i := 0; i < series; i++ {
		m := &store.MangaSeries{
			ID:        fmt.Sprintf("series%06d", i),
			Source:    "weebcentral",
			SourceID:  fmt.Sprintf("src%d", i),
			Title:     "A Manga Series Title",
			Following: true,
		}
		if err := st.UpsertSeries(ctx, m); err != nil {
			b.Fatal(err)
		}
		if chapters > 0 {
			chs := make([]store.MangaChapter, chapters)
			for j := range chs {
				chs[j] = store.MangaChapter{
					ID:              fmt.Sprintf("ch%06d-%04d", i, j),
					SeriesID:        m.ID,
					SourceChapterID: fmt.Sprintf("s%d", j),
					Number:          float64(j),
					Title:           "Chapter",
				}
			}
			if err := st.ReplaceChapters(ctx, m.ID, chs); err != nil {
				b.Fatal(err)
			}
		}
	}
	return &benchEnv{
		st:      st,
		handler: New(st, frontend.Assets, 200<<20, options...),
		bookID:  bookID,
	}
}

func benchRequest(method, path, body string) *http.Request {
	var r *http.Request
	if body == "" {
		r = httptest.NewRequest(method, path, nil)
	} else {
		r = httptest.NewRequest(method, path, strings.NewReader(body))
		r.Header.Set("Content-Type", "application/json")
	}
	return r
}

func runBench(b *testing.B, h http.Handler, method, path, body string) {
	b.Helper()
	var requests []*http.Request
	if body == "" {
		requests = make([]*http.Request, 16)
		for i := range requests {
			requests[i] = benchRequest(method, path, body)
		}
	}
	b.ReportAllocs()
	b.ResetTimer()
	for i := 0; i < b.N; i++ {
		rec := newBenchWriter()
		var req *http.Request
		if len(requests) > 0 {
			req = requests[i%len(requests)]
		} else {
			req = benchRequest(method, path, body)
		}
		h.ServeHTTP(rec, req)
		if rec.status >= 400 {
			b.Fatalf("%s %s -> %d", method, path, rec.status)
		}
	}
}

// --- warm reads (same handler, response cache allowed) ----------------------

func BenchmarkBooksListWarm(b *testing.B) {
	e := newBenchEnv(b, 500, 0, 0, 0)
	runBench(b, e.handler, "GET", "/api/books", "")
}

func BenchmarkBookGetWarm(b *testing.B) {
	e := newBenchEnv(b, 500, 0, 0, 0)
	runBench(b, e.handler, "GET", "/api/books/"+e.bookID, "")
}

func BenchmarkHighlightsListWarm(b *testing.B) {
	e := newBenchEnv(b, 1, 1000, 0, 0)
	runBench(b, e.handler, "GET", "/api/books/"+e.bookID+"/highlights", "")
}

func BenchmarkSeriesListWarm(b *testing.B) {
	e := newBenchEnv(b, 0, 0, 200, 100)
	runBench(b, e.handler, "GET", "/api/manga/series", "")
}

// --- cold reads (fresh handler every iteration, so no response cache hit) ---

func runColdBench(b *testing.B, h http.Handler, method, path, body string) {
	b.Helper()
	b.ReportAllocs()
	b.ResetTimer()
	for i := 0; i < b.N; i++ {
		rec := newBenchWriter()
		// The unique query parameter forces a cache miss in the optimized server;
		// handlers ignore it, so it is a no-op against the baseline too.
		h.ServeHTTP(rec, benchRequest(method, path+"?cold="+strconv.Itoa(i), body))
		if rec.status >= 400 {
			b.Fatalf("%s %s -> %d", method, path, rec.status)
		}
	}
}

func BenchmarkBooksListCold(b *testing.B) {
	e := newBenchEnv(b, 500, 0, 0, 0)
	runColdBench(b, e.handler, "GET", "/api/books", "")
}

func BenchmarkBookGetCold(b *testing.B) {
	e := newBenchEnv(b, 500, 0, 0, 0)
	runColdBench(b, e.handler, "GET", "/api/books/"+e.bookID, "")
}

func BenchmarkHighlightsListCold(b *testing.B) {
	e := newBenchEnv(b, 1, 1000, 0, 0)
	runColdBench(b, e.handler, "GET", "/api/books/"+e.bookID+"/highlights", "")
}

func BenchmarkSeriesListCold(b *testing.B) {
	e := newBenchEnv(b, 0, 0, 200, 100)
	runColdBench(b, e.handler, "GET", "/api/manga/series", "")
}

// --- writes -----------------------------------------------------------------

func BenchmarkPutProgress(b *testing.B) {
	e := newBenchEnv(b, 1, 0, 0, 0)
	body, _ := json.Marshal(map[string]any{
		"location": map[string]any{"page": 42},
		"percent":  0.42,
	})
	runBench(b, e.handler, "PUT", "/api/books/"+e.bookID+"/progress", string(body))
}

func BenchmarkAddHighlight(b *testing.B) {
	e := newBenchEnv(b, 1, 0, 0, 0)
	body := `{"anchor":{"page":1,"rects":[[0.1,0.2,0.3,0.4]]},"text":"hi"}`
	runBench(b, e.handler, "POST", "/api/books/"+e.bookID+"/highlights", body)
}

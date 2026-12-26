package api

import (
	"encoding/json"
	"fmt"
	"net/http"
	"net/http/httptest"
	"testing"

	"nightstand/backend/internal/libgen"
	"nightstand/backend/internal/store"
	"nightstand/backend/internal/weebcentral"
)

func benchWeebCentral(b *testing.B) *weebcentral.Client {
	b.Helper()
	mux := http.NewServeMux()
	host := func(r *http.Request) string { return "http://" + r.Host }
	mux.HandleFunc("/search/data", func(w http.ResponseWriter, r *http.Request) {
		fmt.Fprintf(w, `<article class="bg-base-300 flex gap-4 p-4">
			<section class="w-full"><a href="%[1]s/series/01ABC/One-Piece">
				<article><picture><source srcset="%[1]s/cover/normal/01ABC.webp"><img src="%[1]s/cover/fallback/01ABC.jpg"></picture></article>
			</a></section>
			<section><div class="text-lg"><span class="tooltip" data-tip="One Piece">
				<a href="%[1]s/series/01ABC/One-Piece" class="line-clamp-1 link">One Piece</a>
			</span></div></section>
		</article><button>More</button>`, host(r))
	})
	mux.HandleFunc("/chapters/c1/images", func(w http.ResponseWriter, r *http.Request) {
		fmt.Fprintf(w, `<section id="chapter-images"><img src="%s/manga/p1.png"></section>`, host(r))
	})
	mux.HandleFunc("/manga/p1.png", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "image/png")
		_, _ = w.Write([]byte("fake-page-image-bytes"))
	})
	srv := httptest.NewServer(mux)
	b.Cleanup(srv.Close)
	c := weebcentral.New()
	c.Base = srv.URL
	c.MinInterval = 0
	return c
}

func benchLibgen(b *testing.B) *libgen.Client {
	b.Helper()
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "text/html")
		_, _ = w.Write([]byte(`<table id="tablelibgen"><tr>
			<td><a href="/file.php?id=7">Piranesi - Susanna Clarke</a></td>
			<td>Susanna Clarke</td><td>Bloomsbury</td><td>2020</td><td>English</td>
			<td>245</td><td><a href="/x">4 MB</a></td><td>pdf</td>
			<td><a href="/ads.php?md5=abc123">GET</a></td></tr></table>`))
	}))
	b.Cleanup(srv.Close)
	return &libgen.Client{Mirrors: []string{srv.URL}, HTTP: srv.Client(), Download: srv.Client()}
}

func BenchmarkMangaSearchWarm(b *testing.B) {
	e := newBenchEnv(b, 0, 0, 0, 0, WithWeebCentral(benchWeebCentral(b)))
	runBench(b, e.handler, "GET", "/api/manga/search?q=one+piece&page=1", "")
}

func BenchmarkMangaPopularWarm(b *testing.B) {
	e := newBenchEnv(b, 0, 0, 0, 0, WithWeebCentral(benchWeebCentral(b)))
	runBench(b, e.handler, "GET", "/api/manga/popular?page=1", "")
}

func BenchmarkLibgenSearchWarm(b *testing.B) {
	e := newBenchEnv(b, 0, 0, 0, 0, WithLibgen(benchLibgen(b)))
	runBench(b, e.handler, "GET", "/api/search?q=piranesi&page=1", "")
}

func BenchmarkChapterPageWarm(b *testing.B) {
	e := newBenchEnv(b, 0, 0, 0, 0, WithWeebCentral(benchWeebCentral(b)))
	ctx := b.Context()
	m := &store.MangaSeries{ID: "s1", Source: "weebcentral", SourceID: "01ABC", Title: "One Piece"}
	if err := e.st.UpsertSeries(ctx, m); err != nil {
		b.Fatal(err)
	}
	ch := []store.MangaChapter{{ID: "c1", SeriesID: m.ID, SourceChapterID: "c1", Number: 1, Title: "Chapter 1"}}
	if err := e.st.ReplaceChapters(ctx, m.ID, ch); err != nil {
		b.Fatal(err)
	}
	runBench(b, e.handler, "GET", "/api/manga/chapters/c1/pages/0", "")
}

func BenchmarkSeriesListWarmWhileBookProgressChanges(b *testing.B) {
	e := newBenchEnv(b, 1, 0, 200, 100)
	body, _ := json.Marshal(map[string]any{"location": map[string]any{"page": 1}, "percent": 0.1})
	// Warm the series cache before timing.
	rec := newBenchWriter()
	e.handler.ServeHTTP(rec, benchRequest("GET", "/api/manga/series", ""))
	if rec.status >= 400 {
		b.Fatalf("warm series list -> %d", rec.status)
	}
	b.ReportAllocs()
	b.ResetTimer()
	for i := 0; i < b.N; i++ {
		rec := newBenchWriter()
		e.handler.ServeHTTP(rec, benchRequest("PUT", "/api/books/"+e.bookID+"/progress", string(body)))
		if rec.status >= 400 {
			b.Fatalf("progress -> %d", rec.status)
		}
		rec = newBenchWriter()
		e.handler.ServeHTTP(rec, benchRequest("GET", "/api/manga/series", ""))
		if rec.status >= 400 {
			b.Fatalf("series list -> %d", rec.status)
		}
	}
}

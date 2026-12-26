package weebcentral

import (
	"context"
	"fmt"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"
)

func newFakeServer(t *testing.T) (*httptest.Server, *int32) {
	t.Helper()
	var pageHits int32
	mux := http.NewServeMux()
	host := func(r *http.Request) string { return "http://" + r.Host }

	mux.HandleFunc("/search/data", func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Query().Get("text") == "" && r.URL.Query().Get("sort") == "" {
			t.Error("browse missing params")
		}
		if r.URL.Query().Get("text") == "one piece" && r.URL.Query().Get("offset") != "0" {
			t.Errorf("offset = %q", r.URL.Query().Get("offset"))
		}
		b := host(r)
		fmt.Fprintf(w, `<article class="bg-base-300 flex gap-4 p-4">
			<section class="w-full">
				<a href="%[1]s/series/01ABC/One-Piece">
					<article class="hidden lg:block">
						<picture>
							<source srcset="%[1]s/cover/normal/01ABC.webp" width="400">
							<source srcset="%[1]s/cover/small/01ABC.webp" width="200">
							<img src="%[1]s/cover/fallback/01ABC.jpg" alt="One Piece cover">
						</picture>
					</article>
				</a>
			</section>
			<section class="hidden lg:block">
				<div class="text-lg font-semibold">
					<span class="tooltip" data-tip="One Piece">
						<a href="%[1]s/series/01ABC/One-Piece" class="line-clamp-1 link">One Piece</a>
					</span>
				</div>
			</section>
		</article>
		<button>More</button>`, b)
	})

	mux.HandleFunc("/series/01ABC", func(w http.ResponseWriter, r *http.Request) {
		b := host(r)
		fmt.Fprintf(w, `<section x-data="{ show_detail: false }">
			<section class="left">
				<picture><source srcset="%[1]s/cover/normal/01ABC.webp"><img src="%[1]s/cover/fallback/01ABC.jpg"></picture>
				<ul>
					<li><strong>Author(s): </strong><span><a href="#">ODA Eiichiro</a></span></li>
					<li><strong>Tags(s): </strong><span><a href="#">Action</a></span>, <span><a href="#">Adventure</a></span></li>
					<li><strong>Type: </strong><a href="#">Manga</a></li>
					<li><strong>Status: </strong><a href="#">Ongoing</a></li>
					<li><strong>Related Series: </strong><span>Sequel</span><a href="%[1]s/series/02XYZ/One-Piece-2">One Piece 2</a></li>
				</ul>
			</section>
			<section class="right">
				<h1>One Piece</h1>
				<ul>
					<li><strong>Description</strong><p>Pirates.</p></li>
				</ul>
			</section>
		</section>`, b)
	})

	mux.HandleFunc("/series/01ABC/full-chapter-list", func(w http.ResponseWriter, r *http.Request) {
		fmt.Fprint(w, `<div id="chapter-list">
			<div class="flex items-center">
				<a href="/chapters/CH2" class="hover flex-1">
					<span class="me-2"><img src="/static/images/chapter-badge-official.svg"></span>
					<span class="grow flex items-center gap-2"><span class="">Chapter 2</span></span>
					<time datetime="2024-01-02T00:00:00Z"></time>
				</a>
			</div>
			<div class="flex items-center">
				<a href="/chapters/CH1" class="hover flex-1">
					<span class="grow flex items-center gap-2"><span class="">Chapter 1</span></span>
					<time datetime="2024-01-01T00:00:00Z"></time>
				</a>
			</div>
		</div>`)
	})

	mux.HandleFunc("/chapters/CH1/images", func(w http.ResponseWriter, r *http.Request) {
		atomic.AddInt32(&pageHits, 1)
		if r.URL.Query().Get("reading_style") != "long_strip" || r.URL.Query().Get("is_prev") != "False" {
			t.Errorf("images params = %v", r.URL.Query())
		}
		b := host(r)
		fmt.Fprintf(w, `<section id="chapter-images" x-data="{ scrollDown() {} }">
			<img src="%[1]s/manga/one-piece/1-001.png">
			<img src="%[1]s/manga/one-piece/1-002.png">
		</section>`, b)
	})

	srv := httptest.NewServer(mux)
	t.Cleanup(srv.Close)
	return srv, &pageHits
}

func newTestClient(srv *httptest.Server) *Client {
	c := New()
	c.Base = srv.URL
	c.MinInterval = 0
	return c
}

func TestSearchAndPopular(t *testing.T) {
	srv, _ := newFakeServer(t)
	c := newTestClient(srv)

	list, hasNext, err := c.Search(context.Background(), "one piece", 1)
	if err != nil {
		t.Fatalf("Search: %v", err)
	}
	if len(list) != 1 || list[0].ID != "01ABC" || list[0].Title != "One Piece" {
		t.Fatalf("Search = %+v", list)
	}
	if !strings.Contains(list[0].Thumbnail, "/cover/normal/") {
		t.Errorf("thumbnail = %q, want normal cover", list[0].Thumbnail)
	}
	if !hasNext {
		t.Error("hasNext = false, want true (a button is present)")
	}

	popular, _, err := c.Popular(context.Background(), 2)
	if err != nil {
		t.Fatalf("Popular: %v", err)
	}
	if len(popular) != 1 {
		t.Fatalf("Popular = %+v", popular)
	}
}

func TestDetailAndChapters(t *testing.T) {
	srv, _ := newFakeServer(t)
	c := newTestClient(srv)

	detail, err := c.FetchDetail(context.Background(), "01ABC")
	if err != nil {
		t.Fatalf("FetchDetail: %v", err)
	}
	if detail.Title != "One Piece" || detail.Author != "ODA Eiichiro" || detail.Status != "ongoing" {
		t.Fatalf("detail = %+v", detail)
	}
	if detail.Type != "Manga" || detail.Description != "Pirates." {
		t.Errorf("detail = %+v", detail)
	}
	if len(detail.Genres) != 3 {
		t.Errorf("genres = %v, want Action, Adventure, Manga", detail.Genres)
	}
	if !strings.Contains(detail.CoverURL, "/cover/normal/") {
		t.Errorf("cover = %q", detail.CoverURL)
	}
	if len(detail.Relations) != 1 || detail.Relations[0].SeriesID != "02XYZ" {
		t.Fatalf("relations = %+v", detail.Relations)
	}

	chapters, err := c.Chapters(context.Background(), "01ABC")
	if err != nil {
		t.Fatalf("Chapters: %v", err)
	}
	if len(chapters) != 2 {
		t.Fatalf("chapters = %+v", chapters)
	}
	if chapters[0].ID != "CH2" || chapters[0].Number != 2 || chapters[0].Title != "Chapter 2" {
		t.Errorf("chapter[0] = %+v", chapters[0])
	}
	if chapters[0].Scanlator != "Official" || chapters[0].DateUpload == 0 {
		t.Errorf("chapter[0] = %+v", chapters[0])
	}
	if chapters[1].Scanlator != "" {
		t.Errorf("chapter[1].Scanlator = %q, want empty", chapters[1].Scanlator)
	}
}

func TestPagesAreCached(t *testing.T) {
	srv, hits := newFakeServer(t)
	c := newTestClient(srv)

	pages, err := c.Pages(context.Background(), "01ABC", "CH1")
	if err != nil {
		t.Fatalf("Pages: %v", err)
	}
	if len(pages) != 2 || !strings.HasSuffix(pages[0], "/manga/one-piece/1-001.png") {
		t.Fatalf("pages = %+v", pages)
	}
	if _, err := c.Pages(context.Background(), "01ABC", "CH1"); err != nil {
		t.Fatalf("Pages again: %v", err)
	}
	if got := atomic.LoadInt32(hits); got != 1 {
		t.Errorf("upstream page fetches = %d, want 1 (cached)", got)
	}
}

func TestAllowed(t *testing.T) {
	c := New()
	if !c.Allowed("https://weebcentral.com/series/x") {
		t.Error("weeb central url should be allowed")
	}
	if !c.Allowed("https://temp.compsci88.com/cover/x.webp") {
		t.Error("cover cdn should be allowed")
	}
	if c.Allowed("http://127.0.0.1/x.png") || c.Allowed("http://localhost/x.png") {
		t.Error("local addresses must be refused")
	}
	if c.Allowed("file:///etc/passwd") {
		t.Error("non-http schemes must be refused")
	}
}

func TestStalledRequestIsRetried(t *testing.T) {
	var calls int32
	mux := http.NewServeMux()
	mux.HandleFunc("/search/data", func(w http.ResponseWriter, r *http.Request) {
		if atomic.AddInt32(&calls, 1) == 1 {
			time.Sleep(300 * time.Millisecond)
		}
		fmt.Fprint(w, `<article><section><a href="/series/x/X">
			<span class="tooltip" data-tip="X"><a href="/series/x/X" class="line-clamp-1">X</a></span>
		</a></section></article>`)
	})
	srv := httptest.NewServer(mux)
	defer srv.Close()

	c := New()
	c.Base = srv.URL
	c.MinInterval = 0
	c.HTTP = &http.Client{Timeout: 100 * time.Millisecond}

	list, _, err := c.Search(context.Background(), "x", 1)
	if err != nil {
		t.Fatalf("Search: %v", err)
	}
	if len(list) != 1 || list[0].Title != "X" {
		t.Fatalf("list = %+v", list)
	}
	if got := atomic.LoadInt32(&calls); got < 2 {
		t.Errorf("upstream calls = %d, want a retry", got)
	}
}

func TestBrowseDetailChaptersCached(t *testing.T) {
	var searchHits, detailHits, chaptersHits int32
	mux := http.NewServeMux()
	mux.HandleFunc("/search/data", func(w http.ResponseWriter, r *http.Request) {
		atomic.AddInt32(&searchHits, 1)
		fmt.Fprint(w, `<article><section><a href="/series/x/X">
			<span class="tooltip" data-tip="X"><a href="/series/x/X" class="line-clamp-1">X</a></span>
		</a></section></article>`)
	})
	mux.HandleFunc("/series/x", func(w http.ResponseWriter, r *http.Request) {
		atomic.AddInt32(&detailHits, 1)
		fmt.Fprint(w, `<section><h1>X</h1><ul><li><strong>Description</strong><p>D.</p></li></ul></section>`)
	})
	mux.HandleFunc("/series/x/full-chapter-list", func(w http.ResponseWriter, r *http.Request) {
		atomic.AddInt32(&chaptersHits, 1)
		fmt.Fprint(w, `<div id="chapter-list"><div><a href="/chapters/c1">
			<span class="grow flex items-center gap-2"><span>Chapter 1</span></span>
			<time datetime="2024-01-01T00:00:00Z"></time>
		</a></div></div>`)
	})
	srv := httptest.NewServer(mux)
	t.Cleanup(srv.Close)
	c := newTestClient(srv)

	for i := 0; i < 3; i++ {
		if _, _, err := c.Search(context.Background(), "x", 1); err != nil {
			t.Fatalf("Search %d: %v", i, err)
		}
	}
	if got := atomic.LoadInt32(&searchHits); got != 1 {
		t.Errorf("search hits = %d, want 1", got)
	}
	for i := 0; i < 3; i++ {
		if _, err := c.FetchDetail(context.Background(), "x"); err != nil {
			t.Fatalf("FetchDetail %d: %v", i, err)
		}
	}
	if got := atomic.LoadInt32(&detailHits); got != 1 {
		t.Errorf("detail hits = %d, want 1", got)
	}
	if _, err := c.FetchDetailFresh(context.Background(), "x"); err != nil {
		t.Fatalf("FetchDetailFresh: %v", err)
	}
	if got := atomic.LoadInt32(&detailHits); got != 2 {
		t.Errorf("detail hits after fresh = %d, want 2", got)
	}
	for i := 0; i < 3; i++ {
		if _, err := c.Chapters(context.Background(), "x"); err != nil {
			t.Fatalf("Chapters %d: %v", i, err)
		}
	}
	if got := atomic.LoadInt32(&chaptersHits); got != 1 {
		t.Errorf("chapters hits = %d, want 1", got)
	}
	if _, err := c.ChaptersFresh(context.Background(), "x"); err != nil {
		t.Fatalf("ChaptersFresh: %v", err)
	}
	if got := atomic.LoadInt32(&chaptersHits); got != 2 {
		t.Errorf("chapters hits after fresh = %d, want 2", got)
	}
}

func TestConcurrentBrowseLoadsOnce(t *testing.T) {
	var hits int32
	mux := http.NewServeMux()
	mux.HandleFunc("/search/data", func(w http.ResponseWriter, r *http.Request) {
		atomic.AddInt32(&hits, 1)
		time.Sleep(100 * time.Millisecond)
		fmt.Fprint(w, `<article><section><a href="/series/x/X">
			<span class="tooltip" data-tip="X"><a href="/series/x/X" class="line-clamp-1">X</a></span>
		</a></section></article>`)
	})
	srv := httptest.NewServer(mux)
	t.Cleanup(srv.Close)
	c := newTestClient(srv)

	var wg sync.WaitGroup
	errs := make(chan error, 8)
	for i := 0; i < 8; i++ {
		wg.Add(1)
		go func() {
			defer wg.Done()
			if _, _, err := c.Popular(context.Background(), 1); err != nil {
				errs <- err
			}
		}()
	}
	wg.Wait()
	close(errs)
	for err := range errs {
		t.Fatal(err)
	}
	if got := atomic.LoadInt32(&hits); got != 1 {
		t.Errorf("concurrent hits = %d, want 1", got)
	}
}

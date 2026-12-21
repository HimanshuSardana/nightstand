package api

import (
	"fmt"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"nightstand/backend/internal/weebcentral"
)

func fakeWeebCentral(t *testing.T) *weebcentral.Client {
	t.Helper()
	mux := http.NewServeMux()
	host := func(r *http.Request) string { return "http://" + r.Host }

	mux.HandleFunc("/search/data", func(w http.ResponseWriter, r *http.Request) {
		b := host(r)
		fmt.Fprintf(w, `<article class="bg-base-300 flex gap-4 p-4">
			<section class="w-full">
				<a href="%[1]s/series/one-piece/One-Piece">
					<article><picture>
						<source srcset="%[1]s/cover/normal/one-piece.webp">
						<img src="%[1]s/cover/fallback/one-piece.jpg" alt="One Piece cover">
					</picture></article>
				</a>
			</section>
			<section><div class="text-lg"><span class="tooltip" data-tip="One Piece">
				<a href="%[1]s/series/one-piece/One-Piece" class="line-clamp-1 link">One Piece</a>
			</span></div></section>
		</article>`, b)
	})

	mux.HandleFunc("/series/one-piece", func(w http.ResponseWriter, r *http.Request) {
		b := host(r)
		fmt.Fprintf(w, `<section x-data="{ show_detail: false }">
			<section>
				<picture><source srcset="%[1]s/cover/normal/one-piece.webp"><img src="%[1]s/cover/fallback/one-piece.jpg"></picture>
				<ul>
					<li><strong>Author(s): </strong><span><a href="#">Eiichiro Oda</a></span></li>
					<li><strong>Tags(s): </strong><span><a href="#">Action</a></span></li>
					<li><strong>Type: </strong><a href="#">Manga</a></li>
					<li><strong>Status: </strong><a href="#">Ongoing</a></li>
				</ul>
			</section>
			<section><h1>One Piece</h1><ul>
				<li><strong>Description</strong><p>Pirates.</p></li>
			</ul></section>
		</section>`, b)
	})

	mux.HandleFunc("/series/one-piece/full-chapter-list", func(w http.ResponseWriter, r *http.Request) {
		fmt.Fprint(w, `<div id="chapter-list">
			<div><a href="/chapters/c2">
				<span class="me-2"></span>
				<span class="grow flex items-center gap-2"><span>Chapter 2</span></span>
				<time datetime="2024-01-02T00:00:00Z"></time>
			</a></div>
			<div><a href="/chapters/c1">
				<span class="grow flex items-center gap-2"><span>Chapter 1</span></span>
				<time datetime="2024-01-01T00:00:00Z"></time>
			</a></div>
		</div>`)
	})

	mux.HandleFunc("/chapters/c1/images", func(w http.ResponseWriter, r *http.Request) {
		b := host(r)
		fmt.Fprintf(w, `<section id="chapter-images" x-data="{ scrollDown() {} }">
			<img src="%[1]s/manga/p1.png">
			<img src="%[1]s/manga/p2.png">
		</section>`, b)
	})

	mux.HandleFunc("/manga/p1.png", func(w http.ResponseWriter, r *http.Request) {
		if r.Header.Get("Referer") == "" {
			t.Error("page image requested without referer")
		}
		w.Header().Set("Content-Type", "image/png")
		w.Write([]byte("page-one"))
	})
	mux.HandleFunc("/manga/p2.png", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "image/png")
		w.Write([]byte("page-two"))
	})
	mux.HandleFunc("/cover/normal/one-piece.webp", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "image/jpeg")
		w.Write([]byte(testCoverJPEG))
	})

	srv := httptest.NewServer(mux)
	t.Cleanup(srv.Close)
	c := weebcentral.New()
	c.Base = srv.URL
	c.MinInterval = 0
	return c
}

func TestMangaFlow(t *testing.T) {
	srv, _ := newTestServer(t, WithWeebCentral(fakeWeebCentral(t)))

	// Search hits the fake search-data fragment through the client.
	res := do(t, "GET", srv.URL+"/api/manga/search?q=one+piece&page=1", nil)
	defer closeBody(t, res)
	if res.StatusCode != http.StatusOK {
		t.Fatalf("search status = %d", res.StatusCode)
	}
	var search struct {
		Items []map[string]any `json:"items"`
	}
	decodeJSON(t, res.Body, &search)
	if len(search.Items) != 1 || search.Items[0]["id"] != "one-piece" {
		t.Fatalf("search = %+v", search)
	}

	// Follow: creates + stores + downloads cover + seeds chapters.
	res = do(t, "POST", srv.URL+"/api/manga/series", map[string]any{"sourceId": "one-piece", "follow": true})
	defer closeBody(t, res)
	if res.StatusCode != http.StatusCreated {
		t.Fatalf("create status = %d", res.StatusCode)
	}
	var series seriesJSON
	decodeJSON(t, res.Body, &series)
	if series.ID == "" || series.Title != "One Piece" || !series.Following || series.ChapterCount != 2 {
		t.Fatalf("series = %+v", series)
	}
	if series.Author != "Eiichiro Oda" {
		t.Errorf("author = %q", series.Author)
	}
	if !strings.HasPrefix(series.CoverURL, "/api/manga/series/") {
		t.Errorf("coverUrl = %q, want local cover", series.CoverURL)
	}

	// Chapters list (seeded, no refresh needed).
	res = do(t, "GET", srv.URL+"/api/manga/series/"+series.ID+"/chapters", nil)
	defer closeBody(t, res)
	if res.StatusCode != http.StatusOK {
		t.Fatalf("chapters status = %d", res.StatusCode)
	}
	var chapters []chapterJSON
	decodeJSON(t, res.Body, &chapters)
	if len(chapters) != 2 || chapters[0].Number != 2 {
		t.Fatalf("chapters = %+v", chapters)
	}
	first := chapters[1] // chapter 1 (newest first)

	// Continue -> chapter 1.
	res = do(t, "GET", srv.URL+"/api/manga/series/"+series.ID+"/continue", nil)
	defer closeBody(t, res)
	var cont chapterJSON
	decodeJSON(t, res.Body, &cont)
	if cont.ID != first.ID {
		t.Fatalf("continue = %+v, want %+v", cont, first)
	}

	// Chapter detail carries proxied page urls.
	res = do(t, "GET", srv.URL+"/api/manga/chapters/"+first.ID, nil)
	defer closeBody(t, res)
	if res.StatusCode != http.StatusOK {
		t.Fatalf("chapter status = %d", res.StatusCode)
	}
	var detail struct {
		Chapter   chapterJSON `json:"chapter"`
		PageCount int         `json:"pageCount"`
		Pages     []string    `json:"pages"`
	}
	decodeJSON(t, res.Body, &detail)
	if detail.PageCount != 2 || len(detail.Pages) != 2 {
		t.Fatalf("chapter detail = %+v", detail)
	}

	// Page proxy serves bytes.
	res = do(t, "GET", srv.URL+detail.Pages[0], nil)
	defer closeBody(t, res)
	if res.StatusCode != http.StatusOK {
		t.Fatalf("page status = %d", res.StatusCode)
	}

	// Progress to the last page marks the chapter read.
	res = do(t, "PUT", srv.URL+"/api/manga/chapters/"+first.ID+"/progress",
		map[string]any{"page": 1, "pageCount": 2})
	defer closeBody(t, res)
	var prog chapterJSON
	decodeJSON(t, res.Body, &prog)
	if !prog.Read || prog.LastPageRead != 1 {
		t.Fatalf("progress = %+v", prog)
	}
	res = do(t, "GET", srv.URL+"/api/manga/series/"+series.ID, nil)
	decodeJSON(t, res.Body, &series)
	closeBody(t, res)
	if series.LastReadAt == "" {
		t.Errorf("series lastReadAt is empty after reading")
	}
	if series.ReadChapters != 1 || series.ChapterCount != 2 {
		t.Errorf("series progress = %d/%d, want 1/2", series.ReadChapters, series.ChapterCount)
	}
	res = do(t, "PATCH", srv.URL+"/api/manga/series/"+series.ID+"/chapters/read",
		map[string]any{"ids": []string{chapters[0].ID, first.ID}, "read": true})
	decodeJSON(t, res.Body, &series)
	closeBody(t, res)
	if res.StatusCode != http.StatusOK || series.ReadChapters != 2 {
		t.Fatalf("bulk read status=%d progress=%d, want 200/2", res.StatusCode, series.ReadChapters)
	}

	// Unfollow hides it from the default (followed) list.
	res = do(t, "PATCH", srv.URL+"/api/manga/series/"+series.ID, map[string]any{"following": false})
	defer closeBody(t, res)
	res = do(t, "GET", srv.URL+"/api/manga/series", nil)
	defer closeBody(t, res)
	var followed []seriesJSON
	decodeJSON(t, res.Body, &followed)
	if len(followed) != 0 {
		t.Fatalf("followed list = %+v, want empty", followed)
	}
	res = do(t, "GET", srv.URL+"/api/manga/series?all=1", nil)
	defer closeBody(t, res)
	var all []seriesJSON
	decodeJSON(t, res.Body, &all)
	if len(all) != 1 {
		t.Fatalf("all list = %+v, want 1", all)
	}

	// Delete removes it.
	res = do(t, "DELETE", srv.URL+"/api/manga/series/"+series.ID, nil)
	defer closeBody(t, res)
	if res.StatusCode != http.StatusNoContent {
		t.Fatalf("delete status = %d", res.StatusCode)
	}
	res = do(t, "GET", srv.URL+"/api/manga/series/"+series.ID, nil)
	defer closeBody(t, res)
	if res.StatusCode != http.StatusNotFound {
		t.Fatalf("get after delete status = %d, want 404", res.StatusCode)
	}
}

func TestMangaCreateRequiresSourceID(t *testing.T) {
	srv, _ := newTestServer(t, WithWeebCentral(fakeWeebCentral(t)))
	res := do(t, "POST", srv.URL+"/api/manga/series", map[string]any{})
	defer closeBody(t, res)
	if res.StatusCode != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", res.StatusCode)
	}
}

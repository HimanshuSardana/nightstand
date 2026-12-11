package api

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"nightstand/backend/internal/atsumaru"
)

func fakeAtsumaru(t *testing.T) *atsumaru.Client {
	t.Helper()
	mux := http.NewServeMux()
	mux.HandleFunc("/api/manga/page", func(w http.ResponseWriter, r *http.Request) {
		json.NewEncoder(w).Encode(map[string]any{"mangaPage": map[string]any{
			"id": "one-piece", "title": "One Piece",
			"poster":     map[string]any{"largeImage": "/covers/op-large.jpg"},
			"authors":    []any{map[string]any{"name": "Eiichiro Oda", "type": "Author"}},
			"synopsis":   "Pirates.",
			"genres":     []any{map[string]any{"name": "Action"}},
			"tags":       []any{},
			"status":     "Ongoing",
			"type":       "Manga",
			"otherNames": []any{"OP"},
			"scanlators": []any{map[string]any{"id": "s1", "name": "Group A", "score": 5}},
			"relations":  []any{},
		}})
	})
	mux.HandleFunc("/api/manga/allChapters", func(w http.ResponseWriter, r *http.Request) {
		json.NewEncoder(w).Encode(map[string]any{"chapters": []any{
			map[string]any{"id": "c2", "number": 2.0, "title": "Ch 2", "scanlationMangaId": "s1", "createdAt": 2000},
			map[string]any{"id": "c1", "number": 1.0, "title": "Ch 1", "scanlationMangaId": "s1", "createdAt": 1000},
		}})
	})
	mux.HandleFunc("/api/read/chapter", func(w http.ResponseWriter, r *http.Request) {
		json.NewEncoder(w).Encode(map[string]any{"readChapter": map[string]any{
			"pages": []any{map[string]any{"image": "/p1.jpg"}, map[string]any{"image": "/p2.jpg"}},
		}})
	})
	mux.HandleFunc("/collections/manga/documents/search", func(w http.ResponseWriter, r *http.Request) {
		json.NewEncoder(w).Encode(map[string]any{
			"page": 1, "found": 1,
			"hits":           []any{map[string]any{"document": map[string]any{"id": "one-piece", "title": "One Piece", "posterMedium": "/covers/op-medium.jpg"}}},
			"request_params": map[string]any{"per_page": 40},
		})
	})
	mux.HandleFunc("/static/covers/op-large.jpg", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "image/jpeg")
		w.Write([]byte("\xff\xd8\xff\xe0\x00\x10JFIF\x00\x01"))
	})
	mux.HandleFunc("/static/p1.jpg", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "image/jpeg")
		w.Write([]byte("page-one"))
	})
	srv := httptest.NewServer(mux)
	t.Cleanup(srv.Close)
	c := atsumaru.New()
	c.Base = srv.URL
	c.MinInterval = 0
	return c
}

func TestMangaFlow(t *testing.T) {
	srv, _ := newTestServer(t, WithAtsumaru(fakeAtsumaru(t)))

	// Search hits the fake Typesense endpoint through the client.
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

	// Follow: creates + stores + seeds chapters.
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
	first := chapters[1] // chapter 1 (list is newest first)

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
	srv, _ := newTestServer(t, WithAtsumaru(fakeAtsumaru(t)))
	res := do(t, "POST", srv.URL+"/api/manga/series", map[string]any{})
	defer closeBody(t, res)
	if res.StatusCode != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", res.StatusCode)
	}
}

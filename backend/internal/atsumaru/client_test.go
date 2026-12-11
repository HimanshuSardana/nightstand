package atsumaru

import (
	"context"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"
)

func TestSearchAndDetail(t *testing.T) {
	mux := http.NewServeMux()
	mux.HandleFunc("/collections/manga/documents/search", func(w http.ResponseWriter, r *http.Request) {
		q := r.URL.Query()
		if q.Get("q") == "" {
			t.Error("search missing q")
		}
		if !strings.Contains(q.Get("filter_by"), "medium:!=[`Novel`]") {
			t.Errorf("filter_by = %q", q.Get("filter_by"))
		}
		json.NewEncoder(w).Encode(map[string]any{
			"page": 1, "found": 41,
			"hits": []any{map[string]any{"document": map[string]any{
				"id": "one-piece", "title": "One Piece", "posterMedium": "/covers/op-medium.jpg",
			}}},
			"request_params": map[string]any{"per_page": 40},
		})
	})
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
			"released":   946684800000,
			"views":      "1M",
			"scanlators": []any{map[string]any{"id": "s1", "name": "Group A", "score": 5}},
			"relations":  []any{map[string]any{"type": "Sequel", "manga": map[string]any{"id": "op2", "title": "OP2"}}},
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
	srv := httptest.NewServer(mux)
	defer srv.Close()

	c := New()
	c.Base = srv.URL
	c.MinInterval = 0

	results, hasNext, err := c.Search(context.Background(), "one piece", 1)
	if err != nil {
		t.Fatalf("Search: %v", err)
	}
	if len(results) != 1 || results[0].ID != "one-piece" || !hasNext {
		t.Fatalf("Search = %+v hasNext=%v", results, hasNext)
	}
	if !strings.Contains(results[0].Thumbnail, "/covers/op-large.jpg") {
		t.Errorf("thumbnail = %q", results[0].Thumbnail)
	}

	det, err := c.FetchDetail(context.Background(), "one-piece")
	if err != nil {
		t.Fatalf("FetchDetail: %v", err)
	}
	if det.Author != "Eiichiro Oda" || det.Status != "ongoing" || det.ReleasedYear != 2000 {
		t.Fatalf("detail = %+v", det)
	}
	if len(det.Relations) != 1 || det.Relations[0].SeriesID != "op2" {
		t.Fatalf("relations = %+v", det.Relations)
	}

	chs, err := c.Chapters(context.Background(), "one-piece")
	if err != nil {
		t.Fatalf("Chapters: %v", err)
	}
	if len(chs) != 2 || chs[0].Number != 2 || chs[0].Scanlator != "Group A" {
		t.Fatalf("chapters = %+v", chs)
	}

	pages, err := c.Pages(context.Background(), "one-piece", "c1")
	if err != nil {
		t.Fatalf("Pages: %v", err)
	}
	if len(pages) != 2 || !strings.Contains(pages[0], "/p1.jpg") {
		t.Fatalf("pages = %+v", pages)
	}
}

func TestBrowsePopular(t *testing.T) {
	mux := http.NewServeMux()
	mux.HandleFunc("/api/home2/popular", func(w http.ResponseWriter, r *http.Request) {
		q := r.URL.Query()
		if q.Get("timeframe") != "daily" || q.Get("mediums") != "Comic" {
			t.Errorf("params = %v", q)
		}
		items := make([]any, browseLimit)
		for i := range items {
			items[i] = map[string]any{"id": "m", "title": "M", "largeImage": "/x.jpg"}
		}
		json.NewEncoder(w).Encode(map[string]any{"items": items})
	})
	srv := httptest.NewServer(mux)
	defer srv.Close()
	c := New()
	c.Base = srv.URL
	c.MinInterval = 0
	out, hasNext, err := c.Popular(context.Background(), 1)
	if err != nil {
		t.Fatalf("Popular: %v", err)
	}
	if len(out) != browseLimit || !hasNext {
		t.Fatalf("Popular len=%d hasNext=%v", len(out), hasNext)
	}
}

func TestCDNURL(t *testing.T) {
	c := New()
	got := c.CDNURL("/covers/a.jpg")
	if !strings.HasPrefix(got, "https://cdn.atsumaru.com/static/") {
		t.Errorf("CDNURL = %q", got)
	}
	if c.CDNURL("https://cdn.atsumaru.com/static/x.jpg") != "https://cdn.atsumaru.com/static/x.jpg" {
		t.Error("absolute url changed")
	}
}

func TestAllowed(t *testing.T) {
	c := New()
	if !c.Allowed("https://atsumaru.com/manga/x") || !c.Allowed("https://cdn.atsumaru.com/static/x.jpg") {
		t.Error("atsumaru urls should be allowed")
	}
	if c.Allowed("https://example.com/x.jpg") {
		t.Error("foreign url must not be allowed")
	}
	_ = time.Second
}

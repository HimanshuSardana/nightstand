package api

import (
	"encoding/json"
	"net/http"
	"testing"
)

func TestResponseCacheInvalidatesOnWrites(t *testing.T) {
	srv, st := newTestServer(t)

	res, book := upload(t, srv, "piranesi.epub", testEPUB(t))
	closeBody(t, res)

	getBooks := func() []bookJSON {
		t.Helper()
		res := do(t, http.MethodGet, srv.URL+"/api/books", nil)
		defer closeBody(t, res)
		var books []bookJSON
		decodeJSON(t, res.Body, &books)
		return books
	}
	getBook := func() bookJSON {
		t.Helper()
		res := do(t, http.MethodGet, srv.URL+"/api/books/"+book.ID, nil)
		defer closeBody(t, res)
		var out bookJSON
		decodeJSON(t, res.Body, &out)
		return out
	}

	if got := getBooks(); len(got) != 1 || got[0].Title != "Piranesi" {
		t.Fatalf("initial list = %+v", got)
	}
	if got := getBooks(); len(got) != 1 {
		t.Fatalf("cached list = %+v", got)
	}

	// A metadata write invalidates both cached book views.
	res = do(t, http.MethodPatch, srv.URL+"/api/books/"+book.ID, map[string]string{"title": "Renamed"})
	closeBody(t, res)
	if got := getBook(); got.Title != "Renamed" {
		t.Fatalf("book after patch = %+v", got)
	}
	if got := getBooks(); len(got) != 1 || got[0].Title != "Renamed" {
		t.Fatalf("list after patch = %+v", got)
	}

	// Progress writes are visible immediately.
	body, _ := json.Marshal(map[string]any{"location": map[string]any{"page": 7}, "percent": 0.7})
	res = do(t, http.MethodPut, srv.URL+"/api/books/"+book.ID+"/progress", json.RawMessage(body))
	closeBody(t, res)
	if got := getBook(); got.Progress.Percent != 0.7 {
		t.Fatalf("book progress after put = %+v", got.Progress)
	}

	// Highlights list is cached but invalidated by add.
	listHighlights := func() []highlightJSON {
		t.Helper()
		res := do(t, http.MethodGet, srv.URL+"/api/books/"+book.ID+"/highlights", nil)
		defer closeBody(t, res)
		var out []highlightJSON
		decodeJSON(t, res.Body, &out)
		return out
	}
	if got := listHighlights(); len(got) != 0 {
		t.Fatalf("initial highlights = %+v", got)
	}
	res = do(t, http.MethodPost, srv.URL+"/api/books/"+book.ID+"/highlights", map[string]any{
		"anchor": epubAnchor("epubcfi(/6/4!/4/2/1:0,/6/4!/4/2/1:8)"),
		"text":   "cached?",
	})
	closeBody(t, res)
	if got := listHighlights(); len(got) != 1 {
		t.Fatalf("highlights after add = %+v", got)
	}

	// A write that bypasses the HTTP layer (direct store call) still bumps the
	// version and invalidates the cache.
	if _, err := st.UpdateMeta(t.Context(), book.ID, "From Store", book.Author, book.Description); err != nil {
		t.Fatal(err)
	}
	if got := getBook(); got.Title != "From Store" {
		t.Fatalf("book after direct store write = %+v", got)
	}

	// Deleting removes the cached entry rather than serving stale data.
	res = do(t, http.MethodDelete, srv.URL+"/api/books/"+book.ID, nil)
	closeBody(t, res)
	res = do(t, http.MethodGet, srv.URL+"/api/books/"+book.ID, nil)
	defer closeBody(t, res)
	if res.StatusCode != http.StatusNotFound {
		t.Fatalf("get deleted book status = %d, want 404", res.StatusCode)
	}
}

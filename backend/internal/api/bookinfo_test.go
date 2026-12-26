package api

import (
	"net/http"
	"net/http/httptest"
	"sync"
	"sync/atomic"
	"testing"
	"time"

	"nightstand/backend/internal/store"
	"nightstand/frontend"
)

func TestBookInfoMergedAndCached(t *testing.T) {
	var googleHits atomic.Int32
	google := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		googleHits.Add(1)
		w.Header().Set("Content-Type", "application/json")
		_, _ = w.Write([]byte(`{"items":[{"volumeInfo":{"title":"The Way of Kings","authors":["Brandon Sanderson"],"description":"<p>Epic.</p>","publishedDate":"2010-08-31","publisher":"Tor","pageCount":1001,"averageRating":4.6,"ratingsCount":5000,"infoLink":"https://books.google.com/way","industryIdentifiers":[{"type":"ISBN_13","identifier":"9780765326355"}]}}]}`))
	}))
	defer google.Close()

	var olHits atomic.Int32
	openLib := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		olHits.Add(1)
		w.Header().Set("Content-Type", "application/json")
		if r.URL.Path == "/search.json" {
			_, _ = w.Write([]byte(`{"docs":[{"title":"The Way of Kings","author_name":["Brandon Sanderson"],"first_publish_year":2010,"key":"/works/OL123W","ratings_average":4.5,"ratings_count":169}]}`))
			return
		}
		_, _ = w.Write([]byte(`{"description":{"type":"/type/text","value":"OpenLibrary synopsis."}}`))
	}))
	defer openLib.Close()

	oldGoogle, oldOL := googleBooksBase, openLibraryBase
	googleBooksBase = google.URL
	openLibraryBase = openLib.URL
	t.Cleanup(func() { googleBooksBase, openLibraryBase = oldGoogle, oldOL })
	bookInfoCache = sync.Map{}

	srv, _ := newTestServer(t)
	_, book := upload(t, srv, "way.epub", testEPUB(t))

	resp, err := srv.Client().Get(srv.URL + "/api/books/" + book.ID + "/info")
	if err != nil {
		t.Fatal(err)
	}
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("status = %d", resp.StatusCode)
	}
	var info bookInfoJSON
	decodeJSON(t, resp.Body, &info)
	if info.Title != "The Way of Kings" {
		t.Errorf("title = %q", info.Title)
	}
	if info.Description != "Epic." {
		t.Errorf("description = %q, want Google Books preferred", info.Description)
	}
	if info.PublishedYear != "2010" || info.PageCount != 1001 || info.ISBN13 != "9780765326355" {
		t.Errorf("unexpected merged fields: %+v", info)
	}
	if info.GoodreadsURL == "" || info.OpenLibraryURL == "" {
		t.Errorf("missing links: %+v", info)
	}

	// Second request must come from cache.
	resp2, err := srv.Client().Get(srv.URL + "/api/books/" + book.ID + "/info")
	if err != nil {
		t.Fatal(err)
	}
	resp2.Body.Close()
	if googleHits.Load() != 1 || olHits.Load() < 1 {
		t.Errorf("upstream hits google=%d ol=%d, want cached second response", googleHits.Load(), olHits.Load())
	}
	olAfterFirst := olHits.Load()
	resp3, err := srv.Client().Get(srv.URL + "/api/books/" + book.ID + "/info")
	if err != nil {
		t.Fatal(err)
	}
	resp3.Body.Close()
	if olHits.Load() != olAfterFirst {
		t.Errorf("expected no new OpenLibrary hits, got %d -> %d", olAfterFirst, olHits.Load())
	}
}

func TestBookInfoSingleflightAndPersistentCache(t *testing.T) {
	var googleHits atomic.Int32
	google := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		googleHits.Add(1)
		time.Sleep(100 * time.Millisecond)
		w.Header().Set("Content-Type", "application/json")
		_, _ = w.Write([]byte(`{"items":[{"volumeInfo":{"title":"The Way of Kings","authors":["Brandon Sanderson"],"description":"Epic.","publishedDate":"2010-08-31","publisher":"Tor","pageCount":1001}}]}`))
	}))
	defer google.Close()
	openLib := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		_, _ = w.Write([]byte(`{"docs":[{"title":"The Way of Kings","author_name":["Brandon Sanderson"],"first_publish_year":2010,"key":"/works/OL123W"}]}`))
	}))
	defer openLib.Close()

	oldGoogle, oldOL := googleBooksBase, openLibraryBase
	googleBooksBase = google.URL
	openLibraryBase = openLib.URL
	t.Cleanup(func() { googleBooksBase, openLibraryBase = oldGoogle, oldOL })
	bookInfoCache = sync.Map{}

	dir := t.TempDir()
	st, err := store.Open(dir)
	if err != nil {
		t.Fatal(err)
	}
	book := &store.Book{ID: "b1", Title: "The Way of Kings", Author: "Brandon Sanderson", Format: "pdf", Size: 1, Hash: "h1"}
	if err := st.Add(t.Context(), book); err != nil {
		t.Fatal(err)
	}
	srv := httptest.NewServer(New(st, frontend.Assets, 1<<20))

	var wg sync.WaitGroup
	errs := make(chan error, 8)
	for i := 0; i < 8; i++ {
		wg.Add(1)
		go func() {
			defer wg.Done()
			resp, err := http.Get(srv.URL + "/api/books/" + book.ID + "/info")
			if err != nil {
				errs <- err
				return
			}
			defer resp.Body.Close()
			if resp.StatusCode != http.StatusOK {
				errs <- &statusErr{resp.StatusCode}
			}
		}()
	}
	wg.Wait()
	close(errs)
	for err := range errs {
		t.Fatal(err)
	}
	if got := googleHits.Load(); got != 1 {
		t.Fatalf("concurrent google hits = %d, want 1", got)
	}
	srv.Close()
	if err := st.Close(); err != nil {
		t.Fatal(err)
	}

	// A new server process with an empty memory cache still serves the stored info.
	bookInfoCache = sync.Map{}
	st2, err := store.Open(dir)
	if err != nil {
		t.Fatal(err)
	}
	defer st2.Close()
	srv2 := httptest.NewServer(New(st2, frontend.Assets, 1<<20))
	defer srv2.Close()
	resp, err := http.Get(srv2.URL + "/api/books/" + book.ID + "/info")
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("status after restart = %d", resp.StatusCode)
	}
	var info bookInfoJSON
	decodeJSON(t, resp.Body, &info)
	if info.Title != "The Way of Kings" {
		t.Errorf("title after restart = %q", info.Title)
	}
	if got := googleHits.Load(); got != 1 {
		t.Errorf("google hits after restart = %d, want 1 (persistent cache)", got)
	}
}

type statusErr struct{ code int }

func (e *statusErr) Error() string { return http.StatusText(e.code) }

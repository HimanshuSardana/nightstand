package libgen

import (
	"context"
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync/atomic"
	"testing"
)

const searchPage = `<!doctype html><html><body>
<table id="tablelibgen">
  <tr><th>cover</th><th>title</th></tr>
  <tr>
    <td><img src="covers/1_small.jpg"></td>
    <td><a href="/file.php?id=1">Piranesi - Susanna Clarke</a></td>
    <td>Susanna Clarke</td>
    <td>Bloomsbury</td>
    <td>2020</td>
    <td>English</td>
    <td>245</td>
    <td><a href="/x">4 MB</a></td>
    <td>pdf</td>
    <td><a href="/ads.php?md5=abc123">GET</a></td>
  </tr>
  <tr>
    <td><a href="/file.php?id=2">The Craft of Research</a></td>
    <td>Wayne Booth</td>
    <td>Chicago</td>
    <td>2008</td>
    <td>English</td>
    <td>336</td>
    <td>2 MB</td>
    <td>epub</td>
    <td><a href="/ads.php?md5=def456">GET</a></td>
  </tr>
  <tr>
    <td><a href="/file.php?id=3">A Comic</a></td>
    <td>Someone</td>
    <td>-</td>
    <td>2001</td>
    <td>English</td>
    <td>20</td>
    <td>1 MB</td>
    <td>cbr</td>
    <td><a href="/ads.php?md5=ccc">GET</a></td>
  </tr>
</table>
</body></html>`

const detailPage = `<!doctype html><html><body>
<a href="/get.php?md5=abc123&amp;key=SECRET">GET</a>
</body></html>`

const bookBody = "%PDF-1.7\n1 0 obj\n<<>>\nendobj\ntrailer\n<<>>\n%%EOF\n"

func fakeLibrary(t *testing.T) *httptest.Server {
	t.Helper()
	mux := http.NewServeMux()
	mux.HandleFunc("/index.php", func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Query().Get("req") != "craft" {
			t.Errorf("query = %q, want craft", r.URL.Query().Get("req"))
		}
		if cookie, err := r.Cookie("covers"); err != nil || cookie.Value != "on" {
			t.Errorf("covers cookie missing: %v", err)
		}
		topics := r.URL.Query()["topics[]"]
		for _, want := range []string{"l", "f"} {
			found := false
			for _, topic := range topics {
				if topic == want {
					found = true
				}
			}
			if !found {
				t.Errorf("search topics = %v, missing %q (Fiction books live outside Libgen)", topics, want)
			}
		}
		_, _ = io.WriteString(w, searchPage)
	})
	mux.HandleFunc("/ads.php", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "text/html")
		_, _ = io.WriteString(w, detailPage)
	})
	mux.HandleFunc("/get.php", func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Query().Get("key") != "SECRET" || r.URL.Query().Get("md5") != "abc123" {
			t.Errorf("download asked for %q", r.URL.RawQuery)
		}
		if !strings.Contains(r.Header.Get("User-Agent"), "Mozilla") || r.Header.Get("Referer") == "" {
			t.Errorf("download lacks the headers the cdn wants")
		}
		w.Header().Set("Content-Type", "application/pdf")
		_, _ = io.WriteString(w, bookBody)
	})
	server := httptest.NewServer(mux)
	t.Cleanup(server.Close)
	return server
}

func clientFor(t *testing.T, server *httptest.Server) *Client {
	t.Helper()
	return &Client{
		Mirrors:  []string{server.URL},
		HTTP:     server.Client(),
		Download: server.Client(),
	}
}

func TestSearch(t *testing.T) {
	server := fakeLibrary(t)
	client := clientFor(t, server)

	results, err := client.Search(context.Background(), "craft", 1)
	if err != nil {
		t.Fatalf("Search: %v", err)
	}
	if len(results) != 2 {
		t.Fatalf("got %d results, want 2 (cbr dropped): %+v", len(results), results)
	}
	first := results[0]
	if first.Title != "Piranesi - Susanna Clarke" || first.Author != "Susanna Clarke" {
		t.Errorf("first = %+v", first)
	}
	if first.Format != "pdf" || first.MD5 != "abc123" || first.Size != "4 MB" {
		t.Errorf("first = %+v", first)
	}
	if !strings.HasSuffix(first.Mirror, "/ads.php?md5=abc123") {
		t.Errorf("mirror = %q", first.Mirror)
	}
	if results[1].Format != "epub" || results[1].Year != "2008" {
		t.Errorf("second = %+v", results[1])
	}
}

func TestSearchRejectsShortQueries(t *testing.T) {
	client := clientFor(t, fakeLibrary(t))
	if _, err := client.Search(context.Background(), "ab", 1); err == nil {
		t.Error("a two character query should be refused")
	}
}

func TestResolveAndOpen(t *testing.T) {
	server := fakeLibrary(t)
	client := clientFor(t, server)

	result := Result{Mirror: server.URL + "/ads.php?md5=abc123", MD5: "abc123", Format: "pdf"}
	download, err := client.Resolve(context.Background(), result)
	if err != nil {
		t.Fatalf("Resolve: %v", err)
	}
	if download != server.URL+"/get.php?md5=abc123&key=SECRET" {
		t.Fatalf("download = %q", download)
	}

	body, err := client.Open(context.Background(), download)
	if err != nil {
		t.Fatalf("Open: %v", err)
	}
	defer body.Close()
	data, err := io.ReadAll(body)
	if err != nil {
		t.Fatal(err)
	}
	if string(data) != bookBody {
		t.Errorf("body = %q", data[:min(len(data), 20)])
	}
}

func TestSearchFallsBackToNextMirror(t *testing.T) {
	broken := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		http.Error(w, "down", http.StatusServiceUnavailable)
	}))
	t.Cleanup(broken.Close)
	server := fakeLibrary(t)
	client := &Client{
		Mirrors:  []string{broken.URL, server.URL},
		HTTP:     server.Client(),
		Download: server.Client(),
	}

	results, err := client.Search(context.Background(), "craft", 1)
	if err != nil {
		t.Fatalf("Search: %v", err)
	}
	if len(results) != 2 {
		t.Fatalf("got %d results after fallback, want 2", len(results))
	}
}

func TestSearchReportsEveryFailedMirror(t *testing.T) {
	broken := func() *httptest.Server {
		server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
			http.Error(w, "down", http.StatusServiceUnavailable)
		}))
		t.Cleanup(server.Close)
		return server
	}
	first, second := broken(), broken()
	client := &Client{
		Mirrors:  []string{first.URL, second.URL},
		HTTP:     second.Client(),
		Download: second.Client(),
	}

	_, err := client.Search(context.Background(), "craft", 1)
	if err == nil {
		t.Fatal("Search succeeded with every mirror down")
	}
	for _, mirror := range client.Mirrors {
		if !strings.Contains(err.Error(), mirror) {
			t.Errorf("error %q does not name %s", err, mirror)
		}
	}
}

func TestAPISearchAndDownload(t *testing.T) {
	const apiBooks = `{"result":{"books":[
		{"id":"1","title":"Piranesi","author":["Susanna Clarke"],"year":2020,"language":"eng","fileExtension":"epub","fileSize":4194304},
		{"id":"2","title":"Dune","author":["Frank Herbert"],"year":1965,"language":"eng","fileExtension":"pdf","fileSize":2048000},
		{"id":"3","title":"A Comic","author":["Someone"],"year":2001,"language":"eng","fileExtension":"cbr","fileSize":1024}
	],"total":3},"isError":false}`

	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/api/search/by-params":
			if r.URL.Query().Get("query") != "piranesi" || r.URL.Query().Get("collection") != "libgen" {
				t.Errorf("search query = %q", r.URL.RawQuery)
			}
			if r.URL.Query().Get("from") != "100" {
				t.Errorf("from = %q, want 100 for page 2", r.URL.Query().Get("from"))
			}
			w.Header().Set("Content-Type", "application/json")
			_, _ = io.WriteString(w, apiBooks)
		case "/api/download":
			if r.URL.Query().Get("id") != "1" {
				t.Errorf("download id = %q", r.URL.Query().Get("id"))
			}
			w.Header().Set("Content-Type", "application/epub+zip")
			_, _ = io.WriteString(w, bookBody)
		default:
			http.NotFound(w, r)
		}
	}))
	t.Cleanup(server.Close)

	client := &Client{
		APIs:        []string{server.URL},
		APIDownload: server.URL,
		HTTP:        server.Client(),
		Download:    server.Client(),
	}
	results, err := client.Search(context.Background(), "piranesi", 2)
	if err != nil {
		t.Fatalf("Search: %v", err)
	}
	if len(results) != 2 {
		t.Fatalf("results = %+v", results)
	}
	first := results[0]
	if first.Title != "Piranesi" || first.Author != "Susanna Clarke" || first.Year != "2020" || first.Format != "epub" {
		t.Errorf("first = %+v", first)
	}
	if first.MD5 != "1" || first.Mirror != server.URL+"/api/download?id=1" || first.Size == "" {
		t.Errorf("first = %+v", first)
	}
	if results[1].Format != "pdf" || results[1].Year != "1965" {
		t.Errorf("second = %+v", results[1])
	}
	if !client.Allowed(first.Mirror) {
		t.Errorf("%q should be allowed", first.Mirror)
	}
	download, err := client.Resolve(context.Background(), first)
	if err != nil {
		t.Fatalf("Resolve: %v", err)
	}
	if download != first.Mirror {
		t.Errorf("download = %q, want %q", download, first.Mirror)
	}
	body, err := client.Open(context.Background(), download)
	if err != nil {
		t.Fatalf("Open: %v", err)
	}
	defer body.Close()
	data, err := io.ReadAll(body)
	if err != nil {
		t.Fatal(err)
	}
	if string(data) != bookBody {
		t.Errorf("body = %q", data)
	}
}

func TestAPISearchFallsBackToMirror(t *testing.T) {
	broken := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		http.Error(w, "down", http.StatusServiceUnavailable)
	}))
	t.Cleanup(broken.Close)
	server := fakeLibrary(t)
	client := &Client{
		APIs:     []string{broken.URL},
		Mirrors:  []string{server.URL},
		HTTP:     server.Client(),
		Download: server.Client(),
	}
	results, err := client.Search(context.Background(), "craft", 1)
	if err != nil {
		t.Fatalf("Search: %v", err)
	}
	if len(results) != 2 {
		t.Fatalf("got %d results after fallback, want 2", len(results))
	}
}

func TestAllowed(t *testing.T) {
	client := New()
	for _, url := range []string{
		"https://libgen.li/ads.php?md5=a",
		"https://libgen.bz/get.php?md5=a&key=b",
		"https://cdn.libgen.li/get.php?md5=a",
		"https://libgen.is/ads.php?md5=a",
		"https://libgen.rs/ads.php?md5=a",
		"https://libgen.st/ads.php?md5=a",
		"https://libgen.pw/api/search/by-params?query=dune",
		"https://libgen.download/api/download?id=1",
	} {
		if !client.Allowed(url) {
			t.Errorf("%q should be allowed", url)
		}
	}
	for _, url := range []string{
		"http://127.0.0.1/ads.php",
		"https://example.com/file.pdf",
		"file:///etc/passwd",
		"https://libgen.li.example.com/x",
	} {
		if client.Allowed(url) {
			t.Errorf("%q should be refused", url)
		}
	}
}

func min(a, b int) int {
	if a < b {
		return a
	}
	return b
}

func TestSearchIsCached(t *testing.T) {
	var hits int32
	library := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		atomic.AddInt32(&hits, 1)
		_, _ = io.WriteString(w, searchPage)
	}))
	t.Cleanup(library.Close)

	client := clientFor(t, library)
	for i := 0; i < 3; i++ {
		results, err := client.Search(context.Background(), "craft", 1)
		if err != nil {
			t.Fatalf("Search %d: %v", i, err)
		}
		if len(results) != 2 {
			t.Fatalf("results = %+v", results)
		}
	}
	if got := atomic.LoadInt32(&hits); got != 1 {
		t.Errorf("upstream search hits = %d, want 1", got)
	}
}

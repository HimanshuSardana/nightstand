package api

import (
	"archive/zip"
	"bufio"
	"bytes"
	"encoding/json"
	"io"
	"mime/multipart"
	"net/http"
	"net/http/httptest"
	"strconv"
	"strings"
	"testing"

	"nightstand/backend/internal/libgen"
	"nightstand/backend/internal/store"
	"nightstand/frontend"
)

const testCoverJPEG = "\xff\xd8\xff\xe0\x00\x10JFIF\x00\x01"

func testEPUB(t *testing.T) []byte {
	t.Helper()
	var buf bytes.Buffer
	zw := zip.NewWriter(&buf)
	write := func(name, body string) {
		w, err := zw.Create(name)
		if err != nil {
			t.Fatal(err)
		}
		if _, err := io.WriteString(w, body); err != nil {
			t.Fatal(err)
		}
	}
	write("mimetype", "application/epub+zip")
	write("META-INF/container.xml", `<?xml version="1.0"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
  <rootfiles><rootfile full-path="content.opf" media-type="application/oebps-package+xml"/></rootfiles>
</container>`)
	write("content.opf", `<?xml version="1.0"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:title>Piranesi</dc:title>
    <dc:creator>Susanna Clarke</dc:creator>
    <dc:description>The House.</dc:description>
    <meta name="cover" content="cover"/>
  </metadata>
  <manifest><item id="cover" href="cover.jpg" media-type="image/jpeg"/></manifest>
</package>`)
	write("cover.jpg", testCoverJPEG)
	if err := zw.Close(); err != nil {
		t.Fatal(err)
	}
	return buf.Bytes()
}

func decodeJSON(t *testing.T, r io.Reader, v any) {
	t.Helper()
	if err := json.NewDecoder(r).Decode(v); err != nil {
		t.Fatalf("decode json: %v", err)
	}
}

func closeBody(t *testing.T, res *http.Response) {
	t.Helper()
	if err := res.Body.Close(); err != nil {
		t.Errorf("close body: %v", err)
	}
}

func newTestServer(t *testing.T, options ...Option) (*httptest.Server, *store.Store) {
	t.Helper()
	st, err := store.Open(t.TempDir())
	if err != nil {
		t.Fatalf("store.Open: %v", err)
	}
	t.Cleanup(func() { st.Close() })
	srv := httptest.NewServer(New(st, frontend.Assets, 1<<20, options...))
	t.Cleanup(srv.Close)
	return srv, st
}

func upload(t *testing.T, srv *httptest.Server, name string, data []byte) (*http.Response, bookJSON) {
	t.Helper()
	var body bytes.Buffer
	mw := multipart.NewWriter(&body)
	part, err := mw.CreateFormFile("file", name)
	if err != nil {
		t.Fatal(err)
	}
	if _, err := part.Write(data); err != nil {
		t.Fatal(err)
	}
	if err := mw.Close(); err != nil {
		t.Fatal(err)
	}

	res, err := http.Post(srv.URL+"/api/books", mw.FormDataContentType(), &body)
	if err != nil {
		t.Fatal(err)
	}
	defer closeBody(t, res)
	var book bookJSON
	decodeJSON(t, res.Body, &book)
	return res, book
}

func do(t *testing.T, method, url string, payload any) *http.Response {
	t.Helper()
	var body io.Reader
	if payload != nil {
		data, err := json.Marshal(payload)
		if err != nil {
			t.Fatal(err)
		}
		body = bytes.NewReader(data)
	}
	req, err := http.NewRequest(method, url, body)
	if err != nil {
		t.Fatal(err)
	}
	if payload != nil {
		req.Header.Set("Content-Type", "application/json")
	}
	res, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	return res
}

func TestUploadListAndDelete(t *testing.T) {
	srv, st := newTestServer(t)

	res, book := upload(t, srv, "piranesi.epub", testEPUB(t))
	if res.StatusCode != http.StatusCreated {
		t.Fatalf("upload status = %d, want 201", res.StatusCode)
	}
	if book.ID == "" || book.Title != "Piranesi" || book.Author != "Susanna Clarke" {
		t.Fatalf("uploaded book = %+v", book)
	}
	if book.Description != "The House." {
		t.Errorf("description = %q", book.Description)
	}
	if book.CoverURL == "" {
		t.Error("expected a cover url")
	}
	if want := "/api/books/" + book.ID + "/file.epub"; book.FileURL != want {
		t.Errorf("file url = %q, want %q", book.FileURL, want)
	}

	// the same bytes again are rejected
	res, _ = upload(t, srv, "piranesi-copy.epub", testEPUB(t))
	if res.StatusCode != http.StatusConflict {
		t.Errorf("duplicate upload status = %d, want 409", res.StatusCode)
	}

	var books []bookJSON
	res = do(t, http.MethodGet, srv.URL+"/api/books", nil)
	decodeJSON(t, res.Body, &books)
	closeBody(t, res)
	if len(books) != 1 || books[0].ID != book.ID {
		t.Fatalf("list = %+v", books)
	}

	res = do(t, http.MethodGet, srv.URL+book.CoverURL, nil)
	if res.StatusCode != http.StatusOK || res.Header.Get("Content-Type") != "image/jpeg" {
		t.Errorf("cover status = %d, content type = %q", res.StatusCode, res.Header.Get("Content-Type"))
	}
	closeBody(t, res)

	res = do(t, http.MethodDelete, srv.URL+"/api/books/"+book.ID, nil)
	if res.StatusCode != http.StatusNoContent {
		t.Errorf("delete status = %d, want 204", res.StatusCode)
	}
	closeBody(t, res)
	if _, err := st.Get(t.Context(), book.ID); err == nil {
		t.Error("book still in store after delete")
	}
	res = do(t, http.MethodGet, srv.URL+"/api/books/"+book.ID, nil)
	if res.StatusCode != http.StatusNotFound {
		t.Errorf("get deleted book status = %d, want 404", res.StatusCode)
	}
	closeBody(t, res)
}

func TestUploadRejectsUnsupportedFile(t *testing.T) {
	srv, _ := newTestServer(t)
	res, _ := upload(t, srv, "notes.txt", []byte("just some text"))
	if res.StatusCode != http.StatusUnsupportedMediaType {
		t.Errorf("status = %d, want 415", res.StatusCode)
	}
}

func TestBookFileSupportsRanges(t *testing.T) {
	srv, _ := newTestServer(t)
	res, book := upload(t, srv, "piranesi.epub", testEPUB(t))
	closeBody(t, res)

	req, err := http.NewRequest(http.MethodGet, srv.URL+book.FileURL, nil)
	if err != nil {
		t.Fatal(err)
	}
	req.Header.Set("Range", "bytes=0-3")
	res, err = http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	defer closeBody(t, res)
	if res.StatusCode != http.StatusPartialContent {
		t.Fatalf("status = %d, want 206", res.StatusCode)
	}
	if got := res.Header.Get("Content-Type"); got != "application/epub+zip" {
		t.Errorf("content type = %q", got)
	}
	data, _ := io.ReadAll(res.Body)
	if string(data) != "PK\x03\x04" {
		t.Errorf("range body = %q", data)
	}
}

func TestMetadataAndProgress(t *testing.T) {
	srv, _ := newTestServer(t)
	res, book := upload(t, srv, "piranesi.epub", testEPUB(t))
	closeBody(t, res)

	res = do(t, http.MethodPatch, srv.URL+"/api/books/"+book.ID, map[string]string{
		"title":       "  Piranesi (illustrated)  ",
		"author":      "",
		"description": "A house of statues.",
	})
	if res.StatusCode != http.StatusOK {
		t.Fatalf("patch status = %d", res.StatusCode)
	}
	var patched bookJSON
	decodeJSON(t, res.Body, &patched)
	closeBody(t, res)
	if patched.Title != "Piranesi (illustrated)" || patched.Description != "A house of statues." {
		t.Errorf("patched = %+v", patched)
	}

	res = do(t, http.MethodPatch, srv.URL+"/api/books/"+book.ID, map[string]string{"title": "   "})
	if res.StatusCode != http.StatusBadRequest {
		t.Errorf("blank title status = %d, want 400", res.StatusCode)
	}
	closeBody(t, res)

	res = do(t, http.MethodPut, srv.URL+"/api/books/"+book.ID+"/progress", map[string]any{
		"location": map[string]string{"cfi": "epubcfi(/6/4!/4/2)"},
		"percent":  0.31,
	})
	if res.StatusCode != http.StatusOK {
		t.Fatalf("put progress status = %d", res.StatusCode)
	}
	var progress progressJSON
	decodeJSON(t, res.Body, &progress)
	closeBody(t, res)
	if progress.Percent != 0.31 || !strings.Contains(string(progress.Location), "epubcfi") {
		t.Errorf("progress = %+v (location %s)", progress, progress.Location)
	}

	var fetched bookJSON
	res = do(t, http.MethodGet, srv.URL+"/api/books/"+book.ID, nil)
	decodeJSON(t, res.Body, &fetched)
	closeBody(t, res)
	if fetched.Progress.Percent != 0.31 || len(fetched.Progress.Location) == 0 {
		t.Errorf("book progress = %+v", fetched.Progress)
	}

	res = do(t, http.MethodPut, srv.URL+"/api/books/"+book.ID+"/progress", map[string]any{
		"location": map[string]string{"page": "not a number"},
		"percent":  0.1,
	})
	closeBody(t, res)
	if res.StatusCode != http.StatusOK {
		t.Errorf("arbitrary json location status = %d, want 200", res.StatusCode)
	}

	res = do(t, http.MethodPut, srv.URL+"/api/books/nope/progress", map[string]any{"percent": 0.1})
	closeBody(t, res)
	if res.StatusCode != http.StatusNotFound {
		t.Errorf("progress on missing book status = %d, want 404", res.StatusCode)
	}
}

func TestUnknownAPIRouteIsJSON404(t *testing.T) {
	srv, _ := newTestServer(t)
	res := do(t, http.MethodGet, srv.URL+"/api/nope", nil)
	defer closeBody(t, res)
	if res.StatusCode != http.StatusNotFound {
		t.Errorf("status = %d, want 404", res.StatusCode)
	}
	if got := res.Header.Get("Content-Type"); !strings.HasPrefix(got, "application/json") {
		t.Errorf("content type = %q", got)
	}
}

func TestFrontendIsServed(t *testing.T) {
	srv, _ := newTestServer(t)
	for _, path := range []string{"/", "/app.css", "/app.js", "/reader.html", "/vendor/epubjs/epub.min.js"} {
		res, err := http.Get(srv.URL + path)
		if err != nil {
			t.Fatal(err)
		}
		if res.StatusCode != http.StatusOK {
			t.Errorf("%s status = %d, want 200", path, res.StatusCode)
		}
		closeBody(t, res)
	}

	// The shell is the app's entry point, not the bare library page.
	res, err := http.Get(srv.URL + "/")
	if err != nil {
		t.Fatal(err)
	}
	defer closeBody(t, res)
	body, err := io.ReadAll(res.Body)
	if err != nil {
		t.Fatal(err)
	}
	for _, want := range []string{"<title>Nightstand</title>", `id="tabs"`, `id="rail"`} {
		if !strings.Contains(string(body), want) {
			t.Errorf("the shell is missing %s", want)
		}
	}
}

func epubAnchor(cfi string) map[string]any {
	return map[string]any{"cfi": cfi}
}

func TestHighlightsCRUD(t *testing.T) {
	srv, _ := newTestServer(t)
	res, book := upload(t, srv, "piranesi.epub", testEPUB(t))
	closeBody(t, res)

	res = do(t, http.MethodPost, srv.URL+"/api/books/"+book.ID+"/highlights", map[string]any{
		"anchor": epubAnchor("epubcfi(/6/4!/4/2/1:0,/6/4!/4/2/1:8)"),
		"text":   "a statue",
	})
	if res.StatusCode != http.StatusCreated {
		t.Fatalf("create status = %d, want 201", res.StatusCode)
	}
	var created highlightJSON
	decodeJSON(t, res.Body, &created)
	closeBody(t, res)
	if created.ID == "" || created.Color != "yellow" || created.BookID != book.ID {
		t.Errorf("created = %+v", created)
	}

	var list []highlightJSON
	res = do(t, http.MethodGet, srv.URL+"/api/books/"+book.ID+"/highlights", nil)
	decodeJSON(t, res.Body, &list)
	closeBody(t, res)
	if len(list) != 1 || list[0].ID != created.ID || string(list[0].Anchor) == "" {
		t.Fatalf("list = %+v", list)
	}

	green := "green"
	note := "the faun"
	res = do(t, http.MethodPatch, srv.URL+"/api/highlights/"+created.ID, map[string]any{
		"color": green,
		"note":  note,
	})
	if res.StatusCode != http.StatusOK {
		t.Fatalf("patch status = %d", res.StatusCode)
	}
	var patched highlightJSON
	decodeJSON(t, res.Body, &patched)
	closeBody(t, res)
	if patched.Color != "green" || patched.Note != "the faun" {
		t.Errorf("patched = %+v", patched)
	}

	res = do(t, http.MethodDelete, srv.URL+"/api/highlights/"+created.ID, nil)
	if res.StatusCode != http.StatusNoContent {
		t.Errorf("delete status = %d, want 204", res.StatusCode)
	}
	closeBody(t, res)

	res = do(t, http.MethodGet, srv.URL+"/api/books/"+book.ID+"/highlights", nil)
	decodeJSON(t, res.Body, &list)
	closeBody(t, res)
	if len(list) != 0 {
		t.Errorf("list after delete = %+v", list)
	}
}

func TestHighlightValidation(t *testing.T) {
	srv, _ := newTestServer(t)
	res, book := upload(t, srv, "piranesi.epub", testEPUB(t))
	closeBody(t, res)
	highlights := srv.URL + "/api/books/" + book.ID + "/highlights"

	for name, body := range map[string]map[string]any{
		"cross chapter": {"anchor": epubAnchor("epubcfi(/6/4!/4/2/1:0,/6/6!/4/2/1:9)"), "text": "two chapters"},
		"no cfi":        {"anchor": map[string]any{"page": 2}, "text": "wrong format"},
		"bad colour":    {"anchor": epubAnchor("epubcfi(/6/4!/4/2/1:0,/6/4!/4/2/1:8)"), "color": "chartreuse"},
		"no anchor":     {"text": "nothing to anchor to"},
		"anchor scalar": {"anchor": "epubcfi(/6/4!/4/2/1:0)", "text": "not an object"},
	} {
		res := do(t, http.MethodPost, highlights, body)
		if res.StatusCode != http.StatusBadRequest {
			t.Errorf("%s: status = %d, want 400", name, res.StatusCode)
		}
		closeBody(t, res)
	}

	res = do(t, http.MethodPost, srv.URL+"/api/books/nope/highlights", map[string]any{
		"anchor": epubAnchor("epubcfi(/6/4!/4/2/1:0,/6/4!/4/2/1:8)"),
	})
	if res.StatusCode != http.StatusNotFound {
		t.Errorf("highlight on a missing book status = %d, want 404", res.StatusCode)
	}
	closeBody(t, res)

	res = do(t, http.MethodPatch, srv.URL+"/api/highlights/nope", map[string]any{"color": "blue"})
	if res.StatusCode != http.StatusNotFound {
		t.Errorf("patch of a missing highlight status = %d, want 404", res.StatusCode)
	}
	closeBody(t, res)
}

func TestPDFHighlightNeedsRects(t *testing.T) {
	srv, _ := newTestServer(t)
	res, book := upload(t, srv, "notes.pdf", []byte("%PDF-1.7\n1 0 obj\n<<>>\nendobj\ntrailer\n<<>>\n%%EOF\n"))
	closeBody(t, res)
	url := srv.URL + "/api/books/" + book.ID + "/highlights"

	res = do(t, http.MethodPost, url, map[string]any{"anchor": map[string]any{"page": 1}, "text": "no rects"})
	if res.StatusCode != http.StatusBadRequest {
		t.Errorf("anchor without rects status = %d, want 400", res.StatusCode)
	}
	closeBody(t, res)

	res = do(t, http.MethodPost, url, map[string]any{
		"anchor": map[string]any{"page": 2, "rects": []any{[]any{0.1, 0.2, 0.3, 0.05}}},
		"text":   "a sentence",
		"color":  "blue",
	})
	if res.StatusCode != http.StatusCreated {
		t.Errorf("valid pdf anchor status = %d, want 201", res.StatusCode)
	}
	closeBody(t, res)
}

func TestDeletingABookDeletesItsHighlights(t *testing.T) {
	srv, st := newTestServer(t)
	res, book := upload(t, srv, "piranesi.epub", testEPUB(t))
	closeBody(t, res)
	res = do(t, http.MethodPost, srv.URL+"/api/books/"+book.ID+"/highlights", map[string]any{
		"anchor": epubAnchor("epubcfi(/6/4!/4/2/1:0,/6/4!/4/2/1:8)"),
	})
	var created highlightJSON
	decodeJSON(t, res.Body, &created)
	closeBody(t, res)

	res = do(t, http.MethodDelete, srv.URL+"/api/books/"+book.ID, nil)
	closeBody(t, res)
	if _, err := st.GetHighlight(t.Context(), created.ID); err == nil {
		t.Error("highlight survived its book")
	}
}

func TestCFIRanges(t *testing.T) {
	for _, cfi := range []string{
		"epubcfi(/6/4!/4/2/1:0,/6/4!/4/2/1:42)",
		"epubcfi(/6/2!/4/6,/1:0,/1:30)",
		"epubcfi(/6/4!/4/2)",
		"not a cfi",
	} {
		if cfiSpansChapters(cfi) {
			t.Errorf("%q should stay inside one chapter", cfi)
		}
	}
	for _, cfi := range []string{
		"epubcfi(/6/4!/4/2/1:0,/6/6!/4/2/1:9)",
		"epubcfi(/6/2!/4/6,/1:0,/6/4!/4/2/1:5)",
	} {
		if !cfiSpansChapters(cfi) {
			t.Errorf("%q should be refused", cfi)
		}
	}
}

// A 1x1 PNG, so DetectContentType sees an image.
var pngPixel = []byte{
	0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0x00, 0x00, 0x00, 0x0d, 0x49, 0x48, 0x44, 0x52,
	0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01, 0x08, 0x06, 0x00, 0x00, 0x00, 0x1f, 0x15, 0xc4,
	0x89, 0x00, 0x00, 0x00, 0x0a, 0x49, 0x44, 0x41, 0x54, 0x78, 0x9c, 0x63, 0x00, 0x01, 0x00, 0x00,
	0x05, 0x00, 0x01, 0x0d, 0x0a, 0x2d, 0xb4, 0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4e, 0x44, 0xae,
	0x42, 0x60, 0x82,
}

func TestPutCover(t *testing.T) {
	srv, _ := newTestServer(t)
	res, book := upload(t, srv, "notes.pdf", []byte("%PDF-1.7\n1 0 obj\n<<>>\nendobj\ntrailer\n<<>>\n%%EOF\n"))
	closeBody(t, res)
	if book.CoverURL != "" {
		t.Fatalf("a PDF should start without a cover, got %q", book.CoverURL)
	}

	req, err := http.NewRequest(http.MethodPut, srv.URL+"/api/books/"+book.ID+"/cover", bytes.NewReader(pngPixel))
	if err != nil {
		t.Fatal(err)
	}
	req.Header.Set("Content-Type", "image/png")
	res, err = http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	if res.StatusCode != http.StatusOK {
		t.Fatalf("put cover status = %d, want 200", res.StatusCode)
	}
	var updated bookJSON
	decodeJSON(t, res.Body, &updated)
	closeBody(t, res)
	if updated.CoverURL != "/api/books/"+book.ID+"/cover" {
		t.Errorf("cover url = %q", updated.CoverURL)
	}

	res = do(t, http.MethodGet, srv.URL+updated.CoverURL, nil)
	if res.StatusCode != http.StatusOK || res.Header.Get("Content-Type") != "image/png" {
		t.Errorf("cover status = %d, type = %q", res.StatusCode, res.Header.Get("Content-Type"))
	}
	closeBody(t, res)

	req, err = http.NewRequest(http.MethodPut, srv.URL+"/api/books/"+book.ID+"/cover", bytes.NewReader([]byte("not an image")))
	if err != nil {
		t.Fatal(err)
	}
	res, err = http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	if res.StatusCode != http.StatusUnsupportedMediaType {
		t.Errorf("junk cover status = %d, want 415", res.StatusCode)
	}
	closeBody(t, res)

	req, err = http.NewRequest(http.MethodPut, srv.URL+"/api/books/nope/cover", bytes.NewReader(pngPixel))
	if err != nil {
		t.Fatal(err)
	}
	res, err = http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	if res.StatusCode != http.StatusNotFound {
		t.Errorf("cover on a missing book status = %d, want 404", res.StatusCode)
	}
	closeBody(t, res)
}

func TestSearchAndImport(t *testing.T) {
	library := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/index.php":
			w.Header().Set("Content-Type", "text/html")
			_, _ = w.Write([]byte(`<table id="tablelibgen"><tr>
				<td><a href="/file.php?id=7">Piranesi - Susanna Clarke</a></td>
				<td>Susanna Clarke</td><td>Bloomsbury</td><td>2020</td><td>English</td>
				<td>245</td><td><a href="/x">4 MB</a></td><td>pdf</td>
				<td><a href="/ads.php?md5=abc123">GET</a></td></tr></table>`))
		case "/ads.php":
			w.Header().Set("Content-Type", "text/html")
			_, _ = w.Write([]byte(`<a href="/get.php?md5=abc123&amp;key=K">GET</a>`))
		case "/get.php":
			w.Header().Set("Content-Type", "application/pdf")
			_, _ = w.Write([]byte("%PDF-1.7\n1 0 obj\n<<>>\nendobj\ntrailer\n<<>>\n%%EOF\n"))
		default:
			http.NotFound(w, r)
		}
	}))
	t.Cleanup(library.Close)

	srv, st := newTestServer(t, WithLibgen(&libgen.Client{
		Mirrors:  []string{library.URL},
		HTTP:     library.Client(),
		Download: library.Client(),
	}))

	res := do(t, http.MethodGet, srv.URL+"/api/search?q=piranesi", nil)
	if res.StatusCode != http.StatusOK {
		t.Fatalf("search status = %d", res.StatusCode)
	}
	var found struct {
		Results []libgen.Result `json:"results"`
	}
	decodeJSON(t, res.Body, &found)
	closeBody(t, res)
	if len(found.Results) != 1 || found.Results[0].MD5 != "abc123" {
		t.Fatalf("results = %+v", found.Results)
	}

	res = do(t, http.MethodPost, srv.URL+"/api/import", map[string]any{
		"mirror": library.URL + "/ads.php?md5=abc123",
		"md5":    "abc123",
		"title":  "Piranesi - Susanna Clarke",
		"format": "pdf",
	})
	if res.StatusCode != http.StatusCreated {
		t.Fatalf("import status = %d, want 201", res.StatusCode)
	}
	var book bookJSON
	decodeJSON(t, res.Body, &book)
	closeBody(t, res)
	if book.Format != "pdf" || book.Title == "" {
		t.Errorf("imported book = %+v", book)
	}
	if _, err := st.Get(t.Context(), book.ID); err != nil {
		t.Errorf("book not stored: %v", err)
	}

	// A client cannot make the server fetch an arbitrary host.
	res = do(t, http.MethodPost, srv.URL+"/api/import", map[string]any{
		"mirror": "http://169.254.169.254/latest/meta-data",
		"md5":    "abc123",
		"title":  "metadata",
		"format": "pdf",
	})
	if res.StatusCode != http.StatusBadRequest {
		t.Errorf("foreign mirror status = %d, want 400", res.StatusCode)
	}
	closeBody(t, res)

	res = do(t, http.MethodGet, srv.URL+"/api/search?q=ab", nil)
	if res.StatusCode != http.StatusBadGateway {
		t.Errorf("short query status = %d, want 502", res.StatusCode)
	}
	closeBody(t, res)
}

func TestImportStreamProgress(t *testing.T) {
	pdf := []byte("%PDF-1.7\n1 0 obj\n<<>>\nendobj\ntrailer\n<<>>\n%%EOF\n" + strings.Repeat("% padding\n", 5000))
	library := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/ads.php":
			w.Header().Set("Content-Type", "text/html")
			_, _ = w.Write([]byte(`<a href="/get.php?md5=abc123&amp;key=K">GET</a>`))
		case "/get.php":
			w.Header().Set("Content-Type", "application/pdf")
			w.Header().Set("Content-Length", strconv.Itoa(len(pdf)))
			_, _ = w.Write(pdf)
		default:
			http.NotFound(w, r)
		}
	}))
	t.Cleanup(library.Close)

	srv, _ := newTestServer(t, WithLibgen(&libgen.Client{
		Mirrors:  []string{library.URL},
		HTTP:     library.Client(),
		Download: library.Client(),
	}))
	res := do(t, http.MethodPost, srv.URL+"/api/import/stream", map[string]any{
		"mirror": library.URL + "/ads.php?md5=abc123",
		"md5":    "abc123",
		"title":  "Piranesi",
		"format": "pdf",
	})
	defer closeBody(t, res)
	if res.StatusCode != http.StatusOK {
		t.Fatalf("stream status = %d, want 200", res.StatusCode)
	}
	if ct := res.Header.Get("Content-Type"); !strings.HasPrefix(ct, "application/x-ndjson") {
		t.Errorf("content type = %q", ct)
	}
	var progressTotal, progressLoaded int64
	var doneBook bookJSON
	scanner := bufio.NewScanner(res.Body)
	for scanner.Scan() {
		var event struct {
			Type    string   `json:"type"`
			Loaded  int64    `json:"loaded"`
			Total   int64    `json:"total"`
			Message string   `json:"message"`
			Book    bookJSON `json:"book"`
		}
		if err := json.Unmarshal(scanner.Bytes(), &event); err != nil {
			t.Fatalf("event %q: %v", scanner.Text(), err)
		}
		switch event.Type {
		case "progress":
			progressLoaded = event.Loaded
			progressTotal = event.Total
		case "done":
			doneBook = event.Book
		case "error":
			t.Fatalf("stream error: %s", event.Message)
		}
	}
	if err := scanner.Err(); err != nil {
		t.Fatal(err)
	}
	if progressTotal != int64(len(pdf)) || progressLoaded != int64(len(pdf)) {
		t.Errorf("progress = %d/%d, want %d/%d", progressLoaded, progressTotal, len(pdf), len(pdf))
	}
	if doneBook.ID == "" || doneBook.Title == "" {
		t.Errorf("done book = %+v", doneBook)
	}
}

func TestCORS(t *testing.T) {
	srv, _ := newTestServer(t)

	req, err := http.NewRequest(http.MethodOptions, srv.URL+"/api/books", nil)
	if err != nil {
		t.Fatal(err)
	}
	req.Header.Set("Origin", "http://localhost:4000")
	req.Header.Set("Access-Control-Request-Method", "PUT")
	req.Header.Set("Access-Control-Request-Headers", "content-type")
	res, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	defer closeBody(t, res)
	if res.StatusCode != http.StatusNoContent {
		t.Errorf("preflight status = %d, want 204", res.StatusCode)
	}
	if got := res.Header.Get("Access-Control-Allow-Origin"); got != "*" {
		t.Errorf("allow origin = %q", got)
	}
	if got := res.Header.Get("Access-Control-Allow-Methods"); !strings.Contains(got, "PUT") {
		t.Errorf("allow methods = %q", got)
	}

	res = do(t, http.MethodGet, srv.URL+"/api/books", nil)
	defer closeBody(t, res)
	if got := res.Header.Get("Access-Control-Allow-Origin"); got != "*" {
		t.Errorf("a plain read lacks allow origin: %q", got)
	}
}

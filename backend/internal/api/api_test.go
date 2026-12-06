package api

import (
	"archive/zip"
	"bytes"
	"encoding/json"
	"io"
	"io/fs"
	"mime/multipart"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"nightstand/internal/store"
	"nightstand/internal/web"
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
  <manifest>
    <item id="cover" href="cover.jpg" media-type="image/jpeg"/>
    <item id="ch1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
  </manifest>
  <spine><itemref idref="ch1"/></spine>
</package>`)
	write("cover.jpg", testCoverJPEG)
	write("ch1.xhtml", `<html xmlns="http://www.w3.org/1999/xhtml"><body><h1>The Statue</h1><p>There is a statue of a faun.</p></body></html>`)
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

func newTestServer(t *testing.T) (*httptest.Server, *store.Store) {
	t.Helper()
	st, err := store.Open(t.TempDir())
	if err != nil {
		t.Fatalf("store.Open: %v", err)
	}
	t.Cleanup(func() { st.Close() })
	assets, err := fs.Sub(web.Assets, "assets")
	if err != nil {
		t.Fatalf("assets: %v", err)
	}
	srv := httptest.NewServer(New(st, assets, 1<<20))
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

func TestPDFViewerIsServed(t *testing.T) {
	srv, _ := newTestServer(t)
	for _, path := range []string{"/pdf.html", "/pdf.js", "/vendor/pdfjs/pdf.min.mjs"} {
		res, err := http.Get(srv.URL + path)
		if err != nil {
			t.Fatal(err)
		}
		if res.StatusCode != http.StatusOK {
			t.Errorf("%s status = %d, want 200", path, res.StatusCode)
		}
		closeBody(t, res)
	}

	res, err := http.Get(srv.URL + "/")
	if err != nil {
		t.Fatal(err)
	}
	defer closeBody(t, res)
	if res.StatusCode != http.StatusNotFound {
		t.Errorf("library route status = %d, want 404 (the app serves it)", res.StatusCode)
	}
}

func TestRawUpload(t *testing.T) {
	srv, _ := newTestServer(t)
	epub := testEPUB(t)
	req, err := http.NewRequest(http.MethodPost, srv.URL+"/api/books", bytes.NewReader(epub))
	if err != nil {
		t.Fatal(err)
	}
	req.Header.Set("Content-Type", "application/epub+zip")
	req.Header.Set("X-Filename", "piranesi.epub")
	res, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	if res.StatusCode != http.StatusCreated {
		t.Fatalf("status = %d, want 201", res.StatusCode)
	}
	var book bookJSON
	decodeJSON(t, res.Body, &book)
	closeBody(t, res)
	if book.Title != "Piranesi" || book.Format != "epub" {
		t.Errorf("book = %+v", book)
	}

	unfiled, err := http.Post(srv.URL+"/api/books", "application/epub+zip", bytes.NewReader(epub))
	if err != nil {
		t.Fatal(err)
	}
	defer closeBody(t, unfiled)
	if unfiled.StatusCode != http.StatusBadRequest {
		t.Errorf("upload without a name status = %d, want 400", unfiled.StatusCode)
	}
}

func TestBookContent(t *testing.T) {
	srv, _ := newTestServer(t)
	res, book := upload(t, srv, "piranesi.epub", testEPUB(t))
	closeBody(t, res)

	res = do(t, http.MethodGet, srv.URL+"/api/books/"+book.ID+"/content", nil)
	if res.StatusCode != http.StatusOK {
		t.Fatalf("status = %d, want 200", res.StatusCode)
	}
	var content struct {
		Format   string `json:"format"`
		Chapters []struct {
			Index    int    `json:"index"`
			Title    string `json:"title"`
			Markdown string `json:"markdown"`
		} `json:"chapters"`
	}
	decodeJSON(t, res.Body, &content)
	closeBody(t, res)
	if content.Format != "epub" || len(content.Chapters) != 1 {
		t.Fatalf("content = %+v", content)
	}
	if content.Chapters[0].Title != "The Statue" {
		t.Errorf("chapter title = %q", content.Chapters[0].Title)
	}
	if !strings.Contains(content.Chapters[0].Markdown, "statue of a faun") {
		t.Errorf("chapter markdown = %q", content.Chapters[0].Markdown)
	}
}

func TestCORSPreflight(t *testing.T) {
	srv, _ := newTestServer(t)
	req, err := http.NewRequest(http.MethodOptions, srv.URL+"/api/books/xyz/progress", nil)
	if err != nil {
		t.Fatal(err)
	}
	req.Header.Set("Origin", "http://localhost:8765")
	req.Header.Set("Access-Control-Request-Method", "PUT")
	res, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	defer closeBody(t, res)
	if res.StatusCode != http.StatusNoContent {
		t.Errorf("status = %d, want 204", res.StatusCode)
	}
	if got := res.Header.Get("Access-Control-Allow-Origin"); got != "*" {
		t.Errorf("allow origin = %q", got)
	}
	if got := res.Header.Get("Access-Control-Allow-Methods"); !strings.Contains(got, "PUT") {
		t.Errorf("allow methods = %q", got)
	}
}

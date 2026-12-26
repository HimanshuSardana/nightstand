package api

import (
	"bytes"
	"io"
	"mime/multipart"
	"net/http"
	"net/url"
	"testing"
)

func uploadPaperFile(t *testing.T, srvURL string, fields map[string]string, name string, data []byte) (*http.Response, paperJSON) {
	t.Helper()
	var body bytes.Buffer
	mw := multipart.NewWriter(&body)
	for k, v := range fields {
		if err := mw.WriteField(k, v); err != nil {
			t.Fatal(err)
		}
	}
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
	res, err := http.Post(srvURL+"/api/papers", mw.FormDataContentType(), &body)
	if err != nil {
		t.Fatal(err)
	}
	defer closeBody(t, res)
	var paper paperJSON
	decodeJSON(t, res.Body, &paper)
	return res, paper
}

func TestPapersUploadFileListPatchDelete(t *testing.T) {
	srv, st := newTestServer(t)
	pdf := []byte("%PDF-1.4\nhello paper\n")
	res, paper := uploadPaperFile(t, srv.URL, map[string]string{
		"id":        "hep-th/9901001",
		"title":     "A Paper",
		"authors":   "A. Author, B. Author",
		"summary":   "An abstract.",
		"published": "1 Jan 2000",
		"absUrl":    "https://arxiv.org/abs/hep-th/9901001",
		"pdfUrl":    "https://arxiv.org/pdf/hep-th/9901001",
	}, "paper.pdf", pdf)
	if res.StatusCode != http.StatusCreated {
		t.Fatalf("upload status = %d, want 201", res.StatusCode)
	}
	if paper.ID != "hep-th/9901001" || paper.Title != "A Paper" || paper.Authors != "A. Author, B. Author" {
		t.Fatalf("uploaded paper = %+v", paper)
	}
	if paper.FileURL != "/api/papers/hep-th%2F9901001/file" {
		t.Errorf("fileUrl = %q", paper.FileURL)
	}

	var papers []paperJSON
	res = do(t, http.MethodGet, srv.URL+"/api/papers", nil)
	decodeJSON(t, res.Body, &papers)
	closeBody(t, res)
	if len(papers) != 1 || papers[0].ID != paper.ID {
		t.Fatalf("papers = %+v", papers)
	}

	res = do(t, http.MethodGet, srv.URL+paper.FileURL, nil)
	if res.StatusCode != http.StatusOK || res.Header.Get("Content-Type") != "application/pdf" {
		t.Fatalf("file status = %d, content type = %q", res.StatusCode, res.Header.Get("Content-Type"))
	}
	got, err := io.ReadAll(res.Body)
	closeBody(t, res)
	if err != nil {
		t.Fatal(err)
	}
	if !bytes.Equal(got, pdf) {
		t.Errorf("file body = %q", got)
	}

	res = do(t, http.MethodPatch, srv.URL+"/api/papers/"+url.PathEscape(paper.ID), map[string]string{
		"title":   "Renamed Paper",
		"authors": "C. Author",
	})
	if res.StatusCode != http.StatusOK {
		t.Fatalf("patch status = %d", res.StatusCode)
	}
	var patched paperJSON
	decodeJSON(t, res.Body, &patched)
	closeBody(t, res)
	if patched.Title != "Renamed Paper" || patched.Authors != "C. Author" {
		t.Errorf("patched = %+v", patched)
	}

	res, replaced := uploadPaperFile(t, srv.URL, map[string]string{"id": paper.ID, "title": "Renamed Paper"}, "paper.pdf", []byte("%PDF-1.4\nsecond\n"))
	if res.StatusCode != http.StatusCreated {
		t.Fatalf("replace status = %d", res.StatusCode)
	}
	if replaced.Title != "Renamed Paper" || replaced.Size != int64(len("%PDF-1.4\nsecond\n")) {
		t.Errorf("replaced = %+v", replaced)
	}
	res = do(t, http.MethodGet, srv.URL+"/api/papers", nil)
	decodeJSON(t, res.Body, &papers)
	closeBody(t, res)
	if len(papers) != 1 {
		t.Fatalf("list after replace = %+v", papers)
	}

	res = do(t, http.MethodDelete, srv.URL+"/api/papers/"+url.PathEscape(paper.ID), nil)
	if res.StatusCode != http.StatusNoContent {
		t.Errorf("delete status = %d, want 204", res.StatusCode)
	}
	closeBody(t, res)
	if _, err := st.GetPaper(t.Context(), paper.ID); err == nil {
		t.Error("paper still in store after delete")
	}
	res = do(t, http.MethodGet, srv.URL+paper.FileURL, nil)
	if res.StatusCode != http.StatusNotFound {
		t.Errorf("deleted paper file status = %d, want 404", res.StatusCode)
	}
	closeBody(t, res)
}

func TestPaperUploadValidation(t *testing.T) {
	srv, _ := newTestServer(t)
	res, _ := uploadPaperFile(t, srv.URL, map[string]string{"title": "No id"}, "paper.pdf", []byte("%PDF-1.4\n"))
	if res.StatusCode != http.StatusBadRequest {
		t.Errorf("missing id status = %d, want 400", res.StatusCode)
	}
	var body bytes.Buffer
	mw := multipart.NewWriter(&body)
	if err := mw.WriteField("id", "1234.5678"); err != nil {
		t.Fatal(err)
	}
	_ = mw.Close()
	res, err := http.Post(srv.URL+"/api/papers", mw.FormDataContentType(), &body)
	if err != nil {
		t.Fatal(err)
	}
	closeBody(t, res)
	if res.StatusCode != http.StatusBadRequest {
		t.Errorf("missing file status = %d, want 400", res.StatusCode)
	}
}

func TestFeedsCRUD(t *testing.T) {
	srv, _ := newTestServer(t)

	res := do(t, http.MethodGet, srv.URL+"/api/feeds", nil)
	var feeds []feedJSON
	decodeJSON(t, res.Body, &feeds)
	closeBody(t, res)
	if len(feeds) != 0 {
		t.Fatalf("initial feeds = %+v", feeds)
	}

	res = do(t, http.MethodPost, srv.URL+"/api/feeds", map[string]any{
		"url":        "https://example.com/feed.xml",
		"title":      "Example",
		"scrapeFull": true,
	})
	if res.StatusCode != http.StatusCreated {
		t.Fatalf("create feed status = %d, want 201", res.StatusCode)
	}
	var feed feedJSON
	decodeJSON(t, res.Body, &feed)
	closeBody(t, res)
	if feed.URL != "https://example.com/feed.xml" || feed.Title != "Example" || !feed.ScrapeFull {
		t.Errorf("created feed = %+v", feed)
	}

	res = do(t, http.MethodPost, srv.URL+"/api/feeds", map[string]any{
		"url":   "https://example.com/feed.xml",
		"title": "Example Renamed",
	})
	closeBody(t, res)
	if res.StatusCode != http.StatusCreated {
		t.Fatalf("upsert feed status = %d", res.StatusCode)
	}

	scrape := false
	res = do(t, http.MethodPatch, srv.URL+"/api/feeds", map[string]any{
		"url":        "https://example.com/feed.xml",
		"title":      "Patched",
		"scrapeFull": scrape,
	})
	if res.StatusCode != http.StatusOK {
		t.Fatalf("patch feed status = %d", res.StatusCode)
	}
	decodeJSON(t, res.Body, &feed)
	closeBody(t, res)
	if feed.Title != "Patched" || feed.ScrapeFull {
		t.Errorf("patched feed = %+v", feed)
	}

	res = do(t, http.MethodGet, srv.URL+"/api/feeds", nil)
	decodeJSON(t, res.Body, &feeds)
	closeBody(t, res)
	if len(feeds) != 1 || feeds[0].Title != "Patched" {
		t.Fatalf("feeds = %+v", feeds)
	}

	res = do(t, http.MethodDelete, srv.URL+"/api/feeds?url="+url.QueryEscape(feed.URL), nil)
	if res.StatusCode != http.StatusNoContent {
		t.Errorf("delete feed status = %d, want 204", res.StatusCode)
	}
	closeBody(t, res)

	res = do(t, http.MethodDelete, srv.URL+"/api/feeds?url="+url.QueryEscape(feed.URL), nil)
	closeBody(t, res)
	if res.StatusCode != http.StatusNotFound {
		t.Errorf("delete missing feed status = %d, want 404", res.StatusCode)
	}

	res = do(t, http.MethodPatch, srv.URL+"/api/feeds", map[string]any{"url": "https://missing.example/feed", "title": "x"})
	closeBody(t, res)
	if res.StatusCode != http.StatusNotFound {
		t.Errorf("patch missing feed status = %d, want 404", res.StatusCode)
	}
}

func TestFeedValidation(t *testing.T) {
	srv, _ := newTestServer(t)
	res := do(t, http.MethodPost, srv.URL+"/api/feeds", map[string]any{"url": "  "})
	closeBody(t, res)
	if res.StatusCode != http.StatusBadRequest {
		t.Errorf("blank url status = %d, want 400", res.StatusCode)
	}
	res = do(t, http.MethodDelete, srv.URL+"/api/feeds", nil)
	closeBody(t, res)
	if res.StatusCode != http.StatusBadRequest {
		t.Errorf("delete without url status = %d, want 400", res.StatusCode)
	}
}

func TestFeedReads(t *testing.T) {
	srv, _ := newTestServer(t)

	res := do(t, http.MethodGet, srv.URL+"/api/feeds/read", nil)
	if res.StatusCode != http.StatusOK {
		t.Fatalf("list reads status = %d", res.StatusCode)
	}
	var reads feedReadsJSON
	decodeJSON(t, res.Body, &reads)
	closeBody(t, res)
	if reads.Links == nil || len(reads.Links) != 0 {
		t.Fatalf("initial reads = %+v", reads)
	}

	res = do(t, http.MethodPut, srv.URL+"/api/feeds/read", map[string]any{
		"links": []string{"https://example.com/a", "https://example.com/b", "https://example.com/a", "  "},
	})
	if res.StatusCode != http.StatusOK {
		t.Fatalf("mark reads status = %d", res.StatusCode)
	}
	decodeJSON(t, res.Body, &reads)
	closeBody(t, res)
	if len(reads.Links) != 2 {
		t.Fatalf("marked reads = %+v", reads)
	}

	res = do(t, http.MethodGet, srv.URL+"/api/feeds/read", nil)
	decodeJSON(t, res.Body, &reads)
	closeBody(t, res)
	seen := map[string]bool{}
	for _, link := range reads.Links {
		seen[link] = true
	}
	if len(reads.Links) != 2 || !seen["https://example.com/a"] || !seen["https://example.com/b"] {
		t.Fatalf("reads after mark = %+v", reads)
	}

	res = do(t, http.MethodPut, srv.URL+"/api/feeds/read", map[string]any{
		"links": []string{"https://example.com/c"},
	})
	decodeJSON(t, res.Body, &reads)
	closeBody(t, res)
	if len(reads.Links) != 3 {
		t.Fatalf("merged reads = %+v", reads)
	}

	res = do(t, http.MethodGet, srv.URL+"/api/feeds/read", nil)
	decodeJSON(t, res.Body, &reads)
	closeBody(t, res)
	if len(reads.Links) != 3 {
		t.Fatalf("cached reads after merge = %+v", reads)
	}
}

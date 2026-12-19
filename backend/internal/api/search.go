package api

import (
	"encoding/json"
	"errors"
	"log"
	"net/http"
	"strconv"
	"strings"
	"time"

	"nightstand/backend/internal/libgen"
)

func (s *Server) searchBooks(w http.ResponseWriter, r *http.Request) {
	query := r.URL.Query().Get("q")
	page := 1
	if raw := r.URL.Query().Get("page"); raw != "" {
		if parsed, err := strconv.Atoi(raw); err == nil && parsed > 0 {
			page = parsed
		}
	}
	results, err := s.libgen.Search(r.Context(), query, page)
	if err != nil {
		writeError(w, http.StatusBadGateway, "the library could not be searched: "+err.Error())
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"page": page, "results": results})
}

type importRequest struct {
	Mirror string `json:"mirror"`
	MD5    string `json:"md5"`
	Title  string `json:"title"`
	Author string `json:"author"`
	Format string `json:"format"`
}

func (s *Server) decodeImportRequest(w http.ResponseWriter, r *http.Request) (importRequest, bool) {
	var body importRequest
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 16<<10)).Decode(&body); err != nil {
		writeError(w, http.StatusBadRequest, "invalid json body")
		return body, false
	}
	if !s.libgen.Allowed(body.Mirror) {
		writeError(w, http.StatusBadRequest, "that is not a library mirror")
		return body, false
	}
	if strings.TrimSpace(body.MD5) == "" {
		writeError(w, http.StatusBadRequest, "the result has no md5")
		return body, false
	}
	format := strings.ToLower(strings.TrimSpace(body.Format))
	if format != "pdf" && format != "epub" {
		writeError(w, http.StatusBadRequest, "only PDF and EPUB can be imported")
		return body, false
	}
	body.Format = format
	if strings.TrimSpace(body.Title) == "" {
		body.Title = "book"
	}
	return body, true
}

// importBook resolves a search result's download and files it like an upload:
// the server fetches it, so no bytes pass through the browser.
func (s *Server) importBook(w http.ResponseWriter, r *http.Request) {
	body, ok := s.decodeImportRequest(w, r)
	if !ok {
		return
	}
	download, err := s.libgen.Resolve(r.Context(), libgen.Result{
		Mirror: body.Mirror,
		MD5:    body.MD5,
		Format: body.Format,
	})
	if err != nil {
		writeError(w, http.StatusBadGateway, "the download could not be found: "+err.Error())
		return
	}
	if !s.libgen.Allowed(download) {
		writeError(w, http.StatusBadGateway, "the download points somewhere unexpected")
		return
	}
	stream, err := s.libgen.Open(r.Context(), download)
	if err != nil {
		writeError(w, http.StatusBadGateway, "the download could not be started: "+err.Error())
		return
	}
	defer func() { _ = stream.Close() }()

	book, err := s.saveUploadBook(r, stream, importName(body.Title, body.Format), -1, nil)
	if err != nil {
		s.writeUploadError(w, err)
		return
	}
	writeJSON(w, http.StatusCreated, newBookJSON(book))
}

// importBookStream is importBook as newline-delimited JSON progress events:
// {"type":"progress","loaded":...,"total":...}, then {"type":"done","book":...}
// or {"type":"error","message":"..."}.
func (s *Server) importBookStream(w http.ResponseWriter, r *http.Request) {
	body, ok := s.decodeImportRequest(w, r)
	if !ok {
		return
	}
	download, err := s.libgen.Resolve(r.Context(), libgen.Result{
		Mirror: body.Mirror,
		MD5:    body.MD5,
		Format: body.Format,
	})
	if err != nil {
		writeError(w, http.StatusBadGateway, "the download could not be found: "+err.Error())
		return
	}
	if !s.libgen.Allowed(download) {
		writeError(w, http.StatusBadGateway, "the download points somewhere unexpected")
		return
	}
	stream, total, err := s.libgen.OpenWithSize(r.Context(), download)
	if err != nil {
		writeError(w, http.StatusBadGateway, "the download could not be started: "+err.Error())
		return
	}
	defer func() { _ = stream.Close() }()

	w.Header().Set("Content-Type", "application/x-ndjson; charset=utf-8")
	w.Header().Set("Cache-Control", "no-store")
	w.WriteHeader(http.StatusOK)
	flusher, _ := w.(http.Flusher)
	lastEvent := time.Now().Add(-time.Second)
	emit := func(event map[string]any) {
		data, err := json.Marshal(event)
		if err != nil {
			return
		}
		_, _ = w.Write(append(data, '\n'))
		if flusher != nil {
			flusher.Flush()
		}
	}
	emit(map[string]any{"type": "progress", "loaded": int64(0), "total": total})
	book, err := s.saveUploadBook(r, stream, importName(body.Title, body.Format), total, func(loaded, total int64) {
		if loaded < total && time.Since(lastEvent) < 75*time.Millisecond {
			return
		}
		lastEvent = time.Now()
		emit(map[string]any{"type": "progress", "loaded": loaded, "total": total})
	})
	if err != nil {
		var ue *uploadHTTPError
		if errors.As(err, &ue) {
			emit(map[string]any{"type": "error", "message": ue.message})
		} else {
			log.Printf("import stream: %v", err)
			emit(map[string]any{"type": "error", "message": "internal error"})
		}
		return
	}
	emit(map[string]any{"type": "done", "book": newBookJSON(book)})
}

// importName is the file the shelf sees. It only decides the fallback title and
// extension; the book's real name comes from its metadata.
func importName(title, format string) string {
	replacer := strings.NewReplacer("/", "-", "\\", "-", "\x00", "")
	safe := strings.TrimSpace(replacer.Replace(title))
	if safe == "" {
		safe = "book"
	}
	if len(safe) > 120 {
		safe = safe[:120]
	}
	return safe + "." + format
}

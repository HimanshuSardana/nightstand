package api

import (
	"encoding/json"
	"net/http"
	"strconv"
	"strings"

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

// importBook resolves a search result's download and files it like an upload:
// the server fetches it, so no bytes pass through the browser.
func (s *Server) importBook(w http.ResponseWriter, r *http.Request) {
	var body struct {
		Mirror string `json:"mirror"`
		MD5    string `json:"md5"`
		Title  string `json:"title"`
		Author string `json:"author"`
		Format string `json:"format"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 16<<10)).Decode(&body); err != nil {
		writeError(w, http.StatusBadRequest, "invalid json body")
		return
	}
	if !s.libgen.Allowed(body.Mirror) {
		writeError(w, http.StatusBadRequest, "that is not a library mirror")
		return
	}
	if strings.TrimSpace(body.MD5) == "" {
		writeError(w, http.StatusBadRequest, "the result has no md5")
		return
	}
	format := strings.ToLower(strings.TrimSpace(body.Format))
	if format != "pdf" && format != "epub" {
		writeError(w, http.StatusBadRequest, "only PDF and EPUB can be imported")
		return
	}
	title := strings.TrimSpace(body.Title)
	if title == "" {
		title = "book"
	}

	download, err := s.libgen.Resolve(r.Context(), libgen.Result{
		Mirror: body.Mirror,
		MD5:    body.MD5,
		Format: format,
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

	s.saveUpload(w, r, stream, importName(title, format))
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

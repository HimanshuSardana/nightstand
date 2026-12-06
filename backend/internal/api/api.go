// Package api exposes the nightstand HTTP API and the embedded frontend.
package api

import (
	"crypto/rand"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"io/fs"
	"log"
	"mime/multipart"
	"net/http"
	"os"
	"path/filepath"
	"strings"

	"nightstand/internal/ebook"
	"nightstand/internal/store"
)

const maxLocationBytes = 8 << 10

type Server struct {
	store     *store.Store
	web       fs.FS
	maxUpload int64
}

func New(st *store.Store, web fs.FS, maxUpload int64) http.Handler {
	s := &Server{store: st, web: web, maxUpload: maxUpload}
	mux := http.NewServeMux()
	mux.HandleFunc("GET /api/books", s.listBooks)
	mux.HandleFunc("POST /api/books", s.uploadBook)
	mux.HandleFunc("GET /api/books/{id}", s.getBook)
	mux.HandleFunc("PATCH /api/books/{id}", s.updateBook)
	mux.HandleFunc("DELETE /api/books/{id}", s.deleteBook)
	// epub.js and pdf.js both pick their loader from the URL extension, so the
	// file route carries one (file.epub, file.pdf).
	mux.HandleFunc("GET /api/books/{id}/{name}", s.bookFile)
	mux.HandleFunc("GET /api/books/{id}/cover", s.bookCover)
	mux.HandleFunc("GET /api/books/{id}/content", s.bookContent)
	mux.HandleFunc("GET /api/books/{id}/progress", s.getProgress)
	mux.HandleFunc("PUT /api/books/{id}/progress", s.putProgress)
	for _, method := range []string{"GET", "POST", "PUT", "PATCH", "DELETE"} {
		mux.HandleFunc(method+" /api/", func(w http.ResponseWriter, r *http.Request) {
			writeError(w, http.StatusNotFound, "not found")
		})
	}
	mux.HandleFunc("GET /{$}", func(w http.ResponseWriter, r *http.Request) {
		writeError(w, http.StatusNotFound, "the nightstand app does not live here; only the api does")
	})
	mux.Handle("GET /", http.FileServerFS(s.web))
	return withCORS(mux)
}

// withCORS lets the Exact app (a different origin on the web, and a native
// app with no origin at all) read and write the api. There are no credentials,
// so any origin may.
func withCORS(h http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		header := w.Header()
		header.Set("Access-Control-Allow-Origin", "*")
		if r.Method == http.MethodOptions && r.Header.Get("Access-Control-Request-Method") != "" {
			header.Set("Access-Control-Allow-Methods", "GET, POST, PATCH, PUT, DELETE, OPTIONS")
			header.Set("Access-Control-Allow-Headers", "Content-Type, X-Filename")
			header.Set("Access-Control-Max-Age", "600")
			w.WriteHeader(http.StatusNoContent)
			return
		}
		h.ServeHTTP(w, r)
	})
}

type progressJSON struct {
	Location  json.RawMessage `json:"location,omitempty"`
	Percent   float64         `json:"percent"`
	UpdatedAt string          `json:"updatedAt,omitempty"`
}

type bookJSON struct {
	ID          string       `json:"id"`
	Title       string       `json:"title"`
	Author      string       `json:"author"`
	Description string       `json:"description"`
	Format      string       `json:"format"`
	Size        int64        `json:"size"`
	CoverURL    string       `json:"coverUrl,omitempty"`
	FileURL     string       `json:"fileUrl"`
	CreatedAt   string       `json:"createdAt"`
	UpdatedAt   string       `json:"updatedAt"`
	Progress    progressJSON `json:"progress"`
}

func newBookJSON(b store.Book) bookJSON {
	out := bookJSON{
		ID:          b.ID,
		Title:       b.Title,
		Author:      b.Author,
		Description: b.Description,
		Format:      b.Format,
		Size:        b.Size,
		FileURL:     "/api/books/" + b.ID + "/file." + b.Format,
		CreatedAt:   b.CreatedAt.Format("2006-01-02T15:04:05Z07:00"),
		UpdatedAt:   b.UpdatedAt.Format("2006-01-02T15:04:05Z07:00"),
		Progress:    progressJSON{Percent: b.Progress.Percent},
	}
	if b.CoverMIME != "" {
		out.CoverURL = "/api/books/" + b.ID + "/cover"
	}
	if json.Valid([]byte(b.Progress.Location)) {
		out.Progress.Location = json.RawMessage(b.Progress.Location)
	}
	if !b.Progress.UpdatedAt.IsZero() {
		out.Progress.UpdatedAt = b.Progress.UpdatedAt.Format("2006-01-02T15:04:05Z07:00")
	}
	return out
}

func (s *Server) listBooks(w http.ResponseWriter, r *http.Request) {
	books, err := s.store.List(r.Context())
	if err != nil {
		s.fail(w, err)
		return
	}
	out := make([]bookJSON, 0, len(books))
	for _, b := range books {
		out = append(out, newBookJSON(b))
	}
	writeJSON(w, http.StatusOK, out)
}

func (s *Server) getBook(w http.ResponseWriter, r *http.Request) {
	b, err := s.store.Get(r.Context(), r.PathValue("id"))
	if err != nil {
		s.fail(w, err)
		return
	}
	writeJSON(w, http.StatusOK, newBookJSON(b))
}

func (s *Server) updateBook(w http.ResponseWriter, r *http.Request) {
	var body struct {
		Title       *string `json:"title"`
		Author      *string `json:"author"`
		Description *string `json:"description"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 64<<10)).Decode(&body); err != nil {
		writeError(w, http.StatusBadRequest, "invalid json body")
		return
	}
	b, err := s.store.Get(r.Context(), r.PathValue("id"))
	if err != nil {
		s.fail(w, err)
		return
	}
	if body.Title != nil {
		title := strings.TrimSpace(*body.Title)
		if title == "" {
			writeError(w, http.StatusBadRequest, "title cannot be empty")
			return
		}
		b.Title = title
	}
	if body.Author != nil {
		b.Author = strings.TrimSpace(*body.Author)
	}
	if body.Description != nil {
		b.Description = strings.TrimSpace(*body.Description)
	}
	updated, err := s.store.UpdateMeta(r.Context(), b.ID, b.Title, b.Author, b.Description)
	if err != nil {
		s.fail(w, err)
		return
	}
	writeJSON(w, http.StatusOK, newBookJSON(updated))
}

func (s *Server) deleteBook(w http.ResponseWriter, r *http.Request) {
	if err := s.store.Delete(r.Context(), r.PathValue("id")); err != nil {
		s.fail(w, err)
		return
	}
	w.WriteHeader(http.StatusNoContent)
}

func (s *Server) uploadBook(w http.ResponseWriter, r *http.Request) {
	r.Body = http.MaxBytesReader(w, r.Body, s.maxUpload+(1<<20))
	if strings.HasPrefix(r.Header.Get("Content-Type"), "multipart/") {
		s.uploadMultipart(w, r)
		return
	}
	name := r.Header.Get("X-Filename")
	if name == "" {
		name = r.URL.Query().Get("name")
	}
	if name == "" {
		writeError(w, http.StatusBadRequest, `raw uploads name the file in the X-Filename header`)
		return
	}
	s.saveUpload(w, r, r.Body, name)
}

func (s *Server) uploadMultipart(w http.ResponseWriter, r *http.Request) {
	reader, err := r.MultipartReader()
	if err != nil {
		writeError(w, http.StatusBadRequest, "expected a multipart upload")
		return
	}
	var part *multipart.Part
	for {
		p, err := reader.NextPart()
		if err == io.EOF {
			break
		}
		if err != nil {
			s.uploadError(w, err)
			return
		}
		if p.FormName() == "file" {
			part = p
			break
		}
	}
	if part == nil || part.FileName() == "" {
		writeError(w, http.StatusBadRequest, `missing "file" field`)
		return
	}
	s.saveUpload(w, r, part, part.FileName())
}

// saveUpload streams body to a temp file, keeps its hash, then files it under
// the library once the book is known to be new.
func (s *Server) saveUpload(w http.ResponseWriter, r *http.Request, body io.Reader, name string) {
	tmp, err := s.store.TempFile()
	if err != nil {
		s.fail(w, err)
		return
	}
	keepTemp := false
	defer func() {
		_ = tmp.Close()
		if !keepTemp {
			_ = os.Remove(tmp.Name())
		}
	}()

	hash := sha256.New()
	size, err := io.Copy(io.MultiWriter(tmp, hash), io.LimitReader(body, s.maxUpload+1))
	if err != nil {
		s.uploadError(w, err)
		return
	}
	if size > s.maxUpload {
		writeError(w, http.StatusRequestEntityTooLarge, fmt.Sprintf("file exceeds %d bytes", s.maxUpload))
		return
	}
	if size == 0 {
		writeError(w, http.StatusBadRequest, "empty file")
		return
	}

	name = filepath.Base(name)
	fallbackTitle := strings.TrimSuffix(name, filepath.Ext(name))
	meta, err := ebook.Inspect(tmp, size, fallbackTitle)
	if err != nil {
		if errors.Is(err, ebook.ErrUnsupported) {
			writeError(w, http.StatusUnsupportedMediaType, "only PDF and EPUB files are supported")
			return
		}
		s.fail(w, err)
		return
	}

	book := store.Book{
		ID:          randomID(),
		Title:       meta.Title,
		Author:      meta.Author,
		Description: meta.Description,
		Format:      meta.Format,
		Size:        size,
		Hash:        hex.EncodeToString(hash.Sum(nil)),
		CoverMIME:   meta.CoverMIME,
	}
	if err := s.store.Add(r.Context(), &book); err != nil {
		if errors.Is(err, store.ErrDuplicate) {
			writeError(w, http.StatusConflict, "this book is already in the library")
			return
		}
		s.fail(w, err)
		return
	}
	if err := os.Rename(tmp.Name(), s.store.BookPath(book)); err != nil {
		_ = s.store.Delete(r.Context(), book.ID)
		s.fail(w, err)
		return
	}
	keepTemp = true
	if len(meta.Cover) > 0 {
		if err := os.WriteFile(s.store.CoverPath(book), meta.Cover, 0o644); err != nil {
			log.Printf("write cover for %s: %v", book.ID, err)
		}
	}
	writeJSON(w, http.StatusCreated, newBookJSON(book))
}

func (s *Server) bookContent(w http.ResponseWriter, r *http.Request) {
	b, err := s.store.Get(r.Context(), r.PathValue("id"))
	if err != nil {
		s.fail(w, err)
		return
	}
	response := struct {
		Format   string          `json:"format"`
		Chapters []ebook.Chapter `json:"chapters"`
	}{Format: b.Format, Chapters: []ebook.Chapter{}}
	if b.Format == "epub" {
		f, err := os.Open(s.store.BookPath(b))
		if err != nil {
			s.fail(w, err)
			return
		}
		defer func() { _ = f.Close() }()
		chapters, err := ebook.Chapters(f, b.Size)
		if err != nil {
			s.fail(w, err)
			return
		}
		response.Chapters = chapters
	}
	writeJSON(w, http.StatusOK, response)
}

func (s *Server) bookFile(w http.ResponseWriter, r *http.Request) {
	if name := r.PathValue("name"); name != "file" && !strings.HasPrefix(name, "file.") {
		writeError(w, http.StatusNotFound, "not found")
		return
	}
	b, err := s.store.Get(r.Context(), r.PathValue("id"))
	if err != nil {
		s.fail(w, err)
		return
	}
	f, err := os.Open(s.store.BookPath(b))
	if err != nil {
		s.fail(w, err)
		return
	}
	defer func() { _ = f.Close() }()
	w.Header().Set("Content-Type", contentTypeFor(b.Format))
	w.Header().Set("Content-Disposition", `inline; filename="`+b.ID+`.`+b.Format+`"`)
	http.ServeContent(w, r, "", b.CreatedAt, f)
}

func (s *Server) bookCover(w http.ResponseWriter, r *http.Request) {
	b, err := s.store.Get(r.Context(), r.PathValue("id"))
	if err != nil {
		s.fail(w, err)
		return
	}
	f, err := os.Open(s.store.CoverPath(b))
	if err != nil || b.CoverMIME == "" {
		writeError(w, http.StatusNotFound, "no cover")
		return
	}
	defer func() { _ = f.Close() }()
	w.Header().Set("Content-Type", b.CoverMIME)
	w.Header().Set("Cache-Control", "public, max-age=86400")
	http.ServeContent(w, r, "", b.UpdatedAt, f)
}

func (s *Server) getProgress(w http.ResponseWriter, r *http.Request) {
	b, err := s.store.Get(r.Context(), r.PathValue("id"))
	if err != nil {
		s.fail(w, err)
		return
	}
	writeJSON(w, http.StatusOK, newBookJSON(b).Progress)
}

func (s *Server) putProgress(w http.ResponseWriter, r *http.Request) {
	var body struct {
		Location json.RawMessage `json:"location"`
		Percent  float64         `json:"percent"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, maxLocationBytes)).Decode(&body); err != nil {
		writeError(w, http.StatusBadRequest, "invalid json body")
		return
	}
	location := ""
	if len(body.Location) > 0 {
		if !json.Valid(body.Location) {
			writeError(w, http.StatusBadRequest, "location must be valid json")
			return
		}
		location = string(body.Location)
	}
	progress, err := s.store.SetProgress(r.Context(), r.PathValue("id"), location, body.Percent)
	if err != nil {
		s.fail(w, err)
		return
	}
	writeJSON(w, http.StatusOK, progressJSON{
		Location:  json.RawMessage(progress.Location),
		Percent:   progress.Percent,
		UpdatedAt: progress.UpdatedAt.Format("2006-01-02T15:04:05Z07:00"),
	})
}

func (s *Server) uploadError(w http.ResponseWriter, err error) {
	var tooBig *http.MaxBytesError
	if errors.As(err, &tooBig) {
		writeError(w, http.StatusRequestEntityTooLarge, fmt.Sprintf("file exceeds %d bytes", s.maxUpload))
		return
	}
	writeError(w, http.StatusBadRequest, "upload failed: "+err.Error())
}

func (s *Server) fail(w http.ResponseWriter, err error) {
	if errors.Is(err, store.ErrNotFound) {
		writeError(w, http.StatusNotFound, "book not found")
		return
	}
	if errors.Is(err, os.ErrNotExist) {
		writeError(w, http.StatusNotFound, "file is missing from disk")
		return
	}
	log.Printf("internal error: %v", err)
	writeError(w, http.StatusInternalServerError, "internal error")
}

func contentTypeFor(format string) string {
	if format == "pdf" {
		return "application/pdf"
	}
	return "application/epub+zip"
}

func writeJSON(w http.ResponseWriter, status int, v any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.WriteHeader(status)
	if err := json.NewEncoder(w).Encode(v); err != nil {
		log.Printf("encode response: %v", err)
	}
}

func writeError(w http.ResponseWriter, status int, message string) {
	writeJSON(w, status, map[string]string{"error": message})
}

func randomID() string {
	var b [12]byte
	if _, err := rand.Read(b[:]); err != nil {
		panic(err)
	}
	return hex.EncodeToString(b[:])
}

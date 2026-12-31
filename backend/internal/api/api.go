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
	"sync"

	"nightstand/backend/internal/ebook"
	"nightstand/backend/internal/libgen"
	"nightstand/backend/internal/store"
	"nightstand/backend/internal/weebcentral"
)

const maxLocationBytes = 8 << 10

type Server struct {
	store     *store.Store
	web       fs.FS
	maxUpload int64
	libgen    *libgen.Client
	weeb      *weebcentral.Client
	cache     *responseCache
	images    *imageCache
	statsMu   sync.Mutex
}

// Option replaces a dependency, which is how tests point the search at a local
// server instead of the mirrors.
type Option func(*Server)

func WithLibgen(client *libgen.Client) Option {
	return func(s *Server) { s.libgen = client }
}

// WithWeebCentral replaces the manga source, which is how tests point it at a
// local server instead of weebcentral.com.
func WithWeebCentral(client *weebcentral.Client) Option {
	return func(s *Server) { s.weeb = client }
}

func New(st *store.Store, web fs.FS, maxUpload int64, options ...Option) http.Handler {
	s := &Server{store: st, web: web, maxUpload: maxUpload, libgen: libgen.New(), weeb: weebcentral.New(), cache: newResponseCache(), images: newImageCache(st.CacheDir())}
	for _, option := range options {
		option(s)
	}
	mux := http.NewServeMux()
	mux.HandleFunc("GET /api/books", s.cached("books", s.listBooks))
	mux.HandleFunc("POST /api/books", s.uploadBook)
	mux.HandleFunc("GET /api/books/{id}", s.cached("books", s.getBook))
	mux.HandleFunc("GET /api/books/{id}/info", s.bookInfo)
	mux.HandleFunc("PATCH /api/books/{id}", s.updateBook)
	mux.HandleFunc("DELETE /api/books/{id}", s.deleteBook)
	// epub.js and pdf.js both pick their loader from the URL extension, so the
	// file route carries one (file.epub, file.pdf).
	mux.HandleFunc("GET /api/books/{id}/{name}", s.bookFile)
	mux.HandleFunc("GET /api/books/{id}/cover", s.bookCover)
	mux.HandleFunc("PUT /api/books/{id}/cover", s.putCover)
	mux.HandleFunc("GET /api/books/{id}/highlights", s.cached("highlights", s.listHighlights))
	mux.HandleFunc("POST /api/books/{id}/highlights", s.addHighlight)
	mux.HandleFunc("PATCH /api/highlights/{id}", s.updateHighlight)
	mux.HandleFunc("DELETE /api/highlights/{id}", s.deleteHighlight)
	mux.HandleFunc("GET /api/search", s.searchBooks)
	mux.HandleFunc("POST /api/import", s.importBook)
	mux.HandleFunc("POST /api/import/stream", s.importBookStream)
	mux.HandleFunc("GET /api/books/{id}/progress", s.cached("books", s.getProgress))
	mux.HandleFunc("PUT /api/books/{id}/progress", s.putProgress)
	mux.HandleFunc("GET /api/papers", s.cached("papers", s.listPapers))
	mux.HandleFunc("POST /api/papers", s.uploadPaper)
	mux.HandleFunc("GET /api/papers/{id}", s.cached("papers", s.getPaper))
	mux.HandleFunc("PATCH /api/papers/{id}", s.patchPaper)
	mux.HandleFunc("DELETE /api/papers/{id}", s.deletePaper)
	mux.HandleFunc("GET /api/papers/{id}/file", s.paperFile)
	mux.HandleFunc("GET /api/feeds", s.cached("feeds", s.listFeeds))
	mux.HandleFunc("GET /api/feeds/read", s.cached("feeds", s.listFeedReads))
	mux.HandleFunc("PUT /api/feeds/read", s.putFeedReads)
	mux.HandleFunc("GET /api/stats", s.getStats)
	mux.HandleFunc("POST /api/stats/sync", s.syncStats)
	mux.HandleFunc("POST /api/feeds", s.saveFeed)
	mux.HandleFunc("PATCH /api/feeds", s.patchFeed)
	mux.HandleFunc("DELETE /api/feeds", s.deleteFeed)
	// Manga via Weeb Central (Go port of the Keiyoushi Mihon extension).
	mux.HandleFunc("GET /api/manga/popular", s.mangaPopular)
	mux.HandleFunc("GET /api/manga/latest", s.mangaLatest)
	mux.HandleFunc("GET /api/manga/search", s.mangaSearch)
	mux.HandleFunc("GET /api/manga/series", s.cached("manga", s.listSeries))
	mux.HandleFunc("POST /api/manga/series", s.createSeries)
	mux.HandleFunc("GET /api/manga/series/{id}", s.cached("manga", s.getSeries))
	mux.HandleFunc("PATCH /api/manga/series/{id}", s.patchSeries)
	mux.HandleFunc("DELETE /api/manga/series/{id}", s.deleteSeries)
	mux.HandleFunc("GET /api/manga/series/{id}/cover", s.seriesCover)
	mux.HandleFunc("GET /api/manga/series/{id}/chapters", s.cached("manga", s.listChapters))
	mux.HandleFunc("GET /api/manga/series/{id}/continue", s.cached("manga", s.continueSeries))
	mux.HandleFunc("GET /api/manga/chapters/{id}", s.getChapter)
	mux.HandleFunc("PUT /api/manga/chapters/{id}/progress", s.putChapterProgress)
	mux.HandleFunc("PATCH /api/manga/chapters/{id}", s.patchChapter)
	mux.HandleFunc("PATCH /api/manga/series/{id}/chapters/read", s.patchChaptersRead)
	mux.HandleFunc("GET /api/manga/chapters/{id}/pages/{index}", s.chapterPage)
	for _, method := range []string{"GET", "POST", "PUT", "PATCH", "DELETE"} {
		mux.HandleFunc(method+" /api/", func(w http.ResponseWriter, r *http.Request) {
			writeError(w, http.StatusNotFound, "not found")
		})
	}
	mux.Handle("GET /", http.FileServerFS(s.web))
	return withCORS(mux)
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

// saveUpload streams a book to a temp file, hashes it, reads its metadata and
// files it. An upload and an import differ only in where the bytes come from.
func (s *Server) saveUpload(w http.ResponseWriter, r *http.Request, body io.Reader, filename string) {
	book, err := s.saveUploadBook(r, body, filename, -1, nil)
	if err != nil {
		s.writeUploadError(w, err)
		return
	}
	writeJSON(w, http.StatusCreated, newBookJSON(book))
}

type uploadHTTPError struct {
	status  int
	message string
}

func (e *uploadHTTPError) Error() string { return e.message }

func (s *Server) writeUploadError(w http.ResponseWriter, err error) {
	var ue *uploadHTTPError
	if errors.As(err, &ue) {
		writeError(w, ue.status, ue.message)
		return
	}
	s.fail(w, err)
}

func (s *Server) uploadStreamError(err error) error {
	var tooBig *http.MaxBytesError
	if errors.As(err, &tooBig) {
		return &uploadHTTPError{http.StatusRequestEntityTooLarge, fmt.Sprintf("file exceeds %d bytes", s.maxUpload)}
	}
	return &uploadHTTPError{http.StatusBadRequest, "upload failed: " + err.Error()}
}

func (s *Server) saveUploadBook(r *http.Request, body io.Reader, filename string, total int64, onProgress func(loaded, total int64)) (store.Book, error) {
	tmp, err := s.store.TempFile()
	if err != nil {
		return store.Book{}, err
	}
	keepTemp := false
	defer func() {
		_ = tmp.Close()
		if !keepTemp {
			_ = os.Remove(tmp.Name())
		}
	}()

	hash := sha256.New()
	limited := io.LimitReader(body, s.maxUpload+1)
	buf := make([]byte, 64*1024)
	var size int64
	for {
		n, readErr := limited.Read(buf)
		if n > 0 {
			if _, err := tmp.Write(buf[:n]); err != nil {
				return store.Book{}, err
			}
			_, _ = hash.Write(buf[:n])
			size += int64(n)
			if onProgress != nil {
				onProgress(size, total)
			}
		}
		if readErr == io.EOF {
			break
		}
		if readErr != nil {
			return store.Book{}, s.uploadStreamError(readErr)
		}
	}
	if size > s.maxUpload {
		return store.Book{}, &uploadHTTPError{http.StatusRequestEntityTooLarge, fmt.Sprintf("file exceeds %d bytes", s.maxUpload)}
	}
	if size == 0 {
		return store.Book{}, &uploadHTTPError{http.StatusBadRequest, "empty file"}
	}

	name := filepath.Base(filename)
	fallbackTitle := strings.TrimSuffix(name, filepath.Ext(name))
	meta, err := ebook.Inspect(tmp, size, fallbackTitle)
	if err != nil {
		if errors.Is(err, ebook.ErrUnsupported) {
			return store.Book{}, &uploadHTTPError{http.StatusUnsupportedMediaType, "only PDF and EPUB files are supported"}
		}
		return store.Book{}, err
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
			return store.Book{}, &uploadHTTPError{http.StatusConflict, "this book is already in the library"}
		}
		return store.Book{}, err
	}
	if err := os.Rename(tmp.Name(), s.store.BookPath(book)); err != nil {
		_ = s.store.Delete(r.Context(), book.ID)
		return store.Book{}, err
	}
	keepTemp = true
	if len(meta.Cover) > 0 {
		if err := os.WriteFile(s.store.CoverPath(book), meta.Cover, 0o644); err != nil {
			log.Printf("write cover for %s: %v", book.ID, err)
		}
	}
	return book, nil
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

// putCover stores a cover the client drew: a PDF's first page, rendered by
// pdf.js in the browser, because the server has no PDF renderer.
func (s *Server) putCover(w http.ResponseWriter, r *http.Request) {
	book, err := s.store.Get(r.Context(), r.PathValue("id"))
	if err != nil {
		s.fail(w, err)
		return
	}
	data, err := io.ReadAll(http.MaxBytesReader(w, r.Body, 4<<20))
	if err != nil {
		var tooBig *http.MaxBytesError
		if errors.As(err, &tooBig) {
			writeError(w, http.StatusRequestEntityTooLarge, "the cover is larger than 4 MB")
			return
		}
		writeError(w, http.StatusBadRequest, "the cover could not be read")
		return
	}
	mime := http.DetectContentType(data)
	if len(data) == 0 || !strings.HasPrefix(mime, "image/") {
		writeError(w, http.StatusUnsupportedMediaType, "the cover must be an image")
		return
	}
	if err := os.WriteFile(s.store.CoverPath(book), data, 0o644); err != nil {
		s.fail(w, err)
		return
	}
	updated, err := s.store.SetCover(r.Context(), book.ID, mime)
	if err != nil {
		s.fail(w, err)
		return
	}
	writeJSON(w, http.StatusOK, newBookJSON(updated))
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
	data, err := json.Marshal(v)
	if err != nil {
		log.Printf("encode response: %v", err)
		writeError(w, http.StatusInternalServerError, "internal error")
		return
	}
	data = append(data, '\n')
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.WriteHeader(status)
	if _, err := w.Write(data); err != nil {
		log.Printf("write response: %v", err)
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

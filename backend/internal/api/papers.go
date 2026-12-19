package api

import (
	"encoding/json"
	"errors"
	"io"
	"log"
	"mime"
	"net/http"
	"net/url"
	"os"
	"strings"

	"nightstand/backend/internal/store"
)

type paperJSON struct {
	ID        string `json:"id"`
	Title     string `json:"title"`
	Authors   string `json:"authors"`
	Summary   string `json:"summary"`
	Published string `json:"published"`
	AbsURL    string `json:"absUrl"`
	PDFURL    string `json:"pdfUrl"`
	FileURL   string `json:"fileUrl"`
	Size      int64  `json:"size"`
	CreatedAt string `json:"createdAt"`
	UpdatedAt string `json:"updatedAt"`
}

func newPaperJSON(p store.Paper) paperJSON {
	return paperJSON{
		ID:        p.ID,
		Title:     p.Title,
		Authors:   p.Authors,
		Summary:   p.Summary,
		Published: p.Published,
		AbsURL:    p.AbsURL,
		PDFURL:    p.PDFURL,
		FileURL:   "/api/papers/" + url.PathEscape(p.ID) + "/file",
		Size:      p.Size,
		CreatedAt: p.CreatedAt.Format("2006-01-02T15:04:05Z07:00"),
		UpdatedAt: p.UpdatedAt.Format("2006-01-02T15:04:05Z07:00"),
	}
}

func (s *Server) paperFail(w http.ResponseWriter, err error) {
	if errors.Is(err, store.ErrNotFound) {
		writeError(w, http.StatusNotFound, "paper not found")
		return
	}
	if errors.Is(err, os.ErrNotExist) {
		writeError(w, http.StatusNotFound, "file is missing from disk")
		return
	}
	log.Printf("internal error: %v", err)
	writeError(w, http.StatusInternalServerError, "internal error")
}

func (s *Server) listPapers(w http.ResponseWriter, r *http.Request) {
	papers, err := s.store.ListPapers(r.Context())
	if err != nil {
		s.paperFail(w, err)
		return
	}
	out := make([]paperJSON, 0, len(papers))
	for _, p := range papers {
		out = append(out, newPaperJSON(p))
	}
	writeJSON(w, http.StatusOK, out)
}

func (s *Server) getPaper(w http.ResponseWriter, r *http.Request) {
	p, err := s.store.GetPaper(r.Context(), r.PathValue("id"))
	if err != nil {
		s.paperFail(w, err)
		return
	}
	writeJSON(w, http.StatusOK, newPaperJSON(p))
}

func (s *Server) uploadPaper(w http.ResponseWriter, r *http.Request) {
	r.Body = http.MaxBytesReader(w, r.Body, s.maxUpload+(1<<20))
	reader, err := r.MultipartReader()
	if err != nil {
		writeError(w, http.StatusBadRequest, "expected a multipart upload")
		return
	}
	fields := map[string]string{}
	var tmpName string
	var size int64
	keepTemp := false
	defer func() {
		if tmpName != "" && !keepTemp {
			_ = os.Remove(tmpName)
		}
	}()
	for {
		part, err := reader.NextPart()
		if err == io.EOF {
			break
		}
		if err != nil {
			s.uploadError(w, err)
			return
		}
		name := part.FormName()
		if name != "file" {
			val, err := io.ReadAll(io.LimitReader(part, 64<<10))
			_ = part.Close()
			if err != nil {
				s.uploadError(w, err)
				return
			}
			fields[name] = strings.TrimSpace(string(val))
			continue
		}
		if tmpName != "" {
			_ = part.Close()
			writeError(w, http.StatusBadRequest, "only one file part is accepted")
			return
		}
		tmp, err := s.store.TempFile()
		if err != nil {
			_ = part.Close()
			s.paperFail(w, err)
			return
		}
		tmpName = tmp.Name()
		size, err = io.Copy(tmp, io.LimitReader(part, s.maxUpload+1))
		closeErr := tmp.Close()
		_ = part.Close()
		if err != nil {
			s.uploadError(w, err)
			return
		}
		if closeErr != nil {
			s.paperFail(w, closeErr)
			return
		}
		if size > s.maxUpload {
			writeError(w, http.StatusRequestEntityTooLarge, "file exceeds the upload limit")
			return
		}
		if size == 0 {
			writeError(w, http.StatusBadRequest, "empty file")
			return
		}
	}
	if tmpName == "" {
		writeError(w, http.StatusBadRequest, `missing "file" field`)
		return
	}
	id := fields["id"]
	if id == "" {
		writeError(w, http.StatusBadRequest, `missing "id" field`)
		return
	}
	title := fields["title"]
	if title == "" {
		title = id
	}
	p := store.Paper{
		ID:        id,
		Title:     title,
		Authors:   fields["authors"],
		Summary:   fields["summary"],
		Published: fields["published"],
		AbsURL:    fields["absUrl"],
		PDFURL:    fields["pdfUrl"],
		Size:      size,
	}
	if err := s.store.SavePaper(r.Context(), &p); err != nil {
		s.paperFail(w, err)
		return
	}
	target := s.store.PaperPath(p)
	if err := os.Rename(tmpName, target); err != nil {
		s.paperFail(w, err)
		return
	}
	keepTemp = true
	writeJSON(w, http.StatusCreated, newPaperJSON(p))
}

func (s *Server) patchPaper(w http.ResponseWriter, r *http.Request) {
	var body struct {
		Title     *string `json:"title"`
		Authors   *string `json:"authors"`
		Summary   *string `json:"summary"`
		Published *string `json:"published"`
		AbsURL    *string `json:"absUrl"`
		PDFURL    *string `json:"pdfUrl"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 64<<10)).Decode(&body); err != nil {
		writeError(w, http.StatusBadRequest, "invalid json body")
		return
	}
	p, err := s.store.GetPaper(r.Context(), r.PathValue("id"))
	if err != nil {
		s.paperFail(w, err)
		return
	}
	if body.Title != nil {
		title := strings.TrimSpace(*body.Title)
		if title == "" {
			writeError(w, http.StatusBadRequest, "title cannot be empty")
			return
		}
		p.Title = title
	}
	if body.Authors != nil {
		p.Authors = strings.TrimSpace(*body.Authors)
	}
	if body.Summary != nil {
		p.Summary = strings.TrimSpace(*body.Summary)
	}
	if body.Published != nil {
		p.Published = strings.TrimSpace(*body.Published)
	}
	if body.AbsURL != nil {
		p.AbsURL = strings.TrimSpace(*body.AbsURL)
	}
	if body.PDFURL != nil {
		p.PDFURL = strings.TrimSpace(*body.PDFURL)
	}
	updated, err := s.store.UpdatePaper(r.Context(), p)
	if err != nil {
		s.paperFail(w, err)
		return
	}
	writeJSON(w, http.StatusOK, newPaperJSON(updated))
}

func (s *Server) deletePaper(w http.ResponseWriter, r *http.Request) {
	if err := s.store.DeletePaper(r.Context(), r.PathValue("id")); err != nil {
		s.paperFail(w, err)
		return
	}
	w.WriteHeader(http.StatusNoContent)
}

func (s *Server) paperFile(w http.ResponseWriter, r *http.Request) {
	p, err := s.store.GetPaper(r.Context(), r.PathValue("id"))
	if err != nil {
		s.paperFail(w, err)
		return
	}
	f, err := os.Open(s.store.PaperPath(p))
	if err != nil {
		s.paperFail(w, err)
		return
	}
	defer func() { _ = f.Close() }()
	w.Header().Set("Content-Type", "application/pdf")
	name := strings.NewReplacer("/", "_", "\\", "_").Replace(p.ID) + ".pdf"
	w.Header().Set("Content-Disposition", mime.FormatMediaType("inline", map[string]string{"filename": name}))
	http.ServeContent(w, r, "", p.UpdatedAt, f)
}

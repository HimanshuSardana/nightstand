package api

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log"
	"net/http"
	"os"
	"strconv"
	"strings"

	"nightstand/backend/internal/store"
	"nightstand/backend/internal/weebcentral"
)

// --- JSON shapes -----------------------------------------------------------

type seriesJSON struct {
	ID            string   `json:"id"`
	Source        string   `json:"source"`
	SourceID      string   `json:"sourceId"`
	Title         string   `json:"title"`
	Author        string   `json:"author,omitempty"`
	Description   string   `json:"description,omitempty"`
	Status        string   `json:"status,omitempty"`
	Type          string   `json:"type,omitempty"`
	Genres        []string `json:"genres,omitempty"`
	OtherNames    []string `json:"otherNames,omitempty"`
	CoverURL      string   `json:"coverUrl,omitempty"`
	Following     bool     `json:"following"`
	ChapterCount  int      `json:"chapterCount"`
	ReadChapters  int      `json:"readChapters"`
	RemoteUpdated int64    `json:"remoteUpdated,omitempty"`
	CreatedAt     string   `json:"createdAt"`
	UpdatedAt     string   `json:"updatedAt"`
	LastReadAt    string   `json:"lastReadAt,omitempty"`
}

type chapterJSON struct {
	ID              string  `json:"id"`
	SeriesID        string  `json:"seriesId"`
	SourceChapterID string  `json:"sourceChapterId"`
	Number          float64 `json:"number"`
	Title           string  `json:"title"`
	Scanlator       string  `json:"scanlator,omitempty"`
	DateUpload      int64   `json:"dateUpload,omitempty"`
	LastPageRead    int     `json:"lastPageRead"`
	Read            bool    `json:"read"`
}

type relationJSON struct {
	Type      string `json:"type"`
	SeriesID  string `json:"seriesId"`
	Title     string `json:"title"`
	Thumbnail string `json:"thumbnail,omitempty"`
}

type detailJSON struct {
	seriesJSON
	Artist    string         `json:"artist,omitempty"`
	Views     string         `json:"views,omitempty"`
	Relations []relationJSON `json:"relations,omitempty"`
}

func splitCSV(s string) []string {
	if strings.TrimSpace(s) == "" {
		return nil
	}
	parts := strings.Split(s, ",")
	out := make([]string, 0, len(parts))
	for _, p := range parts {
		if p = strings.TrimSpace(p); p != "" {
			out = append(out, p)
		}
	}
	return out
}

func newSeriesJSON(m store.MangaSeries) seriesJSON {
	out := seriesJSON{
		ID: m.ID, Source: m.Source, SourceID: m.SourceID, Title: m.Title,
		Author: m.Author, Description: m.Description, Status: m.Status, Type: m.Type,
		Genres: splitCSV(m.Genres), OtherNames: splitCSV(m.OtherNames),
		Following: m.Following, ChapterCount: m.ChapterCount, ReadChapters: m.ReadChapters,
		RemoteUpdated: m.RemoteUpdated,
		CreatedAt:     m.CreatedAt.Format("2006-01-02T15:04:05Z07:00"),
		UpdatedAt:     m.UpdatedAt.Format("2006-01-02T15:04:05Z07:00"),
	}
	if !m.LastReadAt.IsZero() {
		out.LastReadAt = m.LastReadAt.Format("2006-01-02T15:04:05Z07:00")
	}
	if m.CoverMIME != "" {
		out.CoverURL = "/api/manga/series/" + m.ID + "/cover"
	} else if m.CoverURL != "" {
		out.CoverURL = m.CoverURL
	}
	return out
}

func newChapterJSON(c store.MangaChapter) chapterJSON {
	return chapterJSON{
		ID: c.ID, SeriesID: c.SeriesID, SourceChapterID: c.SourceChapterID,
		Number: c.Number, Title: c.Title, Scanlator: c.Scanlator,
		DateUpload: c.DateUpload, LastPageRead: c.LastPageRead, Read: c.Read,
	}
}

// --- helpers ---------------------------------------------------------------

func pageParam(r *http.Request) int {
	n, err := strconv.Atoi(r.URL.Query().Get("page"))
	if err != nil || n < 1 {
		return 1
	}
	return n
}

func (s *Server) source() *weebcentral.Client {
	if s.weeb != nil {
		return s.weeb
	}
	return weebcentral.New()
}

// ensureSeries returns the stored series for a source id, fetching + upserting
// from Weeb Central when missing or when refresh is asked. follow marks it followed.
func (s *Server) ensureSeries(ctx context.Context, sourceID string, follow bool, refresh ...bool) (store.MangaSeries, weebcentral.Detail, error) {
	var det weebcentral.Detail
	var err error
	if len(refresh) > 0 && refresh[0] {
		det, err = s.source().FetchDetailFresh(ctx, sourceID)
	} else {
		det, err = s.source().FetchDetail(ctx, sourceID)
	}
	if err != nil {
		return store.MangaSeries{}, weebcentral.Detail{}, err
	}
	m := store.MangaSeries{
		Source:      "weebcentral",
		SourceID:    det.ID,
		Title:       det.Title,
		Author:      det.Author,
		Description: det.Description,
		CoverURL:    det.CoverURL,
		Status:      det.Status,
		Type:        det.Type,
		Genres:      strings.Join(det.Genres, ", "),
		Following:   follow,
	}
	existing, gerr := s.store.GetSeriesBySource(ctx, "weebcentral", det.ID)
	if gerr == nil {
		m.ID = existing.ID
		if m.CoverURL == "" {
			m.CoverURL = existing.CoverURL
		}
		if existing.Following {
			m.Following = true
		}
	}
	if m.ID == "" {
		m.ID = randomID()
	}
	if err := s.store.UpsertSeries(ctx, &m); err != nil {
		return store.MangaSeries{}, det, err
	}
	stored, err := s.store.GetSeries(ctx, m.ID)
	if err != nil {
		return m, det, err
	}
	// Best-effort cover download so the shelf shows it offline.
	if stored.CoverMIME == "" && det.CoverURL != "" {
		s.fetchCover(ctx, stored, det.CoverURL)
		if refreshed, err := s.store.GetSeries(ctx, m.ID); err == nil {
			stored = refreshed
		}
	}
	return stored, det, nil
}

func (s *Server) fetchCover(ctx context.Context, m store.MangaSeries, imageURL string) {
	if !s.source().Allowed(imageURL) {
		return
	}
	resp, err := s.source().OpenImage(ctx, imageURL)
	if err != nil || resp.StatusCode != http.StatusOK {
		if resp != nil {
			_ = resp.Body.Close()
		}
		return
	}
	defer func() { _ = resp.Body.Close() }()
	data, err := io.ReadAll(io.LimitReader(resp.Body, 4<<20))
	if err != nil || len(data) == 0 {
		return
	}
	mime := http.DetectContentType(data)
	if !strings.HasPrefix(mime, "image/") {
		return
	}
	if err := os.WriteFile(s.store.SeriesCoverPath(m), data, 0o644); err != nil {
		log.Printf("write manga cover %s: %v", m.ID, err)
		return
	}
	if _, err := s.store.SetSeriesCover(ctx, m.ID, mime); err != nil {
		log.Printf("record manga cover %s: %v", m.ID, err)
	}
}

func (s *Server) refreshChapters(ctx context.Context, m store.MangaSeries, force ...bool) ([]store.MangaChapter, error) {
	var remote []weebcentral.Chapter
	var err error
	if len(force) > 0 && force[0] {
		remote, err = s.source().ChaptersFresh(ctx, m.SourceID)
	} else {
		remote, err = s.source().Chapters(ctx, m.SourceID)
	}
	if err != nil {
		return nil, err
	}
	chs := make([]store.MangaChapter, 0, len(remote))
	for _, rc := range remote {
		chs = append(chs, store.MangaChapter{
			ID:              randomID(),
			SeriesID:        m.ID,
			SourceChapterID: rc.ID,
			Number:          rc.Number,
			Title:           rc.Title,
			Scanlator:       rc.Scanlator,
			DateUpload:      rc.DateUpload,
			LastPageRead:    -1,
		})
	}
	if err := s.store.ReplaceChapters(ctx, m.ID, chs); err != nil {
		return nil, err
	}
	return s.store.ListChapters(ctx, m.ID)
}

func (s *Server) mangaFail(w http.ResponseWriter, err error) {
	if errors.Is(err, store.ErrNotFound) {
		writeError(w, http.StatusNotFound, "series not found")
		return
	}
	log.Printf("manga error: %v", err)
	writeError(w, http.StatusBadGateway, "weeb central could not be reached: "+err.Error())
}

// --- handlers --------------------------------------------------------------

// GET /api/manga/popular?page=1 ; GET /api/manga/latest?page=1 ; GET /api/manga/search?q=&page=
func (s *Server) mangaPopular(w http.ResponseWriter, r *http.Request) {
	list, hasNext, err := s.source().Popular(r.Context(), pageParam(r))
	if err != nil {
		s.mangaFail(w, err)
		return
	}
	writeJSON(w, http.StatusOK, browseJSON(list, hasNext))
}

func (s *Server) mangaLatest(w http.ResponseWriter, r *http.Request) {
	list, hasNext, err := s.source().Latest(r.Context(), pageParam(r))
	if err != nil {
		s.mangaFail(w, err)
		return
	}
	writeJSON(w, http.StatusOK, browseJSON(list, hasNext))
}

func (s *Server) mangaSearch(w http.ResponseWriter, r *http.Request) {
	list, hasNext, err := s.source().Search(r.Context(), r.URL.Query().Get("q"), pageParam(r))
	if err != nil {
		s.mangaFail(w, err)
		return
	}
	writeJSON(w, http.StatusOK, browseJSON(list, hasNext))
}

func browseJSON(list []weebcentral.Series, hasNext bool) map[string]any {
	items := make([]map[string]any, 0, len(list))
	for _, it := range list {
		items = append(items, map[string]any{
			"id": it.ID, "title": it.Title, "thumbnailUrl": it.Thumbnail,
		})
	}
	return map[string]any{"items": items, "hasNext": hasNext}
}

// GET /api/manga/series — followed (default) or all cached series.
func (s *Server) listSeries(w http.ResponseWriter, r *http.Request) {
	all := r.URL.Query().Get("all") == "1"
	list, err := s.store.ListSeries(r.Context(), !all)
	if err != nil {
		s.fail(w, err)
		return
	}
	out := make([]seriesJSON, 0, len(list))
	for _, m := range list {
		out = append(out, newSeriesJSON(m))
	}
	writeJSON(w, http.StatusOK, out)
}

// GET /api/manga/series/{id} — stored detail; ?refresh=1 refetches remote.
// POST /api/manga/series {sourceId, follow} — fetch + store (+ follow).
func (s *Server) getSeries(w http.ResponseWriter, r *http.Request) {
	id := r.PathValue("id")
	m, err := s.store.GetSeries(r.Context(), id)
	if err != nil {
		s.fail(w, err)
		return
	}
	out := detailJSON{seriesJSON: newSeriesJSON(m)}
	if r.URL.Query().Get("refresh") == "1" {
		stored, det, ferr := s.ensureSeries(r.Context(), m.SourceID, m.Following, true)
		if ferr != nil {
			s.mangaFail(w, ferr)
			return
		}
		out = detailJSON{seriesJSON: newSeriesJSON(stored)}
		for _, rel := range det.Relations {
			out.Relations = append(out.Relations, relationJSON{Type: rel.Type, SeriesID: rel.SeriesID, Title: rel.Title})
		}
	}
	writeJSON(w, http.StatusOK, out)
}

func (s *Server) createSeries(w http.ResponseWriter, r *http.Request) {
	var body struct {
		SourceID string `json:"sourceId"`
		Follow   *bool  `json:"follow"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 16<<10)).Decode(&body); err != nil {
		writeError(w, http.StatusBadRequest, "invalid json body")
		return
	}
	sourceID := strings.TrimSpace(body.SourceID)
	if sourceID == "" {
		writeError(w, http.StatusBadRequest, "sourceId is required")
		return
	}
	follow := true
	if body.Follow != nil {
		follow = *body.Follow
	}
	stored, _, err := s.ensureSeries(r.Context(), sourceID, follow)
	if err != nil {
		s.mangaFail(w, err)
		return
	}
	// First follow also seeds the chapter list so Continue works immediately.
	if chs, cerr := s.store.ListChapters(r.Context(), stored.ID); cerr == nil && len(chs) == 0 {
		_, _ = s.refreshChapters(r.Context(), stored)
	}
	if refreshed, err := s.store.GetSeries(r.Context(), stored.ID); err == nil {
		stored = refreshed
	}
	writeJSON(w, http.StatusCreated, newSeriesJSON(stored))
}

// PATCH /api/manga/series/{id} {following: bool}
func (s *Server) patchSeries(w http.ResponseWriter, r *http.Request) {
	var body struct {
		Following *bool `json:"following"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 16<<10)).Decode(&body); err != nil {
		writeError(w, http.StatusBadRequest, "invalid json body")
		return
	}
	if body.Following == nil {
		writeError(w, http.StatusBadRequest, "following is required")
		return
	}
	updated, err := s.store.SetFollowing(r.Context(), r.PathValue("id"), *body.Following)
	if err != nil {
		s.fail(w, err)
		return
	}
	writeJSON(w, http.StatusOK, newSeriesJSON(updated))
}

func (s *Server) deleteSeries(w http.ResponseWriter, r *http.Request) {
	if err := s.store.DeleteSeries(r.Context(), r.PathValue("id")); err != nil {
		s.fail(w, err)
		return
	}
	w.WriteHeader(http.StatusNoContent)
}

func (s *Server) seriesCover(w http.ResponseWriter, r *http.Request) {
	m, err := s.store.GetSeries(r.Context(), r.PathValue("id"))
	if err != nil {
		s.fail(w, err)
		return
	}
	if m.CoverMIME == "" {
		writeError(w, http.StatusNotFound, "no cover")
		return
	}
	f, err := os.Open(s.store.SeriesCoverPath(m))
	if err != nil {
		writeError(w, http.StatusNotFound, "no cover")
		return
	}
	defer func() { _ = f.Close() }()
	w.Header().Set("Content-Type", m.CoverMIME)
	w.Header().Set("Cache-Control", "public, max-age=86400")
	http.ServeContent(w, r, "", m.UpdatedAt, f)
}

// GET /api/manga/series/{id}/chapters?refresh=1
func (s *Server) listChapters(w http.ResponseWriter, r *http.Request) {
	m, err := s.store.GetSeries(r.Context(), r.PathValue("id"))
	if err != nil {
		s.fail(w, err)
		return
	}
	var chs []store.MangaChapter
	if r.URL.Query().Get("refresh") == "1" {
		chs, err = s.refreshChapters(r.Context(), m, true)
		if err != nil {
			s.mangaFail(w, err)
			return
		}
	} else {
		chs, err = s.store.ListChapters(r.Context(), m.ID)
		if err != nil {
			s.fail(w, err)
			return
		}
		if len(chs) == 0 {
			chs, err = s.refreshChapters(r.Context(), m)
			if err != nil {
				s.mangaFail(w, err)
				return
			}
		}
	}
	out := make([]chapterJSON, 0, len(chs))
	for _, c := range chs {
		out = append(out, newChapterJSON(c))
	}
	writeJSON(w, http.StatusOK, out)
}

// GET /api/manga/series/{id}/continue — chapter to resume.
func (s *Server) continueSeries(w http.ResponseWriter, r *http.Request) {
	m, err := s.store.GetSeries(r.Context(), r.PathValue("id"))
	if err != nil {
		s.fail(w, err)
		return
	}
	ch, err := s.store.ContinueChapter(r.Context(), m.ID)
	if err != nil {
		if errors.Is(err, store.ErrNotFound) {
			if _, rerr := s.refreshChapters(r.Context(), m); rerr == nil {
				ch, err = s.store.ContinueChapter(r.Context(), m.ID)
			}
		}
		if err != nil {
			s.mangaFail(w, err)
			return
		}
	}
	writeJSON(w, http.StatusOK, newChapterJSON(ch))
}

// GET /api/manga/chapters/{id} — chapter + page urls (proxied).
// PUT /api/manga/chapters/{id}/progress {page, pageCount}
// PATCH /api/manga/chapters/{id} {read: bool}
func (s *Server) getChapter(w http.ResponseWriter, r *http.Request) {
	ch, err := s.store.GetChapter(r.Context(), r.PathValue("id"))
	if err != nil {
		s.fail(w, err)
		return
	}
	m, err := s.store.GetSeries(r.Context(), ch.SeriesID)
	if err != nil {
		s.fail(w, err)
		return
	}
	pages, err := s.source().Pages(r.Context(), m.SourceID, ch.SourceChapterID)
	if err != nil {
		s.mangaFail(w, err)
		return
	}
	urls := make([]string, 0, len(pages))
	for i := range pages {
		urls = append(urls, fmt.Sprintf("/api/manga/chapters/%s/pages/%d", ch.ID, i))
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"chapter":   newChapterJSON(ch),
		"series":    newSeriesJSON(m),
		"pages":     urls,
		"pageCount": len(pages),
	})
}

func (s *Server) putChapterProgress(w http.ResponseWriter, r *http.Request) {
	var body struct {
		Page      int `json:"page"`
		PageCount int `json:"pageCount"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 16<<10)).Decode(&body); err != nil {
		writeError(w, http.StatusBadRequest, "invalid json body")
		return
	}
	updated, err := s.store.SetChapterProgress(r.Context(), r.PathValue("id"), body.Page, body.PageCount)
	if err != nil {
		s.fail(w, err)
		return
	}
	writeJSON(w, http.StatusOK, newChapterJSON(updated))
}

func (s *Server) patchChapter(w http.ResponseWriter, r *http.Request) {
	var body struct {
		Read *bool `json:"read"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 16<<10)).Decode(&body); err != nil {
		writeError(w, http.StatusBadRequest, "invalid json body")
		return
	}
	if body.Read == nil {
		writeError(w, http.StatusBadRequest, "read is required")
		return
	}
	updated, err := s.store.SetChapterRead(r.Context(), r.PathValue("id"), *body.Read)
	if err != nil {
		s.fail(w, err)
		return
	}
	writeJSON(w, http.StatusOK, newChapterJSON(updated))
}

// PATCH /api/manga/series/{id}/chapters/read {ids: [...], read: bool}
func (s *Server) patchChaptersRead(w http.ResponseWriter, r *http.Request) {
	var body struct {
		IDs  []string `json:"ids"`
		Read *bool    `json:"read"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 64<<10)).Decode(&body); err != nil {
		writeError(w, http.StatusBadRequest, "invalid json body")
		return
	}
	if body.Read == nil {
		writeError(w, http.StatusBadRequest, "read is required")
		return
	}
	seriesID := r.PathValue("id")
	if err := s.store.SetChaptersRead(r.Context(), seriesID, body.IDs, *body.Read); err != nil {
		s.fail(w, err)
		return
	}
	m, err := s.store.GetSeries(r.Context(), seriesID)
	if err != nil {
		s.fail(w, err)
		return
	}
	writeJSON(w, http.StatusOK, newSeriesJSON(m))
}

// GET /api/manga/chapters/{id}/pages/{index} — proxied page image.
func (s *Server) chapterPage(w http.ResponseWriter, r *http.Request) {
	ch, err := s.store.GetChapter(r.Context(), r.PathValue("id"))
	if err != nil {
		s.fail(w, err)
		return
	}
	m, err := s.store.GetSeries(r.Context(), ch.SeriesID)
	if err != nil {
		s.fail(w, err)
		return
	}
	idx, err := strconv.Atoi(r.PathValue("index"))
	if err != nil || idx < 0 {
		writeError(w, http.StatusBadRequest, "invalid page index")
		return
	}
	pages, err := s.source().Pages(r.Context(), m.SourceID, ch.SourceChapterID)
	if err != nil {
		s.mangaFail(w, err)
		return
	}
	if idx >= len(pages) {
		writeError(w, http.StatusNotFound, "page not found")
		return
	}
	if !s.source().Allowed(pages[idx]) {
		writeError(w, http.StatusBadGateway, "the page points somewhere unexpected")
		return
	}
	entry, err := s.images.get(r.Context(), pages[idx], func(ctx context.Context) (imageEntry, error) {
		resp, err := s.source().OpenImage(ctx, pages[idx])
		if err != nil {
			return imageEntry{}, err
		}
		defer func() { _ = resp.Body.Close() }()
		if resp.StatusCode != http.StatusOK {
			return imageEntry{}, &pageStatusError{status: resp.StatusCode}
		}
		data, err := io.ReadAll(io.LimitReader(resp.Body, 32<<20))
		if err != nil {
			return imageEntry{}, err
		}
		ct := resp.Header.Get("Content-Type")
		if ct == "" {
			ct = "image/jpeg"
		}
		return imageEntry{data: data, contentType: ct}, nil
	})
	if err != nil {
		var se *pageStatusError
		if errors.As(err, &se) {
			writeError(w, http.StatusBadGateway, se.Error())
			return
		}
		s.mangaFail(w, err)
		return
	}
	w.Header().Set("Content-Type", entry.contentType)
	w.Header().Set("Cache-Control", "public, max-age=86400")
	w.WriteHeader(http.StatusOK)
	_, _ = w.Write(entry.data)
}

type pageStatusError struct{ status int }

func (e *pageStatusError) Error() string {
	return fmt.Sprintf("the page answered %d", e.status)
}

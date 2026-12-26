package api

import (
	"encoding/json"
	"errors"
	"log"
	"net/http"
	"strings"

	"nightstand/backend/internal/store"
)

type feedJSON struct {
	URL        string `json:"url"`
	Title      string `json:"title"`
	ScrapeFull bool   `json:"scrapeFull"`
	CreatedAt  string `json:"createdAt"`
	UpdatedAt  string `json:"updatedAt"`
}

func newFeedJSON(f store.Feed) feedJSON {
	return feedJSON{
		URL:        f.URL,
		Title:      f.Title,
		ScrapeFull: f.ScrapeFull,
		CreatedAt:  f.CreatedAt.Format("2006-01-02T15:04:05Z07:00"),
		UpdatedAt:  f.UpdatedAt.Format("2006-01-02T15:04:05Z07:00"),
	}
}

func (s *Server) feedFail(w http.ResponseWriter, err error) {
	if errors.Is(err, store.ErrNotFound) {
		writeError(w, http.StatusNotFound, "feed not found")
		return
	}
	log.Printf("internal error: %v", err)
	writeError(w, http.StatusInternalServerError, "internal error")
}

type feedReadsJSON struct {
	Links []string `json:"links"`
}

func (s *Server) listFeedReads(w http.ResponseWriter, r *http.Request) {
	links, err := s.store.ListFeedReads(r.Context())
	if err != nil {
		s.feedFail(w, err)
		return
	}
	if links == nil {
		links = []string{}
	}
	writeJSON(w, http.StatusOK, feedReadsJSON{Links: links})
}

func (s *Server) putFeedReads(w http.ResponseWriter, r *http.Request) {
	var body struct {
		Links []string `json:"links"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 1<<20)).Decode(&body); err != nil {
		writeError(w, http.StatusBadRequest, "invalid json body")
		return
	}
	keys := make([]string, 0, len(body.Links))
	for _, link := range body.Links {
		link = strings.TrimSpace(link)
		if link != "" {
			keys = append(keys, link)
		}
	}
	if err := s.store.MarkFeedsRead(r.Context(), keys); err != nil {
		s.feedFail(w, err)
		return
	}
	links, err := s.store.ListFeedReads(r.Context())
	if err != nil {
		s.feedFail(w, err)
		return
	}
	writeJSON(w, http.StatusOK, feedReadsJSON{Links: links})
}

func (s *Server) listFeeds(w http.ResponseWriter, r *http.Request) {
	feeds, err := s.store.ListFeeds(r.Context())
	if err != nil {
		s.feedFail(w, err)
		return
	}
	out := make([]feedJSON, 0, len(feeds))
	for _, f := range feeds {
		out = append(out, newFeedJSON(f))
	}
	writeJSON(w, http.StatusOK, out)
}

func (s *Server) saveFeed(w http.ResponseWriter, r *http.Request) {
	var body struct {
		URL        string `json:"url"`
		Title      string `json:"title"`
		ScrapeFull bool   `json:"scrapeFull"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 64<<10)).Decode(&body); err != nil {
		writeError(w, http.StatusBadRequest, "invalid json body")
		return
	}
	u := strings.TrimSpace(body.URL)
	if u == "" {
		writeError(w, http.StatusBadRequest, "url cannot be empty")
		return
	}
	title := strings.TrimSpace(body.Title)
	if title == "" {
		title = u
	}
	f := store.Feed{URL: u, Title: title, ScrapeFull: body.ScrapeFull}
	if err := s.store.SaveFeed(r.Context(), &f); err != nil {
		s.feedFail(w, err)
		return
	}
	writeJSON(w, http.StatusCreated, newFeedJSON(f))
}

func (s *Server) patchFeed(w http.ResponseWriter, r *http.Request) {
	var body struct {
		URL        string  `json:"url"`
		Title      *string `json:"title"`
		ScrapeFull *bool   `json:"scrapeFull"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 64<<10)).Decode(&body); err != nil {
		writeError(w, http.StatusBadRequest, "invalid json body")
		return
	}
	u := strings.TrimSpace(body.URL)
	if u == "" {
		writeError(w, http.StatusBadRequest, "url cannot be empty")
		return
	}
	f, err := s.store.GetFeed(r.Context(), u)
	if err != nil {
		s.feedFail(w, err)
		return
	}
	if body.Title != nil {
		f.Title = strings.TrimSpace(*body.Title)
		if f.Title == "" {
			f.Title = f.URL
		}
	}
	if body.ScrapeFull != nil {
		f.ScrapeFull = *body.ScrapeFull
	}
	if err := s.store.SaveFeed(r.Context(), &f); err != nil {
		s.feedFail(w, err)
		return
	}
	writeJSON(w, http.StatusOK, newFeedJSON(f))
}

func (s *Server) deleteFeed(w http.ResponseWriter, r *http.Request) {
	u := strings.TrimSpace(r.URL.Query().Get("url"))
	if u == "" {
		writeError(w, http.StatusBadRequest, "missing url")
		return
	}
	if err := s.store.DeleteFeed(r.Context(), u); err != nil {
		s.feedFail(w, err)
		return
	}
	w.WriteHeader(http.StatusNoContent)
}

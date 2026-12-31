package api

import (
	"encoding/json"
	"errors"
	"fmt"
	"net/http"
	"sort"
)

const maxStatsBytes = 4 << 20

type bookStatsDay struct {
	Words    int64 `json:"words"`
	Millis   int64 `json:"millis"`
	Sessions int64 `json:"sessions"`
}

type bookStatsEntry struct {
	Title      string `json:"title"`
	Words      int64  `json:"words"`
	Millis     int64  `json:"millis"`
	Sessions   int64  `json:"sessions"`
	LastReadAt int64  `json:"lastReadAt"`
}

type bookStatsDoc struct {
	Days  map[string]bookStatsDay   `json:"days"`
	Books map[string]bookStatsEntry `json:"books"`
	Hours []int64                   `json:"hours"`
}

type mangaStatsDay struct {
	Pages    int64 `json:"pages"`
	Millis   int64 `json:"millis"`
	Sessions int64 `json:"sessions"`
	Chapters int64 `json:"chapters"`
}

type mangaStatsEntry struct {
	Title        string `json:"title"`
	Pages        int64  `json:"pages"`
	Millis       int64  `json:"millis"`
	Sessions     int64  `json:"sessions"`
	Chapters     int64  `json:"chapters"`
	ChapterCount int    `json:"chapterCount"`
	LastReadAt   int64  `json:"lastReadAt"`
}

type mangaStatsDoc struct {
	Days              map[string]mangaStatsDay   `json:"days"`
	Series            map[string]mangaStatsEntry `json:"series"`
	ChapterFurthest   map[string]int             `json:"chapterFurthest"`
	CompletedChapters []string                   `json:"completedChapters"`
	Hours             []int64                    `json:"hours"`
}

type statsResponse struct {
	Books bookStatsDoc  `json:"books"`
	Manga mangaStatsDoc `json:"manga"`
}

func emptyBookStats() bookStatsDoc {
	return bookStatsDoc{
		Days:  map[string]bookStatsDay{},
		Books: map[string]bookStatsEntry{},
		Hours: make([]int64, 24),
	}
}

func emptyMangaStats() mangaStatsDoc {
	return mangaStatsDoc{
		Days:              map[string]mangaStatsDay{},
		Series:            map[string]mangaStatsEntry{},
		ChapterFurthest:   map[string]int{},
		CompletedChapters: []string{},
		Hours:             make([]int64, 24),
	}
}

func normalizeBookDoc(doc *bookStatsDoc) {
	if doc.Days == nil {
		doc.Days = map[string]bookStatsDay{}
	}
	if doc.Books == nil {
		doc.Books = map[string]bookStatsEntry{}
	}
	hours := make([]int64, 24)
	copy(hours, doc.Hours)
	doc.Hours = hours
}

func normalizeMangaDoc(doc *mangaStatsDoc) {
	if doc.Days == nil {
		doc.Days = map[string]mangaStatsDay{}
	}
	if doc.Series == nil {
		doc.Series = map[string]mangaStatsEntry{}
	}
	if doc.ChapterFurthest == nil {
		doc.ChapterFurthest = map[string]int{}
	}
	if doc.CompletedChapters == nil {
		doc.CompletedChapters = []string{}
	}
	hours := make([]int64, 24)
	copy(hours, doc.Hours)
	doc.Hours = hours
}

func parseBookDoc(raw string) (bookStatsDoc, error) {
	doc := emptyBookStats()
	if raw != "" && raw != "{}" {
		if err := json.Unmarshal([]byte(raw), &doc); err != nil {
			return doc, err
		}
	}
	normalizeBookDoc(&doc)
	return doc, nil
}

func parseMangaDoc(raw string) (mangaStatsDoc, error) {
	doc := emptyMangaStats()
	if raw != "" && raw != "{}" {
		if err := json.Unmarshal([]byte(raw), &doc); err != nil {
			return doc, err
		}
	}
	normalizeMangaDoc(&doc)
	return doc, nil
}

func validateBookDelta(doc *bookStatsDoc) error {
	for _, day := range doc.Days {
		if day.Words < 0 || day.Millis < 0 || day.Sessions < 0 {
			return errors.New("stat values cannot be negative")
		}
	}
	for id, entry := range doc.Books {
		if id == "" {
			return errors.New("book id cannot be empty")
		}
		if entry.Words < 0 || entry.Millis < 0 || entry.Sessions < 0 || entry.LastReadAt < 0 {
			return errors.New("stat values cannot be negative")
		}
		if len(entry.Title) > 500 {
			return errors.New("book title is too long")
		}
	}
	for _, hour := range doc.Hours {
		if hour < 0 {
			return errors.New("hour values cannot be negative")
		}
	}
	return nil
}

func validateMangaDelta(doc *mangaStatsDoc) error {
	for _, day := range doc.Days {
		if day.Pages < 0 || day.Millis < 0 || day.Sessions < 0 || day.Chapters < 0 {
			return errors.New("stat values cannot be negative")
		}
	}
	for id, entry := range doc.Series {
		if id == "" {
			return errors.New("series id cannot be empty")
		}
		if entry.Pages < 0 || entry.Millis < 0 || entry.Sessions < 0 || entry.Chapters < 0 ||
			entry.ChapterCount < 0 || entry.LastReadAt < 0 {
			return errors.New("stat values cannot be negative")
		}
		if len(entry.Title) > 500 {
			return errors.New("series title is too long")
		}
	}
	for id, page := range doc.ChapterFurthest {
		if id == "" || page < -1 {
			return fmt.Errorf("invalid chapter furthest entry %q", id)
		}
	}
	return nil
}

func mergeBookStats(dst *bookStatsDoc, delta bookStatsDoc) {
	for day, add := range delta.Days {
		cur := dst.Days[day]
		cur.Words += add.Words
		cur.Millis += add.Millis
		cur.Sessions += add.Sessions
		dst.Days[day] = cur
	}
	for id, add := range delta.Books {
		cur := dst.Books[id]
		if add.Title != "" {
			cur.Title = add.Title
		}
		cur.Words += add.Words
		cur.Millis += add.Millis
		cur.Sessions += add.Sessions
		if add.LastReadAt > cur.LastReadAt {
			cur.LastReadAt = add.LastReadAt
		}
		dst.Books[id] = cur
	}
	for i := 0; i < 24; i++ {
		dst.Hours[i] += delta.Hours[i]
	}
}

func mergeMangaStats(dst *mangaStatsDoc, delta mangaStatsDoc) {
	for day, add := range delta.Days {
		cur := dst.Days[day]
		cur.Pages += add.Pages
		cur.Millis += add.Millis
		cur.Sessions += add.Sessions
		cur.Chapters += add.Chapters
		dst.Days[day] = cur
	}
	for id, add := range delta.Series {
		cur := dst.Series[id]
		if add.Title != "" {
			cur.Title = add.Title
		}
		cur.Pages += add.Pages
		cur.Millis += add.Millis
		cur.Sessions += add.Sessions
		cur.Chapters += add.Chapters
		if add.ChapterCount > cur.ChapterCount {
			cur.ChapterCount = add.ChapterCount
		}
		if add.LastReadAt > cur.LastReadAt {
			cur.LastReadAt = add.LastReadAt
		}
		dst.Series[id] = cur
	}
	for id, page := range delta.ChapterFurthest {
		if page > dst.ChapterFurthest[id] {
			dst.ChapterFurthest[id] = page
		}
	}
	if len(delta.CompletedChapters) > 0 {
		seen := make(map[string]bool, len(dst.CompletedChapters)+len(delta.CompletedChapters))
		merged := make([]string, 0, len(dst.CompletedChapters)+len(delta.CompletedChapters))
		for _, id := range dst.CompletedChapters {
			if id != "" && !seen[id] {
				seen[id] = true
				merged = append(merged, id)
			}
		}
		for _, id := range delta.CompletedChapters {
			if id != "" && !seen[id] {
				seen[id] = true
				merged = append(merged, id)
			}
		}
		sort.Strings(merged)
		dst.CompletedChapters = merged
	} else {
		sort.Strings(dst.CompletedChapters)
	}
	for i := 0; i < 24; i++ {
		dst.Hours[i] += delta.Hours[i]
	}
}

func (s *Server) getStats(w http.ResponseWriter, r *http.Request) {
	booksRaw, mangaRaw, err := s.store.GetStats(r.Context())
	if err != nil {
		s.fail(w, err)
		return
	}
	books, err := parseBookDoc(booksRaw)
	if err != nil {
		s.fail(w, err)
		return
	}
	manga, err := parseMangaDoc(mangaRaw)
	if err != nil {
		s.fail(w, err)
		return
	}
	writeJSON(w, http.StatusOK, statsResponse{Books: books, Manga: manga})
}

func (s *Server) syncStats(w http.ResponseWriter, r *http.Request) {
	var body struct {
		Books *bookStatsDoc  `json:"books"`
		Manga *mangaStatsDoc `json:"manga"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, maxStatsBytes)).Decode(&body); err != nil {
		writeError(w, http.StatusBadRequest, "invalid json body")
		return
	}
	booksDelta := emptyBookStats()
	if body.Books != nil {
		booksDelta = *body.Books
	}
	normalizeBookDoc(&booksDelta)
	if err := validateBookDelta(&booksDelta); err != nil {
		writeError(w, http.StatusBadRequest, err.Error())
		return
	}
	mangaDelta := emptyMangaStats()
	if body.Manga != nil {
		mangaDelta = *body.Manga
	}
	normalizeMangaDoc(&mangaDelta)
	if err := validateMangaDelta(&mangaDelta); err != nil {
		writeError(w, http.StatusBadRequest, err.Error())
		return
	}

	s.statsMu.Lock()
	defer s.statsMu.Unlock()
	booksRaw, mangaRaw, err := s.store.GetStats(r.Context())
	if err != nil {
		s.fail(w, err)
		return
	}
	books, err := parseBookDoc(booksRaw)
	if err != nil {
		s.fail(w, err)
		return
	}
	manga, err := parseMangaDoc(mangaRaw)
	if err != nil {
		s.fail(w, err)
		return
	}
	mergeBookStats(&books, booksDelta)
	mergeMangaStats(&manga, mangaDelta)
	booksJSON, err := json.Marshal(books)
	if err != nil {
		s.fail(w, err)
		return
	}
	mangaJSON, err := json.Marshal(manga)
	if err != nil {
		s.fail(w, err)
		return
	}
	if err := s.store.SaveStats(r.Context(), string(booksJSON), string(mangaJSON)); err != nil {
		s.fail(w, err)
		return
	}
	writeJSON(w, http.StatusOK, statsResponse{Books: books, Manga: manga})
}

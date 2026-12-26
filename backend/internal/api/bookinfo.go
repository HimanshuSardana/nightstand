package api

import (
	"context"
	"encoding/json"
	"errors"
	"html"
	"log"
	"net/http"
	"net/url"
	"regexp"
	"strconv"
	"strings"
	"sync"
	"time"

	"nightstand/backend/internal/cache"
	"nightstand/backend/internal/store"
)

// Upstream bases are variables so tests can point them at local servers.
var (
	googleBooksBase  = "https://www.googleapis.com/books/v1/volumes"
	openLibraryBase  = "https://openlibrary.org"
	bookInfoHTTP     = &http.Client{Timeout: 15 * time.Second}
	bookInfoCacheTTL = 24 * time.Hour
)

type bookInfoJSON struct {
	Title          string   `json:"title"`
	Authors        string   `json:"authors"`
	Description    string   `json:"description,omitempty"`
	PublishedYear  string   `json:"publishedYear,omitempty"`
	Publisher      string   `json:"publisher,omitempty"`
	PageCount      int      `json:"pageCount,omitempty"`
	ISBN10         string   `json:"isbn10,omitempty"`
	ISBN13         string   `json:"isbn13,omitempty"`
	ThumbnailURL   string   `json:"thumbnailUrl,omitempty"`
	AverageRating  float64  `json:"averageRating,omitempty"`
	RatingsCount   int      `json:"ratingsCount,omitempty"`
	Categories     []string `json:"categories,omitempty"`
	GoodreadsURL   string   `json:"goodreadsUrl"`
	GoogleBooksURL string   `json:"googleBooksUrl,omitempty"`
	OpenLibraryURL string   `json:"openLibraryUrl,omitempty"`
}

type bookInfoCacheEntry struct {
	info    bookInfoJSON
	expires time.Time
	err     error
}

var (
	bookInfoCache    sync.Map // map[string]bookInfoCacheEntry, keyed by book ID
	bookInfoGroup    cache.Group[bookInfoJSON]
	errBookInfoFetch = errors.New("could not look up this book")
)

const bookInfoFailureTTL = time.Minute

func bookInfoCacheKey(id string) string { return "bookinfo:" + id }

func (s *Server) bookInfo(w http.ResponseWriter, r *http.Request) {
	book, err := s.store.Get(r.Context(), r.PathValue("id"))
	if err != nil {
		s.fail(w, err)
		return
	}
	if entry, ok := cachedBookInfo(book.ID); ok {
		if entry.err != nil {
			writeError(w, http.StatusBadGateway, entry.err.Error())
			return
		}
		writeJSON(w, http.StatusOK, entry.info)
		return
	}

	info, err := bookInfoGroup.Do(r.Context(), book.ID, func(ctx context.Context) (bookInfoJSON, error) {
		if entry, ok := cachedBookInfo(book.ID); ok {
			return entry.info, entry.err
		}
		now := time.Now()
		if raw, expires, ok, cerr := s.store.GetCache(ctx, bookInfoCacheKey(book.ID), now); cerr == nil && ok {
			var stored bookInfoJSON
			if json.Unmarshal(raw, &stored) == nil {
				bookInfoCache.Store(book.ID, bookInfoCacheEntry{info: stored, expires: expires})
				return stored, nil
			}
		}
		return s.loadBookInfo(ctx, book)
	})
	if err != nil {
		writeError(w, http.StatusBadGateway, err.Error())
		return
	}
	writeJSON(w, http.StatusOK, info)
}

func cachedBookInfo(id string) (bookInfoCacheEntry, bool) {
	if entry, ok := bookInfoCache.Load(id); ok {
		if cached, ok := entry.(bookInfoCacheEntry); ok && time.Now().Before(cached.expires) {
			return cached, true
		}
	}
	return bookInfoCacheEntry{}, false
}

func (s *Server) loadBookInfo(ctx context.Context, book store.Book) (bookInfoJSON, error) {
	title := cleanBookTitle(book.Title)
	author := book.Author
	if strings.HasPrefix(strings.ToLower(author), "unknown") {
		author = ""
	}
	query := title
	if author != "" {
		query += " " + author
	}

	googleCh := make(chan *bookInfoJSON, 1)
	olCh := make(chan *bookInfoJSON, 1)
	go func() { googleCh <- googleBooksInfo(ctx, title, author) }()
	go func() { olCh <- openLibraryInfo(ctx, title, author) }()
	google := <-googleCh
	openLib := <-olCh

	if google == nil && openLib == nil {
		bookInfoCache.Store(book.ID, bookInfoCacheEntry{expires: time.Now().Add(bookInfoFailureTTL), err: errBookInfoFetch})
		return bookInfoJSON{}, errBookInfoFetch
	}
	info := mergeBookInfo(google, openLib, title, author, query)
	expires := time.Now().Add(bookInfoCacheTTL)
	bookInfoCache.Store(book.ID, bookInfoCacheEntry{info: info, expires: expires})
	if raw, err := json.Marshal(info); err == nil {
		if err := s.store.PutCache(ctx, bookInfoCacheKey(book.ID), raw, expires); err != nil {
			log.Printf("persist book info %s: %v", book.ID, err)
		}
	}
	return info, nil
}

func mergeBookInfo(google, openLib *bookInfoJSON, title, author, query string) bookInfoJSON {
	pickStr := func(values ...string) string {
		for _, v := range values {
			if v != "" {
				return v
			}
		}
		return ""
	}
	merged := bookInfoJSON{GoodreadsURL: "https://www.goodreads.com/search?q=" + url.QueryEscape(query)}
	switch {
	case google != nil && openLib != nil:
		merged = *google
		merged.Description = pickStr(google.Description, openLib.Description)
		merged.PublishedYear = pickStr(google.PublishedYear, openLib.PublishedYear)
		merged.Publisher = pickStr(google.Publisher, openLib.Publisher)
		if merged.PageCount == 0 {
			merged.PageCount = openLib.PageCount
		}
		merged.ISBN10 = pickStr(google.ISBN10, openLib.ISBN10)
		merged.ISBN13 = pickStr(google.ISBN13, openLib.ISBN13)
		merged.ThumbnailURL = pickStr(google.ThumbnailURL, openLib.ThumbnailURL)
		if merged.AverageRating == 0 {
			merged.AverageRating = openLib.AverageRating
		}
		if merged.RatingsCount == 0 {
			merged.RatingsCount = openLib.RatingsCount
		}
		if len(merged.Categories) == 0 {
			merged.Categories = openLib.Categories
		}
		merged.OpenLibraryURL = openLib.OpenLibraryURL
	case google != nil:
		merged = *google
	case openLib != nil:
		merged = *openLib
	}
	if merged.Title == "" {
		merged.Title = title
	}
	if merged.Authors == "" {
		merged.Authors = author
	}
	if merged.GoodreadsURL == "" {
		merged.GoodreadsURL = "https://www.goodreads.com/search?q=" + url.QueryEscape(query)
	}
	return merged
}

var trailingGroupRe = regexp.MustCompile(`\s*(\([^)]*\)|\[[^\]]*\])\s*$`)

func cleanBookTitle(title string) string {
	cleaned := title
	for {
		next := trailingGroupRe.ReplaceAllString(cleaned, "")
		if next == cleaned {
			break
		}
		cleaned = next
	}
	cleaned = strings.TrimSpace(cleaned)
	if cleaned == "" {
		return strings.TrimSpace(title)
	}
	return cleaned
}

func scoreMatch(candidateTitle, candidateAuthor, wantedTitle, wantedAuthor string) int {
	score := 0
	ct := strings.ToLower(candidateTitle)
	wt := strings.ToLower(wantedTitle)
	switch {
	case ct == wt:
		score += 3
	case strings.Contains(ct, wt) || strings.Contains(wt, ct):
		score += 2
	}
	if wantedAuthor != "" {
		ca := strings.ToLower(candidateAuthor)
		wa := strings.ToLower(wantedAuthor)
		first := strings.TrimSpace(strings.Split(wa, ",")[0])
		if strings.Contains(ca, wa) || (first != "" && strings.Contains(ca, first)) {
			score += 2
		}
	}
	return score
}

func fetchJSON(ctx context.Context, target string, out any) bool {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, target, nil)
	if err != nil {
		return false
	}
	req.Header.Set("Accept", "application/json")
	req.Header.Set("User-Agent", "NightstandServer/0.1")
	resp, err := bookInfoHTTP.Do(req)
	if err != nil {
		return false
	}
	defer resp.Body.Close()
	if resp.StatusCode < 200 || resp.StatusCode >= 300 {
		return false
	}
	return json.NewDecoder(resp.Body).Decode(out) == nil
}

type googleBooksResponse struct {
	Items []struct {
		VolumeInfo struct {
			Title         string   `json:"title"`
			Authors       []string `json:"authors"`
			Description   string   `json:"description"`
			PublishedDate string   `json:"publishedDate"`
			Publisher     string   `json:"publisher"`
			PageCount     int      `json:"pageCount"`
			Categories    []string `json:"categories"`
			AverageRating float64  `json:"averageRating"`
			RatingsCount  int      `json:"ratingsCount"`
			InfoLink      string   `json:"infoLink"`
			ImageLinks    struct {
				Thumbnail string `json:"thumbnail"`
			} `json:"imageLinks"`
			IndustryIdentifiers []struct {
				Type       string `json:"type"`
				Identifier string `json:"identifier"`
			} `json:"industryIdentifiers"`
		} `json:"volumeInfo"`
	} `json:"items"`
}

func googleBooksInfo(ctx context.Context, title, author string) *bookInfoJSON {
	q := "intitle:" + title
	if author != "" {
		q += "+inauthor:" + author
	}
	target := googleBooksBase + "?q=" + url.QueryEscape(q) + "&maxResults=5"
	var resp googleBooksResponse
	if !fetchJSON(ctx, target, &resp) || len(resp.Items) == 0 {
		return nil
	}
	best := 0
	bestScore := -1
	for i, item := range resp.Items {
		score := scoreMatch(item.VolumeInfo.Title, strings.Join(item.VolumeInfo.Authors, ", "), title, author)
		if score > bestScore {
			bestScore = score
			best = i
		}
	}
	info := resp.Items[best].VolumeInfo
	out := &bookInfoJSON{
		Title:          info.Title,
		Authors:        strings.Join(info.Authors, ", "),
		Description:    stripHTML(info.Description),
		Publisher:      info.Publisher,
		PageCount:      info.PageCount,
		ThumbnailURL:   strings.Replace(info.ImageLinks.Thumbnail, "http://", "https://", 1),
		AverageRating:  info.AverageRating,
		RatingsCount:   info.RatingsCount,
		Categories:     info.Categories,
		GoogleBooksURL: info.InfoLink,
	}
	if len(info.PublishedDate) == 4 {
		out.PublishedYear = info.PublishedDate
	}
	for _, id := range info.IndustryIdentifiers {
		switch id.Type {
		case "ISBN_10":
			out.ISBN10 = id.Identifier
		case "ISBN_13":
			out.ISBN13 = id.Identifier
		}
	}
	if out.Title == "" {
		out.Title = title
	}
	return out
}

type openLibrarySearchResponse struct {
	Docs []struct {
		Title            string   `json:"title"`
		AuthorName       []string `json:"author_name"`
		FirstPublishYear int      `json:"first_publish_year"`
		CoverI           int      `json:"cover_i"`
		Key              string   `json:"key"`
		ISBN             []string `json:"isbn"`
		RatingsAverage   float64  `json:"ratings_average"`
		RatingsCount     int      `json:"ratings_count"`
	} `json:"docs"`
}

func openLibraryInfo(ctx context.Context, title, author string) *bookInfoJSON {
	params := url.Values{}
	params.Set("title", title)
	if author != "" {
		params.Set("author", author)
	}
	params.Set("limit", "5")
	params.Set("fields", "title,author_name,first_publish_year,cover_i,key,isbn,ratings_average,ratings_count")
	target := openLibraryBase + "/search.json?" + params.Encode()
	var resp openLibrarySearchResponse
	if !fetchJSON(ctx, target, &resp) || len(resp.Docs) == 0 {
		return nil
	}
	best := 0
	bestScore := -1
	for i, doc := range resp.Docs {
		score := scoreMatch(doc.Title, strings.Join(doc.AuthorName, ", "), title, author)
		if score > bestScore {
			bestScore = score
			best = i
		}
	}
	doc := resp.Docs[best]
	out := &bookInfoJSON{
		Title:         doc.Title,
		Authors:       strings.Join(doc.AuthorName, ", "),
		AverageRating: doc.RatingsAverage,
		RatingsCount:  doc.RatingsCount,
	}
	if doc.FirstPublishYear > 0 {
		out.PublishedYear = strconv.Itoa(doc.FirstPublishYear)
	}
	if doc.CoverI > 0 {
		out.ThumbnailURL = "https://covers.openlibrary.org/b/id/" + strconv.Itoa(doc.CoverI) + "-M.jpg"
	}
	for _, isbn := range doc.ISBN {
		if len(isbn) == 13 && out.ISBN13 == "" {
			out.ISBN13 = isbn
		}
		if len(isbn) == 10 && out.ISBN10 == "" {
			out.ISBN10 = isbn
		}
	}
	if strings.HasPrefix(doc.Key, "/works/") {
		out.OpenLibraryURL = "https://openlibrary.org" + doc.Key
		var work struct {
			Description json.RawMessage `json:"description"`
		}
		if fetchJSON(ctx, openLibraryBase+doc.Key+".json", &work) && len(work.Description) > 0 {
			var plain string
			if json.Unmarshal(work.Description, &plain) == nil {
				out.Description = plain
			} else {
				var wrapped struct {
					Value string `json:"value"`
				}
				if json.Unmarshal(work.Description, &wrapped) == nil {
					out.Description = wrapped.Value
				}
			}
		}
	}
	if out.Title == "" {
		out.Title = title
	}
	return out
}

var htmlTagRe = regexp.MustCompile(`<[^>]*>`)

func stripHTML(s string) string {
	s = htmlTagRe.ReplaceAllString(s, " ")
	s = html.UnescapeString(s)
	return strings.Join(strings.Fields(s), " ")
}

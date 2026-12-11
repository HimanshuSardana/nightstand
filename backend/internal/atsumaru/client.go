// Package atsumaru is a Go port of the Keiyoushi Atsumaru extension
// (src/en/atsumaru): a Mihon extension is an Android APK and cannot run in
// this Go binary, so the same HTTP/JSON API the extension calls is spoken
// here directly. Endpoints, DTOs and the CDN/promo handling mirror Atsumaru.kt
// and Dto.kt in keiyoushi/extensions-source.
//
// https://github.com/keiyoushi/extensions-source/tree/main/src/en/atsumaru
package atsumaru

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/url"
	"sort"
	"strconv"
	"strings"
	"sync"
	"time"
)

const defaultBase = "https://atsumaru.com"
const browseLimit = 40

var browseTypes = []string{"Manga", "Manwha", "Manhua", "OEL"}

const userAgent = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126 Safari/537.36"

// Series is a manga as the browse/search listings carry it (id is the slug).
type Series struct {
	ID        string `json:"id"`
	Title     string `json:"title"`
	Thumbnail string `json:"thumbnailUrl,omitempty"`
	Type      string `json:"type,omitempty"`
}

// Detail is a manga's full record. Field names follow Dto.kt's MangaPageDto.
type Detail struct {
	ID           string
	Title        string
	Thumbnail    string
	Author       string
	Artist       string
	Description  string
	Status       string // ongoing | completed | hiatus | canceled
	Type         string
	Genres       []string
	Tags         []string
	OtherNames   []string
	ReleasedYear int
	Views        string
	Relations    []Relation
}

type Relation struct {
	Type      string
	SeriesID  string
	Title     string
	Thumbnail string
}

// Chapter mirrors ChapterDto.
type Chapter struct {
	ID                string
	Number            float64
	Title             string
	Scanlator         string
	ScanlationMangaID string
	DateUpload        int64 // millis
}

// Client talks to Atsumaru. Base is overridable for tests; HTTP is shared.
// MinInterval rate-limits requests (the extension uses OkHttp rateLimit(2)).
type Client struct {
	Base        string
	HTTP        *http.Client
	MinInterval time.Duration

	mu   sync.Mutex
	last time.Time
}

func New() *Client {
	return &Client{
		Base:        defaultBase,
		HTTP:        &http.Client{Timeout: 30 * time.Second},
		MinInterval: 500 * time.Millisecond,
	}
}

func (c *Client) base() string {
	if c.Base != "" {
		return strings.TrimSuffix(c.Base, "/")
	}
	return defaultBase
}

func (c *Client) httpClient() *http.Client {
	if c.HTTP != nil {
		return c.HTTP
	}
	return &http.Client{Timeout: 30 * time.Second}
}

func (c *Client) throttle(ctx context.Context) error {
	if c.MinInterval <= 0 {
		return nil
	}
	c.mu.Lock()
	wait := c.MinInterval - time.Since(c.last)
	c.last = time.Now()
	c.mu.Unlock()
	if wait <= 0 {
		return nil
	}
	t := time.NewTimer(wait)
	defer t.Stop()
	select {
	case <-ctx.Done():
		return ctx.Err()
	case <-t.C:
		return nil
	}
}

// getJSON GETs raw (already-built URL) with the headers the site expects
// (Fetch.XHR in the extension) and decodes into v.
func (c *Client) getJSON(ctx context.Context, raw string, v any) error {
	if err := c.throttle(ctx); err != nil {
		return err
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, raw, nil)
	if err != nil {
		return err
	}
	req.Header.Set("User-Agent", userAgent)
	req.Header.Set("X-Requested-With", "XMLHttpRequest")
	req.Header.Set("Accept", "application/json")
	resp, err := c.httpClient().Do(req)
	if err != nil {
		return err
	}
	defer func() { _ = resp.Body.Close() }()
	if resp.StatusCode != http.StatusOK {
		return fmt.Errorf("atsumaru answered %d", resp.StatusCode)
	}
	body, err := io.ReadAll(resp.Body)
	if err != nil {
		return err
	}
	if err := json.Unmarshal(body, v); err != nil {
		return fmt.Errorf("atsumaru reply: %w", err)
	}
	return nil
}

// CDNURL resolves a relative image path onto cdn.<host>, as Dto.kt's cdnUrl.
func (c *Client) CDNURL(path string) string {
	if path == "" {
		return ""
	}
	if strings.HasPrefix(path, "http://") || strings.HasPrefix(path, "https://") {
		return path
	}
	base, err := url.Parse(c.base())
	if err != nil {
		return path
	}
	host := "cdn." + base.Hostname()
	if ip := net.ParseIP(base.Hostname()); ip != nil {
		// IP hosts (local test servers) have no subdomain form; keep the
		// host (and port) so the CDN path stays on the same origin.
		host = base.Host
	} else if port := base.Port(); port != "" {
		host += ":" + port
	}
	u := &url.URL{Scheme: base.Scheme, Host: host, Path: "/static/"}
	ref, err := url.Parse(path)
	if err != nil {
		return path
	}
	if strings.HasPrefix(ref.Path, "/static/") {
		u.Path = ref.Path
		u.RawQuery = ref.RawQuery
		return u.String()
	}
	if strings.HasPrefix(ref.Path, "/") {
		// Absolute paths resolve against the host root; the CDN serves them
		// under /static/, so keep the whole path under it.
		u.Path += strings.TrimPrefix(ref.Path, "/")
		u.RawQuery = ref.RawQuery
		return u.String()
	}
	return u.ResolveReference(ref).String()
}

func (c *Client) buildURL(path string, q url.Values) string {
	u := c.base() + path
	if len(q) > 0 {
		u += "?" + q.Encode()
	}
	return u
}

type browseMangaDTO struct {
	ID         string  `json:"id"`
	Title      string  `json:"title"`
	LargeImage *string `json:"largeImage"`
	PosterMed  *string `json:"posterMedium"`
	Medium     *string `json:"medium"`
}

func (d browseMangaDTO) series(c *Client) Series {
	thumb := ""
	if d.LargeImage != nil && *d.LargeImage != "" {
		thumb = c.CDNURL(*d.LargeImage)
	} else if d.PosterMed != nil && *d.PosterMed != "" {
		thumb = c.CDNURL(strings.Replace(*d.PosterMed, "-medium.", "-large.", 1))
	}
	return Series{ID: d.ID, Title: d.Title, Thumbnail: thumb}
}

type browseResp struct {
	Items []browseMangaDTO `json:"items"`
}

// Popular / Latest mirror getBrowsePage("popular"|"recentlyUpdated").
func (c *Client) Popular(ctx context.Context, page int) ([]Series, bool, error) {
	return c.browse(ctx, "popular", page, "daily")
}

func (c *Client) Latest(ctx context.Context, page int) ([]Series, bool, error) {
	return c.browse(ctx, "recentlyUpdated", page, "")
}

func (c *Client) browse(ctx context.Context, path string, page int, timeframe string) ([]Series, bool, error) {
	if page < 1 {
		page = 1
	}
	q := url.Values{}
	q.Set("offset", strconv.Itoa((page-1)*browseLimit))
	q.Set("limit", strconv.Itoa(browseLimit))
	q.Set("types", strings.Join(browseTypes, ","))
	q.Set("mediums", "Comic")
	if timeframe != "" {
		q.Set("timeframe", timeframe)
	}
	var resp browseResp
	if err := c.getJSON(ctx, c.buildURL("/api/home2/"+path, q), &resp); err != nil {
		return nil, false, err
	}
	out := make([]Series, 0, len(resp.Items))
	for _, it := range resp.Items {
		out = append(out, it.series(c))
	}
	return out, len(resp.Items) == browseLimit, nil
}

type searchResp struct {
	Page  int `json:"page"`
	Found int `json:"found"`
	Hits  []struct {
		Document browseMangaDTO `json:"document"`
	} `json:"hits"`
	RequestParams struct {
		PerPage int `json:"per_page"`
	} `json:"request_params"`
}

// Search mirrors getSearchMangaList's Typesense call (popularity sort, safe
// titles by default — the extension's AdultContent.HIDE default).
func (c *Client) Search(ctx context.Context, query string, page int) ([]Series, bool, error) {
	if page < 1 {
		page = 1
	}
	q := url.Values{}
	repl := query
	if strings.TrimSpace(repl) == "" {
		repl = "*"
	}
	q.Set("q", repl)
	q.Set("query_by", "title,englishTitle,otherNames,authors,acronyms")
	q.Set("query_by_weights", "4,3,2,2,1")
	q.Set("num_typos", "4,3,2,1,0")
	q.Set("prefix", "true,true,true,true,false")
	q.Set("include_fields", "id,title,posterMedium")
	filter := "medium:!=[`Novel`] && isAdult:=false && hidden:!=true"
	if strings.TrimSpace(query) != "" {
		filter = "medium:!=[`Novel`] && isAdult:=false && views:>0 && hidden:!=true"
		q.Set("infix", "off,off,fallback,off,off")
	} else {
		q.Set("sort_by", "views:desc")
	}
	// exclude novels; the site spells Manhwa "Manwha"
	q.Set("filter_by", filter)
	q.Set("page", strconv.Itoa(page))
	q.Set("per_page", strconv.Itoa(browseLimit))
	var resp searchResp
	if err := c.getJSON(ctx, c.buildURL("/collections/manga/documents/search", q), &resp); err != nil {
		return nil, false, err
	}
	out := make([]Series, 0, len(resp.Hits))
	for _, h := range resp.Hits {
		out = append(out, h.Document.series(c))
	}
	hasNext := resp.RequestParams.PerPage > 0 && resp.Page*resp.RequestParams.PerPage < resp.Found
	return out, hasNext, nil
}

type mangaObjectDTO struct {
	MangaPage mangaPageDTO `json:"mangaPage"`
}

type mangaPageDTO struct {
	ID     string `json:"id"`
	Title  string `json:"title"`
	Poster struct {
		LargeImage string `json:"largeImage"`
	} `json:"poster"`
	Authors []struct {
		Name string  `json:"name"`
		Type *string `json:"type"`
	} `json:"authors"`
	Synopsis *string `json:"synopsis"`
	Genres   []struct {
		Name string `json:"name"`
	} `json:"genres"`
	Tags []struct {
		Name string `json:"name"`
	} `json:"tags"`
	Released   *int64   `json:"released"`
	Status     *string  `json:"status"`
	Type       *string  `json:"type"`
	Views      *string  `json:"views"`
	AvgRating  *float64 `json:"avgRating"`
	OtherNames []string `json:"otherNames"`
	Scanlators []struct {
		ID    string `json:"id"`
		Name  string `json:"name"`
		Score int    `json:"score"`
	} `json:"scanlators"`
	Relations []struct {
		Type  string         `json:"type"`
		Manga browseMangaDTO `json:"manga"`
	} `json:"relations"`
	Recommendations []browseMangaDTO `json:"recommendations"`
	SimilarManga    []browseMangaDTO `json:"similarManga"`
}

func (d mangaPageDTO) toDetail(c *Client) Detail {
	var authors, artists []string
	for _, a := range d.Authors {
		if a.Type != nil && *a.Type == "Artist" {
			artists = append(artists, a.Name)
		} else {
			authors = append(authors, a.Name)
		}
	}
	genres := make([]string, 0, len(d.Genres))
	for _, g := range d.Genres {
		genres = append(genres, g.Name)
	}
	tags := make([]string, 0, len(d.Tags))
	for _, t := range d.Tags {
		tags = append(tags, t.Name)
	}
	det := Detail{
		ID:         d.ID,
		Title:      d.Title,
		Thumbnail:  c.CDNURL(d.Poster.LargeImage),
		Author:     strings.Join(authors, ", "),
		Artist:     strings.Join(artists, ", "),
		Genres:     genres,
		Tags:       tags,
		OtherNames: d.OtherNames,
	}
	if d.Synopsis != nil {
		det.Description = *d.Synopsis
	}
	if d.Status != nil {
		det.Status = strings.ToLower(*d.Status)
	}
	if d.Type != nil {
		t := *d.Type
		if t == "Manwha" {
			t = "Manhwa"
		}
		det.Type = t
	}
	if d.Released != nil && *d.Released > 0 {
		det.ReleasedYear = time.UnixMilli(*d.Released).UTC().Year()
	}
	if d.Views != nil {
		det.Views = *d.Views
	}
	for _, r := range d.Relations {
		if r.Manga.Medium != nil && *r.Manga.Medium == "Novel" {
			continue
		}
		s := r.Manga.series(c)
		det.Relations = append(det.Relations, Relation{Type: r.Type, SeriesID: s.ID, Title: s.Title, Thumbnail: s.Thumbnail})
	}
	return det
}

func (c *Client) scanlators(ctx context.Context, id string) (map[string]string, map[string]int, error) {
	var obj mangaObjectDTO
	q := url.Values{"id": {id}}
	if err := c.getJSON(ctx, c.buildURL("/api/manga/page", q), &obj); err != nil {
		return nil, nil, err
	}
	names := map[string]string{}
	scores := map[string]int{}
	for _, s := range obj.MangaPage.Scanlators {
		names[s.ID] = s.Name
		scores[s.ID] = s.Score
	}
	return names, scores, nil
}

// FetchDetail fetches the manga page DTO (details + scanlators + relations).
func (c *Client) FetchDetail(ctx context.Context, id string) (Detail, error) {
	var obj mangaObjectDTO
	q := url.Values{"id": {id}}
	if err := c.getJSON(ctx, c.buildURL("/api/manga/page", q), &obj); err != nil {
		return Detail{}, err
	}
	return obj.MangaPage.toDetail(c), nil
}

type chapterDTO struct {
	ID                string          `json:"id"`
	Number            float64         `json:"number"`
	Title             string          `json:"title"`
	ScanlationMangaID *string         `json:"scanlationMangaId"`
	Date              json.RawMessage `json:"createdAt"`
}

func (d chapterDTO) dateUpload() int64 {
	if len(d.Date) == 0 || string(d.Date) == "null" {
		return 0
	}
	var n int64
	if err := json.Unmarshal(d.Date, &n); err == nil {
		return n
	}
	var s string
	if err := json.Unmarshal(d.Date, &s); err == nil {
		if t, err := time.Parse(time.RFC3339, s); err == nil {
			return t.UnixMilli()
		}
	}
	return 0
}

type allChaptersResp struct {
	Chapters []chapterDTO `json:"chapters"`
}

// Chapters fetches allChapters and resolves scanlator names (the extension's
// getMangaUpdate path). Sorted newest number first, then newest upload.
func (c *Client) Chapters(ctx context.Context, mangaID string) ([]Chapter, error) {
	var resp allChaptersResp
	q := url.Values{"mangaId": {mangaID}}
	if err := c.getJSON(ctx, c.buildURL("/api/manga/allChapters", q), &resp); err != nil {
		return nil, err
	}
	names, _, err := c.scanlators(ctx, mangaID)
	if err != nil {
		names = map[string]string{}
	}
	out := make([]Chapter, 0, len(resp.Chapters))
	for _, d := range resp.Chapters {
		ch := Chapter{
			ID:         d.ID,
			Number:     d.Number,
			Title:      d.Title,
			DateUpload: d.dateUpload(),
		}
		if d.ScanlationMangaID != nil {
			ch.ScanlationMangaID = *d.ScanlationMangaID
			ch.Scanlator = names[*d.ScanlationMangaID]
		}
		out = append(out, ch)
	}
	sortChapters(out)
	return out, nil
}

func sortChapters(chs []Chapter) {
	sort.Slice(chs, func(i, j int) bool {
		a, b := chs[i], chs[j]
		if a.Number != b.Number {
			return a.Number > b.Number
		}
		if a.Scanlator != b.Scanlator {
			return a.Scanlator < b.Scanlator
		}
		return a.DateUpload > b.DateUpload
	})
}

type pageObjectDTO struct {
	ReadChapter struct {
		Pages []struct {
			Image string `json:"image"`
		} `json:"pages"`
	} `json:"readChapter"`
}

func (c *Client) fetchPages(ctx context.Context, mangaID, chapterID string) ([]string, error) {
	var obj pageObjectDTO
	q := url.Values{}
	q.Set("mangaId", mangaID)
	q.Set("chapterId", chapterID)
	if err := c.getJSON(ctx, c.buildURL("/api/read/chapter", q), &obj); err != nil {
		return nil, err
	}
	out := make([]string, 0, len(obj.ReadChapter.Pages))
	for _, p := range obj.ReadChapter.Pages {
		out = append(out, c.CDNURL(p.Image))
	}
	return out, nil
}

func isPromo(pages []string) bool {
	return len(pages) == 1 && strings.Contains(pages[0], "/static/promo/")
}

// Pages fetches a chapter's page image URLs, applying the extension's promo
// workaround: a single promo page means the daily limit was hit; HEAD the
// android download endpoint then retry once.
func (c *Client) Pages(ctx context.Context, mangaID, chapterID string) ([]string, error) {
	slug, _, _ := strings.Cut(mangaID, "/")
	_ = slug
	pages, err := c.fetchPages(ctx, mangaID, chapterID)
	if err != nil {
		return nil, err
	}
	if isPromo(pages) {
		c.headAndroid(ctx)
		pages2, err := c.fetchPages(ctx, mangaID, chapterID)
		if err != nil {
			return nil, err
		}
		if isPromo(pages2) {
			return nil, fmt.Errorf("chapter limit reached, try again later")
		}
		return pages2, nil
	}
	return pages, nil
}

func (c *Client) headAndroid(ctx context.Context) {
	req, err := http.NewRequestWithContext(ctx, http.MethodHead, c.base()+"/api/android/download", nil)
	if err != nil {
		return
	}
	req.Header.Set("User-Agent", userAgent)
	req.Header.Set("X-Requested-With", "XMLHttpRequest")
	resp, err := c.httpClient().Do(req)
	if err == nil {
		_ = resp.Body.Close()
	}
}

// OpenImage fetches one page image (proxied by the api so CDN headers/referer
// are the server's, and so the browser never hits the CDN directly).
func (c *Client) OpenImage(ctx context.Context, imageURL string) (*http.Response, error) {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, imageURL, nil)
	if err != nil {
		return nil, err
	}
	req.Header.Set("User-Agent", userAgent)
	req.Header.Set("Referer", c.base()+"/")
	return c.httpClient().Do(req)
}

// Allowed reports whether a url belongs to this Atsumaru (or its CDN), so a
// client cannot make the server fetch arbitrary urls.
func (c *Client) Allowed(raw string) bool {
	parsed, err := url.Parse(raw)
	if err != nil || (parsed.Scheme != "http" && parsed.Scheme != "https") {
		return false
	}
	base, err := url.Parse(c.base())
	if err != nil {
		return false
	}
	host := parsed.Hostname()
	if host == base.Hostname() || host == "cdn."+base.Hostname() {
		return true
	}
	// Same-origin test servers: CDN urls keep the base host (with port).
	return parsed.Host == base.Host
}

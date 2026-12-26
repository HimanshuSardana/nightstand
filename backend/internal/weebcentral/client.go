// Package weebcentral is a Go port of the Keiyoushi Weeb Central extension
// (src/en/weebcentral): a Mihon extension is an Android APK and cannot run in
// this Go binary, so the same HTML endpoints the extension scrapes are parsed
// here directly.
//
// https://github.com/keiyoushi/extensions-source/tree/main/src/en/weebcentral
package weebcentral

import (
	"context"
	"errors"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/url"
	"regexp"
	"strconv"
	"strings"
	"sync"
	"time"

	"golang.org/x/net/html"

	"nightstand/backend/internal/cache"
)

const defaultBase = "https://weebcentral.com"

// The site's search API caps a page at 32 entries regardless of `limit`.
const fetchLimit = 32

const userAgent = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126 Safari/537.36"

const (
	browseTTL   = 10 * time.Minute
	detailTTL   = 30 * time.Minute
	chaptersTTL = 10 * time.Minute
	pagesTTL    = 10 * time.Minute
)

// Series is an entry of a browse/search listing. ID is the ULID path segment.
type Series struct {
	ID        string `json:"id"`
	Title     string `json:"title"`
	Thumbnail string `json:"thumbnailUrl,omitempty"`
}

// Relation is an entry of a series' "Related Series" list.
type Relation struct {
	Type     string
	SeriesID string
	Title    string
}

// Detail is a series page.
type Detail struct {
	ID          string
	Title       string
	Description string
	Author      string
	Status      string // ongoing | completed | hiatus | canceled
	Type        string
	Genres      []string
	CoverURL    string
	Relations   []Relation
}

// Chapter is one row of the full chapter list.
type Chapter struct {
	ID         string
	Number     float64
	Title      string
	Scanlator  string
	DateUpload int64 // millis
}

type browseResult struct {
	list    []Series
	hasNext bool
}

// Client talks to Weeb Central. Base overrides the origin for tests.
type Client struct {
	Base        string
	HTTP        *http.Client
	MinInterval time.Duration

	mu   sync.Mutex
	last time.Time

	cacheOnce     sync.Once
	browseCache   *cache.Cache[browseResult]
	detailCache   *cache.Cache[Detail]
	chaptersCache *cache.Cache[[]Chapter]
	pagesCache    *cache.Cache[[]string]
}

func New() *Client {
	c := &Client{
		Base:        defaultBase,
		HTTP:        &http.Client{Timeout: 30 * time.Second},
		MinInterval: 800 * time.Millisecond,
	}
	c.ensureCaches()
	return c
}

func (c *Client) ensureCaches() {
	c.cacheOnce.Do(func() {
		if c.browseCache == nil {
			c.browseCache = cache.New[browseResult](browseTTL, 128)
		}
		if c.detailCache == nil {
			c.detailCache = cache.New[Detail](detailTTL, 128)
		}
		if c.chaptersCache == nil {
			c.chaptersCache = cache.New[[]Chapter](chaptersTTL, 128)
		}
		if c.pagesCache == nil {
			c.pagesCache = cache.New[[]string](pagesTTL, 256)
		}
	})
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

// throttle spaces requests to the site itself; images live on other hosts and
// are not throttled (the extension does the same with rateLimit(1, 2s)).
func (c *Client) throttle(ctx context.Context, raw string) error {
	if c.MinInterval <= 0 {
		return nil
	}
	u, err1 := url.Parse(raw)
	b, err2 := url.Parse(c.base())
	if err1 != nil || err2 != nil || u.Host != b.Host {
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

func (c *Client) get(ctx context.Context, raw string, referer bool) ([]byte, error) {
	body, err := c.getOnce(ctx, raw, referer)
	// Egress here has shown brief stalls; one retry turns a hung connection
	// into a slightly slower page instead of a failed request.
	if err != nil && retryable(err) && ctx.Err() == nil {
		body, err = c.getOnce(ctx, raw, referer)
	}
	return body, err
}

func retryable(err error) bool {
	var timeout interface{ Timeout() bool }
	return errors.As(err, &timeout) && timeout.Timeout()
}

func (c *Client) getOnce(ctx context.Context, raw string, referer bool) ([]byte, error) {
	if err := c.throttle(ctx, raw); err != nil {
		return nil, err
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, raw, nil)
	if err != nil {
		return nil, err
	}
	req.Header.Set("User-Agent", userAgent)
	req.Header.Set("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
	if referer {
		req.Header.Set("Referer", c.base()+"/")
	}
	resp, err := c.httpClient().Do(req)
	if err != nil {
		return nil, err
	}
	defer func() { _ = resp.Body.Close() }()
	if resp.StatusCode != http.StatusOK {
		return nil, fmt.Errorf("weeb central answered %d", resp.StatusCode)
	}
	return io.ReadAll(resp.Body)
}

func (c *Client) getDocument(ctx context.Context, raw string) (*html.Node, error) {
	body, err := c.get(ctx, raw, true)
	if err != nil {
		return nil, err
	}
	doc, err := html.Parse(strings.NewReader(string(body)))
	if err != nil {
		return nil, err
	}
	return doc, nil
}

// Popular and Latest are the extension's search-data calls with a sort.
func (c *Client) Popular(ctx context.Context, page int) ([]Series, bool, error) {
	return c.browse(ctx, page, "", "Popularity")
}

func (c *Client) Latest(ctx context.Context, page int) ([]Series, bool, error) {
	return c.browse(ctx, page, "", "Latest Updates")
}

// Search is the site's own search.
func (c *Client) Search(ctx context.Context, query string, page int) ([]Series, bool, error) {
	return c.browse(ctx, page, cleanQuery(query), "Popularity")
}

var searchChars = regexp.MustCompile(`[!#:(),-]`)

func cleanQuery(s string) string {
	return strings.Join(strings.Fields(searchChars.ReplaceAllString(s, " ")), " ")
}

func (c *Client) browse(ctx context.Context, page int, text, sort string) ([]Series, bool, error) {
	if page < 1 {
		page = 1
	}
	c.ensureCaches()
	key := fmt.Sprintf("%s\x00%s\x00%d", sort, text, page)
	res, err := c.browseCache.GetOrLoad(ctx, key, func(ctx context.Context) (browseResult, error) {
		params := url.Values{}
		params.Set("text", text)
		params.Set("limit", strconv.Itoa(fetchLimit))
		params.Set("offset", strconv.Itoa((page-1)*fetchLimit))
		params.Set("display_mode", "Full Display")
		params.Set("sort", sort)
		params.Set("order", "Descending")
		doc, err := c.getDocument(ctx, c.base()+"/search/data?"+params.Encode())
		if err != nil {
			return browseResult{}, err
		}
		return browseResult{list: parseSearch(doc), hasNext: firstElementNamed(doc, "button") != nil}, nil
	})
	if err != nil {
		return nil, false, err
	}
	return res.list, res.hasNext, nil
}

// FetchDetail loads a series page, using the short-lived cache. The path works
// without the slug.
func (c *Client) FetchDetail(ctx context.Context, id string) (Detail, error) {
	c.ensureCaches()
	return c.detailCache.GetOrLoad(ctx, id, func(ctx context.Context) (Detail, error) {
		return c.fetchDetail(ctx, id)
	})
}

// FetchDetailFresh bypasses the cache and refreshes it with the upstream page.
func (c *Client) FetchDetailFresh(ctx context.Context, id string) (Detail, error) {
	c.ensureCaches()
	detail, err := c.fetchDetail(ctx, id)
	if err == nil {
		c.detailCache.Set(id, detail)
	}
	return detail, err
}

func (c *Client) fetchDetail(ctx context.Context, id string) (Detail, error) {
	doc, err := c.getDocument(ctx, c.base()+"/series/"+url.PathEscape(id))
	if err != nil {
		return Detail{}, err
	}
	detail := parseDetail(doc)
	detail.ID = id
	return detail, nil
}

// Chapters loads the full chapter list, newest first, using the cache.
func (c *Client) Chapters(ctx context.Context, id string) ([]Chapter, error) {
	c.ensureCaches()
	return c.chaptersCache.GetOrLoad(ctx, id, func(ctx context.Context) ([]Chapter, error) {
		return c.chapters(ctx, id)
	})
}

// ChaptersFresh bypasses the cache and refreshes it with the upstream list.
func (c *Client) ChaptersFresh(ctx context.Context, id string) ([]Chapter, error) {
	c.ensureCaches()
	chs, err := c.chapters(ctx, id)
	if err == nil {
		c.chaptersCache.Set(id, chs)
	}
	return chs, err
}

func (c *Client) chapters(ctx context.Context, id string) ([]Chapter, error) {
	doc, err := c.getDocument(ctx, c.base()+"/series/"+url.PathEscape(id)+"/full-chapter-list")
	if err != nil {
		return nil, err
	}
	return parseChapters(doc), nil
}

// Pages returns a chapter's page image urls. Cached for ten minutes because
// every proxied image would otherwise refetch the reader page.
func (c *Client) Pages(ctx context.Context, mangaID, chapterID string) ([]string, error) {
	_ = mangaID // the reader endpoint is chapter-scoped
	c.ensureCaches()
	return c.pagesCache.GetOrLoad(ctx, chapterID, func(ctx context.Context) ([]string, error) {
		params := url.Values{}
		params.Set("is_prev", "False")
		params.Set("reading_style", "long_strip")
		raw := c.base() + "/chapters/" + url.PathEscape(chapterID) + "/images?" + params.Encode()
		doc, err := c.getDocument(ctx, raw)
		if err != nil {
			return nil, err
		}
		return parsePages(doc), nil
	})
}

// OpenImage fetches one page or cover image with the site's referer.
func (c *Client) OpenImage(ctx context.Context, imageURL string) (*http.Response, error) {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, imageURL, nil)
	if err != nil {
		return nil, err
	}
	req.Header.Set("User-Agent", userAgent)
	req.Header.Set("Referer", c.base()+"/")
	req.Header.Set("Accept", "image/avif,image/webp,image/png,image/*;q=0.8")
	return c.httpClient().Do(req)
}

// Allowed reports whether the server may fetch a url. Page and cover urls come
// from Weeb Central's own markup; this blocks local addresses so a compromised
// upstream cannot point the fetch at the host machine.
func (c *Client) Allowed(raw string) bool {
	parsed, err := url.Parse(raw)
	if err != nil || (parsed.Scheme != "http" && parsed.Scheme != "https") {
		return false
	}
	if base, err := url.Parse(c.base()); err == nil && parsed.Host == base.Host {
		return true
	}
	host := parsed.Hostname()
	if host == "" || host == "localhost" || strings.HasSuffix(host, ".local") {
		return false
	}
	if ip := net.ParseIP(host); ip != nil && (ip.IsLoopback() || ip.IsPrivate() || ip.IsLinkLocalUnicast()) {
		return false
	}
	return true
}

// --- HTML parsing ----------------------------------------------------------

func walk(node *html.Node, visit func(*html.Node)) {
	visit(node)
	for child := node.FirstChild; child != nil; child = child.NextSibling {
		walk(child, visit)
	}
}

func attr(node *html.Node, key string) string {
	for _, a := range node.Attr {
		if a.Key == key {
			return a.Val
		}
	}
	return ""
}

func text(node *html.Node) string {
	var b strings.Builder
	walk(node, func(n *html.Node) {
		if n.Type == html.TextNode {
			b.WriteString(n.Data)
		}
	})
	return strings.Join(strings.Fields(b.String()), " ")
}

func firstElementNamed(node *html.Node, name string) *html.Node {
	var found *html.Node
	walk(node, func(n *html.Node) {
		if found == nil && n.Type == html.ElementNode && n.Data == name {
			found = n
		}
	})
	return found
}

func firstChildNamed(node *html.Node, name string) *html.Node {
	for child := node.FirstChild; child != nil; child = child.NextSibling {
		if child.Type == html.ElementNode && child.Data == name {
			return child
		}
	}
	return nil
}

func firstAnchor(node *html.Node) *html.Node {
	return firstElementNamed(node, "a")
}

func anchorTexts(node *html.Node) []string {
	var out []string
	walk(node, func(n *html.Node) {
		if n.Type == html.ElementNode && n.Data == "a" {
			if t := text(n); t != "" {
				out = append(out, t)
			}
		}
	})
	return out
}

// textWithoutStrong is an li's own value without its <strong> label.
func textWithoutStrong(node *html.Node) string {
	var b strings.Builder
	var collect func(*html.Node, bool)
	collect = func(n *html.Node, inStrong bool) {
		if n.Type == html.ElementNode && n.Data == "strong" {
			inStrong = true
		}
		if n.Type == html.TextNode && !inStrong {
			b.WriteString(n.Data)
		}
		for child := n.FirstChild; child != nil; child = child.NextSibling {
			collect(child, inStrong)
		}
	}
	collect(node, false)
	return strings.TrimSpace(strings.Trim(strings.Join(strings.Fields(b.String()), " "), ":"))
}

func seriesIDFromHref(href string) string {
	i := strings.Index(href, "/series/")
	if i < 0 {
		return ""
	}
	rest := href[i+len("/series/"):]
	if cut := strings.IndexAny(rest, "/?#"); cut >= 0 {
		rest = rest[:cut]
	}
	return rest
}

func lastPathSegment(href string) string {
	if cut := strings.IndexAny(href, "?#"); cut >= 0 {
		href = href[:cut]
	}
	href = strings.TrimSuffix(href, "/")
	parts := strings.Split(href, "/")
	return parts[len(parts)-1]
}

func closestArticle(node *html.Node) *html.Node {
	for n := node.Parent; n != nil; n = n.Parent {
		if n.Type == html.ElementNode && n.Data == "article" {
			return n
		}
	}
	return nil
}

// parseSearch reads the search-data fragment: article cards, each with a
// cover <picture> and a title anchor inside span[data-tip].
func parseSearch(doc *html.Node) []Series {
	var out []Series
	seen := map[string]bool{}
	walk(doc, func(n *html.Node) {
		if n.Type != html.ElementNode || n.Data != "a" {
			return
		}
		href := attr(n, "href")
		id := seriesIDFromHref(href)
		if id == "" || seen[id] {
			return
		}
		card := closestArticle(n)
		if card == nil {
			card = n
		}

		cover := ""
		walk(card, func(c *html.Node) {
			if cover != "" || c.Type != html.ElementNode {
				return
			}
			if c.Data == "source" {
				if srcset := attr(c, "srcset"); strings.Contains(srcset, "/cover/") {
					cover = strings.Replace(srcset, "small", "normal", 1)
				}
			}
		})
		if cover == "" {
			walk(card, func(c *html.Node) {
				if cover != "" || c.Type != html.ElementNode || c.Data != "img" {
					return
				}
				if src := attr(c, "src"); strings.Contains(src, "/cover/") {
					cover = src
				}
			})
		}

		title := ""
		walk(card, func(c *html.Node) {
			if title != "" || c.Type != html.ElementNode || c.Data != "span" || attr(c, "data-tip") == "" {
				return
			}
			if a := firstAnchor(c); a != nil {
				title = text(a)
			}
		})
		if title == "" {
			if img := firstElementNamed(card, "img"); img != nil {
				title = strings.TrimSpace(strings.TrimSuffix(attr(img, "alt"), " cover"))
			}
		}
		if title == "" {
			walk(card, func(c *html.Node) {
				if title != "" || c.Type != html.ElementNode || c.Data != "a" {
					return
				}
				if strings.Contains(attr(c, "class"), "line-clamp-1") {
					title = text(c)
				}
			})
		}
		if title == "" {
			title = id
		}

		seen[id] = true
		out = append(out, Series{ID: id, Title: title, Thumbnail: cover})
	})
	return out
}

var chapterNumber = regexp.MustCompile(`(?i)(?:chapter|ch\.?)\s*#?\s*([0-9]+(?:\.[0-9]+)?)`)

// parseDetail reads the series page's <li> key/value rows and its h1.
func parseDetail(doc *html.Node) Detail {
	var d Detail
	walk(doc, func(n *html.Node) {
		if d.Title == "" && n.Type == html.ElementNode && n.Data == "h1" {
			d.Title = text(n)
		}
	})

	walk(doc, func(n *html.Node) {
		if n.Type != html.ElementNode || n.Data != "li" {
			return
		}
		strong := firstChildNamed(n, "strong")
		if strong == nil {
			return
		}
		label := strings.ToLower(text(strong))
		switch {
		case strings.Contains(label, "author"):
			if authors := anchorTexts(n); len(authors) > 0 {
				d.Author = strings.Join(authors, ", ")
			}
		case strings.Contains(label, "tag"):
			d.Genres = append(d.Genres, anchorTexts(n)...)
		case strings.Contains(label, "type"):
			if t := firstAnchor(n); t != nil {
				d.Type = text(t)
				d.Genres = append(d.Genres, d.Type)
			}
		case strings.Contains(label, "status"):
			value := ""
			if a := firstAnchor(n); a != nil {
				value = text(a)
			}
			if value == "" {
				value = textWithoutStrong(n)
			}
			d.Status = normalizeStatus(value)
		case strings.Contains(label, "description"):
			if p := firstChildNamed(n, "p"); p != nil {
				d.Description = text(p)
			} else {
				d.Description = textWithoutStrong(n)
			}
		case strings.Contains(label, "related"):
			walk(n, func(a *html.Node) {
				if a.Type != html.ElementNode || a.Data != "a" {
					return
				}
				id := seriesIDFromHref(attr(a, "href"))
				if id == "" {
					return
				}
				d.Relations = append(d.Relations, Relation{Type: "Related", SeriesID: id, Title: text(a)})
			})
		}
	})

	walk(doc, func(n *html.Node) {
		if d.CoverURL != "" || n.Type != html.ElementNode {
			return
		}
		if n.Data == "source" {
			if srcset := attr(n, "srcset"); strings.Contains(srcset, "/cover/") {
				d.CoverURL = strings.Replace(srcset, "small", "normal", 1)
			}
		}
	})
	if d.CoverURL == "" {
		walk(doc, func(n *html.Node) {
			if d.CoverURL == "" && n.Type == html.ElementNode && n.Data == "img" {
				if src := attr(n, "src"); strings.Contains(src, "/cover/") {
					d.CoverURL = src
				}
			}
		})
	}

	d.Genres = dedupe(d.Genres)
	return d
}

func normalizeStatus(value string) string {
	switch strings.ToLower(strings.TrimSpace(value)) {
	case "ongoing":
		return "ongoing"
	case "complete", "completed":
		return "completed"
	case "hiatus":
		return "hiatus"
	case "canceled", "cancelled":
		return "canceled"
	default:
		return ""
	}
}

func dedupe(values []string) []string {
	seen := map[string]bool{}
	out := values[:0]
	for _, v := range values {
		v = strings.TrimSpace(v)
		if v == "" || seen[v] {
			continue
		}
		seen[v] = true
		out = append(out, v)
	}
	return out
}

// parseChapters reads the full chapter list, newest first.
func parseChapters(doc *html.Node) []Chapter {
	type item struct {
		chapter  Chapter
		numbered bool
	}
	var items []item
	seen := map[string]bool{}

	walk(doc, func(n *html.Node) {
		if n.Type != html.ElementNode || n.Data != "a" {
			return
		}
		href := attr(n, "href")
		if !strings.Contains(href, "/chapters/") {
			return
		}
		id := lastPathSegment(href)
		if id == "" || seen[id] {
			return
		}
		// The row anchor carries the chapter name in span.grow > span.
		title := ""
		walk(n, func(c *html.Node) {
			if title != "" || c.Type != html.ElementNode || c.Data != "span" {
				return
			}
			if strings.Contains(attr(c, "class"), "grow") {
				if s := firstChildNamed(c, "span"); s != nil {
					title = text(s)
				}
			}
		})
		if title == "" {
			if s := firstChildNamed(n, "span"); s != nil {
				title = text(s)
			}
		}
		if title == "" {
			title = "Chapter"
		}

		var uploaded int64
		official := false
		walk(n, func(c *html.Node) {
			if c.Type != html.ElementNode {
				return
			}
			if c.Data == "time" && uploaded == 0 {
				if t, err := time.Parse(time.RFC3339Nano, attr(c, "datetime")); err == nil {
					uploaded = t.UnixMilli()
				}
			}
			if c.Data == "img" && strings.Contains(strings.ToLower(attr(c, "src")), "official") {
				official = true
			}
		})

		scanlator := ""
		if official {
			scanlator = "Official"
		}

		ch := Chapter{ID: id, Title: title, Scanlator: scanlator, DateUpload: uploaded}
		numbered := false
		if m := chapterNumber.FindStringSubmatch(title); len(m) == 2 {
			if number, err := strconv.ParseFloat(m[1], 64); err == nil {
				ch.Number, numbered = number, true
			}
		}

		seen[id] = true
		items = append(items, item{chapter: ch, numbered: numbered})
	})

	out := make([]Chapter, 0, len(items))
	for i, it := range items {
		ch := it.chapter
		if !it.numbered {
			ch.Number = float64(len(items) - i)
		}
		out = append(out, ch)
	}
	return out
}

// parsePages reads the reader page's long-strip images.
func parsePages(doc *html.Node) []string {
	var section *html.Node
	walk(doc, func(n *html.Node) {
		if section != nil || n.Type != html.ElementNode || n.Data != "section" {
			return
		}
		if attr(n, "id") == "chapter-images" || strings.Contains(attr(n, "x-data"), "scroll") {
			section = n
		}
	})
	if section == nil {
		section = doc
	}
	var out []string
	walk(section, func(n *html.Node) {
		if n.Type != html.ElementNode || n.Data != "img" {
			return
		}
		src := attr(n, "src")
		if strings.HasPrefix(src, "http://") || strings.HasPrefix(src, "https://") {
			out = append(out, src)
		}
	})
	return out
}

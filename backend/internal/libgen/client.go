// Package libgen searches Library Genesis and resolves a result's download
// link. It follows the same mirror protocol as the libgen-api-enhanced client:
// a search page built by index.php, and a detail page whose "GET" link carries
// the key that the cdn wants.
package libgen

import (
	"context"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"regexp"
	"strings"
	"sync"
	"time"

	"golang.org/x/net/html"

	"nightstand/backend/internal/cache"
)

// A result is what the search table offers: enough to show a row and to ask for
// the download afterwards.
type Result struct {
	Title     string `json:"title"`
	Author    string `json:"author"`
	Publisher string `json:"publisher"`
	Year      string `json:"year"`
	Language  string `json:"language"`
	Pages     string `json:"pages"`
	Size      string `json:"size"`
	Format    string `json:"format"`
	MD5       string `json:"md5"`
	Mirror    string `json:"mirror"`
}

type Client struct {
	// Mirrors are tried in order; the protocol is the same on each.
	Mirrors []string
	// APIs are the JSON search endpoints, tried before the html mirrors.
	APIs []string
	// APIDownload is the host that serves files named by an API result.
	APIDownload string
	// HTTP answers searches and detail pages, which are quick.
	HTTP *http.Client
	// Download is separate because a book can be tens of megabytes.
	Download *http.Client

	cacheOnce   sync.Once
	searchCache *cache.Cache[[]Result]
}

const searchTTL = 10 * time.Minute

// Headers the mirrors and their cdn expect: the cdn refuses a request without
// a browser user agent and a referer.
const userAgent = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126 Safari/537.36"

var formats = map[string]bool{"pdf": true, "epub": true}

// defaultMirrors are the two libgen forks that speak the same protocol. The
// first pair is the .li family (which carries fiction too); the .is family is
// the long-running original and serves as a fallback when .li/.bz refuse
// connections.
var defaultMirrors = []string{
	"https://libgen.li",
	"https://libgen.bz",
	"https://libgen.is",
	"https://libgen.rs",
	"https://libgen.st",
}

// defaultAPIs are the JSON frontend and its file host that currently answer
// from the server; the html mirrors stay as fallbacks.
var defaultAPIs = []string{
	"https://libgen.pw",
	"https://libgen.xyz",
	"https://libgen.me",
}

const defaultAPIDownload = "https://libgen.download"

// each mirror gets its own budget so one silent host cannot hold up the rest.
const mirrorTimeout = 10 * time.Second

func New() *Client {
	return &Client{
		Mirrors:     append([]string(nil), defaultMirrors...),
		APIs:        append([]string(nil), defaultAPIs...),
		APIDownload: defaultAPIDownload,
		HTTP:        &http.Client{Timeout: 30 * time.Second},
		Download:    &http.Client{Timeout: 5 * time.Minute},
	}
}

// Search asks each mirror in turn and returns the PDF and EPUB rows of the
// first that answers with something.
func (c *Client) Search(ctx context.Context, query string, page int) ([]Result, error) {
	query = strings.TrimSpace(query)
	if len(query) < 3 {
		return nil, fmt.Errorf("search for at least three characters")
	}
	if page < 1 {
		page = 1
	}
	c.cacheOnce.Do(func() {
		if c.searchCache == nil {
			c.searchCache = cache.New[[]Result](searchTTL, 256)
		}
	})
	key := fmt.Sprintf("%d\x00%s", page, strings.ToLower(query))
	return c.searchCache.GetOrLoad(ctx, key, func(ctx context.Context) ([]Result, error) {
		var errs []error
		answered := false
		for _, base := range c.APIs {
			attemptCtx, cancel := context.WithTimeout(ctx, mirrorTimeout)
			results, err := c.searchAPI(attemptCtx, base, query, page)
			cancel()
			if err != nil {
				errs = append(errs, fmt.Errorf("%s: %w", base, err))
				continue
			}
			// The JSON API is authoritative: an empty answer is a real miss,
			// not a reason to wait on unreachable html mirrors.
			return results, nil
		}
		for _, mirror := range c.Mirrors {
			attemptCtx, cancel := context.WithTimeout(ctx, mirrorTimeout)
			results, err := c.searchAt(attemptCtx, mirror, query, page)
			cancel()
			if err != nil {
				errs = append(errs, fmt.Errorf("%s: %w", mirror, err))
				continue
			}
			answered = true
			if len(results) > 0 {
				return results, nil
			}
		}
		if !answered {
			if len(errs) > 0 {
				return nil, fmt.Errorf("every library mirror failed: %w", errors.Join(errs...))
			}
			return nil, fmt.Errorf("no library mirrors are configured")
		}
		return []Result{}, nil
	})
}

func (c *Client) searchAt(ctx context.Context, mirror, query string, page int) ([]Result, error) {
	params := url.Values{}
	params.Set("req", query)
	for _, column := range []string{"t", "a", "s", "y", "p", "i"} {
		params.Add("columns[]", column)
	}
	for _, object := range []string{"f", "e", "s", "a", "p", "w"} {
		params.Add("objects[]", object)
	}
	for _, topic := range []string{"l", "c", "f", "a", "m", "r", "s"} {
		params.Add("topics[]", topic)
	}
	params.Set("filesuns", "all")
	params.Set("page", fmt.Sprint(page))

	request, err := http.NewRequestWithContext(ctx, http.MethodGet, mirror+"/index.php?"+params.Encode(), nil)
	if err != nil {
		return nil, err
	}
	request.Header.Set("User-Agent", userAgent)
	request.AddCookie(&http.Cookie{Name: "covers", Value: "on"})
	response, err := c.HTTP.Do(request)
	if err != nil {
		return nil, err
	}
	defer func() { _ = response.Body.Close() }()
	if response.StatusCode != http.StatusOK {
		return nil, fmt.Errorf("%s answered %d", mirror, response.StatusCode)
	}
	document, err := html.Parse(response.Body)
	if err != nil {
		return nil, err
	}
	table := findTable(document, "tablelibgen")
	if table == nil {
		return []Result{}, nil
	}
	results := []Result{}
	for _, row := range rows(table) {
		if result, ok := parseRow(row, mirror); ok {
			if formats[result.Format] {
				results = append(results, result)
			}
		}
	}
	return results, nil
}

// Resolve turns a result's detail page into the cdn link that serves the file.
func (c *Client) Resolve(ctx context.Context, result Result) (string, error) {
	if result.Mirror == "" || result.MD5 == "" {
		return "", fmt.Errorf("the result has no mirror to resolve")
	}
	if c.isAPIDownload(result.Mirror) {
		return result.Mirror, nil
	}
	request, err := http.NewRequestWithContext(ctx, http.MethodGet, result.Mirror, nil)
	if err != nil {
		return "", err
	}
	request.Header.Set("User-Agent", userAgent)
	request.Header.Set("Referer", refererFor(result.Mirror))
	response, err := c.HTTP.Do(request)
	if err != nil {
		return "", err
	}
	defer func() { _ = response.Body.Close() }()

	// A mirror that serves the file directly is already the answer.
	if !strings.Contains(response.Header.Get("Content-Type"), "text/html") {
		return result.Mirror, nil
	}
	document, err := html.Parse(response.Body)
	if err != nil {
		return "", err
	}
	var key string
	walk(document, func(node *html.Node) {
		if key != "" || node.Type != html.ElementNode || node.Data != "a" {
			return
		}
		if strings.TrimSpace(textOf(node)) != "GET" {
			return
		}
		href := attr(node, "href")
		if href == "" {
			return
		}
		resolved, err := url.Parse(href)
		if err != nil {
			return
		}
		key = resolved.Query().Get("key")
	})
	if key == "" {
		return "", fmt.Errorf("the mirror offered no download key")
	}
	root := mirrorRoot(result.Mirror)
	return fmt.Sprintf("%s/get.php?md5=%s&key=%s", root, url.QueryEscape(result.MD5), url.QueryEscape(key)), nil
}

// Open fetches a resolved download, with the headers the cdn insists on.
func (c *Client) Open(ctx context.Context, downloadURL string) (io.ReadCloser, error) {
	body, _, err := c.OpenWithSize(ctx, downloadURL)
	return body, err
}

// OpenWithSize is Open, also reporting the Content-Length when the cdn sends
// one so callers can show download progress.
func (c *Client) OpenWithSize(ctx context.Context, downloadURL string) (io.ReadCloser, int64, error) {
	request, err := http.NewRequestWithContext(ctx, http.MethodGet, downloadURL, nil)
	if err != nil {
		return nil, 0, err
	}
	request.Header.Set("User-Agent", userAgent)
	request.Header.Set("Referer", refererFor(downloadURL))
	response, err := c.Download.Do(request)
	if err != nil {
		return nil, 0, err
	}
	if response.StatusCode != http.StatusOK {
		_ = response.Body.Close()
		return nil, 0, fmt.Errorf("the download answered %d", response.StatusCode)
	}
	return response.Body, response.ContentLength, nil
}

// Allowed reports whether a url belongs to a mirror or its cdn, so a client
// cannot make the server fetch anything it likes.
func (c *Client) Allowed(raw string) bool {
	parsed, err := url.Parse(raw)
	if err != nil || parsed.Scheme != "https" && parsed.Scheme != "http" {
		return false
	}
	host := parsed.Hostname()
	allowed := append(append([]string(nil), c.Mirrors...), c.APIs...)
	if c.APIDownload != "" {
		allowed = append(allowed, c.APIDownload)
	}
	for _, mirror := range allowed {
		root, err := url.Parse(mirror)
		if err != nil || root.Hostname() == "" {
			continue
		}
		if host == root.Hostname() || strings.HasSuffix(host, "."+root.Hostname()) {
			return true
		}
	}
	return false
}

func mirrorRoot(raw string) string {
	parsed, err := url.Parse(raw)
	if err != nil {
		return raw
	}
	return parsed.Scheme + "://" + parsed.Host
}

// refererFor is the site referer a mirror or its cdn expects: the origin of
// the request, with a cdn prefix dropped so it points at the mirror itself.
func refererFor(raw string) string {
	root := mirrorRoot(raw)
	parsed, err := url.Parse(root)
	if err != nil {
		return root + "/"
	}
	parsed.Host = strings.TrimPrefix(parsed.Host, "cdn.")
	return parsed.Scheme + "://" + parsed.Host + "/"
}

var spaces = regexp.MustCompile(`\s+`)

func parseRow(row *html.Node, mirror string) (Result, bool) {
	cells := childrenNamed(row, "td")
	if len(cells) < 9 {
		return Result{}, false
	}
	offset := 0
	if hasCover(cells[0]) {
		offset = 1
	}
	if len(cells) < offset+9 {
		return Result{}, false
	}

	titleLinks := links(cells[offset])
	if len(titleLinks) == 0 {
		return Result{}, false
	}
	var title strings.Builder
	for _, link := range titleLinks {
		title.WriteString(textOf(link))
	}

	result := Result{
		Title:     tidy(title.String()),
		Author:    textOf(cells[offset+1]),
		Publisher: textOf(cells[offset+2]),
		Year:      textOf(cells[offset+3]),
		Language:  textOf(cells[offset+4]),
		Pages:     textOf(cells[offset+5]),
		Format:    strings.ToLower(textOf(cells[offset+7])),
	}
	if size := firstLink(cells[offset+6]); size != nil {
		result.Size = textOf(size)
	} else {
		result.Size = textOf(cells[offset+6])
	}
	mirrors := links(cells[offset+8])
	if len(mirrors) > 0 {
		href := attr(mirrors[0], "href")
		if parsed, err := url.Parse(href); err == nil {
			if !parsed.IsAbs() {
				parsed, _ = url.Parse(mirror + "/" + strings.TrimPrefix(href, "/"))
			}
			result.Mirror = parsed.String()
			result.MD5 = parsed.Query().Get("md5")
		}
	}
	return result, true
}

func tidy(s string) string {
	// The table pads titles with markup and stray punctuation.
	cleaned := spaces.ReplaceAllString(strings.TrimSpace(s), " ")
	return strings.TrimSpace(strings.Trim(cleaned, "[]{}"))
}

func hasCover(cell *html.Node) bool {
	found := false
	walk(cell, func(node *html.Node) {
		if node.Type == html.ElementNode && node.Data == "img" && strings.Contains(attr(node, "src"), "covers") {
			found = true
		}
	})
	return found
}

func findTable(node *html.Node, id string) *html.Node {
	var found *html.Node
	walk(node, func(candidate *html.Node) {
		if found == nil && candidate.Type == html.ElementNode && candidate.Data == "table" && attr(candidate, "id") == id {
			found = candidate
		}
	})
	return found
}

// rows finds the body rows wherever the parser put them: html.Parse, like a
// browser, inserts a tbody the markup never wrote.
func rows(table *html.Node) []*html.Node {
	var found []*html.Node
	walk(table, func(node *html.Node) {
		if node.Type == html.ElementNode && node.Data == "tr" {
			found = append(found, node)
		}
	})
	return found
}

func childrenNamed(node *html.Node, name string) []*html.Node {
	var found []*html.Node
	for child := node.FirstChild; child != nil; child = child.NextSibling {
		if child.Type == html.ElementNode && child.Data == name {
			found = append(found, child)
		}
	}
	return found
}

// links are the anchors under a cell, at any depth.
func links(node *html.Node) []*html.Node {
	var found []*html.Node
	walk(node, func(candidate *html.Node) {
		if candidate.Type == html.ElementNode && candidate.Data == "a" && attr(candidate, "href") != "" {
			found = append(found, candidate)
		}
	})
	return found
}

func firstLink(node *html.Node) *html.Node {
	found := links(node)
	if len(found) == 0 {
		return nil
	}
	return found[0]
}

func attr(node *html.Node, key string) string {
	for _, attribute := range node.Attr {
		if attribute.Key == key {
			return attribute.Val
		}
	}
	return ""
}

func textOf(node *html.Node) string {
	var text strings.Builder
	walk(node, func(candidate *html.Node) {
		if candidate.Type == html.TextNode {
			text.WriteString(candidate.Data)
		}
	})
	return strings.TrimSpace(text.String())
}

func walk(node *html.Node, visit func(*html.Node)) {
	visit(node)
	for child := node.FirstChild; child != nil; child = child.NextSibling {
		walk(child, visit)
	}
}

package libgen

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"strconv"
	"strings"
)

// apiPageSize is how many books the JSON search endpoint returns per request.
const apiPageSize = 100

// apiResponse is the envelope around a search result. On an error the result
// field is an array of strings instead of an object, so it stays raw until
// isError has been checked.
type apiResponse struct {
	Result  json.RawMessage `json:"result"`
	IsError bool            `json:"isError"`
}

type apiResult struct {
	Books []apiBook `json:"books"`
	Total int       `json:"total"`
}

// apiBook is one row from the JSON search endpoint. The old html mirrors have
// more fields; these are the ones the API offers.
type apiBook struct {
	ID            string   `json:"id"`
	Title         string   `json:"title"`
	Author        []string `json:"author"`
	Year          *int     `json:"year"`
	Language      string   `json:"language"`
	FileExtension string   `json:"fileExtension"`
	FileSize      int64    `json:"fileSize"`
}

func (c *Client) searchAPI(ctx context.Context, base, query string, page int) ([]Result, error) {
	from := (page - 1) * apiPageSize
	if from < 0 {
		from = 0
	}
	params := url.Values{}
	params.Set("query", query)
	params.Set("collection", "libgen")
	params.Set("from", strconv.Itoa(from))

	endpoint := strings.TrimRight(base, "/") + "/api/search/by-params?" + params.Encode()
	request, err := http.NewRequestWithContext(ctx, http.MethodGet, endpoint, nil)
	if err != nil {
		return nil, err
	}
	request.Header.Set("User-Agent", userAgent)
	request.Header.Set("Accept", "application/json")
	response, err := c.HTTP.Do(request)
	if err != nil {
		return nil, err
	}
	defer func() { _ = response.Body.Close() }()
	if response.StatusCode != http.StatusOK {
		return nil, fmt.Errorf("%s answered %d", base, response.StatusCode)
	}
	var envelope apiResponse
	if err := json.NewDecoder(io.LimitReader(response.Body, 8<<20)).Decode(&envelope); err != nil {
		return nil, err
	}
	if envelope.IsError {
		return nil, fmt.Errorf("%s refused the search", base)
	}
	if len(envelope.Result) == 0 {
		return []Result{}, nil
	}
	var body apiResult
	if err := json.Unmarshal(envelope.Result, &body); err != nil {
		return nil, err
	}
	results := make([]Result, 0, len(body.Books))
	for _, book := range body.Books {
		format := strings.ToLower(strings.TrimSpace(book.FileExtension))
		if !formats[format] || strings.TrimSpace(book.ID) == "" {
			continue
		}
		year := ""
		if book.Year != nil {
			year = strconv.Itoa(*book.Year)
		}
		// The app uses MD5 as a stable row key; the API identifies books by
		// id, so that is what goes in the field and in the mirror url.
		results = append(results, Result{
			Title:    strings.TrimSpace(book.Title),
			Author:   strings.Join(trimAuthors(book.Author), ", "),
			Year:     year,
			Language: strings.TrimSpace(book.Language),
			Size:     humanSize(book.FileSize),
			Format:   format,
			MD5:      book.ID,
			Mirror:   c.downloadURL(book.ID),
		})
	}
	return results, nil
}

func trimAuthors(authors []string) []string {
	cleaned := make([]string, 0, len(authors))
	for _, author := range authors {
		if author = strings.TrimSpace(author); author != "" {
			cleaned = append(cleaned, author)
		}
	}
	return cleaned
}

func humanSize(size int64) string {
	if size <= 0 {
		return ""
	}
	if size < 1024 {
		return fmt.Sprintf("%d B", size)
	}
	units := []string{"KB", "MB", "GB", "TB"}
	value := float64(size)
	unit := -1
	for value >= 1024 && unit < len(units)-1 {
		value /= 1024
		unit++
	}
	if value >= 10 {
		return fmt.Sprintf("%.0f %s", value, units[unit])
	}
	return fmt.Sprintf("%.1f %s", value, units[unit])
}

func (c *Client) downloadURL(id string) string {
	base := strings.TrimRight(c.APIDownload, "/")
	if base == "" {
		return ""
	}
	return base + "/api/download?id=" + url.QueryEscape(id)
}

// isAPIDownload reports whether raw is a direct file url from the JSON API's
// download host, in which case it needs no html resolution.
func (c *Client) isAPIDownload(raw string) bool {
	if c.APIDownload == "" {
		return false
	}
	base, err := url.Parse(c.APIDownload)
	if err != nil {
		return false
	}
	parsed, err := url.Parse(raw)
	if err != nil {
		return false
	}
	return parsed.Scheme == base.Scheme && parsed.Host == base.Host && parsed.Path == "/api/download" && parsed.Query().Get("id") != ""
}

package main

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"strings"
	"time"
)

type Progress struct {
	Location  map[string]any `json:"location"`
	Percent   float64        `json:"percent"`
	UpdatedAt string         `json:"updatedAt"`
}

func (p Progress) DisplayPercent() int {
	v := int(p.Percent * 100)
	if v < 0 {
		return 0
	}
	if v > 100 {
		return 100
	}
	return v
}

func (p Progress) Page() int {
	if p.Location == nil {
		return 0
	}
	switch v := p.Location["page"].(type) {
	case float64:
		return int(v)
	case int:
		return v
	case json.Number:
		n, _ := v.Int64()
		return int(n)
	}
	return 0
}

func (p Progress) Chapter() int {
	if p.Location == nil {
		return 0
	}
	if v, ok := p.Location["chapter"].(float64); ok {
		return int(v)
	}
	return 0
}

func (p Progress) Summary() string {
	if p.Percent <= 0 {
		return "Not started"
	}
	if p.Percent >= 1 {
		return "Finished"
	}
	if page := p.Page(); page > 0 {
		return fmt.Sprintf("Page %d · %d%%", page, p.DisplayPercent())
	}
	if ch := p.Chapter(); ch > 0 {
		return fmt.Sprintf("Chapter %d · %d%%", ch, p.DisplayPercent())
	}
	return fmt.Sprintf("%d%% read", p.DisplayPercent())
}

type Book struct {
	ID          string   `json:"id"`
	Title       string   `json:"title"`
	Author      string   `json:"author"`
	Description string   `json:"description"`
	Format      string   `json:"format"`
	Size        int64    `json:"size"`
	CoverURL    string   `json:"coverUrl"`
	FileURL     string   `json:"fileUrl"`
	UpdatedAt   string   `json:"updatedAt"`
	Progress    Progress `json:"progress"`
}

type MangaSeries struct {
	ID           string   `json:"id"`
	Title        string   `json:"title"`
	Author       string   `json:"author"`
	Description  string   `json:"description"`
	CoverURL     string   `json:"coverUrl"`
	Following    bool     `json:"following"`
	ChapterCount int      `json:"chapterCount"`
	Status       string   `json:"status"`
	Type         string   `json:"type"`
	Genres       []string `json:"genres"`
}

func (s MangaSeries) AuthorOrUnknown() string {
	if strings.TrimSpace(s.Author) == "" {
		return "Unknown author"
	}
	return s.Author
}

type MangaChapter struct {
	ID           string  `json:"id"`
	SeriesID     string  `json:"seriesId"`
	Number       float64 `json:"number"`
	Title        string  `json:"title"`
	Scanlator    string  `json:"scanlator"`
	LastPageRead int     `json:"lastPageRead"`
	Read         bool    `json:"read"`
}

func (c MangaChapter) NumberLabel() string {
	if c.Number == float64(int(c.Number)) {
		return fmt.Sprintf("%d", int(c.Number))
	}
	return fmt.Sprintf("%.1f", c.Number)
}

type ChapterResponse struct {
	Chapter   MangaChapter `json:"chapter"`
	Series    MangaSeries  `json:"series"`
	Pages     []string     `json:"pages"`
	PageCount int          `json:"pageCount"`
}

type ArxivPaper struct {
	ID        string
	Title     string
	Authors   string
	Published string
	Summary   string
	PDFURL    string
}

type Client struct {
	base string
	http *http.Client
}

func NewClient(base string) *Client {
	return &Client{
		base: strings.TrimRight(strings.TrimSpace(base), "/"),
		http: &http.Client{},
	}
}

func (c *Client) BaseURL() string { return c.base }

func (c *Client) urlFor(path string) string {
	if strings.HasPrefix(path, "http://") || strings.HasPrefix(path, "https://") {
		return path
	}
	return c.base + "/" + strings.TrimLeft(path, "/")
}

func (c *Client) getJSON(ctx context.Context, path string, out any) error {
	ctx, cancel := context.WithTimeout(ctx, 25*time.Second)
	defer cancel()
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, c.urlFor(path), nil)
	if err != nil {
		return err
	}
	req.Header.Set("Accept", "application/json")
	resp, err := c.http.Do(req)
	if err != nil {
		return fmt.Errorf("could not reach the server: %w", err)
	}
	defer resp.Body.Close()
	body, err := io.ReadAll(io.LimitReader(resp.Body, 8<<20))
	if err != nil {
		return err
	}
	if resp.StatusCode < 200 || resp.StatusCode >= 300 {
		var msg struct {
			Error string `json:"error"`
		}
		if json.Unmarshal(body, &msg) == nil && msg.Error != "" {
			return errors.New(msg.Error)
		}
		return fmt.Errorf("server answered %s", resp.Status)
	}
	if err := json.Unmarshal(body, out); err != nil {
		return fmt.Errorf("unexpected server response: %w", err)
	}
	return nil
}

func (c *Client) ListBooks(ctx context.Context) ([]Book, error) {
	var books []Book
	err := c.getJSON(ctx, "/api/books", &books)
	return books, err
}

func (c *Client) ListSeries(ctx context.Context) ([]MangaSeries, error) {
	var series []MangaSeries
	err := c.getJSON(ctx, "/api/manga/series", &series)
	return series, err
}

func (c *Client) ListChapters(ctx context.Context, seriesID string) ([]MangaChapter, error) {
	var chapters []MangaChapter
	err := c.getJSON(ctx, "/api/manga/series/"+url.PathEscape(seriesID)+"/chapters", &chapters)
	return chapters, err
}

func (c *Client) GetChapter(ctx context.Context, chapterID string) (ChapterResponse, error) {
	var out ChapterResponse
	err := c.getJSON(ctx, "/api/manga/chapters/"+url.PathEscape(chapterID), &out)
	return out, err
}

// Download streams a server path (or absolute URL) to dest via a temporary file.
func (c *Client) Download(ctx context.Context, path, dest string, onProgress func(done, total int64)) error {
	if err := os.MkdirAll(filepath.Dir(dest), 0o755); err != nil {
		return err
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, c.urlFor(path), nil)
	if err != nil {
		return err
	}
	resp, err := c.http.Do(req)
	if err != nil {
		return fmt.Errorf("download failed: %w", err)
	}
	defer resp.Body.Close()
	if resp.StatusCode < 200 || resp.StatusCode >= 300 {
		return fmt.Errorf("download failed: server answered %s", resp.Status)
	}
	tmp := dest + ".part"
	f, err := os.Create(tmp)
	if err != nil {
		return err
	}
	defer func() {
		_ = f.Close()
		_ = os.Remove(tmp)
	}()
	total := resp.ContentLength
	var done int64
	buf := make([]byte, 64*1024)
	lastReport := time.Now().Add(-time.Second)
	for {
		n, readErr := resp.Body.Read(buf)
		if n > 0 {
			if _, err := f.Write(buf[:n]); err != nil {
				return err
			}
			done += int64(n)
			if onProgress != nil && (time.Since(lastReport) > 150*time.Millisecond) {
				onProgress(done, total)
				lastReport = time.Now()
			}
		}
		if readErr == io.EOF {
			break
		}
		if readErr != nil {
			return readErr
		}
	}
	if onProgress != nil {
		onProgress(done, total)
	}
	if err := f.Close(); err != nil {
		return err
	}
	return os.Rename(tmp, dest)
}

func (c *Client) GetBytes(ctx context.Context, path string) ([]byte, string, error) {
	ctx, cancel := context.WithTimeout(ctx, 45*time.Second)
	defer cancel()
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, c.urlFor(path), nil)
	if err != nil {
		return nil, "", err
	}
	resp, err := c.http.Do(req)
	if err != nil {
		return nil, "", err
	}
	defer resp.Body.Close()
	if resp.StatusCode < 200 || resp.StatusCode >= 300 {
		return nil, "", fmt.Errorf("server answered %s", resp.Status)
	}
	data, err := io.ReadAll(io.LimitReader(resp.Body, 40<<20))
	if err != nil {
		return nil, "", err
	}
	return data, resp.Header.Get("Content-Type"), nil
}

func defaultConfigDir() string {
	if dir := os.Getenv("XDG_CONFIG_HOME"); dir != "" {
		return filepath.Join(dir, "nightstand-tui")
	}
	home, _ := os.UserHomeDir()
	return filepath.Join(home, ".config", "nightstand-tui")
}

func defaultCacheDir() string {
	if dir := os.Getenv("XDG_CACHE_HOME"); dir != "" {
		return filepath.Join(dir, "nightstand-tui")
	}
	home, _ := os.UserHomeDir()
	return filepath.Join(home, ".cache", "nightstand-tui")
}

func defaultServerURL() string { return "http://127.0.0.1:8000" }

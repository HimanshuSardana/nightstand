package main

import (
	"context"
	"crypto/sha1"
	"encoding/hex"
	"encoding/json"
	"encoding/xml"
	"errors"
	"fmt"
	"html"
	"io"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"regexp"
	"strings"
	"time"
)

type Feed struct {
	URL        string `json:"url"`
	Title      string `json:"title"`
	ScrapeFull bool   `json:"scrapeFull"`
}

type FeedPost struct {
	ID        string
	FeedTitle string
	Title     string
	Link      string
	Date      string
	Author    string
	Summary   string
}

type Config struct {
	ServerURL string `json:"server_url,omitempty"`
	Feeds     []Feed `json:"feeds,omitempty"`
}

func loadConfig(path string) (Config, error) {
	var cfg Config
	data, err := os.ReadFile(path)
	if errors.Is(err, os.ErrNotExist) {
		return cfg, nil
	}
	if err != nil {
		return cfg, err
	}
	if err := json.Unmarshal(data, &cfg); err != nil {
		return cfg, fmt.Errorf("config %s: %w", path, err)
	}
	return cfg, nil
}

func saveConfig(path string, cfg Config) error {
	if err := os.MkdirAll(filepath.Dir(path), 0o755); err != nil {
		return err
	}
	data, err := json.MarshalIndent(cfg, "", "  ")
	if err != nil {
		return err
	}
	tmp := path + ".tmp"
	if err := os.WriteFile(tmp, data, 0o644); err != nil {
		return err
	}
	return os.Rename(tmp, path)
}

var tagPattern = regexp.MustCompile(`(?s)<[^>]*>`)

func normalizeSpace(s string) string {
	s = strings.ReplaceAll(s, "\u00a0", " ")
	return strings.Join(strings.Fields(s), " ")
}

func plainText(s string) string {
	s = html.UnescapeString(s)
	s = tagPattern.ReplaceAllString(s, " ")
	s = html.UnescapeString(s)
	return normalizeSpace(s)
}

func cleanLine(s string) string {
	return normalizeSpace(html.UnescapeString(s))
}

type arxivFeed struct {
	Entries []struct {
		ID      string `xml:"id"`
		Title   string `xml:"title"`
		Summary string `xml:"summary"`
		PubDate string `xml:"published"`
		Authors []struct {
			Name string `xml:"name"`
		} `xml:"author"`
		Links []struct {
			Href  string `xml:"href,attr"`
			Rel   string `xml:"rel,attr"`
			Title string `xml:"title,attr"`
			Type  string `xml:"type,attr"`
		} `xml:"link"`
	} `xml:"entry"`
}

// SearchArxiv queries the public arXiv API and returns the top 25 matches.
func SearchArxiv(ctx context.Context, query string) ([]ArxivPaper, error) {
	query = strings.TrimSpace(query)
	if query == "" {
		return nil, errors.New("empty search query")
	}
	searchQuery := query
	if !strings.Contains(query, ":") {
		searchQuery = "all:" + query
	}
	endpoint := "https://export.arxiv.org/api/query?search_query=" + url.QueryEscape(searchQuery) +
		"&start=0&max_results=25&sortBy=relevance&sortOrder=descending"
	ctx, cancel := context.WithTimeout(ctx, 30*time.Second)
	defer cancel()
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, endpoint, nil)
	if err != nil {
		return nil, err
	}
	req.Header.Set("User-Agent", "NightstandTUI/0.1 (personal reading client)")
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		return nil, fmt.Errorf("could not reach arXiv: %w", err)
	}
	defer resp.Body.Close()
	if resp.StatusCode < 200 || resp.StatusCode >= 300 {
		return nil, fmt.Errorf("arXiv answered %s", resp.Status)
	}
	data, err := io.ReadAll(io.LimitReader(resp.Body, 8<<20))
	if err != nil {
		return nil, err
	}
	var feed arxivFeed
	if err := xml.Unmarshal(data, &feed); err != nil {
		return nil, fmt.Errorf("could not parse arXiv response: %w", err)
	}
	out := make([]ArxivPaper, 0, len(feed.Entries))
	for _, e := range feed.Entries {
		id := e.ID
		if idx := strings.LastIndex(id, "/abs/"); idx >= 0 {
			id = id[idx+len("/abs/"):]
		} else {
			id = strings.TrimRight(id, "/")
			if idx := strings.LastIndex(id, "/"); idx >= 0 {
				id = id[idx+1:]
			}
		}
		id = strings.TrimSpace(id)
		if id == "" {
			continue
		}
		pdfURL := ""
		for _, link := range e.Links {
			if link.Title == "pdf" || link.Type == "application/pdf" {
				pdfURL = link.Href
				break
			}
			if pdfURL == "" && link.Rel == "related" {
				pdfURL = link.Href
			}
		}
		if pdfURL == "" {
			pdfURL = "https://arxiv.org/pdf/" + id
		}
		var authors []string
		for _, a := range e.Authors {
			if name := cleanLine(a.Name); name != "" {
				authors = append(authors, name)
			}
		}
		authorText := strings.Join(authors, ", ")
		if len(authors) > 3 {
			authorText = strings.Join(authors[:3], ", ") + " et al."
		}
		published := cleanLine(e.PubDate)
		if len(published) > 10 {
			published = published[:10]
		}
		out = append(out, ArxivPaper{
			ID:        id,
			Title:     cleanLine(e.Title),
			Authors:   authorText,
			Published: published,
			Summary:   cleanLine(e.Summary),
			PDFURL:    pdfURL,
		})
	}
	return out, nil
}

type rssDocument struct {
	Channel struct {
		Title string `xml:"title"`
		Items []struct {
			Title       string `xml:"title"`
			Link        string `xml:"link"`
			Description string `xml:"description"`
			Content     string `xml:"encoded"`
			PubDate     string `xml:"pubDate"`
			Published   string `xml:"published"`
			Updated     string `xml:"updated"`
			Author      string `xml:"author"`
			Creator     string `xml:"creator"`
			GUID        string `xml:"guid"`
		} `xml:"item"`
	} `xml:"channel"`
}

type atomDocument struct {
	Title   string `xml:"title"`
	Entries []struct {
		Title string `xml:"title"`
		ID    string `xml:"id"`
		Links []struct {
			Href string `xml:"href,attr"`
			Rel  string `xml:"rel,attr"`
		} `xml:"link"`
		Summary   string `xml:"summary"`
		Content   string `xml:"content"`
		Published string `xml:"published"`
		Updated   string `xml:"updated"`
		Authors   []struct {
			Name string `xml:"name"`
		} `xml:"author"`
	} `xml:"entry"`
}

func postID(seed string) string {
	sum := sha1.Sum([]byte(seed))
	return hex.EncodeToString(sum[:8])
}

// FetchFeed loads and parses an RSS 2.0 or Atom feed.
func FetchFeed(ctx context.Context, feedURL string) (string, []FeedPost, error) {
	ctx, cancel := context.WithTimeout(ctx, 25*time.Second)
	defer cancel()
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, feedURL, nil)
	if err != nil {
		return "", nil, err
	}
	req.Header.Set("User-Agent", "NightstandTUI/0.1 (personal RSS reader)")
	req.Header.Set("Accept", "application/rss+xml, application/atom+xml, application/xml, text/xml, */*")
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		return "", nil, fmt.Errorf("could not load feed: %w", err)
	}
	defer resp.Body.Close()
	if resp.StatusCode < 200 || resp.StatusCode >= 300 {
		return "", nil, fmt.Errorf("feed answered %s", resp.Status)
	}
	data, err := io.ReadAll(io.LimitReader(resp.Body, 8<<20))
	if err != nil {
		return "", nil, err
	}
	body := strings.TrimSpace(strings.TrimPrefix(string(data), "\uFEFF"))
	if body == "" {
		return "", nil, errors.New("feed is empty")
	}
	if strings.Contains(body, "<rss") || strings.Contains(body, "<rdf:RDF") {
		var doc rssDocument
		if err := xml.Unmarshal([]byte(body), &doc); err != nil {
			return "", nil, fmt.Errorf("could not parse RSS: %w", err)
		}
		title := cleanLine(doc.Channel.Title)
		if title == "" {
			title = feedURL
		}
		posts := make([]FeedPost, 0, len(doc.Channel.Items))
		for _, item := range doc.Channel.Items {
			postTitle := cleanLine(item.Title)
			if postTitle == "" {
				continue
			}
			link := strings.TrimSpace(item.Link)
			seed := item.GUID
			if seed == "" {
				seed = link
			}
			if seed == "" {
				seed = postTitle
			}
			summary := item.Description
			if strings.TrimSpace(item.Content) != "" {
				summary = item.Content
			}
			author := cleanLine(item.Creator)
			if author == "" {
				author = cleanLine(item.Author)
			}
			date := cleanLine(item.PubDate)
			if date == "" {
				date = cleanLine(item.Published)
			}
			if date == "" {
				date = cleanLine(item.Updated)
			}
			posts = append(posts, FeedPost{
				ID:        postID(seed),
				FeedTitle: title,
				Title:     postTitle,
				Link:      link,
				Date:      date,
				Author:    author,
				Summary:   plainText(summary),
			})
		}
		return title, posts, nil
	}
	var doc atomDocument
	if err := xml.Unmarshal([]byte(body), &doc); err != nil {
		return "", nil, fmt.Errorf("could not parse feed: %w", err)
	}
	title := cleanLine(doc.Title)
	if title == "" {
		title = feedURL
	}
	posts := make([]FeedPost, 0, len(doc.Entries))
	for _, entry := range doc.Entries {
		postTitle := cleanLine(entry.Title)
		if postTitle == "" {
			continue
		}
		link := ""
		for _, l := range entry.Links {
			if l.Rel == "alternate" || l.Rel == "" {
				link = l.Href
				break
			}
			if link == "" {
				link = l.Href
			}
		}
		summary := entry.Summary
		if strings.TrimSpace(entry.Content) != "" {
			summary = entry.Content
		}
		var authors []string
		for _, a := range entry.Authors {
			if name := cleanLine(a.Name); name != "" {
				authors = append(authors, name)
			}
		}
		date := cleanLine(entry.Published)
		if date == "" {
			date = cleanLine(entry.Updated)
		}
		seed := entry.ID
		if seed == "" {
			seed = link
		}
		if seed == "" {
			seed = postTitle
		}
		posts = append(posts, FeedPost{
			ID:        postID(seed),
			FeedTitle: title,
			Title:     postTitle,
			Link:      link,
			Date:      date,
			Author:    strings.Join(authors, ", "),
			Summary:   plainText(summary),
		})
	}
	return title, posts, nil
}

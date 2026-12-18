package main

import (
	"context"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

func TestWrapText(t *testing.T) {
	lines := wrapText("one two three four five", 10)
	if len(lines) == 0 {
		t.Fatal("wrapText returned no lines")
	}
	for _, line := range lines {
		if len([]rune(line)) > 10 {
			t.Fatalf("line %q is wider than 10", line)
		}
	}
	if got := strings.Join(lines, " "); got != "one two three four five" {
		t.Fatalf("wrapped text lost words: %q", got)
	}
	long := wrapText("abcdefghijklmnop", 5)
	if len(long) != 4 {
		t.Fatalf("long word should split into 4 lines, got %v", long)
	}
	if lines := wrapText("hello\n\nworld", 20); len(lines) != 3 || lines[1] != "" {
		t.Fatalf("paragraph breaks preserved incorrectly: %v", lines)
	}
}

func TestSafeFilePartAndHelpers(t *testing.T) {
	if got := safeFilePart("../../etc/passwd"); strings.ContainsAny(got, "/\\") {
		t.Fatalf("path separator survived safeFilePart: %q", got)
	}
	if got := safeFilePart("../.."); got == "" || strings.ContainsAny(got, "/\\") {
		t.Fatalf("sanitized name is not safe: %q", got)
	}
	if got := safeFilePart("..."); got != "item" {
		t.Fatalf("empty sanitized name = %q", got)
	}
	if got := plainText("<p>Hello&nbsp;<b>world</b></p>"); got != "Hello world" {
		t.Fatalf("plainText = %q", got)
	}
	if got := truncateRunes("abcdefgh", 5); got != "abcd…" {
		t.Fatalf("truncateRunes = %q", got)
	}
	if got := shortFeedDate("Fri, 18 Dec 2026 12:25:18 +0000"); got != "18 Dec 12:25" {
		t.Fatalf("shortFeedDate = %q", got)
	}
}

func TestFetchFeedRSSAndAtom(t *testing.T) {
	rss := `<?xml version="1.0"?>
<rss version="2.0" xmlns:dc="http://purl.org/dc/elements/1.1/">
<channel>
  <title>Example Feed</title>
  <item>
    <title>First &amp; Best</title>
    <link>https://example.com/one</link>
    <description><![CDATA[<p>Hello <b>world</b></p>]]></description>
    <pubDate>Fri, 18 Dec 2026 12:25:18 +0000</pubDate>
    <dc:creator>Ada</dc:creator>
  </item>
</channel>
</rss>`
	atom := `<?xml version="1.0" encoding="utf-8"?>
<feed xmlns="http://www.w3.org/2005/Atom">
  <title>Atom Example</title>
  <entry>
    <title>Atom Post</title>
    <link rel="alternate" href="https://example.org/post"/>
    <updated>2026-12-18T09:00:00Z</updated>
    <summary type="html">&lt;p&gt;Summary text&lt;/p&gt;</summary>
    <author><name>Grace</name></author>
  </entry>
</feed>`
	for _, tc := range []struct {
		name      string
		body      string
		wantTitle string
		wantPost  string
		wantLink  string
	}{
		{"rss", rss, "Example Feed", "First & Best", "https://example.com/one"},
		{"atom", atom, "Atom Example", "Atom Post", "https://example.org/post"},
	} {
		t.Run(tc.name, func(t *testing.T) {
			srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
				w.Header().Set("Content-Type", "application/xml")
				_, _ = w.Write([]byte(tc.body))
			}))
			defer srv.Close()
			title, posts, err := FetchFeed(context.Background(), srv.URL)
			if err != nil {
				t.Fatalf("FetchFeed: %v", err)
			}
			if title != tc.wantTitle {
				t.Fatalf("feed title = %q, want %q", title, tc.wantTitle)
			}
			if len(posts) != 1 || posts[0].Title != tc.wantPost || posts[0].Link != tc.wantLink {
				t.Fatalf("posts = %+v", posts)
			}
			if tc.name == "rss" {
				if posts[0].Author != "Ada" {
					t.Fatalf("RSS author = %q", posts[0].Author)
				}
				if posts[0].Summary != "Hello world" {
					t.Fatalf("RSS summary = %q", posts[0].Summary)
				}
			}
			if tc.name == "atom" && posts[0].Author != "Grace" {
				t.Fatalf("Atom author = %q", posts[0].Author)
			}
		})
	}
}

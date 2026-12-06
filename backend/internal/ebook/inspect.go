// Package ebook reads ebook metadata, cover images and chapter text out of the
// uploaded file.
package ebook

import (
	"bytes"
	"errors"
	"html"
	"io"
	"net/http"
	"strings"
)

var ErrUnsupported = errors.New("unsupported file format")

type Metadata struct {
	Format      string // "pdf" or "epub"
	Title       string
	Author      string
	Description string
	Cover       []byte
	CoverMIME   string
}

// Inspect detects the book format and extracts metadata, falling back to
// fallbackTitle for formats (or files) without a usable title.
func Inspect(r io.ReaderAt, size int64, fallbackTitle string) (Metadata, error) {
	head := make([]byte, 5)
	if n, err := r.ReadAt(head, 0); n < len(head) && err != nil {
		return Metadata{}, ErrUnsupported
	}
	switch {
	case bytes.HasPrefix(head, []byte("%PDF-")):
		return Metadata{Format: "pdf", Title: fallbackTitle}, nil
	case bytes.HasPrefix(head, []byte("PK\x03\x04")):
		e, err := openEPUB(r, size)
		if err != nil {
			return Metadata{}, err
		}
		meta := e.metadata()
		if meta.Title == "" {
			meta.Title = fallbackTitle
		}
		return meta, nil
	}
	return Metadata{}, ErrUnsupported
}

type opfItem struct {
	ID         string `xml:"id,attr"`
	Href       string `xml:"href,attr"`
	MediaType  string `xml:"media-type,attr"`
	Properties string `xml:"properties,attr"`
}

type opfPackage struct {
	Metadata struct {
		Title       []string `xml:"title"`
		Creator     []string `xml:"creator"`
		Description []string `xml:"description"`
		Meta        []struct {
			Name    string `xml:"name,attr"`
			Content string `xml:"content,attr"`
		} `xml:"meta"`
	} `xml:"metadata"`
	Manifest struct {
		Items []opfItem `xml:"item"`
	} `xml:"manifest"`
	Spine struct {
		ItemRefs []struct {
			IDRef string `xml:"idref,attr"`
		} `xml:"itemref"`
	} `xml:"spine"`
}

func (e *epub) metadata() Metadata {
	meta := Metadata{
		Format:      "epub",
		Title:       strings.TrimSpace(first(e.pkg.Metadata.Title)),
		Author:      strings.Join(cleanAuthors(e.pkg.Metadata.Creator), ", "),
		Description: cleanText(first(e.pkg.Metadata.Description)),
	}

	coverID := ""
	for _, m := range e.pkg.Metadata.Meta {
		if strings.EqualFold(m.Name, "cover") {
			coverID = strings.TrimSpace(m.Content)
		}
	}
	for _, item := range e.pkg.Manifest.Items {
		if item.MediaType == "" || !strings.HasPrefix(item.MediaType, "image/") {
			continue
		}
		wanted := item.ID == coverID ||
			strings.Contains(item.Properties, "cover-image") ||
			(coverID == "" && strings.Contains(strings.ToLower(item.ID), "cover"))
		if !wanted {
			continue
		}
		cover, err := e.resource(item.Href)
		if err != nil || !strings.HasPrefix(http.DetectContentType(cover), "image/") {
			continue
		}
		meta.Cover, meta.CoverMIME = cover, item.MediaType
		break
	}
	return meta
}

func first(values []string) string {
	if len(values) == 0 {
		return ""
	}
	return values[0]
}

func cleanAuthors(values []string) []string {
	authors := make([]string, 0, len(values))
	for _, v := range values {
		if v = cleanText(v); v != "" {
			authors = append(authors, v)
		}
	}
	return authors
}

// cleanText strips markup from metadata values, which frequently contain HTML.
func cleanText(s string) string {
	var b strings.Builder
	inTag := false
	for _, r := range s {
		switch {
		case r == '<':
			inTag = true
		case r == '>':
			inTag = false
			b.WriteRune(' ')
		case !inTag:
			b.WriteRune(r)
		}
	}
	return strings.Join(strings.Fields(html.UnescapeString(b.String())), " ")
}

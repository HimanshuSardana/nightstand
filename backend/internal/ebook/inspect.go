// Package ebook reads ebook metadata and cover images out of the uploaded file.
package ebook

import (
	"archive/zip"
	"bytes"
	"encoding/xml"
	"errors"
	"html"
	"io"
	"net/http"
	"net/url"
	"path"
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
		meta, err := epubMetadata(r, size)
		if err != nil {
			return Metadata{}, err
		}
		if meta.Title == "" {
			meta.Title = fallbackTitle
		}
		return meta, nil
	}
	return Metadata{}, ErrUnsupported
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
		Items []struct {
			ID         string `xml:"id,attr"`
			Href       string `xml:"href,attr"`
			MediaType  string `xml:"media-type,attr"`
			Properties string `xml:"properties,attr"`
		} `xml:"item"`
	} `xml:"manifest"`
}

func epubMetadata(r io.ReaderAt, size int64) (Metadata, error) {
	zr, err := zip.NewReader(r, size)
	if err != nil {
		return Metadata{}, ErrUnsupported
	}
	read := func(name string) ([]byte, error) {
		f, err := zr.Open(name)
		if err != nil {
			return nil, err
		}
		defer func() { _ = f.Close() }()
		return io.ReadAll(f)
	}
	if mimetype, err := read("mimetype"); err != nil || strings.TrimSpace(string(mimetype)) != "application/epub+zip" {
		return Metadata{}, ErrUnsupported
	}

	var container struct {
		Rootfiles []struct {
			FullPath string `xml:"full-path,attr"`
		} `xml:"rootfiles>rootfile"`
	}
	data, err := read("META-INF/container.xml")
	if err != nil || xml.Unmarshal(data, &container) != nil || len(container.Rootfiles) == 0 {
		return Metadata{}, ErrUnsupported
	}
	opfPath := container.Rootfiles[0].FullPath
	data, err = read(opfPath)
	if err != nil {
		return Metadata{}, ErrUnsupported
	}
	var pkg opfPackage
	if err := xml.Unmarshal(data, &pkg); err != nil {
		return Metadata{}, ErrUnsupported
	}

	meta := Metadata{
		Format:      "epub",
		Title:       strings.TrimSpace(first(pkg.Metadata.Title)),
		Author:      strings.Join(cleanAuthors(pkg.Metadata.Creator), ", "),
		Description: cleanText(first(pkg.Metadata.Description)),
	}

	coverID := ""
	for _, m := range pkg.Metadata.Meta {
		if strings.EqualFold(m.Name, "cover") {
			coverID = strings.TrimSpace(m.Content)
		}
	}
	for _, item := range pkg.Manifest.Items {
		href := strings.Split(item.Href, "#")[0]
		if item.MediaType == "" || !strings.HasPrefix(item.MediaType, "image/") {
			continue
		}
		wanted := item.ID == coverID ||
			strings.Contains(item.Properties, "cover-image") ||
			(coverID == "" && strings.Contains(strings.ToLower(item.ID), "cover"))
		if !wanted {
			continue
		}
		decoded, err := url.PathUnescape(href)
		if err != nil {
			decoded = href
		}
		cover, err := read(path.Join(path.Dir(opfPath), decoded))
		if err != nil {
			continue
		}
		meta.Cover = cover
		meta.CoverMIME = item.MediaType
		if !strings.HasPrefix(http.DetectContentType(cover), "image/") {
			meta.Cover, meta.CoverMIME = nil, ""
		}
		break
	}
	return meta, nil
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

package ebook

import (
	"bytes"
	"fmt"
	"io"
	"strings"

	"golang.org/x/net/html"
)

// Chapter is one spine item of an EPUB, as Markdown the app can draw.
type Chapter struct {
	Index    int    `json:"index"`
	Title    string `json:"title"`
	Markdown string `json:"markdown"`
}

// Chapters returns the readable text of an EPUB in spine order. Empty spine
// items (a cover page, a blank separator) are dropped and the remaining
// chapters are renumbered, so Index is always the position in the result.
func Chapters(r io.ReaderAt, size int64) ([]Chapter, error) {
	e, err := openEPUB(r, size)
	if err != nil {
		return nil, err
	}
	chapters := []Chapter{}
	for _, ref := range e.pkg.Spine.ItemRefs {
		item, ok := e.manifestItem(ref.IDRef)
		if !ok {
			continue
		}
		data, err := e.resource(item.Href)
		if err != nil {
			continue
		}
		markdown, title := toMarkdown(data)
		if markdown == "" {
			continue
		}
		if title == "" {
			title = fmt.Sprintf("Chapter %d", len(chapters)+1)
		}
		chapters = append(chapters, Chapter{Index: len(chapters), Title: title, Markdown: markdown})
	}
	return chapters, nil
}

func toMarkdown(data []byte) (markdown, title string) {
	doc, err := html.Parse(bytes.NewReader(data))
	if err != nil {
		return "", ""
	}
	w := &mdWriter{}
	w.blocks(doc)
	return w.finish(), w.title
}

type mdWriter struct {
	b     strings.Builder
	title string
}

func (w *mdWriter) blocks(n *html.Node) {
	for c := n.FirstChild; c != nil; c = c.NextSibling {
		w.block(c)
	}
}

func (w *mdWriter) block(n *html.Node) {
	if n.Type == html.TextNode {
		w.paragraph(n.Data)
		return
	}
	if n.Type != html.ElementNode {
		return
	}
	switch n.Data {
	case "script", "style", "head", "title", "svg", "nav":
		return
	case "h1", "h2", "h3", "h4", "h5", "h6":
		level := int(n.Data[1] - '0')
		text := oneLine(inline(n))
		if text == "" {
			return
		}
		if w.title == "" && level <= 2 {
			w.title = text
		}
		fmt.Fprintf(&w.b, "%s %s\n\n", strings.Repeat("#", level), text)
	case "p", "li":
		w.paragraph(oneLine(inline(n)))
	case "ul", "ol":
		w.write("\n")
		number := 0
		for c := n.FirstChild; c != nil; c = c.NextSibling {
			if c.Type != html.ElementNode || c.Data != "li" {
				continue
			}
			number++
			marker := "-"
			if n.Data == "ol" {
				marker = fmt.Sprintf("%d.", number)
			}
			if text := oneLine(inline(c)); text != "" {
				fmt.Fprintf(&w.b, "%s %s\n", marker, text)
			}
		}
		w.write("\n")
	case "blockquote":
		if text := oneLine(inline(n)); text != "" {
			fmt.Fprintf(&w.b, "> %s\n\n", text)
		}
	case "pre":
		if text := strings.TrimRight(textContent(n), "\n"); strings.TrimSpace(text) != "" {
			fmt.Fprintf(&w.b, "```\n%s\n```\n\n", text)
		}
	case "hr":
		w.write("---\n\n")
	case "br":
		w.write("\n")
	case "table":
		w.table(n)
	case "img":
		if alt := attr(n, "alt"); alt != "" {
			fmt.Fprintf(&w.b, "%s\n\n", oneLine(alt))
		}
	default:
		w.blocks(n)
	}
}

func (w *mdWriter) paragraph(text string) {
	if text = oneLine(text); text != "" {
		fmt.Fprintf(&w.b, "%s\n\n", text)
	}
}

func (w *mdWriter) table(n *html.Node) {
	var walk func(*html.Node)
	walk = func(n *html.Node) {
		if n.Type == html.ElementNode && n.Data == "tr" {
			cells := []string{}
			for c := n.FirstChild; c != nil; c = c.NextSibling {
				if c.Type == html.ElementNode && (c.Data == "td" || c.Data == "th") {
					if cell := oneLine(inline(c)); cell != "" {
						cells = append(cells, cell)
					}
				}
			}
			if len(cells) > 0 {
				fmt.Fprintf(&w.b, "%s\n\n", strings.Join(cells, " · "))
			}
			return
		}
		for c := n.FirstChild; c != nil; c = c.NextSibling {
			walk(c)
		}
	}
	walk(n)
}

func (w *mdWriter) write(s string) {
	w.b.WriteString(s)
}

func (w *mdWriter) finish() string {
	lines := strings.Split(w.b.String(), "\n")
	out := make([]string, 0, len(lines))
	blank := 0
	for _, line := range lines {
		line = strings.TrimRight(line, " \t")
		if line == "" {
			blank++
			if blank > 1 {
				continue
			}
		} else {
			blank = 0
		}
		out = append(out, line)
	}
	return strings.TrimSpace(strings.Join(out, "\n"))
}

// inline flattens a node's text, keeping the emphasis Markdown understands.
func inline(n *html.Node) string {
	var b strings.Builder
	var walk func(*html.Node)
	walk = func(n *html.Node) {
		switch n.Type {
		case html.TextNode:
			b.WriteString(n.Data)
			return
		case html.ElementNode:
		}
		switch n.Data {
		case "script", "style", "svg", "ul", "ol", "table":
			return
		case "br":
			b.WriteString(" ")
			return
		case "img":
			if alt := attr(n, "alt"); alt != "" {
				b.WriteString(" " + alt + " ")
			}
			return
		case "em", "i", "cite":
			b.WriteString("*")
			defer b.WriteString("*")
		case "strong", "b":
			b.WriteString("**")
			defer b.WriteString("**")
		case "code":
			b.WriteString("`")
			defer b.WriteString("`")
		}
		for c := n.FirstChild; c != nil; c = c.NextSibling {
			walk(c)
		}
	}
	for c := n.FirstChild; c != nil; c = c.NextSibling {
		walk(c)
	}
	return b.String()
}

func textContent(n *html.Node) string {
	var b strings.Builder
	var walk func(*html.Node)
	walk = func(n *html.Node) {
		if n.Type == html.TextNode {
			b.WriteString(n.Data)
			return
		}
		for c := n.FirstChild; c != nil; c = c.NextSibling {
			walk(c)
		}
	}
	walk(n)
	return b.String()
}

func attr(n *html.Node, name string) string {
	for _, a := range n.Attr {
		if a.Key == name {
			return a.Val
		}
	}
	return ""
}

func oneLine(s string) string {
	return strings.Join(strings.Fields(s), " ")
}

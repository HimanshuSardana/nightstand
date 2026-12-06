package ebook

import (
	"archive/zip"
	"bytes"
	"strings"
	"testing"
)

// buildSpineEPUB writes an EPUB whose spine is exactly the given documents.
func buildSpineEPUB(t *testing.T, docs map[string]string, spine []string) []byte {
	t.Helper()
	var buf bytes.Buffer
	zw := zip.NewWriter(&buf)
	write := func(name, body string) {
		w, err := zw.Create(name)
		if err != nil {
			t.Fatal(err)
		}
		if _, err := w.Write([]byte(body)); err != nil {
			t.Fatal(err)
		}
	}

	manifest, itemrefs := strings.Builder{}, strings.Builder{}
	for _, id := range spine {
		manifest.WriteString(`<item id="` + id + `" href="` + id + `.xhtml" media-type="application/xhtml+xml"/>`)
		itemrefs.WriteString(`<itemref idref="` + id + `"/>`)
	}

	write("mimetype", "application/epub+zip")
	write("META-INF/container.xml", `<?xml version="1.0"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
  <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
</container>`)
	write("OEBPS/content.opf", `<?xml version="1.0"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>Spine</dc:title></metadata>
  <manifest>`+manifest.String()+`</manifest>
  <spine>`+itemrefs.String()+`</spine>
</package>`)
	for name, body := range docs {
		write("OEBPS/"+name+".xhtml", `<html xmlns="http://www.w3.org/1999/xhtml"><body>`+body+`</body></html>`)
	}
	if err := zw.Close(); err != nil {
		t.Fatal(err)
	}
	return buf.Bytes()
}

func TestChaptersToMarkdown(t *testing.T) {
	data := buildSpineEPUB(t, map[string]string{
		"cover":    `<img src="cover.jpg" alt=""/>`,
		"ch1":      `<h1>The Statue</h1><p>There is a <em>statue</em> of a <strong>faun</strong>.</p><p>Second paragraph.</p>`,
		"ch2":      `<h2>The Other</h2><ul><li>bread</li><li>a blanket</li></ul><blockquote>Be quiet.</blockquote>`,
		"ch3":      ``,
		"ch4":      `<h1>Ünïcode</h1><p>Dashes — and “quotes”.</p>`,
		"colophon": `<p>Made with care.</p>`,
	}, []string{"cover", "ch1", "ch2", "ch3", "ch4", "colophon"})

	chapters, err := Chapters(bytes.NewReader(data), int64(len(data)))
	if err != nil {
		t.Fatalf("Chapters: %v", err)
	}
	if len(chapters) != 4 {
		t.Fatalf("got %d chapters, want 4 (cover and empty dropped): %+v", len(chapters), chapters)
	}
	for i, chapter := range chapters {
		if chapter.Index != i {
			t.Errorf("chapter %d has index %d", i, chapter.Index)
		}
	}
	if chapters[0].Title != "The Statue" || !strings.Contains(chapters[0].Markdown, "*statue*") {
		t.Errorf("chapter 0 = %+v", chapters[0])
	}
	if !strings.Contains(chapters[0].Markdown, "**faun**") {
		t.Errorf("emphasis lost: %q", chapters[0].Markdown)
	}
	if !strings.Contains(chapters[0].Markdown, "\n\nSecond paragraph.") {
		t.Errorf("paragraphs not separated: %q", chapters[0].Markdown)
	}
	if !strings.Contains(chapters[1].Markdown, "- bread") || !strings.Contains(chapters[1].Markdown, "> Be quiet.") {
		t.Errorf("chapter 1 = %q", chapters[1].Markdown)
	}
	if chapters[2].Title != "Ünïcode" || !strings.Contains(chapters[2].Markdown, "Dashes — and “quotes”.") {
		t.Errorf("chapter 2 = %+v", chapters[2])
	}
	if chapters[3].Title != "Chapter 4" {
		t.Errorf("untitled chapter = %q", chapters[3].Title)
	}
}

func TestChaptersOfPDFFail(t *testing.T) {
	data := []byte("%PDF-1.7\n")
	if _, err := Chapters(bytes.NewReader(data), int64(len(data))); err == nil {
		t.Error("Chapters accepted a PDF")
	}
}

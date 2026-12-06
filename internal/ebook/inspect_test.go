package ebook

import (
	"archive/zip"
	"bytes"
	"strings"
	"testing"
)

var jpegHeader = []byte{0xFF, 0xD8, 0xFF, 0xE0, 0x00, 0x10, 'J', 'F', 'I', 'F'}

func buildEPUB(t *testing.T, title, creator, description string, cover []byte) []byte {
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
	writeCover := func(name string, data []byte) {
		w, err := zw.Create(name)
		if err != nil {
			t.Fatal(err)
		}
		if _, err := w.Write(data); err != nil {
			t.Fatal(err)
		}
	}

	write("mimetype", "application/epub+zip")
	write("META-INF/container.xml", `<?xml version="1.0"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
  <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
</container>`)
	write("OEBPS/content.opf", `<?xml version="1.0"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:title>`+title+`</dc:title>
    <dc:creator>`+creator+`</dc:creator>
    <dc:description>`+description+`</dc:description>
    <meta name="cover" content="cover-image"/>
  </metadata>
  <manifest>
    <item id="cover-image" href="images/cover.jpg" media-type="image/jpeg"/>
    <item id="chapter1" href="chapter1.xhtml" media-type="application/xhtml+xml"/>
  </manifest>
  <spine><itemref idref="chapter1"/></spine>
</package>`)
	write("OEBPS/chapter1.xhtml", `<html xmlns="http://www.w3.org/1999/xhtml"><body><p>hi</p></body></html>`)
	if cover != nil {
		writeCover("OEBPS/images/cover.jpg", cover)
	}
	if err := zw.Close(); err != nil {
		t.Fatal(err)
	}
	return buf.Bytes()
}

func readAll(t *testing.T, data []byte) (Metadata, error) {
	t.Helper()
	return Inspect(bytes.NewReader(data), int64(len(data)), "fallback")
}

func TestInspectEPUB(t *testing.T) {
	data := buildEPUB(t, "The Book", "Ada Lovelace", "A &lt;b&gt;slim&lt;/b&gt; volume &amp; then some", jpegHeader)

	meta, err := readAll(t, data)
	if err != nil {
		t.Fatalf("Inspect: %v", err)
	}
	if meta.Format != "epub" {
		t.Errorf("format = %q, want epub", meta.Format)
	}
	if meta.Title != "The Book" {
		t.Errorf("title = %q", meta.Title)
	}
	if meta.Author != "Ada Lovelace" {
		t.Errorf("author = %q", meta.Author)
	}
	if meta.Description != "A slim volume & then some" {
		t.Errorf("description = %q", meta.Description)
	}
	if !bytes.Equal(meta.Cover, jpegHeader) {
		t.Errorf("cover = %q, want the embedded image", meta.Cover)
	}
	if meta.CoverMIME != "image/jpeg" {
		t.Errorf("cover mime = %q", meta.CoverMIME)
	}
}

func TestInspectEPUBWithoutCoverOrTitle(t *testing.T) {
	data := buildEPUB(t, "", "", "", nil)
	meta, err := readAll(t, data)
	if err != nil {
		t.Fatalf("Inspect: %v", err)
	}
	if meta.Title != "fallback" {
		t.Errorf("title = %q, want fallback", meta.Title)
	}
	if meta.Cover != nil {
		t.Errorf("cover = %q, want none", meta.Cover)
	}
}

func TestInspectPDF(t *testing.T) {
	data := []byte("%PDF-1.7\n1 0 obj\n<<>>\nendobj\ntrailer\n<<>>\n%%EOF\n")
	meta, err := readAll(t, data)
	if err != nil {
		t.Fatalf("Inspect: %v", err)
	}
	if meta.Format != "pdf" || meta.Title != "fallback" {
		t.Errorf("got %+v", meta)
	}
}

func TestInspectRejectsOtherFiles(t *testing.T) {
	for _, data := range [][]byte{
		[]byte("not an ebook at all"),
		{},
	} {
		if _, err := readAll(t, data); err == nil {
			t.Errorf("Inspect(%q) succeeded, want ErrUnsupported", data)
		}
	}
}

func TestInspectRejectsPlainZip(t *testing.T) {
	var buf bytes.Buffer
	zw := zip.NewWriter(&buf)
	w, _ := zw.Create("hello.txt")
	_, _ = w.Write([]byte("hi"))
	_ = zw.Close()

	if _, err := readAll(t, buf.Bytes()); err == nil || !strings.Contains(err.Error(), "unsupported") {
		t.Errorf("err = %v, want unsupported", err)
	}
}

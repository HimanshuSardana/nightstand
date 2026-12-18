package main

import (
	"bytes"
	"image"
	"image/color"
	"image/jpeg"
	"strconv"
	"strings"
	"testing"
)

func testJPEG(t *testing.T, w, h int, c color.Color) []byte {
	t.Helper()
	img := image.NewRGBA(image.Rect(0, 0, w, h))
	for y := 0; y < h; y++ {
		for x := 0; x < w; x++ {
			img.Set(x, y, c)
		}
	}
	var buf bytes.Buffer
	if err := jpeg.Encode(&buf, img, &jpeg.Options{Quality: 80}); err != nil {
		t.Fatal(err)
	}
	return buf.Bytes()
}

func TestParseJPEG(t *testing.T) {
	data := testJPEG(t, 40, 60, color.RGBA{R: 200, G: 100, B: 50, A: 255})
	w, h, comp, err := parseJPEG(data)
	if err != nil {
		t.Fatalf("parseJPEG: %v", err)
	}
	if w != 40 || h != 60 || comp != 3 {
		t.Fatalf("got %dx%d comp=%d, want 40x60 comp=3", w, h, comp)
	}
}

func TestWriteImagePDFHasValidHeaderAndXref(t *testing.T) {
	images := []jpegImage{
		{data: testJPEG(t, 40, 60, color.RGBA{R: 200, A: 255}), width: 40, height: 60, components: 3},
		{data: testJPEG(t, 30, 50, color.RGBA{G: 180, A: 255}), width: 30, height: 50, components: 3},
	}
	pdf, err := writeImagePDF(images)
	if err != nil {
		t.Fatalf("writeImagePDF: %v", err)
	}
	if !bytes.HasPrefix(pdf, []byte("%PDF-1.4\n")) {
		t.Fatalf("PDF is missing its header: %q", pdf[:minInt(16, len(pdf))])
	}
	if !bytes.Contains(pdf, []byte("/Count 2")) {
		t.Fatal("PDF page tree does not contain two pages")
	}
	if !bytes.Contains(pdf, []byte("/DCTDecode")) {
		t.Fatal("PDF does not embed JPEG streams")
	}
	idx := bytes.LastIndex(pdf, []byte("startxref\n"))
	if idx < 0 {
		t.Fatal("PDF has no startxref")
	}
	rest := string(pdf[idx+len("startxref\n"):])
	line := strings.SplitN(rest, "\n", 2)[0]
	xrefPos, err := strconv.Atoi(strings.TrimSpace(line))
	if err != nil {
		t.Fatalf("bad startxref: %q", line)
	}
	if xrefPos >= len(pdf) || !bytes.HasPrefix(pdf[xrefPos:], []byte("xref\n0 9\n")) {
		t.Fatalf("xref table not at %d: %q", xrefPos, pdf[xrefPos:minInt(xrefPos+20, len(pdf))])
	}
	lines := strings.Split(string(pdf[xrefPos:]), "\n")
	// lines[0]=xref, lines[1]="0 9", lines[2]=free entry, then 8 object entries.
	for id := 1; id <= 8; id++ {
		entry := strings.Fields(lines[2+id])
		if len(entry) < 3 || entry[2] != "n" {
			t.Fatalf("object %d xref entry malformed: %q", id, lines[2+id])
		}
		offset, err := strconv.Atoi(entry[0])
		if err != nil {
			t.Fatalf("object %d offset: %v", id, err)
		}
		want := strconv.Itoa(id) + " 0 obj\n"
		if offset < 0 || offset+len(want) > len(pdf) || string(pdf[offset:offset+len(want)]) != want {
			t.Fatalf("object %d offset %d does not point to %q", id, offset, want)
		}
	}
}

func minInt(a, b int) int {
	if a < b {
		return a
	}
	return b
}

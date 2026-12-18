package main

import (
	"bytes"
	"context"
	"encoding/binary"
	"errors"
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"sync"
	"sync/atomic"
)

type jpegImage struct {
	data       []byte
	width      int
	height     int
	components int
}

func isSOF(marker byte) bool {
	switch marker {
	case 0xC0, 0xC1, 0xC2, 0xC3, 0xC5, 0xC6, 0xC7, 0xC9, 0xCA, 0xCB, 0xCD, 0xCE, 0xCF:
		return true
	}
	return false
}

// parseJPEG extracts dimensions and component count from a baseline or
// progressive JPEG without decoding the pixels.
func parseJPEG(data []byte) (width, height, components int, err error) {
	if len(data) < 4 || data[0] != 0xFF || data[1] != 0xD8 {
		return 0, 0, 0, errors.New("not a JPEG")
	}
	i := 2
	for i+1 < len(data) {
		if data[i] != 0xFF {
			i++
			continue
		}
		for i < len(data) && data[i] == 0xFF {
			i++
		}
		if i >= len(data) {
			break
		}
		marker := data[i]
		i++
		if marker == 0xD8 || marker == 0xD9 || marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7) {
			continue
		}
		if i+1 >= len(data) {
			break
		}
		segLen := int(binary.BigEndian.Uint16(data[i : i+2]))
		if segLen < 2 {
			break
		}
		if isSOF(marker) {
			if i+7 >= len(data) {
				break
			}
			height = int(binary.BigEndian.Uint16(data[i+3 : i+5]))
			width = int(binary.BigEndian.Uint16(data[i+5 : i+7]))
			components = int(data[i+7])
			if width > 0 && height > 0 && components > 0 {
				return width, height, components, nil
			}
			break
		}
		i += segLen
	}
	return 0, 0, 0, errors.New("no JPEG frame header found")
}

func normalizeJPEG(ctx context.Context, data []byte) (jpegImage, error) {
	if w, h, comp, err := parseJPEG(data); err == nil && (comp == 1 || comp == 3) {
		return jpegImage{data: data, width: w, height: h, components: comp}, nil
	}
	cmd := exec.CommandContext(ctx, "magick", "-", "-quality", "85", "jpg:-")
	cmd.Stdin = bytes.NewReader(data)
	var stdout, stderr bytes.Buffer
	cmd.Stdout = &stdout
	cmd.Stderr = &stderr
	if err := cmd.Run(); err != nil {
		msg := strings.TrimSpace(stderr.String())
		if msg == "" {
			msg = err.Error()
		}
		return jpegImage{}, fmt.Errorf("could not convert page image (is ImageMagick installed?): %s", msg)
	}
	out := stdout.Bytes()
	w, h, comp, err := parseJPEG(out)
	if err != nil {
		return jpegImage{}, fmt.Errorf("converted page is not a usable JPEG: %w", err)
	}
	if comp != 1 && comp != 3 {
		return jpegImage{}, fmt.Errorf("unsupported JPEG component count %d after conversion", comp)
	}
	return jpegImage{data: append([]byte(nil), out...), width: w, height: h, components: comp}, nil
}

// downloadChapterImages fetches every page concurrently and normalizes it to a
// JPEG ready for the PDF writer.
func downloadChapterImages(ctx context.Context, client *Client, pages []string, onProgress func(done, total int)) ([]jpegImage, error) {
	images := make([]jpegImage, len(pages))
	ctx, cancel := context.WithCancel(ctx)
	defer cancel()

	sem := make(chan struct{}, 5)
	var wg sync.WaitGroup
	var errOnce sync.Once
	var firstErr error
	var done atomic.Int32

	for i, page := range pages {
		wg.Add(1)
		go func(idx int, path string) {
			defer wg.Done()
			select {
			case sem <- struct{}{}:
				defer func() { <-sem }()
			case <-ctx.Done():
				return
			}
			if ctx.Err() != nil {
				return
			}
			data, _, err := client.GetBytes(ctx, path)
			if err != nil {
				errOnce.Do(func() {
					firstErr = fmt.Errorf("page %d: %w", idx+1, err)
					cancel()
				})
				return
			}
			img, err := normalizeJPEG(ctx, data)
			if err != nil {
				errOnce.Do(func() {
					firstErr = fmt.Errorf("page %d: %w", idx+1, err)
					cancel()
				})
				return
			}
			images[idx] = img
			n := int(done.Add(1))
			if onProgress != nil {
				onProgress(n, len(pages))
			}
		}(i, page)
	}
	wg.Wait()
	if firstErr != nil {
		return nil, firstErr
	}
	if ctx.Err() != nil {
		return nil, ctx.Err()
	}
	for i, img := range images {
		if len(img.data) == 0 {
			return nil, fmt.Errorf("page %d was not downloaded", i+1)
		}
	}
	return images, nil
}

// writeImagePDF writes a minimal, valid PDF where each JPEG fills one page.
func writeImagePDF(images []jpegImage) ([]byte, error) {
	if len(images) == 0 {
		return nil, errors.New("no pages to write")
	}
	var buf bytes.Buffer
	buf.WriteString("%PDF-1.4\n%\xE2\xE3\xCF\xD3\n")
	maxObj := 2 + len(images)*3
	offsets := make([]int, maxObj+1)
	writeObj := func(id int, body []byte) {
		offsets[id] = buf.Len()
		fmt.Fprintf(&buf, "%d 0 obj\n", id)
		buf.Write(body)
		buf.WriteString("\nendobj\n")
	}
	writeObj(1, []byte("<< /Type /Catalog /Pages 2 0 R >>"))
	var kids strings.Builder
	for i := range images {
		fmt.Fprintf(&kids, "%d 0 R ", 3+i*3)
	}
	pagesObj := fmt.Sprintf("<< /Type /Pages /Kids [%s] /Count %d >>", strings.TrimSpace(kids.String()), len(images))
	writeObj(2, []byte(pagesObj))

	for i, img := range images {
		pageID := 3 + i*3
		contentID := pageID + 1
		imageID := pageID + 2
		pw := img.width / 2
		ph := img.height / 2
		if pw < 1 {
			pw = 1
		}
		if ph < 1 {
			ph = 1
		}
		pageDict := fmt.Sprintf(
			"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 %d %d] /Resources << /XObject << /Im0 %d 0 R >> >> /Contents %d 0 R >>",
			pw, ph, imageID, contentID,
		)
		writeObj(pageID, []byte(pageDict))

		content := fmt.Sprintf("q %d 0 0 %d 0 0 cm /Im0 Do Q\n", pw, ph)
		contentObj := fmt.Sprintf("<< /Length %d >>\nstream\n%sendstream", len(content), content)
		writeObj(contentID, []byte(contentObj))

		colorSpace := "/DeviceRGB"
		if img.components == 1 {
			colorSpace = "/DeviceGray"
		}
		offsets[imageID] = buf.Len()
		fmt.Fprintf(
			&buf,
			"%d 0 obj\n<< /Type /XObject /Subtype /Image /Width %d /Height %d /ColorSpace %s /BitsPerComponent 8 /Filter /DCTDecode /Length %d >>\nstream\n",
			imageID, img.width, img.height, colorSpace, len(img.data),
		)
		buf.Write(img.data)
		buf.WriteString("\nendstream\nendobj\n")
	}

	xrefPos := buf.Len()
	fmt.Fprintf(&buf, "xref\n0 %d\n", maxObj+1)
	buf.WriteString("0000000000 65535 f \n")
	for id := 1; id <= maxObj; id++ {
		fmt.Fprintf(&buf, "%010d 00000 n \n", offsets[id])
	}
	fmt.Fprintf(&buf, "trailer\n<< /Size %d /Root 1 0 R >>\nstartxref\n%d\n%%%%EOF\n", maxObj+1, xrefPos)
	return buf.Bytes(), nil
}

// buildChapterPDF downloads every page of a chapter and writes a cached PDF.
func buildChapterPDF(
	ctx context.Context,
	client *Client,
	chapterID string,
	dest string,
	onStage func(string),
	onPages func(done, total int),
) error {
	if onStage != nil {
		onStage("Fetching chapter pages…")
	}
	info, err := client.GetChapter(ctx, chapterID)
	if err != nil {
		return err
	}
	if len(info.Pages) == 0 {
		return errors.New("this chapter has no pages")
	}
	if onStage != nil {
		onStage(fmt.Sprintf("Downloading pages · 0/%d", len(info.Pages)))
	}
	images, err := downloadChapterImages(ctx, client, info.Pages, func(done, total int) {
		if onPages != nil {
			onPages(done, total)
		}
	})
	if err != nil {
		return err
	}
	if onStage != nil {
		onStage(fmt.Sprintf("Binding PDF · %d pages", len(images)))
	}
	pdf, err := writeImagePDF(images)
	if err != nil {
		return err
	}
	if err := os.MkdirAll(filepath.Dir(dest), 0o755); err != nil {
		return err
	}
	tmp := dest + ".part"
	if err := os.WriteFile(tmp, pdf, 0o644); err != nil {
		return err
	}
	return os.Rename(tmp, dest)
}

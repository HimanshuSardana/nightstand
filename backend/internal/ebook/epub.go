package ebook

import (
	"archive/zip"
	"encoding/xml"
	"io"
	"net/url"
	"path"
	"strings"
)

// epub is an opened EPUB container with its package document already parsed.
type epub struct {
	zr      *zip.Reader
	opfPath string
	pkg     opfPackage
}

func openEPUB(r io.ReaderAt, size int64) (*epub, error) {
	zr, err := zip.NewReader(r, size)
	if err != nil {
		return nil, ErrUnsupported
	}
	e := &epub{zr: zr}

	mimetype, err := e.read("mimetype")
	if err != nil || strings.TrimSpace(string(mimetype)) != "application/epub+zip" {
		return nil, ErrUnsupported
	}

	var container struct {
		Rootfiles []struct {
			FullPath string `xml:"full-path,attr"`
		} `xml:"rootfiles>rootfile"`
	}
	data, err := e.read("META-INF/container.xml")
	if err != nil || xml.Unmarshal(data, &container) != nil || len(container.Rootfiles) == 0 {
		return nil, ErrUnsupported
	}
	e.opfPath = container.Rootfiles[0].FullPath

	data, err = e.read(e.opfPath)
	if err != nil {
		return nil, ErrUnsupported
	}
	if err := xml.Unmarshal(data, &e.pkg); err != nil {
		return nil, ErrUnsupported
	}
	return e, nil
}

func (e *epub) read(name string) ([]byte, error) {
	f, err := e.zr.Open(name)
	if err != nil {
		return nil, err
	}
	defer func() { _ = f.Close() }()
	return io.ReadAll(f)
}

// resource reads a manifest href relative to the package document.
func (e *epub) resource(href string) ([]byte, error) {
	href = strings.Split(href, "#")[0]
	if decoded, err := url.PathUnescape(href); err == nil {
		href = decoded
	}
	return e.read(path.Join(path.Dir(e.opfPath), href))
}

func (e *epub) manifestItem(idref string) (item opfItem, ok bool) {
	for _, item := range e.pkg.Manifest.Items {
		if item.ID == idref {
			return item, true
		}
	}
	return opfItem{}, false
}

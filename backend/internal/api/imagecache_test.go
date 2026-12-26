package api

import (
	"context"
	"sync/atomic"
	"testing"
)

func TestImageCachePersistsAndCoalesces(t *testing.T) {
	dir := t.TempDir()
	c := newImageCache(dir)
	var hits int32
	fetch := func(context.Context) (imageEntry, error) {
		atomic.AddInt32(&hits, 1)
		return imageEntry{data: []byte("page-bytes"), contentType: "image/png"}, nil
	}
	for i := 0; i < 2; i++ {
		entry, err := c.get(context.Background(), "https://cdn.example/p1.png", fetch)
		if err != nil {
			t.Fatalf("get %d: %v", i, err)
		}
		if string(entry.data) != "page-bytes" || entry.contentType != "image/png" {
			t.Fatalf("entry = %+v", entry)
		}
	}
	if got := atomic.LoadInt32(&hits); got != 1 {
		t.Errorf("fetches = %d, want 1", got)
	}

	fresh := newImageCache(dir)
	entry, err := fresh.get(context.Background(), "https://cdn.example/p1.png", fetch)
	if err != nil {
		t.Fatalf("get after reopen: %v", err)
	}
	if string(entry.data) != "page-bytes" || entry.contentType != "image/png" {
		t.Fatalf("persisted entry = %+v", entry)
	}
	if got := atomic.LoadInt32(&hits); got != 1 {
		t.Errorf("fetches after reopen = %d, want 1 (disk cache)", got)
	}
}

package store

import (
	"context"
	"testing"
)

func TestFeedReads(t *testing.T) {
	ctx := context.Background()
	s := newTestStore(t)

	got, err := s.ListFeedReads(ctx)
	if err != nil {
		t.Fatalf("ListFeedReads: %v", err)
	}
	if len(got) != 0 {
		t.Fatalf("initial reads = %v", got)
	}

	before := s.Version("feeds")
	keys := []string{"https://example.com/a", "https://example.com/b"}
	if err := s.MarkFeedsRead(ctx, keys); err != nil {
		t.Fatalf("MarkFeedsRead: %v", err)
	}
	if s.Version("feeds") <= before {
		t.Error("MarkFeedsRead did not bump the feeds version")
	}
	if err := s.MarkFeedsRead(ctx, keys); err != nil {
		t.Fatalf("MarkFeedsRead repeat: %v", err)
	}
	got, err = s.ListFeedReads(ctx)
	if err != nil {
		t.Fatalf("ListFeedReads: %v", err)
	}
	seen := map[string]bool{}
	for _, key := range got {
		seen[key] = true
	}
	if len(got) != len(keys) || !seen[keys[0]] || !seen[keys[1]] {
		t.Fatalf("reads = %v, want %v", got, keys)
	}
}

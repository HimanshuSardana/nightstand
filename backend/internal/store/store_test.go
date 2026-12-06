package store

import (
	"context"
	"errors"
	"os"
	"testing"
)

func newTestStore(t *testing.T) *Store {
	t.Helper()
	s, err := Open(t.TempDir())
	if err != nil {
		t.Fatalf("Open: %v", err)
	}
	t.Cleanup(func() { s.Close() })
	return s
}

func sampleBook(id string) *Book {
	return &Book{
		ID:          id,
		Title:       "Dune",
		Author:      "Frank Herbert",
		Description: "Spice.",
		Format:      "epub",
		Size:        1234,
		Hash:        "hash-" + id,
		CoverMIME:   "image/jpeg",
	}
}

func TestAddGetList(t *testing.T) {
	ctx := context.Background()
	s := newTestStore(t)

	first := sampleBook("a")
	if err := s.Add(ctx, first); err != nil {
		t.Fatalf("Add: %v", err)
	}
	if first.CreatedAt.IsZero() {
		t.Error("Add did not set CreatedAt")
	}

	got, err := s.Get(ctx, "a")
	if err != nil {
		t.Fatalf("Get: %v", err)
	}
	if got.Title != "Dune" || got.Format != "epub" || got.Size != 1234 {
		t.Errorf("Get = %+v", got)
	}

	second := sampleBook("b")
	second.Title = "Neuromancer"
	second.CreatedAt = first.CreatedAt
	if err := s.Add(ctx, second); err != nil {
		t.Fatalf("Add: %v", err)
	}

	books, err := s.List(ctx)
	if err != nil {
		t.Fatalf("List: %v", err)
	}
	if len(books) != 2 {
		t.Fatalf("List returned %d books, want 2", len(books))
	}

	if _, err := s.Get(ctx, "missing"); !errors.Is(err, ErrNotFound) {
		t.Errorf("Get(missing) err = %v, want ErrNotFound", err)
	}
}

func TestAddRejectsDuplicateHash(t *testing.T) {
	ctx := context.Background()
	s := newTestStore(t)

	if err := s.Add(ctx, sampleBook("a")); err != nil {
		t.Fatalf("Add: %v", err)
	}
	dupe := sampleBook("b")
	dupe.Hash = "hash-a"
	if err := s.Add(ctx, dupe); !errors.Is(err, ErrDuplicate) {
		t.Errorf("err = %v, want ErrDuplicate", err)
	}
}

func TestUpdateMeta(t *testing.T) {
	ctx := context.Background()
	s := newTestStore(t)
	if err := s.Add(ctx, sampleBook("a")); err != nil {
		t.Fatal(err)
	}

	updated, err := s.UpdateMeta(ctx, "a", "Dune Messiah", "Frank Herbert", "Spice again.")
	if err != nil {
		t.Fatalf("UpdateMeta: %v", err)
	}
	if updated.Title != "Dune Messiah" || updated.Description != "Spice again." {
		t.Errorf("updated = %+v", updated)
	}
}

func TestSetProgress(t *testing.T) {
	ctx := context.Background()
	s := newTestStore(t)
	if err := s.Add(ctx, sampleBook("a")); err != nil {
		t.Fatal(err)
	}

	progress, err := s.SetProgress(ctx, "a", `{"cfi":"epubcfi(/6/2)"}`, 0.42)
	if err != nil {
		t.Fatalf("SetProgress: %v", err)
	}
	if progress.Percent != 0.42 || progress.UpdatedAt.IsZero() {
		t.Errorf("progress = %+v", progress)
	}

	stored, err := s.Get(ctx, "a")
	if err != nil {
		t.Fatal(err)
	}
	if stored.Progress.Location != `{"cfi":"epubcfi(/6/2)"}` || stored.Progress.Percent != 0.42 {
		t.Errorf("stored progress = %+v", stored.Progress)
	}

	// last write wins, and percent is clamped
	if _, err := s.SetProgress(ctx, "a", `{"page":9}`, 3); err != nil {
		t.Fatal(err)
	}
	stored, _ = s.Get(ctx, "a")
	if stored.Progress.Percent != 1 || stored.Progress.Location != `{"page":9}` {
		t.Errorf("progress after overwrite = %+v", stored.Progress)
	}

	if _, err := s.SetProgress(ctx, "missing", `{}`, 0); !errors.Is(err, ErrNotFound) {
		t.Errorf("SetProgress(missing) err = %v", err)
	}
}

func TestDeleteRemovesFiles(t *testing.T) {
	ctx := context.Background()
	s := newTestStore(t)
	book := sampleBook("a")
	if err := s.Add(ctx, book); err != nil {
		t.Fatal(err)
	}
	for _, path := range []string{s.BookPath(*book), s.CoverPath(*book)} {
		if err := os.WriteFile(path, []byte("data"), 0o644); err != nil {
			t.Fatal(err)
		}
	}

	if err := s.Delete(ctx, "a"); err != nil {
		t.Fatalf("Delete: %v", err)
	}
	if _, err := s.Get(ctx, "a"); !errors.Is(err, ErrNotFound) {
		t.Errorf("Get after delete err = %v", err)
	}
	for _, path := range []string{s.BookPath(*book), s.CoverPath(*book)} {
		if _, err := os.Stat(path); !errors.Is(err, os.ErrNotExist) {
			t.Errorf("%s still exists", path)
		}
	}
	if err := s.Delete(ctx, "a"); !errors.Is(err, ErrNotFound) {
		t.Errorf("Delete(missing) err = %v", err)
	}
}

func TestReopenKeepsData(t *testing.T) {
	ctx := context.Background()
	dir := t.TempDir()

	s, err := Open(dir)
	if err != nil {
		t.Fatal(err)
	}
	if err := s.Add(ctx, sampleBook("a")); err != nil {
		t.Fatal(err)
	}
	s.Close()

	reopened, err := Open(dir)
	if err != nil {
		t.Fatal(err)
	}
	defer reopened.Close()
	if _, err := reopened.Get(ctx, "a"); err != nil {
		t.Errorf("Get after reopen: %v", err)
	}
}

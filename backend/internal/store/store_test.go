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

func addHighlight(t *testing.T, s *Store, bookID, id string) {
	t.Helper()
	h := Highlight{ID: id, BookID: bookID, Anchor: `{"cfi":"epubcfi(/6/4!/4/2/1:0,/6/4!/4/2/1:8)"}`, Text: "statue", Color: "yellow"}
	if err := s.AddHighlight(context.Background(), &h); err != nil {
		t.Fatalf("AddHighlight: %v", err)
	}
}

func TestHighlights(t *testing.T) {
	ctx := context.Background()
	s := newTestStore(t)
	if err := s.Add(ctx, sampleBook("a")); err != nil {
		t.Fatal(err)
	}

	addHighlight(t, s, "a", "h1")
	addHighlight(t, s, "a", "h2")

	highlights, err := s.ListHighlights(ctx, "a")
	if err != nil {
		t.Fatalf("ListHighlights: %v", err)
	}
	if len(highlights) != 2 || highlights[0].ID != "h1" || highlights[1].ID != "h2" {
		t.Fatalf("list = %+v", highlights)
	}
	if highlights[0].Anchor == "" || highlights[0].Color != "yellow" {
		t.Errorf("stored highlight = %+v", highlights[0])
	}

	updated, err := s.UpdateHighlight(ctx, "h1", "green", "the faun")
	if err != nil {
		t.Fatalf("UpdateHighlight: %v", err)
	}
	if updated.Color != "green" || updated.Note != "the faun" {
		t.Errorf("updated = %+v", updated)
	}

	if err := s.DeleteHighlight(ctx, "h1"); err != nil {
		t.Fatalf("DeleteHighlight: %v", err)
	}
	if err := s.DeleteHighlight(ctx, "h1"); !errors.Is(err, ErrNotFound) {
		t.Errorf("second delete err = %v, want ErrNotFound", err)
	}
	if _, err := s.GetHighlight(ctx, "h1"); !errors.Is(err, ErrNotFound) {
		t.Errorf("GetHighlight after delete err = %v", err)
	}
	if highlights, _ := s.ListHighlights(ctx, "a"); len(highlights) != 1 {
		t.Errorf("list after delete = %d highlights", len(highlights))
	}
}

func TestDeletingABookTakesItsHighlights(t *testing.T) {
	ctx := context.Background()
	s := newTestStore(t)
	if err := s.Add(ctx, sampleBook("a")); err != nil {
		t.Fatal(err)
	}
	addHighlight(t, s, "a", "h1")

	if err := s.Delete(ctx, "a"); err != nil {
		t.Fatalf("Delete: %v", err)
	}
	if _, err := s.GetHighlight(ctx, "h1"); !errors.Is(err, ErrNotFound) {
		t.Errorf("highlight survived its book: err = %v", err)
	}
}

func TestMigrationKeepsABooksHighlights(t *testing.T) {
	dir := t.TempDir()
	old, err := Open(dir)
	if err != nil {
		t.Fatal(err)
	}
	if err := old.Add(context.Background(), sampleBook("a")); err != nil {
		t.Fatal(err)
	}
	// A database from before highlights: no table, version 1.
	if _, err := old.db.Exec("drop table highlights"); err != nil {
		t.Fatal(err)
	}
	if _, err := old.db.Exec("pragma user_version = 1"); err != nil {
		t.Fatal(err)
	}
	old.Close()

	upgraded, err := Open(dir)
	if err != nil {
		t.Fatalf("reopen: %v", err)
	}
	defer upgraded.Close()

	var version int
	if err := upgraded.db.QueryRow("pragma user_version").Scan(&version); err != nil {
		t.Fatal(err)
	}
	if version != schemaVersion {
		t.Errorf("user_version = %d, want %d", version, schemaVersion)
	}
	if _, err := upgraded.Get(context.Background(), "a"); err != nil {
		t.Errorf("book lost in migration: %v", err)
	}
	addHighlight(t, upgraded, "a", "h1")
}

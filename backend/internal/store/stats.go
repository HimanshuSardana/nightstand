package store

import (
	"context"
	"database/sql"
	"errors"
	"time"
)

// GetStats returns the stored books and manga reading-stat docs as raw JSON.
// An empty install returns "{}" for both.
func (s *Store) GetStats(ctx context.Context) (books, manga string, err error) {
	err = s.queryRowContext(ctx, "select books, manga from reading_stats where id = 1").Scan(&books, &manga)
	if errors.Is(err, sql.ErrNoRows) {
		return "{}", "{}", nil
	}
	return books, manga, err
}

func (s *Store) SaveStats(ctx context.Context, books, manga string) error {
	_, err := s.execContext(ctx, `
		insert into reading_stats (id, books, manga, updated_at) values (1, ?, ?, ?)
		on conflict(id) do update set books = excluded.books, manga = excluded.manga, updated_at = excluded.updated_at`,
		books, manga, time.Now().UnixMilli())
	if err == nil {
		s.bump("stats")
	}
	return err
}

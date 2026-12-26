package store

import (
	"context"
	"database/sql"
	"errors"
	"time"
)

type Feed struct {
	URL        string
	Title      string
	ScrapeFull bool
	CreatedAt  time.Time
	UpdatedAt  time.Time
}

const selectFeeds = `select url, title, scrape_full, created_at, updated_at from feeds`

func scanFeed(row rowScanner) (Feed, error) {
	var (
		f                    Feed
		scrape               int
		createdAt, updatedAt int64
	)
	err := row.Scan(&f.URL, &f.Title, &scrape, &createdAt, &updatedAt)
	if err != nil {
		return Feed{}, err
	}
	f.ScrapeFull = scrape != 0
	f.CreatedAt = time.UnixMilli(createdAt)
	f.UpdatedAt = time.UnixMilli(updatedAt)
	return f, nil
}

func (s *Store) ListFeeds(ctx context.Context) ([]Feed, error) {
	rows, err := s.queryContext(ctx, selectFeeds+" order by created_at asc")
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := []Feed{}
	for rows.Next() {
		f, err := scanFeed(rows)
		if err != nil {
			return nil, err
		}
		out = append(out, f)
	}
	return out, rows.Err()
}

func (s *Store) GetFeed(ctx context.Context, url string) (Feed, error) {
	f, err := scanFeed(s.queryRowContext(ctx, selectFeeds+" where url = ?", url))
	if errors.Is(err, sql.ErrNoRows) {
		return Feed{}, ErrNotFound
	}
	return f, err
}

func (s *Store) SaveFeed(ctx context.Context, f *Feed) error {
	now := time.UnixMilli(time.Now().UnixMilli())
	existing, err := s.GetFeed(ctx, f.URL)
	switch {
	case errors.Is(err, ErrNotFound):
		f.CreatedAt = now
	case err != nil:
		return err
	default:
		f.CreatedAt = existing.CreatedAt
	}
	f.UpdatedAt = now
	scrape := 0
	if f.ScrapeFull {
		scrape = 1
	}
	_, err = s.execContext(ctx, `
		insert into feeds (url, title, scrape_full, created_at, updated_at)
		values (?, ?, ?, ?, ?)
		on conflict(url) do update set title = excluded.title, scrape_full = excluded.scrape_full,
			updated_at = excluded.updated_at`,
		f.URL, f.Title, scrape, f.CreatedAt.UnixMilli(), f.UpdatedAt.UnixMilli())
	if err == nil {
		s.bump("feeds")
	}
	return err
}

func (s *Store) DeleteFeed(ctx context.Context, url string) error {
	res, err := s.execContext(ctx, "delete from feeds where url = ?", url)
	if err != nil {
		return err
	}
	if n, err := res.RowsAffected(); err != nil {
		return err
	} else if n == 0 {
		return ErrNotFound
	}
	s.bump("feeds")
	return nil
}

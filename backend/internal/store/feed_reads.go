package store

import (
	"context"
	"time"
)

func (s *Store) ListFeedReads(ctx context.Context) ([]string, error) {
	rows, err := s.queryContext(ctx, "select post_key from feed_reads order by read_at asc, post_key asc")
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := []string{}
	for rows.Next() {
		var key string
		if err := rows.Scan(&key); err != nil {
			return nil, err
		}
		out = append(out, key)
	}
	return out, rows.Err()
}

func (s *Store) MarkFeedsRead(ctx context.Context, keys []string) error {
	if len(keys) == 0 {
		return nil
	}
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return err
	}
	defer tx.Rollback()
	stmt, err := tx.PrepareContext(ctx, `
		insert into feed_reads (post_key, read_at) values (?, ?)
		on conflict(post_key) do nothing`)
	if err != nil {
		return err
	}
	now := time.Now().UnixMilli()
	for _, key := range keys {
		if _, err := stmt.ExecContext(ctx, key, now); err != nil {
			stmt.Close()
			return err
		}
	}
	if err := stmt.Close(); err != nil {
		return err
	}
	if err := tx.Commit(); err != nil {
		return err
	}
	s.bump("feeds")
	return nil
}

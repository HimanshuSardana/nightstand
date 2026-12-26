package store

import (
	"context"
	"database/sql"
	"errors"
	"time"
)

// GetCache reads a value from the persistent cache table, dropping it when
// expired. A miss is reported with ok=false and a nil error.
func (s *Store) GetCache(ctx context.Context, key string, now time.Time) ([]byte, time.Time, bool, error) {
	var (
		value   []byte
		expires int64
	)
	err := s.queryRowContext(ctx, "select value, expires_at from cache_entries where key = ?", key).Scan(&value, &expires)
	if errors.Is(err, sql.ErrNoRows) {
		return nil, time.Time{}, false, nil
	}
	if err != nil {
		return nil, time.Time{}, false, err
	}
	expiry := time.UnixMilli(expires)
	if !now.Before(expiry) {
		_, _ = s.execContext(ctx, "delete from cache_entries where key = ?", key)
		return nil, time.Time{}, false, nil
	}
	return value, expiry, true, nil
}

func (s *Store) PutCache(ctx context.Context, key string, value []byte, expires time.Time) error {
	_, err := s.execContext(ctx, `
		insert into cache_entries (key, value, expires_at) values (?, ?, ?)
		on conflict(key) do update set value = excluded.value, expires_at = excluded.expires_at`,
		key, value, expires.UnixMilli())
	return err
}

func (s *Store) DeleteCache(ctx context.Context, key string) error {
	_, err := s.execContext(ctx, "delete from cache_entries where key = ?", key)
	return err
}

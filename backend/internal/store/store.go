// Package store persists ebook metadata, reading progress and the book files
// themselves. Metadata lives in SQLite; files live on disk under the data dir.
package store

import (
	"context"
	"database/sql"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"time"

	"modernc.org/sqlite"
)

var (
	ErrNotFound  = errors.New("book not found")
	ErrDuplicate = errors.New("book already exists")
)

const schemaVersion = 1

// sqliteConstraintUnique is SQLITE_CONSTRAINT_UNIQUE.
const sqliteConstraintUnique = 2067

type Book struct {
	ID          string
	Title       string
	Author      string
	Description string
	Format      string // "pdf" or "epub"
	Size        int64
	Hash        string
	CoverMIME   string
	CreatedAt   time.Time
	UpdatedAt   time.Time
	Progress    Progress
}

type Progress struct {
	Location  string  // JSON object, format specific
	Percent   float64 // 0..1
	UpdatedAt time.Time
}

type Store struct {
	db  *sql.DB
	dir string
}

func Open(dir string) (*Store, error) {
	return OpenPath(dir, "")
}

// OpenPath opens a library whose sqlite file is not the default one, which is
// how a test harness that names its own database file hands it over.
func OpenPath(dir, dbPath string) (*Store, error) {
	if dbPath == "" {
		dbPath = filepath.Join(dir, "nightstand.db")
	}
	for _, sub := range []string{"books", "covers"} {
		if err := os.MkdirAll(filepath.Join(dir, sub), 0o755); err != nil {
			return nil, err
		}
	}
	dsn := "file:" + dbPath +
		"?_pragma=journal_mode(WAL)&_pragma=busy_timeout(5000)&_pragma=foreign_keys(1)"
	db, err := sql.Open("sqlite", dsn)
	if err != nil {
		return nil, err
	}
	db.SetMaxOpenConns(4)
	s := &Store{db: db, dir: dir}
	if err := s.migrate(context.Background()); err != nil {
		db.Close()
		return nil, err
	}
	return s, nil
}

func (s *Store) Close() error { return s.db.Close() }

func (s *Store) migrate(ctx context.Context) error {
	var version int
	if err := s.db.QueryRowContext(ctx, "pragma user_version").Scan(&version); err != nil {
		return err
	}
	if version >= schemaVersion {
		return nil
	}
	const schema = `
create table if not exists books (
	id                   text primary key,
	title                text not null,
	author               text not null default '',
	description          text not null default '',
	format               text not null,
	size                 integer not null,
	hash                 text not null unique,
	cover_mime           text not null default '',
	progress_location    text not null default '',
	progress_percent     real not null default 0,
	progress_updated_at  integer,
	created_at           integer not null,
	updated_at           integer not null
);
create index if not exists books_created_at on books (created_at desc);
`
	if _, err := s.db.ExecContext(ctx, schema); err != nil {
		return err
	}
	_, err := s.db.ExecContext(ctx, fmt.Sprintf("pragma user_version = %d", schemaVersion))
	return err
}

func (s *Store) BookPath(b Book) string {
	return filepath.Join(s.dir, "books", b.ID+"."+b.Format)
}

func (s *Store) CoverPath(b Book) string {
	return filepath.Join(s.dir, "covers", b.ID)
}

func (s *Store) TempFile() (*os.File, error) {
	return os.CreateTemp(filepath.Join(s.dir, "books"), "upload-*")
}

func (s *Store) Add(ctx context.Context, b *Book) error {
	now := time.UnixMilli(time.Now().UnixMilli())
	b.CreatedAt, b.UpdatedAt = now, now
	_, err := s.db.ExecContext(ctx, `
		insert into books (id, title, author, description, format, size, hash, cover_mime, created_at, updated_at)
		values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
		b.ID, b.Title, b.Author, b.Description, b.Format, b.Size, b.Hash, b.CoverMIME,
		b.CreatedAt.UnixMilli(), b.UpdatedAt.UnixMilli())
	var serr *sqlite.Error
	if errors.As(err, &serr) && serr.Code() == sqliteConstraintUnique {
		return ErrDuplicate
	}
	return err
}

const selectBooks = `select id, title, author, description, format, size, hash, cover_mime,
	progress_location, progress_percent, progress_updated_at, created_at, updated_at
	from books`

func (s *Store) List(ctx context.Context) ([]Book, error) {
	rows, err := s.db.QueryContext(ctx, selectBooks+" order by created_at desc")
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	books := []Book{}
	for rows.Next() {
		b, err := scanBook(rows)
		if err != nil {
			return nil, err
		}
		books = append(books, b)
	}
	return books, rows.Err()
}

func (s *Store) Get(ctx context.Context, id string) (Book, error) {
	b, err := scanBook(s.db.QueryRowContext(ctx, selectBooks+" where id = ?", id))
	if errors.Is(err, sql.ErrNoRows) {
		return Book{}, ErrNotFound
	}
	return b, err
}

func (s *Store) UpdateMeta(ctx context.Context, id, title, author, description string) (Book, error) {
	_, err := s.db.ExecContext(ctx, `update books set title = ?, author = ?, description = ?, updated_at = ? where id = ?`,
		title, author, description, time.Now().UnixMilli(), id)
	if err != nil {
		return Book{}, err
	}
	return s.Get(ctx, id)
}

func (s *Store) Delete(ctx context.Context, id string) error {
	b, err := s.Get(ctx, id)
	if err != nil {
		return err
	}
	if _, err := s.db.ExecContext(ctx, "delete from books where id = ?", id); err != nil {
		return err
	}
	for _, path := range []string{s.BookPath(b), s.CoverPath(b)} {
		if err := os.Remove(path); err != nil && !errors.Is(err, os.ErrNotExist) {
			return err
		}
	}
	return nil
}

func (s *Store) SetProgress(ctx context.Context, id, location string, percent float64) (Progress, error) {
	if percent < 0 {
		percent = 0
	} else if percent > 1 {
		percent = 1
	}
	now := time.Now().UnixMilli()
	res, err := s.db.ExecContext(ctx,
		`update books set progress_location = ?, progress_percent = ?, progress_updated_at = ? where id = ?`,
		location, percent, now, id)
	if err != nil {
		return Progress{}, err
	}
	if n, err := res.RowsAffected(); err != nil {
		return Progress{}, err
	} else if n == 0 {
		return Progress{}, ErrNotFound
	}
	return Progress{Location: location, Percent: percent, UpdatedAt: time.UnixMilli(now)}, nil
}

type rowScanner interface {
	Scan(dest ...any) error
}

func scanBook(row rowScanner) (Book, error) {
	var (
		b          Book
		progressAt sql.NullInt64
		createdAt  int64
		updatedAt  int64
	)
	err := row.Scan(&b.ID, &b.Title, &b.Author, &b.Description, &b.Format, &b.Size, &b.Hash,
		&b.CoverMIME, &b.Progress.Location, &b.Progress.Percent, &progressAt, &createdAt, &updatedAt)
	if err != nil {
		return Book{}, err
	}
	b.CreatedAt = time.UnixMilli(createdAt)
	b.UpdatedAt = time.UnixMilli(updatedAt)
	if progressAt.Valid {
		b.Progress.UpdatedAt = time.UnixMilli(progressAt.Int64)
	}
	return b, nil
}

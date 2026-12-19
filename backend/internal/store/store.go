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

const schemaVersion = 4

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
	for _, sub := range []string{"books", "covers", "papers"} {
		if err := os.MkdirAll(filepath.Join(dir, sub), 0o755); err != nil {
			return nil, err
		}
	}
	dsn := "file:" + filepath.Join(dir, "nightstand.db") +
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
	for _, step := range migrations {
		if version >= step.version {
			continue
		}
		if _, err := s.db.ExecContext(ctx, step.sql); err != nil {
			return fmt.Errorf("migrate to %d: %w", step.version, err)
		}
	}
	if version < schemaVersion {
		if _, err := s.db.ExecContext(ctx, fmt.Sprintf("pragma user_version = %d", schemaVersion)); err != nil {
			return err
		}
	}
	return nil
}

var migrations = []struct {
	version int
	sql     string
}{
	{1, `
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
`},
	{2, `
create table if not exists highlights (
	id          text primary key,
	book_id     text not null references books (id) on delete cascade,
	anchor      text not null,
	text        text not null default '',
	color       text not null,
	note        text not null default '',
	created_at  integer not null,
	updated_at  integer not null
);
create index if not exists highlights_book on highlights (book_id, created_at);
`},
	{3, `
create table if not exists manga_series (
	id             text primary key,
	source         text not null default 'atsumaru',
	source_id      text not null,
	title          text not null,
	author         text not null default '',
	description    text not null default '',
	cover_url      text not null default '',
	cover_mime     text not null default '',
	status         text not null default '',
	type           text not null default '',
	genres         text not null default '',
	other_names    text not null default '',
	remote_updated integer not null default 0,
	following      integer not null default 0,
	created_at     integer not null,
	updated_at     integer not null,
	unique (source, source_id)
);
create table if not exists manga_chapters (
	id               text primary key,
	series_id        text not null references manga_series (id) on delete cascade,
	source_chapter_id text not null default '',
	number           real not null default 0,
	title            text not null default '',
	scanlator        text not null default '',
	date_upload      integer not null default 0,
	last_page_read   integer not null default -1,
	last_read_at     integer,
	read             integer not null default 0,
	unique (series_id, source_chapter_id)
);
create index if not exists manga_chapters_series on manga_chapters (series_id, number desc);
`},
	{4, `
create table if not exists papers (
	id          text primary key,
	title       text not null,
	authors     text not null default '',
	summary     text not null default '',
	published   text not null default '',
	abs_url     text not null default '',
	pdf_url     text not null default '',
	size        integer not null default 0,
	created_at  integer not null,
	updated_at  integer not null
);
create index if not exists papers_created_at on papers (created_at desc);
create table if not exists feeds (
	url          text primary key,
	title        text not null default '',
	scrape_full  integer not null default 0,
	created_at   integer not null,
	updated_at   integer not null
);
`},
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

// Palette is the closed set of highlight tints. A tint is a name, not a
// colour, so each host can choose the shade its light or dark appearance needs.
var Palette = []string{"yellow", "green", "blue", "pink", "purple"}

func ValidColor(color string) bool {
	for _, c := range Palette {
		if c == color {
			return true
		}
	}
	return false
}

// Highlight is a marked span in a book. Anchor is the format's own JSON: a CFI
// range for an EPUB, a page and rectangles for a PDF.
type Highlight struct {
	ID        string
	BookID    string
	Anchor    string
	Text      string
	Color     string
	Note      string
	CreatedAt time.Time
	UpdatedAt time.Time
}

func (s *Store) AddHighlight(ctx context.Context, h *Highlight) error {
	now := time.UnixMilli(time.Now().UnixMilli())
	h.CreatedAt, h.UpdatedAt = now, now
	_, err := s.db.ExecContext(ctx, `
		insert into highlights (id, book_id, anchor, text, color, note, created_at, updated_at)
		values (?, ?, ?, ?, ?, ?, ?, ?)`,
		h.ID, h.BookID, h.Anchor, h.Text, h.Color, h.Note, h.CreatedAt.UnixMilli(), h.UpdatedAt.UnixMilli())
	return err
}

const selectHighlights = `select id, book_id, anchor, text, color, note, created_at, updated_at
	from highlights`

func (s *Store) ListHighlights(ctx context.Context, bookID string) ([]Highlight, error) {
	rows, err := s.db.QueryContext(ctx, selectHighlights+" where book_id = ? order by created_at", bookID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	highlights := []Highlight{}
	for rows.Next() {
		h, err := scanHighlight(rows)
		if err != nil {
			return nil, err
		}
		highlights = append(highlights, h)
	}
	return highlights, rows.Err()
}

// SetCover records the image served at a book's cover url.
func (s *Store) SetCover(ctx context.Context, id, mime string) (Book, error) {
	res, err := s.db.ExecContext(ctx, "update books set cover_mime = ?, updated_at = ? where id = ?",
		mime, time.Now().UnixMilli(), id)
	if err != nil {
		return Book{}, err
	}
	if n, err := res.RowsAffected(); err != nil {
		return Book{}, err
	} else if n == 0 {
		return Book{}, ErrNotFound
	}
	return s.Get(ctx, id)
}

func (s *Store) GetHighlight(ctx context.Context, id string) (Highlight, error) {
	h, err := scanHighlight(s.db.QueryRowContext(ctx, selectHighlights+" where id = ?", id))
	if errors.Is(err, sql.ErrNoRows) {
		return Highlight{}, ErrNotFound
	}
	return h, err
}

func (s *Store) UpdateHighlight(ctx context.Context, id, color, note string) (Highlight, error) {
	_, err := s.db.ExecContext(ctx, "update highlights set color = ?, note = ?, updated_at = ? where id = ?",
		color, note, time.Now().UnixMilli(), id)
	if err != nil {
		return Highlight{}, err
	}
	return s.GetHighlight(ctx, id)
}

func (s *Store) DeleteHighlight(ctx context.Context, id string) error {
	res, err := s.db.ExecContext(ctx, "delete from highlights where id = ?", id)
	if err != nil {
		return err
	}
	if n, err := res.RowsAffected(); err != nil {
		return err
	} else if n == 0 {
		return ErrNotFound
	}
	return nil
}

func scanHighlight(row rowScanner) (Highlight, error) {
	var (
		h         Highlight
		createdAt int64
		updatedAt int64
	)
	err := row.Scan(&h.ID, &h.BookID, &h.Anchor, &h.Text, &h.Color, &h.Note, &createdAt, &updatedAt)
	if err != nil {
		return Highlight{}, err
	}
	h.CreatedAt = time.UnixMilli(createdAt)
	h.UpdatedAt = time.UnixMilli(updatedAt)
	return h, nil
}

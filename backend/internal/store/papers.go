package store

import (
	"context"
	"crypto/sha256"
	"database/sql"
	"encoding/hex"
	"errors"
	"os"
	"path/filepath"
	"time"
)

type Paper struct {
	ID        string
	Title     string
	Authors   string
	Summary   string
	Published string
	AbsURL    string
	PDFURL    string
	Size      int64
	CreatedAt time.Time
	UpdatedAt time.Time
}

func (s *Store) PaperPath(p Paper) string {
	sum := sha256.Sum256([]byte(p.ID))
	return filepath.Join(s.dir, "papers", hex.EncodeToString(sum[:])+".pdf")
}

const selectPapers = `select id, title, authors, summary, published, abs_url, pdf_url, size,
	created_at, updated_at from papers`

func scanPaper(row rowScanner) (Paper, error) {
	var (
		p                    Paper
		createdAt, updatedAt int64
	)
	err := row.Scan(&p.ID, &p.Title, &p.Authors, &p.Summary, &p.Published, &p.AbsURL,
		&p.PDFURL, &p.Size, &createdAt, &updatedAt)
	if err != nil {
		return Paper{}, err
	}
	p.CreatedAt = time.UnixMilli(createdAt)
	p.UpdatedAt = time.UnixMilli(updatedAt)
	return p, nil
}

func (s *Store) ListPapers(ctx context.Context) ([]Paper, error) {
	rows, err := s.queryContext(ctx, selectPapers+" order by created_at desc")
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := []Paper{}
	for rows.Next() {
		p, err := scanPaper(rows)
		if err != nil {
			return nil, err
		}
		out = append(out, p)
	}
	return out, rows.Err()
}

func (s *Store) GetPaper(ctx context.Context, id string) (Paper, error) {
	p, err := scanPaper(s.queryRowContext(ctx, selectPapers+" where id = ?", id))
	if errors.Is(err, sql.ErrNoRows) {
		return Paper{}, ErrNotFound
	}
	return p, err
}

func (s *Store) SavePaper(ctx context.Context, p *Paper) error {
	now := time.UnixMilli(time.Now().UnixMilli())
	existing, err := s.GetPaper(ctx, p.ID)
	switch {
	case errors.Is(err, ErrNotFound):
		p.CreatedAt = now
	case err != nil:
		return err
	default:
		p.CreatedAt = existing.CreatedAt
	}
	p.UpdatedAt = now
	_, err = s.execContext(ctx, `
		insert into papers (id, title, authors, summary, published, abs_url, pdf_url, size, created_at, updated_at)
		values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
		on conflict(id) do update set title = excluded.title, authors = excluded.authors,
			summary = excluded.summary, published = excluded.published, abs_url = excluded.abs_url,
			pdf_url = excluded.pdf_url, size = excluded.size, updated_at = excluded.updated_at`,
		p.ID, p.Title, p.Authors, p.Summary, p.Published, p.AbsURL, p.PDFURL, p.Size,
		p.CreatedAt.UnixMilli(), p.UpdatedAt.UnixMilli())
	if err == nil {
		s.bump("papers")
	}
	return err
}

func (s *Store) UpdatePaper(ctx context.Context, p Paper) (Paper, error) {
	res, err := s.execContext(ctx, `
		update papers set title = ?, authors = ?, summary = ?, published = ?, abs_url = ?,
			pdf_url = ?, updated_at = ? where id = ?`,
		p.Title, p.Authors, p.Summary, p.Published, p.AbsURL, p.PDFURL,
		time.Now().UnixMilli(), p.ID)
	if err != nil {
		return Paper{}, err
	}
	if n, err := res.RowsAffected(); err != nil {
		return Paper{}, err
	} else if n == 0 {
		return Paper{}, ErrNotFound
	}
	s.bump("papers")
	return s.GetPaper(ctx, p.ID)
}

func (s *Store) DeletePaper(ctx context.Context, id string) error {
	p, err := s.GetPaper(ctx, id)
	if err != nil {
		return err
	}
	if _, err := s.execContext(ctx, "delete from papers where id = ?", id); err != nil {
		return err
	}
	s.bump("papers")
	if err := os.Remove(s.PaperPath(p)); err != nil && !errors.Is(err, os.ErrNotExist) {
		return err
	}
	return nil
}

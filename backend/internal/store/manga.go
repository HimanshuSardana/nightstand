package store

import (
	"context"
	"database/sql"
	"errors"
	"os"
	"path/filepath"
	"sort"
	"strings"
	"time"
)

// MangaSeries is one followed (or cached) manga. SourceID is the source's own
// id (Atsumaru's slug/id); ID is nightstand's. Chapters live in manga_chapters.
type MangaSeries struct {
	ID            string
	Source        string
	SourceID      string
	Title         string
	Author        string
	Description   string
	CoverURL      string
	CoverMIME     string
	Status        string
	Type          string
	Genres        string
	OtherNames    string
	RemoteUpdated int64
	Following     bool
	CreatedAt     time.Time
	UpdatedAt     time.Time
	LastReadAt    time.Time
	ChapterCount  int
	ReadChapters  int
}

// MangaChapter is one chapter of a series. Number is the display number;
// LastPageRead is -1 when unread. Read marks a finished chapter.
type MangaChapter struct {
	ID              string
	SeriesID        string
	SourceChapterID string
	Number          float64
	Title           string
	Scanlator       string
	DateUpload      int64
	LastPageRead    int
	LastReadAt      time.Time
	Read            bool
}

const selectSeries = `select id, source, source_id, title, author, description, cover_url, cover_mime,
	status, type, genres, other_names, remote_updated, following, created_at, updated_at,
	coalesce(last_read_at, 0), chapter_count, read_chapters
	from manga_series`

func scanSeries(row rowScanner) (MangaSeries, error) {
	var (
		m                              MangaSeries
		following                      int
		createdAt, updatedAt, lastRead int64
		chapterCount, readChapters     int
	)
	err := row.Scan(&m.ID, &m.Source, &m.SourceID, &m.Title, &m.Author, &m.Description,
		&m.CoverURL, &m.CoverMIME, &m.Status, &m.Type, &m.Genres, &m.OtherNames,
		&m.RemoteUpdated, &following, &createdAt, &updatedAt, &lastRead, &chapterCount, &readChapters)
	if err != nil {
		return MangaSeries{}, err
	}
	m.Following = following != 0
	m.CreatedAt = time.UnixMilli(createdAt)
	m.UpdatedAt = time.UnixMilli(updatedAt)
	if lastRead > 0 {
		m.LastReadAt = time.UnixMilli(lastRead)
	}
	m.ChapterCount = chapterCount
	m.ReadChapters = readChapters
	return m, nil
}

const selectChapters = `select id, series_id, source_chapter_id, number, title, scanlator,
	date_upload, last_page_read, last_read_at, read from manga_chapters`

func scanChapter(row rowScanner) (MangaChapter, error) {
	var (
		c      MangaChapter
		read   int
		readAt sql.NullInt64
	)
	err := row.Scan(&c.ID, &c.SeriesID, &c.SourceChapterID, &c.Number, &c.Title,
		&c.Scanlator, &c.DateUpload, &c.LastPageRead, &readAt, &read)
	if err != nil {
		return MangaChapter{}, err
	}
	c.Read = read != 0
	if readAt.Valid {
		c.LastReadAt = time.UnixMilli(readAt.Int64)
	}
	return c, nil
}

// UpsertSeries inserts or updates a series keyed by (source, source_id) and
// returns the stored row.
func (s *Store) UpsertSeries(ctx context.Context, m *MangaSeries) error {
	if m.Source == "" {
		m.Source = "weebcentral"
	}
	now := time.UnixMilli(time.Now().UnixMilli())
	following := 0
	if m.Following {
		following = 1
	}
	existing, err := s.GetSeriesBySource(ctx, m.Source, m.SourceID)
	if err != nil && !errors.Is(err, ErrNotFound) {
		return err
	}
	if existing.ID == "" {
		m.CreatedAt, m.UpdatedAt = now, now
		m.ChapterCount, m.ReadChapters = 0, 0
		m.LastReadAt = time.Time{}
		_, err := s.execContext(ctx, `
			insert into manga_series (id, source, source_id, title, author, description, cover_url, cover_mime,
				status, type, genres, other_names, remote_updated, following, created_at, updated_at)
			values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
			m.ID, m.Source, m.SourceID, m.Title, m.Author, m.Description, m.CoverURL, m.CoverMIME,
			m.Status, m.Type, m.Genres, m.OtherNames, m.RemoteUpdated, following, m.CreatedAt.UnixMilli(), m.UpdatedAt.UnixMilli())
		if err == nil {
			s.bump("manga")
		}
		return err
	}
	m.ID = existing.ID
	m.CreatedAt = existing.CreatedAt
	m.ChapterCount = existing.ChapterCount
	m.ReadChapters = existing.ReadChapters
	m.LastReadAt = existing.LastReadAt
	if m.CoverURL == "" {
		m.CoverURL = existing.CoverURL
	}
	if m.CoverMIME == "" {
		m.CoverMIME = existing.CoverMIME
	}
	if m.Following {
		// keep following as-is on refresh
		following = 1
	} else if existing.Following {
		following = 1
		m.Following = true
	}
	m.UpdatedAt = now
	_, err = s.execContext(ctx, `
		update manga_series set title = ?, author = ?, description = ?, cover_url = ?, cover_mime = ?,
			status = ?, type = ?, genres = ?, other_names = ?, remote_updated = ?, following = ?, updated_at = ?
		where id = ?`,
		m.Title, m.Author, m.Description, m.CoverURL, m.CoverMIME, m.Status, m.Type,
		m.Genres, m.OtherNames, m.RemoteUpdated, following, m.UpdatedAt.UnixMilli(), m.ID)
	if err == nil {
		s.bump("manga")
	}
	return err
}

func (s *Store) GetSeries(ctx context.Context, id string) (MangaSeries, error) {
	m, err := scanSeries(s.queryRowContext(ctx, selectSeries+" where id = ?", id))
	if errors.Is(err, sql.ErrNoRows) {
		return MangaSeries{}, ErrNotFound
	}
	if err != nil {
		return MangaSeries{}, err
	}
	return m, nil
}

func (s *Store) GetSeriesBySource(ctx context.Context, source, sourceID string) (MangaSeries, error) {
	m, err := scanSeries(s.queryRowContext(ctx, selectSeries+" where source = ? and source_id = ?", source, sourceID))
	if errors.Is(err, sql.ErrNoRows) {
		return MangaSeries{}, ErrNotFound
	}
	if err != nil {
		return MangaSeries{}, err
	}
	return m, nil
}

// ListSeries returns followed series first, most recently read first, then the rest.
func (s *Store) ListSeries(ctx context.Context, followingOnly bool) ([]MangaSeries, error) {
	q := selectSeries
	if followingOnly {
		q += " where following = 1"
	}
	q += ` order by following desc, coalesce(last_read_at, 0) desc, updated_at desc`
	rows, err := s.queryContext(ctx, q)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := []MangaSeries{}
	for rows.Next() {
		m, err := scanSeries(rows)
		if err != nil {
			return nil, err
		}
		out = append(out, m)
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	return out, nil
}

func (s *Store) SetFollowing(ctx context.Context, id string, following bool) (MangaSeries, error) {
	v := 0
	if following {
		v = 1
	}
	res, err := s.execContext(ctx, "update manga_series set following = ?, updated_at = ? where id = ?",
		v, time.Now().UnixMilli(), id)
	if err != nil {
		return MangaSeries{}, err
	}
	if n, err := res.RowsAffected(); err != nil {
		return MangaSeries{}, err
	} else if n == 0 {
		return MangaSeries{}, ErrNotFound
	}
	s.bump("manga")
	return s.GetSeries(ctx, id)
}

func (s *Store) DeleteSeries(ctx context.Context, id string) error {
	m, err := s.GetSeries(ctx, id)
	if err != nil {
		return err
	}
	if _, err := s.execContext(ctx, "delete from manga_series where id = ?", id); err != nil {
		return err
	}
	s.bump("manga")
	if m.CoverMIME != "" {
		path := s.SeriesCoverPath(m)
		if err := os.Remove(path); err != nil && !errors.Is(err, os.ErrNotExist) {
			return err
		}
	}
	return nil
}

func (s *Store) SeriesCoverPath(m MangaSeries) string {
	return filepath.Join(s.dir, "covers", "manga-"+m.ID)
}

// SetSeriesCover records a fetched cover (bytes already written by caller via WriteSeriesCover).
func (s *Store) SetSeriesCover(ctx context.Context, id, mime string) (MangaSeries, error) {
	res, err := s.execContext(ctx, "update manga_series set cover_mime = ?, updated_at = ? where id = ?",
		mime, time.Now().UnixMilli(), id)
	if err != nil {
		return MangaSeries{}, err
	}
	if n, err := res.RowsAffected(); err != nil {
		return MangaSeries{}, err
	} else if n == 0 {
		return MangaSeries{}, ErrNotFound
	}
	s.bump("manga")
	return s.GetSeries(ctx, id)
}

// ReplaceChapters swaps a series' chapter list for the remote one, preserving
// per-chapter read state matched by source chapter id. IDs are preserved for
// chapters that already exist so progress survives a refresh.
func (s *Store) ReplaceChapters(ctx context.Context, seriesID string, chapters []MangaChapter) error {
	existing := map[string]MangaChapter{}
	rows, err := s.queryContext(ctx, selectChapters+" where series_id = ?", seriesID)
	if err != nil {
		return err
	}
	for rows.Next() {
		c, err := scanChapter(rows)
		if err != nil {
			rows.Close()
			return err
		}
		existing[c.SourceChapterID] = c
	}
	if err := rows.Err(); err != nil {
		rows.Close()
		return err
	}
	rows.Close()

	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return err
	}
	defer func() { _ = tx.Rollback() }()
	if _, err := tx.ExecContext(ctx, "delete from manga_chapters where series_id = ?", seriesID); err != nil {
		return err
	}
	readCount := 0
	var lastRead int64
	for _, c := range chapters {
		old := existing[c.SourceChapterID]
		id := c.ID
		if old.ID != "" {
			id = old.ID
		}
		lastPage := old.LastPageRead
		if lastPage == 0 && !old.Read {
			// fresh row default -1 handled below when no old row
		}
		if old.ID == "" {
			lastPage = -1
		}
		read := 0
		if old.Read {
			read = 1
			readCount++
		}
		var readAt any
		if !old.LastReadAt.IsZero() {
			readAt = old.LastReadAt.UnixMilli()
			if readAt.(int64) > lastRead {
				lastRead = readAt.(int64)
			}
		}
		if _, err := tx.ExecContext(ctx, `
			insert into manga_chapters (id, series_id, source_chapter_id, number, title, scanlator,
				date_upload, last_page_read, last_read_at, read)
			values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
			id, seriesID, c.SourceChapterID, c.Number, c.Title, c.Scanlator,
			c.DateUpload, lastPage, readAt, read); err != nil {
			return err
		}
	}
	var lastReadArg any
	if lastRead > 0 {
		lastReadArg = lastRead
	}
	if _, err := tx.ExecContext(ctx, `
		update manga_series set chapter_count = ?, read_chapters = ?, last_read_at = ? where id = ?`,
		len(chapters), readCount, lastReadArg, seriesID); err != nil {
		return err
	}
	if err := tx.Commit(); err != nil {
		return err
	}
	s.bump("manga")
	return nil
}

// ListChapters returns a series' chapters newest number first.
func (s *Store) ListChapters(ctx context.Context, seriesID string) ([]MangaChapter, error) {
	rows, err := s.queryContext(ctx, selectChapters+" where series_id = ? order by number desc, date_upload desc", seriesID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := []MangaChapter{}
	for rows.Next() {
		c, err := scanChapter(rows)
		if err != nil {
			return nil, err
		}
		out = append(out, c)
	}
	return out, rows.Err()
}

func (s *Store) GetChapter(ctx context.Context, id string) (MangaChapter, error) {
	c, err := scanChapter(s.queryRowContext(ctx, selectChapters+" where id = ?", id))
	if errors.Is(err, sql.ErrNoRows) {
		return MangaChapter{}, ErrNotFound
	}
	return c, err
}

func (s *Store) GetChapterBySource(ctx context.Context, seriesID, sourceChapterID string) (MangaChapter, error) {
	c, err := scanChapter(s.queryRowContext(ctx, selectChapters+" where series_id = ? and source_chapter_id = ?", seriesID, sourceChapterID))
	if errors.Is(err, sql.ErrNoRows) {
		return MangaChapter{}, ErrNotFound
	}
	return c, err
}

// SetChapterProgress records the last page read; reaching the final page marks read.
func (s *Store) SetChapterProgress(ctx context.Context, chapterID string, page int, pageCount int) (MangaChapter, error) {
	if page < 0 {
		page = 0
	}
	now := time.UnixMilli(time.Now().UnixMilli())
	read := 0
	if pageCount > 0 && page >= pageCount-1 {
		read = 1
	}
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return MangaChapter{}, err
	}
	defer func() { _ = tx.Rollback() }()
	var (
		seriesID string
		oldRead  int
	)
	err = tx.QueryRowContext(ctx, "select series_id, read from manga_chapters where id = ?", chapterID).Scan(&seriesID, &oldRead)
	if errors.Is(err, sql.ErrNoRows) {
		return MangaChapter{}, ErrNotFound
	}
	if err != nil {
		return MangaChapter{}, err
	}
	if _, err := tx.ExecContext(ctx, `
		update manga_chapters set last_page_read = ?, last_read_at = ?, read = case when ? = 1 then 1 else read end
		where id = ?`, page, now.UnixMilli(), read, chapterID); err != nil {
		return MangaChapter{}, err
	}
	delta := 0
	if read == 1 && oldRead == 0 {
		delta = 1
	}
	if _, err := tx.ExecContext(ctx, `
		update manga_series set last_read_at = max(coalesce(last_read_at, 0), ?), read_chapters = read_chapters + ?
		where id = ?`, now.UnixMilli(), delta, seriesID); err != nil {
		return MangaChapter{}, err
	}
	if err := tx.Commit(); err != nil {
		return MangaChapter{}, err
	}
	s.bump("manga")
	return s.GetChapter(ctx, chapterID)
}

func (s *Store) SetChapterRead(ctx context.Context, chapterID string, read bool) (MangaChapter, error) {
	v := 0
	if read {
		v = 1
	}
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return MangaChapter{}, err
	}
	defer func() { _ = tx.Rollback() }()
	var (
		seriesID string
		oldRead  int
	)
	err = tx.QueryRowContext(ctx, "select series_id, read from manga_chapters where id = ?", chapterID).Scan(&seriesID, &oldRead)
	if errors.Is(err, sql.ErrNoRows) {
		return MangaChapter{}, ErrNotFound
	}
	if err != nil {
		return MangaChapter{}, err
	}
	if _, err := tx.ExecContext(ctx, "update manga_chapters set read = ? where id = ?", v, chapterID); err != nil {
		return MangaChapter{}, err
	}
	delta := v - oldRead
	if delta != 0 {
		if _, err := tx.ExecContext(ctx, "update manga_series set read_chapters = read_chapters + ? where id = ?", delta, seriesID); err != nil {
			return MangaChapter{}, err
		}
	}
	if err := tx.Commit(); err != nil {
		return MangaChapter{}, err
	}
	s.bump("manga")
	return s.GetChapter(ctx, chapterID)
}

// SetChaptersRead updates the read state for several chapters of a series at once.
func (s *Store) SetChaptersRead(ctx context.Context, seriesID string, chapterIDs []string, read bool) error {
	if len(chapterIDs) == 0 {
		return nil
	}
	v := 0
	if read {
		v = 1
	}
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return err
	}
	defer func() { _ = tx.Rollback() }()
	stmt, err := tx.PrepareContext(ctx, "update manga_chapters set read = ? where id = ? and series_id = ?")
	if err != nil {
		return err
	}
	defer stmt.Close()
	for _, id := range chapterIDs {
		if _, err := stmt.ExecContext(ctx, v, id, seriesID); err != nil {
			return err
		}
	}
	if _, err := tx.ExecContext(ctx, `
		update manga_series set read_chapters = (
			select count(*) from manga_chapters where series_id = manga_series.id and read != 0
		) where id = ?`, seriesID); err != nil {
		return err
	}
	if err := tx.Commit(); err != nil {
		return err
	}
	s.bump("manga")
	return nil
}

// ContinueChapter returns the chapter to resume for a series: the last read
// (in progress) chapter if any, else the first unread, else the latest.
func (s *Store) ContinueChapter(ctx context.Context, seriesID string) (MangaChapter, error) {
	chapters, err := s.ListChapters(ctx, seriesID)
	if err != nil {
		return MangaChapter{}, err
	}
	if len(chapters) == 0 {
		return MangaChapter{}, ErrNotFound
	}
	// newest first; in-progress = last_page_read >= 0 and not read
	var inProgress *MangaChapter
	for i := range chapters {
		c := &chapters[i]
		if c.LastPageRead >= 0 && !c.Read {
			inProgress = c
			break
		}
	}
	if inProgress != nil {
		return *inProgress, nil
	}
	// first unread in reading order (oldest unread, i.e. scan ascending numbers)
	sort.Slice(chapters, func(i, j int) bool {
		if chapters[i].Number != chapters[j].Number {
			return chapters[i].Number < chapters[j].Number
		}
		return chapters[i].DateUpload < chapters[j].DateUpload
	})
	for i := range chapters {
		if !chapters[i].Read {
			return chapters[i], nil
		}
	}
	return chapters[len(chapters)-1], nil
}

func splitComma(s string) []string {
	if strings.TrimSpace(s) == "" {
		return nil
	}
	parts := strings.Split(s, ",")
	out := parts[:0]
	for _, p := range parts {
		if p = strings.TrimSpace(p); p != "" {
			out = append(out, p)
		}
	}
	return out
}

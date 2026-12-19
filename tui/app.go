package main

import (
	"context"
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"sort"
	"strconv"
	"strings"
	"time"

	"github.com/gdamore/tcell/v2"
)

type viewKind int

const (
	viewBooks viewKind = iota
	viewSeries
	viewChapters
	viewPapers
	viewFeeds
)

type inputKind int

const (
	inputNone inputKind = iota
	inputBookFilter
	inputSeriesFilter
	inputChapterFilter
	inputArxivSearch
	inputFeedFilter
	inputAddFeed
)

type inputState struct {
	kind  inputKind
	label string
	value []rune
}

type App struct {
	screen       tcell.Screen
	screenHeight int
	client       *Client
	cfg          Config
	configPath   string
	cacheDir     string
	zathura      string
	updates      chan func()
	done         chan struct{}

	view       viewKind
	busy       bool
	status     string
	errStatus  bool
	tick       int
	input      *inputState
	chapterFor *MangaSeries

	books         []Book
	bookFilter    string
	bookSel       int
	bookScroll    int
	series        []MangaSeries
	seriesFilter  string
	seriesSel     int
	seriesScroll  int
	chapters      []MangaChapter
	chapterFilter string
	chapterSel    int
	chapterScroll int
	paperQuery    string
	papers        []ArxivPaper
	paperSel      int
	paperScroll   int
	feeds         []Feed
	posts         []FeedPost
	feedFilter    string
	postSel       int
	postScroll    int
}

func NewApp(client *Client, cfg Config, configPath, cacheDir, zathura string) *App {
	return &App{
		client:     client,
		cfg:        cfg,
		configPath: configPath,
		cacheDir:   cacheDir,
		zathura:    zathura,
		updates:    make(chan func(), 256),
		done:       make(chan struct{}),
		view:       viewBooks,
	}
}

func (a *App) post(fn func()) {
	select {
	case a.updates <- fn:
	case <-a.done:
	}
}

func (a *App) setStatus(msg string) {
	a.status = msg
	a.errStatus = false
}

func (a *App) setError(msg string) {
	a.status = msg
	a.errStatus = true
}

func safeFilePart(s string) string {
	var b strings.Builder
	for _, r := range s {
		switch {
		case r >= 'a' && r <= 'z', r >= 'A' && r <= 'Z', r >= '0' && r <= '9', r == '-', r == '_', r == '.':
			b.WriteRune(r)
		default:
			b.WriteByte('_')
		}
	}
	out := strings.Trim(b.String(), ".")
	if out == "" {
		return "item"
	}
	return out
}

func fileExists(path string) bool {
	st, err := os.Stat(path)
	return err == nil && st.Mode().IsRegular() && st.Size() > 0
}

func humanBytes(n int64) string {
	if n < 0 {
		return "?"
	}
	switch {
	case n >= 1_000_000_000:
		return fmt.Sprintf("%.1f GB", float64(n)/1_000_000_000)
	case n >= 1_000_000:
		return fmt.Sprintf("%.1f MB", float64(n)/1_000_000)
	case n >= 1_000:
		return fmt.Sprintf("%.1f KB", float64(n)/1_000)
	default:
		return fmt.Sprintf("%d B", n)
	}
}

func tailOutput(out []byte) string {
	lines := strings.Split(strings.TrimSpace(string(out)), "\n")
	var keep []string
	for i := len(lines) - 1; i >= 0 && len(keep) < 2; i-- {
		if line := strings.TrimSpace(lines[i]); line != "" {
			keep = append([]string{line}, keep...)
		}
	}
	msg := strings.Join(keep, " · ")
	runes := []rune(msg)
	if len(runes) > 180 {
		msg = string(runes[:180]) + "…"
	}
	return msg
}

func clampInt(v, lo, hi int) int {
	if v < lo {
		return lo
	}
	if v > hi {
		return hi
	}
	return v
}

func (a *App) filteredBooks() []Book {
	q := strings.ToLower(strings.TrimSpace(a.bookFilter))
	if q == "" {
		return a.books
	}
	out := make([]Book, 0, len(a.books))
	for _, b := range a.books {
		if strings.Contains(strings.ToLower(b.Title), q) || strings.Contains(strings.ToLower(b.Author), q) {
			out = append(out, b)
		}
	}
	return out
}

func (a *App) filteredSeries() []MangaSeries {
	q := strings.ToLower(strings.TrimSpace(a.seriesFilter))
	if q == "" {
		return a.series
	}
	out := make([]MangaSeries, 0, len(a.series))
	for _, s := range a.series {
		if strings.Contains(strings.ToLower(s.Title), q) || strings.Contains(strings.ToLower(s.Author), q) {
			out = append(out, s)
		}
	}
	return out
}

func (a *App) filteredChapters() []MangaChapter {
	q := strings.ToLower(strings.TrimSpace(a.chapterFilter))
	if q == "" {
		return a.chapters
	}
	out := make([]MangaChapter, 0, len(a.chapters))
	for _, c := range a.chapters {
		if strings.Contains(strings.ToLower(c.Title), q) || strings.Contains(c.NumberLabel(), q) {
			out = append(out, c)
		}
	}
	return out
}

func (a *App) filteredPosts() []FeedPost {
	q := strings.ToLower(strings.TrimSpace(a.feedFilter))
	if q == "" {
		return a.posts
	}
	out := make([]FeedPost, 0, len(a.posts))
	for _, p := range a.posts {
		if strings.Contains(strings.ToLower(p.Title), q) || strings.Contains(strings.ToLower(p.FeedTitle), q) {
			out = append(out, p)
		}
	}
	return out
}

func (a *App) selectedBook() (Book, bool) {
	list := a.filteredBooks()
	if len(list) == 0 {
		return Book{}, false
	}
	return list[clampInt(a.bookSel, 0, len(list)-1)], true
}

func (a *App) selectedSeries() (MangaSeries, bool) {
	list := a.filteredSeries()
	if len(list) == 0 {
		return MangaSeries{}, false
	}
	return list[clampInt(a.seriesSel, 0, len(list)-1)], true
}

func (a *App) selectedChapter() (MangaChapter, bool) {
	list := a.filteredChapters()
	if len(list) == 0 {
		return MangaChapter{}, false
	}
	return list[clampInt(a.chapterSel, 0, len(list)-1)], true
}

func (a *App) selectedPaper() (ArxivPaper, bool) {
	if len(a.papers) == 0 {
		return ArxivPaper{}, false
	}
	return a.papers[clampInt(a.paperSel, 0, len(a.papers)-1)], true
}

func (a *App) selectedPost() (FeedPost, bool) {
	list := a.filteredPosts()
	if len(list) == 0 {
		return FeedPost{}, false
	}
	return list[clampInt(a.postSel, 0, len(list)-1)], true
}

func (a *App) section() int {
	switch a.view {
	case viewBooks:
		return 0
	case viewSeries, viewChapters:
		return 1
	case viewPapers:
		return 2
	default:
		return 3
	}
}

func (a *App) switchSection(idx int) {
	idx = clampInt(idx, 0, 3)
	switch idx {
	case 0:
		a.view = viewBooks
	case 1:
		if a.chapterFor != nil {
			a.view = viewChapters
		} else {
			a.view = viewSeries
		}
	case 2:
		a.view = viewPapers
	case 3:
		a.view = viewFeeds
	}
	a.input = nil
}

func (a *App) start() {
	a.busy = true
	a.setStatus("Loading your nightstand…")
	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 60*time.Second)
		defer cancel()
		if len(a.cfg.Feeds) > 0 {
			migrated := true
			for _, feed := range a.cfg.Feeds {
				if _, err := a.client.SaveFeed(ctx, feed); err != nil {
					migrated = false
					break
				}
			}
			if migrated {
				a.cfg.Feeds = nil
				_ = saveConfig(a.configPath, a.cfg)
			}
		}
		books, bookErr := a.client.ListBooks(ctx)
		series, seriesErr := a.client.ListSeries(ctx)
		feeds, feedsErr := a.client.ListFeeds(ctx)
		papers, papersErr := a.client.ListPapers(ctx)
		a.post(func() {
			a.busy = false
			if bookErr != nil && seriesErr != nil && feedsErr != nil && papersErr != nil {
				a.setError("Could not reach " + a.client.BaseURL() + ": " + bookErr.Error())
				return
			}
			if bookErr == nil {
				sort.SliceStable(books, func(i, j int) bool {
					return books[i].Progress.UpdatedAt > books[j].Progress.UpdatedAt
				})
				a.books = books
				a.bookSel, a.bookScroll = 0, 0
			}
			if seriesErr == nil {
				a.series = series
				a.seriesSel, a.seriesScroll = 0, 0
			}
			if feedsErr == nil {
				a.feeds = feeds
			}
			if papersErr == nil {
				a.papers = papers
				a.paperSel, a.paperScroll = 0, 0
			}
			switch {
			case bookErr != nil:
				a.setError("Books: " + bookErr.Error())
			case seriesErr != nil:
				a.setError("Manga: " + seriesErr.Error())
			case feedsErr != nil:
				a.setError("Feeds: " + feedsErr.Error())
			case papersErr != nil:
				a.setError("Papers: " + papersErr.Error())
			default:
				a.setStatus("")
			}
			if len(a.feeds) > 0 {
				a.refreshFeeds()
			}
		})
	}()
}

func (a *App) loadBooks() {
	if a.busy {
		return
	}
	a.busy = true
	a.setStatus("Refreshing books…")
	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 25*time.Second)
		defer cancel()
		books, err := a.client.ListBooks(ctx)
		a.post(func() {
			a.busy = false
			if err != nil {
				a.setError("Books: " + err.Error())
				return
			}
			sort.SliceStable(books, func(i, j int) bool {
				return books[i].Progress.UpdatedAt > books[j].Progress.UpdatedAt
			})
			a.books = books
			a.bookSel = clampInt(a.bookSel, 0, maxInt(0, len(a.books)-1))
			a.setStatus(fmt.Sprintf("%d books on your shelf", len(books)))
		})
	}()
}

func (a *App) loadSeries() {
	if a.busy {
		return
	}
	a.busy = true
	a.setStatus("Refreshing manga…")
	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 25*time.Second)
		defer cancel()
		series, err := a.client.ListSeries(ctx)
		a.post(func() {
			a.busy = false
			if err != nil {
				a.setError("Manga: " + err.Error())
				return
			}
			a.series = series
			a.seriesSel = clampInt(a.seriesSel, 0, maxInt(0, len(a.series)-1))
			a.setStatus(fmt.Sprintf("%d series you follow", len(series)))
		})
	}()
}

func (a *App) loadChapters(series MangaSeries) {
	if a.busy {
		return
	}
	a.busy = true
	a.setStatus("Loading chapters…")
	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 30*time.Second)
		defer cancel()
		chapters, err := a.client.ListChapters(ctx, series.ID)
		a.post(func() {
			a.busy = false
			if err != nil {
				a.setError("Chapters: " + err.Error())
				return
			}
			s := series
			newSeries := a.chapterFor == nil || a.chapterFor.ID != s.ID
			a.chapterFor = &s
			a.chapters = chapters
			if newSeries {
				a.chapterFilter = ""
			}
			a.chapterSel, a.chapterScroll = 0, 0
			if a.view == viewSeries {
				a.view = viewChapters
			}
			a.setStatus(fmt.Sprintf("%d chapters · %s", len(chapters), series.Title))
		})
	}()
}

func maxInt(a, b int) int {
	if a > b {
		return a
	}
	return b
}

func (a *App) refreshCurrent() {
	switch a.view {
	case viewBooks:
		a.loadBooks()
	case viewSeries:
		a.loadSeries()
	case viewChapters:
		if a.chapterFor != nil {
			a.loadChapters(*a.chapterFor)
		}
	case viewPapers:
		if strings.TrimSpace(a.paperQuery) != "" {
			a.searchArxiv(a.paperQuery)
		} else {
			a.loadPapers()
		}
	case viewFeeds:
		a.refreshFeeds()
	}
}

func (a *App) loadPapers() {
	if a.busy {
		return
	}
	a.busy = true
	a.setStatus("Loading saved papers…")
	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 25*time.Second)
		defer cancel()
		papers, err := a.client.ListPapers(ctx)
		a.post(func() {
			a.busy = false
			if err != nil {
				a.setError("Papers: " + err.Error())
				return
			}
			a.papers = papers
			a.paperSel = clampInt(a.paperSel, 0, maxInt(0, len(a.papers)-1))
			if len(papers) == 0 {
				a.setStatus("No saved papers · press / to search arXiv")
			} else {
				a.setStatus(fmt.Sprintf("%d saved papers · press / to search arXiv", len(papers)))
			}
		})
	}()
}

func (a *App) searchArxiv(query string) {
	if a.busy {
		return
	}
	query = strings.TrimSpace(query)
	if query == "" {
		a.setStatus("Type a query to search arXiv")
		return
	}
	a.paperQuery = query
	a.busy = true
	a.setStatus("Searching arXiv for “" + query + "”…")
	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 40*time.Second)
		defer cancel()
		papers, err := SearchArxiv(ctx, query)
		a.post(func() {
			a.busy = false
			if err != nil {
				a.setError("arXiv: " + err.Error())
				return
			}
			a.papers = papers
			a.paperSel, a.paperScroll = 0, 0
			if len(papers) == 0 {
				a.setStatus("No papers found for “" + query + "”")
			} else {
				a.setStatus(fmt.Sprintf("%d papers · Enter opens the PDF", len(papers)))
			}
		})
	}()
}

func (a *App) openInZathura(path string, page int) {
	args := []string{"--fork"}
	if page > 0 {
		args = append(args, "-P", strconv.Itoa(page))
	}
	args = append(args, path)
	cmd := exec.Command(a.zathura, args...)
	out, err := cmd.CombinedOutput()
	if err != nil {
		msg := strings.TrimSpace(string(out))
		if msg == "" {
			msg = err.Error()
		}
		a.setError("zathura: " + msg)
		return
	}
	a.busy = false
	a.setStatus("Opened " + filepath.Base(path) + " in zathura" + map[bool]string{true: fmt.Sprintf(" · page %d", page), false: ""}[page > 0])
}

func (a *App) bookCachePaths(b Book) (source, pdf string) {
	safe := safeFilePart(b.ID)
	dir := filepath.Join(a.cacheDir, "books")
	if strings.EqualFold(b.Format, "epub") {
		return filepath.Join(dir, safe+".epub"), filepath.Join(dir, safe+"-epub.pdf")
	}
	return filepath.Join(dir, safe+".pdf"), filepath.Join(dir, safe+".pdf")
}

func (a *App) ensureBookPDF(ctx context.Context, b Book, onStage func(string)) (string, int, error) {
	source, dest := a.bookCachePaths(b)
	isEpub := strings.EqualFold(b.Format, "epub")
	page := b.Progress.Page()
	if !isEpub && fileExists(dest) {
		return dest, page, nil
	}
	if isEpub && fileExists(dest) {
		return dest, 0, nil
	}
	if !fileExists(source) {
		onStage("Downloading " + b.Title + "…")
		ext := "pdf"
		if isEpub {
			ext = "epub"
		}
		path := "/api/books/" + b.ID + "/file." + ext
		err := a.client.Download(ctx, path, source, func(done, total int64) {
			if total > 0 {
				onStage(fmt.Sprintf("Downloading book · %s/%s", humanBytes(done), humanBytes(total)))
			} else {
				onStage("Downloading book · " + humanBytes(done))
			}
		})
		if err != nil {
			return "", 0, err
		}
	}
	if !isEpub {
		return dest, page, nil
	}
	onStage("Converting EPUB to PDF with pandoc…")
	if err := os.MkdirAll(filepath.Dir(dest), 0o755); err != nil {
		return "", 0, err
	}
	tmp := dest + ".tmp.pdf"
	cmd := exec.CommandContext(ctx, "pandoc", source, "-o", tmp, "--pdf-engine=typst")
	out, err := cmd.CombinedOutput()
	if err != nil {
		_ = os.Remove(tmp)
		msg := tailOutput(out)
		if msg == "" {
			msg = err.Error()
		}
		return "", 0, fmt.Errorf("pandoc: %s", msg)
	}
	if err := os.Rename(tmp, dest); err != nil {
		_ = os.Remove(tmp)
		return "", 0, err
	}
	return dest, 0, nil
}

func (a *App) openBook(b Book) {
	if a.busy {
		return
	}
	a.busy = true
	a.setStatus("Preparing " + b.Title + "…")
	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 8*time.Minute)
		defer cancel()
		path, page, err := a.ensureBookPDF(ctx, b, func(stage string) {
			a.post(func() {
				if a.busy {
					a.setStatus(stage)
				}
			})
		})
		a.post(func() {
			a.busy = false
			if err != nil {
				a.setError("Book: " + err.Error())
				return
			}
			a.openInZathura(path, page)
		})
	}()
}

func (a *App) openChapter(ch MangaChapter) {
	if a.busy {
		return
	}
	dest := filepath.Join(a.cacheDir, "manga", safeFilePart(ch.ID)+".pdf")
	page := 1
	if ch.LastPageRead >= 0 {
		page = ch.LastPageRead + 1
	}
	if fileExists(dest) {
		a.openInZathura(dest, page)
		return
	}
	a.busy = true
	a.setStatus("Preparing chapter…")
	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 12*time.Minute)
		defer cancel()
		err := buildChapterPDF(
			ctx,
			a.client,
			ch.ID,
			dest,
			func(stage string) {
				a.post(func() {
					if a.busy {
						a.setStatus(stage)
					}
				})
			},
			func(done, total int) {
				a.post(func() {
					if a.busy {
						a.setStatus(fmt.Sprintf("Downloading pages · %d/%d", done, total))
					}
				})
			},
		)
		a.post(func() {
			a.busy = false
			if err != nil {
				a.setError("Chapter: " + err.Error())
				return
			}
			a.openInZathura(dest, page)
		})
	}()
}

func (a *App) openPaper(p ArxivPaper) {
	dest := filepath.Join(a.cacheDir, "papers", safeFilePart(p.ID)+".pdf")
	needsSave := p.FileURL == ""
	if fileExists(dest) && !needsSave {
		a.openInZathura(dest, 0)
		return
	}
	if a.busy {
		return
	}
	a.busy = true
	a.setStatus("Downloading paper PDF…")
	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 6*time.Minute)
		defer cancel()
		var err error
		if !fileExists(dest) {
			source := p.FileURL
			if source == "" {
				source = p.PDFURL
			}
			if source == "" {
				source = "https://arxiv.org/pdf/" + p.ID + ".pdf"
			}
			err = a.client.Download(ctx, source, dest, func(done, total int64) {
				a.post(func() {
					if a.busy {
						if total > 0 {
							a.setStatus(fmt.Sprintf("Downloading paper · %s/%s", humanBytes(done), humanBytes(total)))
						} else {
							a.setStatus("Downloading paper · " + humanBytes(done))
						}
					}
				})
			})
		}
		if err == nil && needsSave {
			a.post(func() {
				if a.busy {
					a.setStatus("Saving paper to the server…")
				}
			})
			err = a.client.UploadPaper(ctx, p, dest)
		}
		a.post(func() {
			a.busy = false
			if err != nil {
				a.setError("Paper: " + err.Error())
				return
			}
			a.openInZathura(dest, 0)
		})
	}()
}

func (a *App) refreshFeeds() {
	if a.busy {
		return
	}
	feeds := append([]Feed(nil), a.feeds...)
	if len(feeds) == 0 {
		a.posts = nil
		a.setStatus("No feeds yet · press a to add one")
		return
	}
	a.busy = true
	a.setStatus(fmt.Sprintf("Loading %d feeds…", len(feeds)))
	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 90*time.Second)
		defer cancel()
		var all []FeedPost
		var firstErr error
		updated := make([]Feed, len(feeds))
		for i, feed := range feeds {
			title, posts, err := FetchFeed(ctx, feed.URL)
			updated[i] = feed
			if err != nil {
				if firstErr == nil {
					firstErr = fmt.Errorf("%s: %w", feed.URL, err)
				}
				continue
			}
			if title != "" {
				if title != updated[i].Title {
					updated[i].Title = title
					if saved, saveErr := a.client.SaveFeed(ctx, updated[i]); saveErr == nil {
						updated[i] = saved
					}
				}
				for _, post := range posts {
					post.FeedTitle = title
					all = append(all, post)
				}
			}
		}
		a.post(func() {
			a.busy = false
			a.feeds = updated
			a.posts = all
			a.postSel = clampInt(a.postSel, 0, maxInt(0, len(a.posts)-1))
			switch {
			case firstErr != nil && len(all) == 0:
				a.setError("Feeds: " + firstErr.Error())
			case firstErr != nil:
				a.setError("Some feeds failed · " + firstErr.Error())
			default:
				a.setStatus(fmt.Sprintf("%d articles from %d feeds", len(all), len(feeds)))
			}
		})
	}()
}

func (a *App) addFeed(rawURL string) {
	rawURL = strings.TrimSpace(rawURL)
	if rawURL == "" {
		a.setStatus("Feed URL cannot be empty")
		return
	}
	if !strings.HasPrefix(rawURL, "http://") && !strings.HasPrefix(rawURL, "https://") {
		a.setError("Feed URL must start with http:// or https://")
		return
	}
	for _, f := range a.feeds {
		if f.URL == rawURL {
			a.setStatus("That feed is already subscribed")
			return
		}
	}
	if a.busy {
		return
	}
	a.busy = true
	a.setStatus("Adding feed…")
	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 30*time.Second)
		defer cancel()
		title, posts, err := FetchFeed(ctx, rawURL)
		var saved Feed
		if err == nil {
			if title == "" {
				title = rawURL
			}
			saved, err = a.client.SaveFeed(ctx, Feed{URL: rawURL, Title: title})
		}
		a.post(func() {
			a.busy = false
			if err != nil {
				a.setError("Feed: " + err.Error())
				return
			}
			a.feeds = append(a.feeds, saved)
			for _, post := range posts {
				post.FeedTitle = title
				a.posts = append(a.posts, post)
			}
			a.feedFilter = ""
			a.postSel, a.postScroll = 0, 0
			a.setStatus(fmt.Sprintf("Added %s · %d articles", title, len(posts)))
		})
	}()
}

func (a *App) openPost(p FeedPost) {
	if strings.TrimSpace(p.Link) == "" {
		a.setError("That article has no link")
		return
	}
	dest := filepath.Join(a.cacheDir, "feeds", postID(p.Link)+".pdf")
	if fileExists(dest) {
		a.openInZathura(dest, 0)
		return
	}
	if a.busy {
		return
	}
	a.busy = true
	a.setStatus("Rendering article as a PDF…")
	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 2*time.Minute)
		defer cancel()
		if err := os.MkdirAll(filepath.Dir(dest), 0o755); err != nil {
			a.post(func() {
				a.busy = false
				a.setError("Article: " + err.Error())
			})
			return
		}
		tmp := dest + ".tmp.pdf"
		cmd := exec.CommandContext(ctx, "pandoc", p.Link, "-o", tmp, "--pdf-engine=typst")
		out, err := cmd.CombinedOutput()
		if err == nil {
			err = os.Rename(tmp, dest)
		}
		if err != nil {
			_ = os.Remove(tmp)
			msg := tailOutput(out)
			if msg == "" {
				msg = err.Error()
			}
			a.post(func() {
				a.busy = false
				a.setError("Article: " + msg)
			})
			return
		}
		a.post(func() {
			a.busy = false
			a.openInZathura(dest, 0)
		})
	}()
}

func (a *App) openInput(kind inputKind, label, initial string) {
	a.input = &inputState{kind: kind, label: label, value: []rune(initial)}
}

func (a *App) submitInput() {
	in := a.input
	if in == nil {
		return
	}
	value := strings.TrimSpace(string(in.value))
	a.input = nil
	switch in.kind {
	case inputBookFilter:
		a.bookFilter = value
		a.bookSel, a.bookScroll = 0, 0
		if value == "" {
			a.setStatus("")
		} else {
			a.setStatus(fmt.Sprintf("%d books match “%s”", len(a.filteredBooks()), value))
		}
	case inputSeriesFilter:
		a.seriesFilter = value
		a.seriesSel, a.seriesScroll = 0, 0
		if value == "" {
			a.setStatus("")
		} else {
			a.setStatus(fmt.Sprintf("%d series match “%s”", len(a.filteredSeries()), value))
		}
	case inputChapterFilter:
		a.chapterFilter = value
		a.chapterSel, a.chapterScroll = 0, 0
		if value == "" {
			a.setStatus("")
		} else {
			a.setStatus(fmt.Sprintf("%d chapters match “%s”", len(a.filteredChapters()), value))
		}
	case inputFeedFilter:
		a.feedFilter = value
		a.postSel, a.postScroll = 0, 0
		if value == "" {
			a.setStatus("")
		} else {
			a.setStatus(fmt.Sprintf("%d articles match “%s”", len(a.filteredPosts()), value))
		}
	case inputArxivSearch:
		if value == "" {
			a.setStatus("Search cancelled")
		} else {
			a.searchArxiv(value)
		}
	case inputAddFeed:
		if value == "" {
			a.setStatus("Feed URL cannot be empty")
		} else {
			a.addFeed(value)
		}
	}
}

func (a *App) currentFilter() string {
	switch a.view {
	case viewBooks:
		return a.bookFilter
	case viewSeries:
		return a.seriesFilter
	case viewChapters:
		return a.chapterFilter
	case viewFeeds:
		return a.feedFilter
	}
	return ""
}

func (a *App) clearFilter() bool {
	switch a.view {
	case viewBooks:
		if a.bookFilter == "" {
			return false
		}
		a.bookFilter = ""
		a.bookSel, a.bookScroll = 0, 0
	case viewSeries:
		if a.seriesFilter == "" {
			return false
		}
		a.seriesFilter = ""
		a.seriesSel, a.seriesScroll = 0, 0
	case viewChapters:
		if a.chapterFilter == "" {
			return false
		}
		a.chapterFilter = ""
		a.chapterSel, a.chapterScroll = 0, 0
	case viewFeeds:
		if a.feedFilter == "" {
			return false
		}
		a.feedFilter = ""
		a.postSel, a.postScroll = 0, 0
	default:
		return false
	}
	a.setStatus("")
	return true
}

func (a *App) moveSelection(delta int, absolute bool) {
	switch a.view {
	case viewBooks:
		n := len(a.filteredBooks())
		if n == 0 {
			return
		}
		if absolute {
			if delta < 0 {
				a.bookSel = 0
			} else {
				a.bookSel = n - 1
			}
		} else {
			a.bookSel = clampInt(a.bookSel+delta, 0, n-1)
		}
	case viewSeries:
		n := len(a.filteredSeries())
		if n == 0 {
			return
		}
		if absolute {
			if delta < 0 {
				a.seriesSel = 0
			} else {
				a.seriesSel = n - 1
			}
		} else {
			a.seriesSel = clampInt(a.seriesSel+delta, 0, n-1)
		}
	case viewChapters:
		n := len(a.filteredChapters())
		if n == 0 {
			return
		}
		if absolute {
			if delta < 0 {
				a.chapterSel = 0
			} else {
				a.chapterSel = n - 1
			}
		} else {
			a.chapterSel = clampInt(a.chapterSel+delta, 0, n-1)
		}
	case viewPapers:
		n := len(a.papers)
		if n == 0 {
			return
		}
		if absolute {
			if delta < 0 {
				a.paperSel = 0
			} else {
				a.paperSel = n - 1
			}
		} else {
			a.paperSel = clampInt(a.paperSel+delta, 0, n-1)
		}
	case viewFeeds:
		n := len(a.filteredPosts())
		if n == 0 {
			return
		}
		if absolute {
			if delta < 0 {
				a.postSel = 0
			} else {
				a.postSel = n - 1
			}
		} else {
			a.postSel = clampInt(a.postSel+delta, 0, n-1)
		}
	}
}

func (a *App) handleKey(ev *tcell.EventKey) bool {
	if a.input != nil {
		switch ev.Key() {
		case tcell.KeyEscape:
			a.input = nil
			a.setStatus("")
		case tcell.KeyEnter:
			a.submitInput()
		case tcell.KeyBackspace, tcell.KeyBackspace2:
			if len(a.input.value) > 0 {
				a.input.value = a.input.value[:len(a.input.value)-1]
			}
		case tcell.KeyCtrlU:
			a.input.value = nil
		case tcell.KeyRune:
			a.input.value = append(a.input.value, ev.Rune())
		}
		return true
	}

	switch ev.Key() {
	case tcell.KeyCtrlC:
		return false
	case tcell.KeyTab:
		a.switchSection((a.section() + 1) % 4)
		return true
	case tcell.KeyBacktab:
		a.switchSection((a.section() + 3) % 4)
		return true
	case tcell.KeyEscape:
		if a.clearFilter() {
			return true
		}
		if a.view == viewChapters {
			a.view = viewSeries
			a.setStatus("")
		}
		return true
	case tcell.KeyUp:
		a.moveSelection(-1, false)
	case tcell.KeyDown:
		a.moveSelection(1, false)
	case tcell.KeyPgUp:
		a.moveSelection(-a.pageStep(), false)
	case tcell.KeyPgDn:
		a.moveSelection(a.pageStep(), false)
	case tcell.KeyHome:
		a.moveSelection(-1, true)
	case tcell.KeyEnd:
		a.moveSelection(1, true)
	case tcell.KeyEnter:
		a.activate()
	case tcell.KeyRune:
		switch ev.Rune() {
		case 'q':
			return false
		case '1', '2', '3', '4':
			a.switchSection(int(ev.Rune() - '1'))
		case 'j':
			a.moveSelection(1, false)
		case 'k':
			a.moveSelection(-1, false)
		case 'g':
			a.moveSelection(-1, true)
		case 'G':
			a.moveSelection(1, true)
		case '/':
			a.openFilterInput()
		case 'r':
			a.refreshCurrent()
		case 'a':
			if a.view == viewFeeds {
				if a.busy {
					a.setStatus("Wait for the current job to finish")
				} else {
					a.openInput(inputAddFeed, "Feed URL", "")
				}
			}
		}
	}
	return true
}

func (a *App) openFilterInput() {
	if a.view == viewPapers {
		if a.busy {
			a.setStatus("Wait for the current job to finish")
			return
		}
		a.openInput(inputArxivSearch, "arXiv search", a.paperQuery)
		return
	}
	switch a.view {
	case viewBooks:
		a.openInput(inputBookFilter, "Filter books", a.bookFilter)
	case viewSeries:
		a.openInput(inputSeriesFilter, "Filter manga", a.seriesFilter)
	case viewChapters:
		a.openInput(inputChapterFilter, "Filter chapters", a.chapterFilter)
	case viewFeeds:
		a.openInput(inputFeedFilter, "Filter articles", a.feedFilter)
	}
}

func (a *App) activate() {
	if a.busy {
		a.setStatus("Still working on the last request…")
		return
	}
	switch a.view {
	case viewBooks:
		if b, ok := a.selectedBook(); ok {
			a.openBook(b)
		}
	case viewSeries:
		if s, ok := a.selectedSeries(); ok {
			a.loadChapters(s)
		}
	case viewChapters:
		if c, ok := a.selectedChapter(); ok {
			a.openChapter(c)
		}
	case viewPapers:
		if p, ok := a.selectedPaper(); ok {
			a.openPaper(p)
		}
	case viewFeeds:
		if p, ok := a.selectedPost(); ok {
			a.openPost(p)
		}
	}
}

func (a *App) pageStep() int {
	if a.screenHeight <= 0 {
		return 8
	}
	rows := (a.screenHeight - 6) / 2
	if rows < 2 {
		rows = 2
	}
	return rows
}

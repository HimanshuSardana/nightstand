package main

import (
	"fmt"
	"strings"
	"time"
	"unicode/utf8"

	"github.com/gdamore/tcell/v2"
)

type uiTheme struct {
	bg, surface, surfaceAlt         tcell.Color
	primary, onPrimary              tcell.Color
	secondaryContainer, onSecondary tcell.Color
	secondaryMeta                   tcell.Color
	text, muted, outline            tcell.Color
	accent, error, success          tcell.Color
}

func newUITheme() uiTheme {
	return uiTheme{
		bg:                 tcell.NewRGBColor(0x0f, 0x0d, 0x15),
		surface:            tcell.NewRGBColor(0x18, 0x15, 0x1f),
		surfaceAlt:         tcell.NewRGBColor(0x22, 0x1d, 0x2f),
		primary:            tcell.NewRGBColor(0xcb, 0xbc, 0xff),
		onPrimary:          tcell.NewRGBColor(0x24, 0x1a, 0x4e),
		secondaryContainer: tcell.NewRGBColor(0x3c, 0x33, 0x58),
		onSecondary:        tcell.NewRGBColor(0xe9, 0xdd, 0xff),
		secondaryMeta:      tcell.NewRGBColor(0xc6, 0xbc, 0xe0),
		text:               tcell.NewRGBColor(0xec, 0xe6, 0xf2),
		muted:              tcell.NewRGBColor(0xa9, 0xa1, 0xb8),
		outline:            tcell.NewRGBColor(0x4d, 0x45, 0x60),
		accent:             tcell.NewRGBColor(0xff, 0xb4, 0xa8),
		error:              tcell.NewRGBColor(0xff, 0xb4, 0xab),
		success:            tcell.NewRGBColor(0x9e, 0xd8, 0xb5),
	}
}

func (t uiTheme) style(fg, bg tcell.Color) tcell.Style {
	return tcell.StyleDefault.Foreground(fg).Background(bg)
}

type canvas struct {
	s  tcell.Screen
	w  int
	h  int
	th uiTheme
}

func (c *canvas) set(x, y int, r rune, st tcell.Style) {
	if x < 0 || y < 0 || x >= c.w || y >= c.h {
		return
	}
	c.s.SetContent(x, y, r, nil, st)
}

func (c *canvas) fill(x, y, w, h int, st tcell.Style) {
	for yy := y; yy < y+h; yy++ {
		for xx := x; xx < x+w; xx++ {
			c.set(xx, yy, ' ', st)
		}
	}
}

func (c *canvas) write(x, y, maxW int, text string, st tcell.Style) int {
	if maxW <= 0 || y < 0 || y >= c.h {
		return 0
	}
	written := 0
	for _, r := range text {
		if written >= maxW || x+written >= c.w {
			break
		}
		if r == '\n' || r == '\r' || r == '\t' {
			r = ' '
		}
		c.set(x+written, y, r, st)
		written++
	}
	return written
}

func sanitize(s string) string {
	return strings.Map(func(r rune) rune {
		if r == '\n' || r == '\r' || r == '\t' {
			return ' '
		}
		return r
	}, s)
}

func runeLen(s string) int { return utf8.RuneCountInString(s) }

func truncateRunes(s string, maxW int) string {
	if maxW <= 0 {
		return ""
	}
	r := []rune(sanitize(s))
	if len(r) <= maxW {
		return string(r)
	}
	if maxW == 1 {
		return "…"
	}
	return string(r[:maxW-1]) + "…"
}

func (c *canvas) centerText(y int, text string, st tcell.Style) {
	r := []rune(sanitize(text))
	x := (c.w - len(r)) / 2
	if x < 0 {
		x = 0
	}
	c.write(x, y, c.w-x, string(r), st)
}

func (c *canvas) panel(x, y, w, h int, title string, active bool) {
	if w < 4 || h < 3 {
		return
	}
	c.fill(x, y, w, h, c.th.style(c.th.text, c.th.surface))
	fg := c.th.outline
	if active {
		fg = c.th.primary
	}
	border := c.th.style(fg, c.th.surface)
	c.set(x, y, '╭', border)
	c.set(x+w-1, y, '╮', border)
	c.set(x, y+h-1, '╰', border)
	c.set(x+w-1, y+h-1, '╯', border)
	for xx := x + 1; xx < x+w-1; xx++ {
		c.set(xx, y, '─', border)
		c.set(xx, y+h-1, '─', border)
	}
	for yy := y + 1; yy < y+h-1; yy++ {
		c.set(x, yy, '│', border)
		c.set(x+w-1, yy, '│', border)
	}
	if title != "" {
		label := " " + truncateRunes(title, w-8) + " "
		c.write(x+2, y, w-4, label, border.Bold(true))
	}
}

func (a *App) draw() {
	s := a.screen
	if s == nil {
		return
	}
	w, h := s.Size()
	a.screenHeight = h
	th := newUITheme()
	c := &canvas{s: s, w: w, h: h, th: th}
	c.fill(0, 0, w, h, th.style(th.text, th.bg))

	if w < 86 || h < 22 {
		c.centerText(h/2-1, "Nightstand TUI needs at least 86 × 22 cells", th.style(th.accent, th.bg).Bold(true))
		c.centerText(h/2+1, "Resize the terminal to continue", th.style(th.muted, th.bg))
		s.Show()
		return
	}

	a.drawTopBar(c)
	a.drawMain(c)
	a.drawStatus(c)
	a.drawHelp(c)
	s.Show()
}

func serverLabel(base string) string {
	base = strings.TrimPrefix(base, "http://")
	base = strings.TrimPrefix(base, "https://")
	base = strings.TrimRight(base, "/")
	return base
}

func (a *App) drawTopBar(c *canvas) {
	th := c.th
	// row 0: brand, tabs, server
	c.fill(0, 0, c.w, 1, th.style(th.text, th.surfaceAlt))
	x := 2
	x += c.write(x, 0, 20, "▌ nightstand", th.style(th.primary, th.surfaceAlt).Bold(true))
	x += c.write(x, 0, 6, " tui", th.style(th.muted, th.surfaceAlt))
	x += 2
	tabs := []string{"1 Books", "2 Manga", "3 Papers", "4 Feeds"}
	for i, label := range tabs {
		text := " " + label + " "
		var st tcell.Style
		if i == a.section() {
			st = th.style(th.onPrimary, th.primary).Bold(true)
		} else {
			st = th.style(th.muted, th.surfaceAlt)
		}
		x += c.write(x, 0, c.w-x, text, st)
		x++
	}
	right := serverLabel(a.client.BaseURL())
	rx := c.w - runeLen(right) - 2
	if rx > x+2 {
		c.write(rx, 0, runeLen(right)+2, right, th.style(th.muted, th.surfaceAlt))
	}

	// row 1: thin rule
	c.fill(0, 1, c.w, 1, th.style(th.outline, th.bg))
	for xx := 1; xx < c.w-1; xx++ {
		c.set(xx, 1, '─', th.style(th.outline, th.bg))
	}
}

func (a *App) drawMain(c *canvas) {
	top := 2
	height := c.h - 4
	margin := 1
	leftW := c.w * 38 / 100
	if leftW < 38 {
		leftW = 38
	}
	if leftW > 62 {
		leftW = 62
	}
	if leftW > c.w-42 {
		leftW = c.w - 42
	}
	rightX := margin + leftW + 1
	rightW := c.w - rightX - 1

	title := a.listTitle()
	c.panel(margin, top, leftW, height, title, true)
	a.drawList(c, margin+2, top+1, leftW-4, height-2)

	c.panel(rightX, top, rightW, height, a.detailsTitle(), false)
	a.drawDetails(c, rightX+2, top+1, rightW-4, height-2)
}

func (a *App) listTitle() string {
	switch a.view {
	case viewBooks:
		if a.bookFilter != "" {
			return fmt.Sprintf("Books · %d/%d", len(a.filteredBooks()), len(a.books))
		}
		if a.busy && len(a.books) == 0 {
			return "Books · loading"
		}
		return fmt.Sprintf("Books · %d", len(a.books))
	case viewSeries:
		if a.seriesFilter != "" {
			return fmt.Sprintf("Manga · %d/%d", len(a.filteredSeries()), len(a.series))
		}
		return fmt.Sprintf("Manga · %d", len(a.series))
	case viewChapters:
		name := "Chapters"
		if a.chapterFor != nil {
			name = "Chapters · " + a.chapterFor.Title
		}
		if a.chapterFilter != "" {
			return fmt.Sprintf("%s · %d/%d", name, len(a.filteredChapters()), len(a.chapters))
		}
		return fmt.Sprintf("%s · %d", name, len(a.chapters))
	case viewPapers:
		if a.paperQuery != "" {
			return fmt.Sprintf("arXiv · %s", a.paperQuery)
		}
		return fmt.Sprintf("Papers · %d", len(a.papers))
	default:
		if a.feedFilter != "" {
			return fmt.Sprintf("Feeds · %d/%d", len(a.filteredPosts()), len(a.posts))
		}
		return fmt.Sprintf("Feeds · %d", len(a.posts))
	}
}

func (a *App) detailsTitle() string {
	switch a.view {
	case viewBooks:
		return "Book"
	case viewSeries:
		return "Series"
	case viewChapters:
		return "Chapter"
	case viewPapers:
		return "Paper"
	default:
		return "Article"
	}
}

type listItem struct {
	title  string
	meta   string
	suffix string
	mark   string
}

func (a *App) currentItems() ([]listItem, *int, *int, string) {
	var empty string
	switch a.view {
	case viewBooks:
		books := a.filteredBooks()
		items := make([]listItem, len(books))
		for i, b := range books {
			author := b.Author
			if strings.TrimSpace(author) == "" {
				author = "Unknown author"
			}
			items[i] = listItem{
				title:  b.Title,
				meta:   author + " · " + strings.ToUpper(b.Format),
				suffix: fmt.Sprintf("%d%%", b.Progress.DisplayPercent()),
			}
		}
		if len(a.books) == 0 {
			empty = "No books yet · press r to refresh"
			if a.busy {
				empty = "Loading books…"
			}
		} else if len(items) == 0 {
			empty = fmt.Sprintf("No books match “%s” · Esc clears", a.bookFilter)
		}
		return items, &a.bookSel, &a.bookScroll, empty
	case viewSeries:
		series := a.filteredSeries()
		items := make([]listItem, len(series))
		for i, s := range series {
			meta := s.AuthorOrUnknown()
			if s.ChapterCount > 0 {
				meta += fmt.Sprintf(" · %d ch", s.ChapterCount)
			}
			items[i] = listItem{
				title:  s.Title,
				meta:   meta,
				suffix: titleCase(s.Status),
			}
		}
		if len(a.series) == 0 {
			empty = "No followed manga yet · press r to refresh"
			if a.busy {
				empty = "Loading manga…"
			}
		} else if len(items) == 0 {
			empty = fmt.Sprintf("No series match “%s” · Esc clears", a.seriesFilter)
		}
		return items, &a.seriesSel, &a.seriesScroll, empty
	case viewChapters:
		chapters := a.filteredChapters()
		items := make([]listItem, len(chapters))
		for i, ch := range chapters {
			state := "Unread"
			if ch.Read {
				state = "Read"
			} else if ch.LastPageRead >= 0 {
				state = fmt.Sprintf("Page %d", ch.LastPageRead+1)
			}
			meta := state
			if strings.TrimSpace(ch.Scanlator) != "" {
				meta = ch.Scanlator + " · " + meta
			}
			mark := ""
			if ch.Read {
				mark = "✓"
			}
			items[i] = listItem{
				title: fmt.Sprintf("#%s  %s", ch.NumberLabel(), ch.Title),
				meta:  meta,
				mark:  mark,
			}
		}
		if len(a.chapters) == 0 {
			empty = "No chapters found · press r to retry"
			if a.busy {
				empty = "Loading chapters…"
			}
		} else if len(items) == 0 {
			empty = fmt.Sprintf("No chapters match “%s” · Esc clears", a.chapterFilter)
		}
		return items, &a.chapterSel, &a.chapterScroll, empty
	case viewPapers:
		items := make([]listItem, len(a.papers))
		for i, p := range a.papers {
			meta := p.Published
			if p.Authors != "" {
				meta = p.Authors
				if p.Published != "" {
					meta += " · " + p.Published
				}
			}
			items[i] = listItem{title: p.Title, meta: meta}
		}
		if len(a.papers) == 0 {
			if a.busy {
				if a.paperQuery != "" {
					empty = "Searching arXiv…"
				} else {
					empty = "Loading saved papers…"
				}
			} else if a.paperQuery != "" {
				empty = fmt.Sprintf("No papers found for “%s”", a.paperQuery)
			} else {
				empty = "No saved papers · press / to search arXiv"
			}
		}
		return items, &a.paperSel, &a.paperScroll, empty
	default:
		posts := a.filteredPosts()
		items := make([]listItem, len(posts))
		for i, p := range posts {
			meta := p.FeedTitle
			if p.Date != "" {
				meta += " · " + shortFeedDate(p.Date)
			}
			items[i] = listItem{title: p.Title, meta: meta}
		}
		if len(a.posts) == 0 {
			if a.busy {
				empty = "Loading feeds…"
			} else if len(a.feeds) == 0 {
				empty = "No feeds yet · press a to add one"
			} else {
				empty = "No articles loaded · press r to refresh"
			}
		} else if len(items) == 0 {
			empty = fmt.Sprintf("No articles match “%s” · Esc clears", a.feedFilter)
		}
		return items, &a.postSel, &a.postScroll, empty
	}
}

func adjustScroll(sel, count, visible, scroll int) int {
	if visible <= 0 {
		return 0
	}
	if sel < 0 {
		sel = 0
	}
	if sel >= count {
		sel = count - 1
	}
	if sel < scroll {
		scroll = sel
	}
	if sel >= scroll+visible {
		scroll = sel - visible + 1
	}
	maxScroll := count - visible
	if maxScroll < 0 {
		maxScroll = 0
	}
	if scroll > maxScroll {
		scroll = maxScroll
	}
	if scroll < 0 {
		scroll = 0
	}
	return scroll
}

func (a *App) drawList(c *canvas, x, y, w, h int) {
	th := c.th
	items, selPtr, scrollPtr, empty := a.currentItems()
	rows := h / 2
	if rows < 1 {
		rows = 1
	}
	if len(items) == 0 {
		if a.busy && empty != "" {
			drawCenteredBlock(c, x, y, w, h, []string{spinnerFrame(a.tick), empty}, th.style(th.muted, th.surface))
			return
		}
		drawCenteredBlock(c, x, y, w, h, wrapText(empty, maxInt(10, w-4)), th.style(th.muted, th.surface))
		return
	}
	*selPtr = clampInt(*selPtr, 0, len(items)-1)
	*scrollPtr = adjustScroll(*selPtr, len(items), rows, *scrollPtr)
	for row := 0; row < rows; row++ {
		idx := *scrollPtr + row
		if idx >= len(items) {
			break
		}
		item := items[idx]
		selected := idx == *selPtr
		rowY := y + row*2
		titleStyle := th.style(th.text, th.surface)
		metaStyle := th.style(th.muted, th.surface)
		suffixStyle := th.style(th.muted, th.surface)
		markStyle := th.style(th.success, th.surface)
		if selected {
			c.fill(x, rowY, w, 2, th.style(th.onSecondary, th.secondaryContainer))
			titleStyle = th.style(th.onSecondary, th.secondaryContainer).Bold(true)
			metaStyle = th.style(th.secondaryMeta, th.secondaryContainer)
			suffixStyle = th.style(th.secondaryMeta, th.secondaryContainer)
			markStyle = th.style(th.primary, th.secondaryContainer)
		}
		padX := x + 1
		innerW := w - 2
		if innerW < 4 {
			continue
		}
		prefix := " "
		if selected {
			prefix = "▌"
		}
		c.write(padX, rowY, 2, prefix+" ", th.style(th.primary, pickBg(selected, th)).Bold(true))
		titleX := padX + 2
		titleW := innerW - 2
		suffixW := 0
		if item.suffix != "" {
			suffix := truncateRunes(item.suffix, 12)
			suffixW = runeLen(suffix) + 1
			if suffixW < titleW-8 {
				c.write(padX+innerW-runeLen(suffix), rowY, runeLen(suffix), suffix, suffixStyle)
			} else {
				suffixW = 0
			}
		}
		if item.mark != "" {
			c.write(padX+innerW-1, rowY+1, 1, item.mark, markStyle)
		}
		c.write(titleX, rowY, titleW-suffixW, truncateRunes(item.title, titleW-suffixW), titleStyle)
		metaW := innerW - 2
		if item.mark != "" {
			metaW--
		}
		c.write(titleX, rowY+1, metaW, truncateRunes(item.meta, metaW), metaStyle)
	}
	// Scroll hints on the border.
	border := th.style(th.primary, th.surface)
	if *scrollPtr > 0 {
		c.write(x+w-3, y-1, 3, "▲", border)
	}
	if *scrollPtr+rows < len(items) {
		c.write(x+w-3, y+h, 3, "▼", border)
	}
}

func pickBg(selected bool, th uiTheme) tcell.Color {
	if selected {
		return th.secondaryContainer
	}
	return th.surface
}

func drawCenteredBlock(c *canvas, x, y, w, h int, lines []string, st tcell.Style) {
	start := y + (h-len(lines))/2
	if start < y {
		start = y
	}
	for i, line := range lines {
		if start+i >= y+h {
			break
		}
		r := []rune(sanitize(line))
		lx := x + (w-len(r))/2
		if lx < x {
			lx = x
		}
		c.write(lx, start+i, w, string(r), st)
	}
}

func spinnerFrame(tick int) string {
	frames := []rune{'⠋', '⠙', '⠹', '⠸', '⠼', '⠴', '⠦', '⠧', '⠇', '⠏'}
	return string(frames[tick%len(frames)])
}

// detailWriter writes wrapped content inside a panel until space runs out.
type detailWriter struct {
	c     *canvas
	x, y  int
	w     int
	limit int
	th    uiTheme
}

func (d *detailWriter) line(text string, st tcell.Style) bool {
	if d.y >= d.limit {
		return false
	}
	d.c.fill(d.x, d.y, d.w, 1, d.th.style(d.th.text, d.th.surface))
	d.c.write(d.x, d.y, d.w, text, st)
	d.y++
	return true
}

func (d *detailWriter) blank() {
	if d.y < d.limit {
		d.c.fill(d.x, d.y, d.w, 1, d.th.style(d.th.text, d.th.surface))
		d.y++
	}
}

func (d *detailWriter) paragraph(text string, st tcell.Style) bool {
	text = strings.TrimSpace(text)
	if text == "" {
		return true
	}
	for _, line := range wrapText(text, d.w) {
		if !d.line(line, st) {
			return false
		}
	}
	return true
}

func (d *detailWriter) rule() {
	if d.y >= d.limit {
		return
	}
	d.c.fill(d.x, d.y, d.w, 1, d.th.style(d.th.text, d.th.surface))
	for xx := 0; xx < d.w; xx++ {
		d.c.set(d.x+xx, d.y, '─', d.th.style(d.th.outline, d.th.surface))
	}
	d.y++
}

func (d *detailWriter) chips(labels []string) {
	if len(labels) == 0 {
		return
	}
	parts := make([]string, 0, len(labels))
	for _, label := range labels {
		label = strings.TrimSpace(label)
		if label != "" {
			parts = append(parts, " "+label+" ")
		}
	}
	if len(parts) == 0 {
		return
	}
	if d.y >= d.limit {
		return
	}
	x := d.x
	for _, part := range parts {
		if x+runeLen(part) > d.x+d.w {
			break
		}
		st := d.th.style(d.th.primary, d.th.surfaceAlt).Bold(true)
		for i, r := range []rune(part) {
			d.c.set(x+i, d.y, r, st)
		}
		x += runeLen(part)
		if x < d.x+d.w {
			d.c.set(x, d.y, ' ', d.th.style(d.th.text, d.th.surface))
			x++
		}
	}
	d.y++
}

func (d *detailWriter) progress(pct int, width int, label string) {
	if d.y >= d.limit {
		return
	}
	d.c.fill(d.x, d.y, d.w, 1, d.th.style(d.th.text, d.th.surface))
	pct = clampInt(pct, 0, 100)
	if width > d.w-10 {
		width = d.w - 10
	}
	if width < 4 {
		width = 4
	}
	filled := pct * width / 100
	for i := 0; i < width; i++ {
		if i < filled {
			d.c.set(d.x+i, d.y, '█', d.th.style(d.th.primary, d.th.surface))
		} else {
			d.c.set(d.x+i, d.y, '░', d.th.style(d.th.outline, d.th.surface))
		}
	}
	text := label
	if strings.TrimSpace(text) == "" {
		text = fmt.Sprintf("%d%%", pct)
	}
	d.c.write(d.x+width+2, d.y, d.w-width-2, text, d.th.style(d.th.text, d.th.surface))
	d.y++
}

func (a *App) drawDetails(c *canvas, x, y, w, h int) {
	th := c.th
	d := &detailWriter{c: c, x: x, y: y, w: w, limit: y + h - 1, th: th}
	// Keep the last interior row for an action hint.
	if d.limit < y {
		d.limit = y
	}

	switch a.view {
	case viewBooks:
		if b, ok := a.selectedBook(); ok {
			d.chips([]string{strings.ToUpper(b.Format), humanBytes(b.Size), b.Progress.Summary()})
			d.paragraph(b.Title, th.style(th.text, th.surface).Bold(true))
			d.line(b.AuthorOrUnknown(), th.style(th.accent, th.surface))
			d.blank()
			d.progress(b.Progress.DisplayPercent(), 24, b.Progress.Summary())
			d.blank()
			d.rule()
			desc := b.Description
			if strings.TrimSpace(desc) == "" {
				desc = "No description for this book yet."
			}
			d.paragraph(desc, th.style(th.muted, th.surface))
			d.blank()
			d.rule()
			d.kv("Format", strings.ToUpper(b.Format))
			d.kv("File size", humanBytes(b.Size))
			if b.Progress.UpdatedAt != "" {
				d.kv("Last read", shortDate(b.Progress.UpdatedAt))
			}
			d.kv("Opens", "Zathura"+map[bool]string{true: " · saved page", false: ""}[b.Progress.Page() > 0 && !strings.EqualFold(b.Format, "epub")])
		} else {
			a.drawEmptyDetails(c, x, y, w, h, viewBooks)
		}
	case viewSeries:
		if s, ok := a.selectedSeries(); ok {
			var chips []string
			if s.Status != "" {
				chips = append(chips, titleCase(s.Status))
			}
			if s.Type != "" {
				chips = append(chips, s.Type)
			}
			if s.ChapterCount > 0 {
				chips = append(chips, fmt.Sprintf("%d chapters", s.ChapterCount))
			}
			d.chips(chips)
			d.paragraph(s.Title, th.style(th.text, th.surface).Bold(true))
			d.line(s.AuthorOrUnknown(), th.style(th.accent, th.surface))
			if len(s.Genres) > 0 {
				d.paragraph(strings.Join(s.Genres, "  ·  "), th.style(th.primary, th.surface))
			}
			d.blank()
			d.rule()
			desc := s.Description
			if strings.TrimSpace(desc) == "" {
				desc = "No description for this series yet."
			}
			d.paragraph(desc, th.style(th.muted, th.surface))
		} else {
			a.drawEmptyDetails(c, x, y, w, h, viewSeries)
		}
	case viewChapters:
		if ch, ok := a.selectedChapter(); ok {
			if a.chapterFor != nil {
				d.line(a.chapterFor.Title, th.style(th.primary, th.surface))
			}
			d.paragraph("#"+ch.NumberLabel()+"  "+ch.Title, th.style(th.text, th.surface).Bold(true))
			meta := ""
			if strings.TrimSpace(ch.Scanlator) != "" {
				meta = ch.Scanlator
			}
			if ch.Read {
				if meta != "" {
					meta += " · "
				}
				meta += "Marked read"
			} else if ch.LastPageRead >= 0 {
				if meta != "" {
					meta += " · "
				}
				meta += fmt.Sprintf("Resume at page %d", ch.LastPageRead+1)
			}
			if meta != "" {
				d.line(meta, th.style(th.accent, th.surface))
			}
			d.blank()
			d.rule()
			note := "Pages are fetched from your Nightstand server, bound into a PDF on this machine, and opened in zathura."
			if ch.LastPageRead >= 0 {
				note += fmt.Sprintf(" Zathura starts at page %d.", ch.LastPageRead+1)
			}
			d.paragraph(note, th.style(th.muted, th.surface))
			d.blank()
			d.kv("Series", seriesTitle(a.chapterFor))
			d.kv("Chapter", ch.NumberLabel())
			if strings.TrimSpace(ch.Scanlator) != "" {
				d.kv("Scanlator", ch.Scanlator)
			}
		} else {
			a.drawEmptyDetails(c, x, y, w, h, viewChapters)
		}
	case viewPapers:
		if p, ok := a.selectedPaper(); ok {
			d.chips([]string{"arXiv " + p.ID, p.Published})
			d.paragraph(p.Title, th.style(th.text, th.surface).Bold(true))
			if p.Authors != "" {
				d.line(p.Authors, th.style(th.accent, th.surface))
			}
			d.blank()
			d.rule()
			d.line("Abstract", th.style(th.primary, th.surface).Bold(true))
			d.paragraph(p.Summary, th.style(th.muted, th.surface))
		} else {
			a.drawEmptyDetails(c, x, y, w, h, viewPapers)
		}
	default:
		if p, ok := a.selectedPost(); ok {
			d.line(p.FeedTitle, th.style(th.accent, th.surface))
			d.paragraph(p.Title, th.style(th.text, th.surface).Bold(true))
			meta := shortFeedDate(p.Date)
			if p.Author != "" {
				if meta != "" {
					meta += " · "
				}
				meta += p.Author
			}
			if meta != "" {
				d.line(meta, th.style(th.muted, th.surface))
			}
			d.blank()
			d.rule()
			summary := p.Summary
			if strings.TrimSpace(summary) == "" {
				summary = "No summary in the feed. Press Enter to render the full article as a PDF and open it in zathura."
			}
			d.paragraph(summary, th.style(th.muted, th.surface))
			if p.Link != "" {
				d.blank()
				d.rule()
				d.kv("Source", shortURL(p.Link))
			}
		} else {
			a.drawEmptyDetails(c, x, y, w, h, viewFeeds)
		}
	}

	a.drawDetailHint(c, x, y, w, h)
}

func (d *detailWriter) kv(key, value string) {
	if d.y >= d.limit {
		return
	}
	keyW := 12
	d.c.fill(d.x, d.y, d.w, 1, d.th.style(d.th.text, d.th.surface))
	d.c.write(d.x, d.y, keyW, key, d.th.style(d.th.outline, d.th.surface).Bold(true))
	d.c.write(d.x+keyW, d.y, d.w-keyW, value, d.th.style(d.th.text, d.th.surface))
	d.y++
}

func (a *App) drawEmptyDetails(c *canvas, x, y, w, h int, view viewKind) {
	th := c.th
	var heading string
	var lines []string
	switch view {
	case viewBooks:
		if a.busy && len(a.books) == 0 {
			heading = "Loading your shelf…"
			lines = []string{"Fetching books from " + serverLabel(a.client.BaseURL())}
		} else if a.bookFilter != "" {
			heading = "No books match"
			lines = []string{"Press Esc to clear the filter."}
		} else {
			heading = "Shelf is empty"
			lines = []string{"Upload EPUB and PDF books through the web or mobile app,", "then press r here to refresh."}
		}
	case viewSeries:
		if a.busy && len(a.series) == 0 {
			heading = "Loading manga…"
		} else if a.seriesFilter != "" {
			heading = "No series match"
			lines = []string{"Press Esc to clear the filter."}
		} else {
			heading = "No manga followed yet"
			lines = []string{"Follow series in the Nightstand mobile app, then press r."}
		}
	case viewChapters:
		if a.busy && len(a.chapters) == 0 {
			heading = "Loading chapters…"
		} else if a.chapterFilter != "" {
			heading = "No chapters match"
			lines = []string{"Press Esc to clear the filter."}
		} else {
			heading = "No chapters here"
			lines = []string{"Press Esc to go back to the series list, or r to refresh."}
		}
	case viewPapers:
		if a.busy && a.paperQuery != "" {
			heading = "Searching arXiv…"
			lines = []string{"Query: " + a.paperQuery}
		} else if a.busy {
			heading = "Loading saved papers…"
		} else if a.paperQuery != "" {
			heading = "No papers found"
			lines = []string{"Try a broader query or clear the search with /."}
		} else {
			heading = "No saved papers"
			lines = []string{
				"Press / to search arXiv by title, abstract, author, or category.",
				"",
				"Examples:  transformer   ·   cat:cs.AI   ·   attention",
				"",
				"Opened papers are saved to your Nightstand server.",
			}
		}
	default:
		if a.busy {
			heading = "Loading feeds…"
			lines = []string{fmt.Sprintf("%d subscribed feeds", len(a.feeds))}
		} else if len(a.feeds) == 0 {
			heading = "No feeds yet"
			lines = []string{
				"Press a to add an RSS or Atom feed URL.",
				"",
				"Articles are fetched here, rendered as a PDF with pandoc,",
				"and opened in zathura.",
				"",
				"Feeds are saved on your Nightstand server.",
			}
		} else if a.feedFilter != "" {
			heading = "No articles match"
			lines = []string{"Press Esc to clear the filter."}
		} else {
			heading = "No articles loaded"
			lines = []string{"Press r to refresh your feeds."}
		}
	}
	block := append([]string{""}, heading)
	block = append(block, "")
	block = append(block, lines...)
	start := y + (h-len(block))/3
	if start < y+1 {
		start = y + 1
	}
	for i, line := range block {
		if start+i >= y+h {
			break
		}
		if i == 1 {
			c.write(x+1, start+i, w-2, truncateRunes(line, w-2), th.style(th.primary, th.surface).Bold(true))
		} else {
			c.write(x+1, start+i, w-2, truncateRunes(line, w-2), th.style(th.muted, th.surface))
		}
	}
}

func (a *App) drawDetailHint(c *canvas, x, y, w, h int) {
	th := c.th
	if h < 2 {
		return
	}
	hintY := y + h - 1
	c.fill(x, hintY, w, 1, th.style(th.primary, th.surfaceAlt))
	hint := a.footerHint()
	c.write(x+1, hintY, w-1, truncateRunes(hint, w-1), th.style(th.primary, th.surfaceAlt))
}

func (a *App) footerHint() string {
	switch a.view {
	case viewBooks:
		if _, ok := a.selectedBook(); ok {
			return "Enter  open in zathura   ·   r  refresh   ·   /  filter"
		}
	case viewSeries:
		if _, ok := a.selectedSeries(); ok {
			return "Enter  view chapters   ·   r  refresh   ·   /  filter"
		}
	case viewChapters:
		if _, ok := a.selectedChapter(); ok {
			return "Enter  bind PDF & open in zathura   ·   Esc  back"
		}
	case viewPapers:
		if _, ok := a.selectedPaper(); ok {
			return "Enter  download PDF & open in zathura   ·   /  new search"
		}
		return "/  search arXiv   ·   Enter  open PDF in zathura"
	case viewFeeds:
		if _, ok := a.selectedPost(); ok {
			return "Enter  render article & open in zathura   ·   a  add feed"
		}
		return "a  add feed URL   ·   r  refresh"
	}
	return ""
}

func (a *App) drawStatus(c *canvas) {
	th := c.th
	y := c.h - 2
	c.fill(0, y, c.w, 1, th.style(th.text, th.surfaceAlt))
	if a.input != nil {
		x := 2
		x += c.write(x, y, c.w-x-2, " "+a.input.label+" › ", th.style(th.accent, th.surfaceAlt).Bold(true))
		x += c.write(x, y, c.w-x-2, string(a.input.value), th.style(th.text, th.surfaceAlt))
		c.write(x, y, 1, "▌", th.style(th.primary, th.surfaceAlt).Bold(true))
		right := "Enter submit  ·  Esc cancel  ·  Ctrl+U clear"
		if x+1+runeLen(right)+2 < c.w {
			c.write(c.w-runeLen(right)-2, y, runeLen(right), right, th.style(th.muted, th.surfaceAlt))
		}
		return
	}
	msg := a.status
	st := th.style(th.muted, th.surfaceAlt)
	if msg == "" {
		msg = "Ready"
	} else if a.errStatus {
		msg = "! " + msg
		st = th.style(th.error, th.surfaceAlt).Bold(true)
	} else if a.busy {
		msg = spinnerFrame(a.tick) + " " + msg
		st = th.style(th.accent, th.surfaceAlt)
	} else {
		st = th.style(th.text, th.surfaceAlt)
	}
	c.write(2, y, c.w-4, msg, st)
}

func (a *App) drawHelp(c *canvas) {
	th := c.th
	y := c.h - 1
	c.fill(0, y, c.w, 1, th.style(th.muted, th.bg))
	if a.input != nil {
		c.write(2, y, c.w-4, "Enter submit   ·   Esc cancel   ·   Ctrl+U clear", th.style(th.muted, th.bg))
		return
	}
	var hints string
	switch a.view {
	case viewBooks:
		hints = "↑↓/jk move   ·   Enter open in zathura   ·   / filter   ·   r refresh   ·   Tab section   ·   1-4 tabs   ·   q quit"
	case viewSeries:
		hints = "↑↓/jk move   ·   Enter chapters   ·   / filter   ·   r refresh   ·   Tab section   ·   1-4 tabs   ·   q quit"
	case viewChapters:
		hints = "↑↓/jk move   ·   Enter open in zathura   ·   Esc back   ·   / filter   ·   r refresh   ·   q quit"
	case viewPapers:
		hints = "↑↓/jk move   ·   Enter open PDF   ·   / search arXiv   ·   r retry   ·   Tab section   ·   1-4 tabs   ·   q quit"
	default:
		hints = "↑↓/jk move   ·   Enter open article   ·   a add feed   ·   / filter   ·   r refresh   ·   Tab section   ·   q quit"
	}
	if a.currentFilter() != "" && a.view != viewPapers {
		hints = "Esc clear filter   ·   " + hints
	}
	c.write(2, y, c.w-4, hints, th.style(th.muted, th.bg))
}

func (b Book) AuthorOrUnknown() string {
	if strings.TrimSpace(b.Author) == "" {
		return "Unknown author"
	}
	return b.Author
}

func titleCase(s string) string {
	s = strings.TrimSpace(s)
	if s == "" {
		return ""
	}
	r := []rune(strings.ToLower(s))
	r[0] = []rune(strings.ToUpper(string(r[0])))[0]
	return string(r)
}

func shortDate(s string) string {
	s = strings.TrimSpace(s)
	if len(s) >= 10 {
		return s[:10]
	}
	return s
}

func shortFeedDate(s string) string {
	s = strings.TrimSpace(s)
	if s == "" {
		return ""
	}
	layouts := []string{
		time.RFC1123Z, time.RFC1123, time.RFC3339, time.RFC822Z, time.RFC822,
		"Mon, 2 Jan 2006 15:04:05 -0700", "2006-01-02T15:04:05Z07:00",
	}
	for _, layout := range layouts {
		if t, err := time.Parse(layout, s); err == nil {
			return t.Format("2 Jan 15:04")
		}
	}
	if len([]rune(s)) > 18 {
		return truncateRunes(s, 18)
	}
	return s
}

func shortURL(s string) string {
	s = strings.TrimPrefix(s, "https://")
	s = strings.TrimPrefix(s, "http://")
	s = strings.TrimPrefix(s, "www.")
	if len([]rune(s)) > 72 {
		return truncateRunes(s, 72)
	}
	return s
}

func seriesTitle(s *MangaSeries) string {
	if s == nil {
		return "—"
	}
	return s.Title
}

// wrapText wraps a string into lines no wider than width cells (rune-based,
// which matches the Latin-heavy book and feed copy this TUI displays).
func wrapText(s string, width int) []string {
	if width <= 0 {
		return nil
	}
	s = strings.TrimSpace(strings.ReplaceAll(s, "\r", ""))
	if s == "" {
		return nil
	}
	var out []string
	for _, para := range strings.Split(s, "\n") {
		para = strings.TrimSpace(para)
		if para == "" {
			out = append(out, "")
			continue
		}
		words := strings.Fields(para)
		line := ""
		for _, word := range words {
			wr := []rune(word)
			for len(wr) > width {
				if line != "" {
					out = append(out, line)
					line = ""
				}
				out = append(out, string(wr[:width]))
				wr = wr[width:]
			}
			word = string(wr)
			if line == "" {
				line = word
				continue
			}
			if runeLen(line)+1+runeLen(word) <= width {
				line += " " + word
			} else {
				out = append(out, line)
				line = word
			}
		}
		if line != "" {
			out = append(out, line)
		}
	}
	return out
}

package api

import (
	"encoding/json"
	"errors"
	"fmt"
	"net/http"
	"strings"

	"nightstand/backend/internal/store"
)

const (
	maxAnchorBytes = 8 << 10
	maxTextBytes   = 4 << 10
)

type highlightJSON struct {
	ID        string          `json:"id"`
	BookID    string          `json:"bookId"`
	Anchor    json.RawMessage `json:"anchor"`
	Text      string          `json:"text"`
	Color     string          `json:"color"`
	Note      string          `json:"note"`
	CreatedAt string          `json:"createdAt"`
	UpdatedAt string          `json:"updatedAt"`
}

func newHighlightJSON(h store.Highlight) highlightJSON {
	return highlightJSON{
		ID:        h.ID,
		BookID:    h.BookID,
		Anchor:    json.RawMessage(h.Anchor),
		Text:      h.Text,
		Color:     h.Color,
		Note:      h.Note,
		CreatedAt: h.CreatedAt.Format("2006-01-02T15:04:05Z07:00"),
		UpdatedAt: h.UpdatedAt.Format("2006-01-02T15:04:05Z07:00"),
	}
}

func (s *Server) listHighlights(w http.ResponseWriter, r *http.Request) {
	book, err := s.store.Get(r.Context(), r.PathValue("id"))
	if err != nil {
		s.fail(w, err)
		return
	}
	highlights, err := s.store.ListHighlights(r.Context(), book.ID)
	if err != nil {
		s.fail(w, err)
		return
	}
	out := make([]highlightJSON, 0, len(highlights))
	for _, h := range highlights {
		out = append(out, newHighlightJSON(h))
	}
	writeJSON(w, http.StatusOK, out)
}

func (s *Server) addHighlight(w http.ResponseWriter, r *http.Request) {
	book, err := s.store.Get(r.Context(), r.PathValue("id"))
	if err != nil {
		s.fail(w, err)
		return
	}
	var body struct {
		Anchor json.RawMessage `json:"anchor"`
		Text   string          `json:"text"`
		Color  string          `json:"color"`
		Note   string          `json:"note"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, maxAnchorBytes+maxTextBytes*2)).Decode(&body); err != nil {
		writeError(w, http.StatusBadRequest, "invalid json body")
		return
	}
	if err := checkAnchor(book.Format, body.Anchor); err != nil {
		writeError(w, http.StatusBadRequest, err.Error())
		return
	}
	if len(body.Text) > maxTextBytes || len(body.Note) > maxTextBytes {
		writeError(w, http.StatusBadRequest, "the highlight's text or note is too long")
		return
	}
	color := body.Color
	if color == "" {
		color = store.Palette[0]
	}
	if !store.ValidColor(color) {
		writeError(w, http.StatusBadRequest, "unknown highlight colour")
		return
	}

	highlight := store.Highlight{
		ID:     randomID(),
		BookID: book.ID,
		Anchor: string(body.Anchor),
		Text:   body.Text,
		Color:  color,
		Note:   body.Note,
	}
	if err := s.store.AddHighlight(r.Context(), &highlight); err != nil {
		s.fail(w, err)
		return
	}
	writeJSON(w, http.StatusCreated, newHighlightJSON(highlight))
}

func (s *Server) updateHighlight(w http.ResponseWriter, r *http.Request) {
	var body struct {
		Color *string `json:"color"`
		Note  *string `json:"note"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, maxTextBytes*2)).Decode(&body); err != nil {
		writeError(w, http.StatusBadRequest, "invalid json body")
		return
	}
	highlight, err := s.store.GetHighlight(r.Context(), r.PathValue("id"))
	if err != nil {
		s.fail(w, err)
		return
	}
	if body.Color != nil {
		if !store.ValidColor(*body.Color) {
			writeError(w, http.StatusBadRequest, "unknown highlight colour")
			return
		}
		highlight.Color = *body.Color
	}
	if body.Note != nil {
		if len(*body.Note) > maxTextBytes {
			writeError(w, http.StatusBadRequest, "the note is too long")
			return
		}
		highlight.Note = *body.Note
	}
	updated, err := s.store.UpdateHighlight(r.Context(), highlight.ID, highlight.Color, highlight.Note)
	if err != nil {
		s.fail(w, err)
		return
	}
	writeJSON(w, http.StatusOK, newHighlightJSON(updated))
}

func (s *Server) deleteHighlight(w http.ResponseWriter, r *http.Request) {
	if err := s.store.DeleteHighlight(r.Context(), r.PathValue("id")); err != nil {
		s.fail(w, err)
		return
	}
	w.WriteHeader(http.StatusNoContent)
}

// checkAnchor holds each format to the shape its reader draws from.
func checkAnchor(format string, raw json.RawMessage) error {
	if len(raw) == 0 || len(raw) > maxAnchorBytes {
		return errors.New("the anchor is missing or too large")
	}
	var anchor map[string]any
	if err := json.Unmarshal(raw, &anchor); err != nil || anchor == nil {
		return errors.New("the anchor must be a json object")
	}
	switch format {
	case "epub":
		cfi, _ := anchor["cfi"].(string)
		if strings.TrimSpace(cfi) == "" {
			return errors.New("an epub highlight needs a cfi range")
		}
		if cfiSpansChapters(cfi) {
			return errors.New("a highlight has to stay inside one chapter")
		}
	case "pdf":
		page, _ := anchor["page"].(float64)
		if page < 1 || page != float64(int(page)) {
			return errors.New("a pdf highlight needs a page number")
		}
		rects, _ := anchor["rects"].([]any)
		if len(rects) == 0 {
			return errors.New("a pdf highlight needs the rectangles it covers")
		}
		for _, value := range rects {
			rect, _ := value.([]any)
			if len(rect) != 4 {
				return fmt.Errorf("rectangle %v needs four numbers", value)
			}
			for _, coordinate := range rect {
				if _, ok := coordinate.(float64); !ok {
					return errors.New("rectangle coordinates must be numbers")
				}
			}
		}
	}
	return nil
}

// cfiSpansChapters reports whether a CFI range's two ends sit in different
// documents, which is what dragging a selection across a page turn into the
// next spine item produces. A range is either "start,end" or, when the two ends
// share a parent, "parent,start,end".
func cfiSpansChapters(cfi string) bool {
	inner, ok := strings.CutPrefix(strings.TrimSpace(cfi), "epubcfi(")
	if !ok {
		return false
	}
	inner = strings.TrimSuffix(inner, ")")
	parts := splitCFIParts(inner)
	switch len(parts) {
	case 2:
		return cfiDocument(parts[0]) != cfiDocument(parts[1])
	case 3:
		return cfiDocument(parts[1]) != cfiDocument(parts[2])
	}
	return false
}

func splitCFIParts(s string) []string {
	var parts []string
	depth, from := 0, 0
	for i, r := range s {
		switch r {
		case '[', '(':
			depth++
		case ']', ')':
			depth--
		case ',':
			if depth == 0 {
				parts = append(parts, s[from:i])
				from = i + 1
			}
		}
	}
	return append(parts, s[from:])
}

// cfiDocument is the path of the spine item an end sits in: what precedes the
// "!" indirection, or the character offset's parent when there is none.
func cfiDocument(path string) string {
	if i := strings.Index(path, "!"); i >= 0 {
		return path[:i]
	}
	if i := strings.LastIndex(path, ":"); i >= 0 {
		return path[:i]
	}
	return path
}

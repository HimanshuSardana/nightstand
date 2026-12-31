package api

import (
	"net/http"
	"testing"
)

func TestStatsSyncMergesDeltasAndPersists(t *testing.T) {
	srv, _ := newTestServer(t)

	first := map[string]any{
		"books": map[string]any{
			"days": map[string]any{
				"20000": map[string]any{"words": 100, "millis": 60000, "sessions": 1},
			},
			"books": map[string]any{
				"b1": map[string]any{
					"title": "Dune", "words": 100, "millis": 60000, "sessions": 1, "lastReadAt": 1000,
				},
			},
			"hours": []int64{0, 0, 0, 0, 0, 0, 0, 0, 5000, 55000, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0},
		},
		"manga": map[string]any{
			"days": map[string]any{
				"20000": map[string]any{"pages": 12, "millis": 30000, "sessions": 1, "chapters": 0},
			},
			"series": map[string]any{
				"s1": map[string]any{
					"title": "Berserk", "pages": 12, "millis": 30000, "sessions": 1,
					"chapters": 0, "chapterCount": 100, "lastReadAt": 1000,
				},
			},
			"chapterFurthest":   map[string]any{"c1": 12},
			"completedChapters": []string{"c1"},
			"hours":             []int64{0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 30000, 0},
		},
	}
	res := do(t, http.MethodPost, srv.URL+"/api/stats/sync", first)
	if res.StatusCode != http.StatusOK {
		t.Fatalf("first sync status = %d", res.StatusCode)
	}
	var out statsResponse
	decodeJSON(t, res.Body, &out)
	closeBody(t, res)
	if out.Books.Days["20000"].Words != 100 || out.Books.Books["b1"].Title != "Dune" {
		t.Errorf("first books merge = %+v", out.Books)
	}
	if out.Manga.Days["20000"].Pages != 12 || out.Manga.ChapterFurthest["c1"] != 12 {
		t.Errorf("first manga merge = %+v", out.Manga)
	}
	if len(out.Manga.CompletedChapters) != 1 || out.Manga.CompletedChapters[0] != "c1" {
		t.Errorf("completed chapters = %v", out.Manga.CompletedChapters)
	}

	second := map[string]any{
		"books": map[string]any{
			"days": map[string]any{
				"20000": map[string]any{"words": 50, "millis": 15000, "sessions": 0},
				"20001": map[string]any{"words": 25, "millis": 5000, "sessions": 1},
			},
			"books": map[string]any{
				"b1": map[string]any{
					"title": "Dune", "words": 75, "millis": 15000, "sessions": 0, "lastReadAt": 500,
				},
			},
		},
		"manga": map[string]any{
			"days": map[string]any{
				"20000": map[string]any{"pages": 3, "millis": 10000, "sessions": 0, "chapters": 1},
			},
			"series": map[string]any{
				"s1": map[string]any{
					"title": "Berserk", "pages": 3, "millis": 10000, "sessions": 0,
					"chapters": 1, "chapterCount": 120, "lastReadAt": 3000,
				},
			},
			"chapterFurthest":   map[string]any{"c1": 5, "c2": 8},
			"completedChapters": []string{"c2"},
		},
	}
	res = do(t, http.MethodPost, srv.URL+"/api/stats/sync", second)
	if res.StatusCode != http.StatusOK {
		t.Fatalf("second sync status = %d", res.StatusCode)
	}
	decodeJSON(t, res.Body, &out)
	closeBody(t, res)
	if out.Books.Days["20000"].Words != 150 || out.Books.Days["20001"].Words != 25 {
		t.Errorf("second books days = %+v", out.Books.Days)
	}
	if out.Books.Books["b1"].Words != 175 || out.Books.Books["b1"].LastReadAt != 1000 {
		t.Errorf("second book entry = %+v", out.Books.Books["b1"])
	}
	if out.Books.Hours[8] != 5000 || out.Books.Hours[9] != 55000 {
		t.Errorf("second book hours = %v", out.Books.Hours)
	}
	if out.Manga.Days["20000"].Pages != 15 || out.Manga.Days["20000"].Chapters != 1 {
		t.Errorf("second manga days = %+v", out.Manga.Days)
	}
	if out.Manga.Series["s1"].Pages != 15 || out.Manga.Series["s1"].Chapters != 1 {
		t.Errorf("second series = %+v", out.Manga.Series["s1"])
	}
	if out.Manga.ChapterFurthest["c1"] != 12 || out.Manga.ChapterFurthest["c2"] != 8 {
		t.Errorf("furthest = %v", out.Manga.ChapterFurthest)
	}
	if len(out.Manga.CompletedChapters) != 2 {
		t.Errorf("completed = %v", out.Manga.CompletedChapters)
	}

	res = do(t, http.MethodGet, srv.URL+"/api/stats", nil)
	var fetched statsResponse
	decodeJSON(t, res.Body, &fetched)
	closeBody(t, res)
	if fetched.Books.Days["20000"].Words != 150 || fetched.Manga.Series["s1"].Pages != 15 {
		t.Errorf("GET stats = %+v", fetched)
	}
}

func TestStatsSyncRejectsNegativeValues(t *testing.T) {
	srv, _ := newTestServer(t)
	res := do(t, http.MethodPost, srv.URL+"/api/stats/sync", map[string]any{
		"books": map[string]any{
			"days": map[string]any{
				"20000": map[string]any{"words": -1},
			},
		},
	})
	if res.StatusCode != http.StatusBadRequest {
		t.Fatalf("negative words status = %d, want 400", res.StatusCode)
	}
	closeBody(t, res)
}

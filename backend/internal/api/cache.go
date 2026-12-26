package api

import (
	"bytes"
	"net/http"
	"strconv"
	"sync"
)

const (
	maxCacheEntries       = 512
	maxCachedResponseSize = 8 << 20
)

type cacheEntry struct {
	version       uint64
	body          []byte
	contentLength string
}

// responseCache keeps encoded JSON for read-heavy endpoints. Entries are tied
// to the store version, so any write anywhere invalidates them automatically.
type responseCache struct {
	mu      sync.RWMutex
	entries map[string]cacheEntry
}

func newResponseCache() *responseCache {
	return &responseCache{entries: make(map[string]cacheEntry)}
}

func (c *responseCache) get(key string, version uint64) (cacheEntry, bool) {
	c.mu.RLock()
	entry, ok := c.entries[key]
	c.mu.RUnlock()
	if !ok || entry.version != version {
		return cacheEntry{}, false
	}
	return entry, true
}

func (c *responseCache) put(key string, version uint64, body []byte) {
	c.mu.Lock()
	if len(c.entries) >= maxCacheEntries {
		c.entries = make(map[string]cacheEntry)
	}
	c.entries[key] = cacheEntry{version: version, body: body, contentLength: strconv.Itoa(len(body))}
	c.mu.Unlock()
}

// cachingWriter forwards the response to the client while keeping a copy so
// the response can be cached without buffering or writing it twice.
type cachingWriter struct {
	w      http.ResponseWriter
	body   bytes.Buffer
	status int
	tooBig bool
}

func newCachingWriter(w http.ResponseWriter) *cachingWriter {
	return &cachingWriter{w: w}
}

func (w *cachingWriter) Header() http.Header { return w.w.Header() }

func (w *cachingWriter) WriteHeader(status int) {
	if w.status == 0 {
		w.status = status
	}
	w.w.WriteHeader(status)
}

func (w *cachingWriter) Write(p []byte) (int, error) {
	if w.status == 0 {
		w.status = http.StatusOK
	}
	n, err := w.w.Write(p)
	if w.status == http.StatusOK && n > 0 && !w.tooBig {
		if w.body.Len()+n > maxCachedResponseSize {
			w.tooBig = true
			w.body = bytes.Buffer{}
		} else {
			_, _ = w.body.Write(p[:n])
		}
	}
	return n, err
}

// cached serves repeat GETs of JSON metadata from memory until a write in the
// named store domain changes that domain's version.
func (s *Server) cached(domain string, h http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		key := r.URL.RequestURI()
		before := s.store.Version(domain)
		if entry, ok := s.cache.get(key, before); ok {
			w.Header().Set("Content-Type", "application/json; charset=utf-8")
			w.Header().Set("Content-Length", entry.contentLength)
			w.WriteHeader(http.StatusOK)
			_, _ = w.Write(entry.body)
			return
		}

		cw := newCachingWriter(w)
		h(cw, r)
		if cw.status == http.StatusOK && !cw.tooBig && s.store.Version(domain) == before {
			s.cache.put(key, before, cw.body.Bytes())
		}
	}
}

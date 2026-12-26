package api

import (
	"context"
	"crypto/sha256"
	"encoding/hex"
	"log"
	"net/http"
	"os"
	"path/filepath"
	"sort"
	"strings"
	"sync"

	"nightstand/backend/internal/cache"
)

type imageEntry struct {
	data        []byte
	contentType string
}

// imageCache stores proxied manga page images on disk, with a single
// in-flight fetch per URL. The upstream image is immutable, so entries have no
// TTL and are only evicted by the size cap.
type imageCache struct {
	dir      string
	maxBytes int64

	mu    sync.Mutex
	group cache.Group[imageEntry]
}

func newImageCache(dir string) *imageCache {
	return &imageCache{dir: dir, maxBytes: 64 << 20}
}

func imageCacheKey(raw string) string {
	sum := sha256.Sum256([]byte(raw))
	return hex.EncodeToString(sum[:])
}

func (c *imageCache) get(ctx context.Context, rawURL string, fetch func(context.Context) (imageEntry, error)) (imageEntry, error) {
	return c.group.Do(ctx, rawURL, func(ctx context.Context) (imageEntry, error) {
		if entry, ok := c.read(rawURL); ok {
			return entry, nil
		}
		entry, err := fetch(ctx)
		if err != nil {
			return imageEntry{}, err
		}
		c.write(rawURL, entry)
		return entry, nil
	})
}

func (c *imageCache) paths(rawURL string) (string, string) {
	key := imageCacheKey(rawURL)
	return filepath.Join(c.dir, key+".bin"), filepath.Join(c.dir, key+".type")
}

func (c *imageCache) read(rawURL string) (imageEntry, bool) {
	binPath, typePath := c.paths(rawURL)
	data, err := os.ReadFile(binPath)
	if err != nil {
		return imageEntry{}, false
	}
	contentType := "image/jpeg"
	if rawType, err := os.ReadFile(typePath); err == nil && strings.TrimSpace(string(rawType)) != "" {
		contentType = strings.TrimSpace(string(rawType))
	} else if len(data) > 0 {
		contentType = http.DetectContentType(data)
	}
	return imageEntry{data: data, contentType: contentType}, true
}

func (c *imageCache) write(rawURL string, entry imageEntry) {
	c.mu.Lock()
	defer c.mu.Unlock()
	if err := os.MkdirAll(c.dir, 0o755); err != nil {
		log.Printf("image cache mkdir: %v", err)
		return
	}
	binPath, typePath := c.paths(rawURL)
	if !writeFileAtomic(binPath, entry.data) || !writeFileAtomic(typePath, []byte(entry.contentType)) {
		return
	}
	c.evictLocked()
}

func writeFileAtomic(path string, data []byte) bool {
	dir := filepath.Dir(path)
	tmp, err := os.CreateTemp(dir, "img-*")
	if err != nil {
		log.Printf("image cache temp: %v", err)
		return false
	}
	name := tmp.Name()
	ok := false
	defer func() {
		_ = tmp.Close()
		if !ok {
			_ = os.Remove(name)
		}
	}()
	if _, err := tmp.Write(data); err != nil {
		return false
	}
	if err := tmp.Close(); err != nil {
		return false
	}
	if err := os.Rename(name, path); err != nil {
		return false
	}
	ok = true
	return true
}

func (c *imageCache) evictLocked() {
	entries, err := os.ReadDir(c.dir)
	if err != nil {
		return
	}
	type fileInfo struct {
		path string
		size int64
		mod  int64
		key  string
	}
	var (
		files []fileInfo
		total int64
	)
	for _, de := range entries {
		if de.IsDir() || !strings.HasSuffix(de.Name(), ".bin") {
			continue
		}
		info, err := de.Info()
		if err != nil {
			continue
		}
		key := strings.TrimSuffix(de.Name(), ".bin")
		total += info.Size()
		if typeInfo, err := os.Stat(filepath.Join(c.dir, key+".type")); err == nil {
			total += typeInfo.Size()
		}
		files = append(files, fileInfo{
			path: filepath.Join(c.dir, de.Name()),
			size: info.Size(),
			mod:  info.ModTime().UnixNano(),
			key:  key,
		})
	}
	if total <= c.maxBytes {
		return
	}
	sort.Slice(files, func(i, j int) bool { return files[i].mod < files[j].mod })
	for _, f := range files {
		if total <= c.maxBytes {
			break
		}
		_ = os.Remove(f.path)
		_ = os.Remove(filepath.Join(c.dir, f.key+".type"))
		total -= f.size
	}
}

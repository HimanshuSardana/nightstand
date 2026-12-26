package cache

import (
	"context"
	"sync"
	"time"
)

type entry[V any] struct {
	value   V
	expires time.Time
	at      time.Time
}

// Cache is a bounded in-memory map whose entries expire after a fixed TTL.
// It is safe for concurrent use.
type Cache[V any] struct {
	ttl     time.Duration
	max     int
	mu      sync.Mutex
	entries map[string]entry[V]
	group   Group[V]
}

func New[V any](ttl time.Duration, max int) *Cache[V] {
	if max <= 0 {
		max = 256
	}
	return &Cache[V]{ttl: ttl, max: max, entries: make(map[string]entry[V])}
}

func (c *Cache[V]) Get(key string) (V, bool) {
	now := time.Now()
	c.mu.Lock()
	e, ok := c.entries[key]
	if ok && now.Before(e.expires) {
		c.mu.Unlock()
		return e.value, true
	}
	if ok {
		delete(c.entries, key)
	}
	c.mu.Unlock()
	var zero V
	return zero, false
}

func (c *Cache[V]) Set(key string, value V) {
	now := time.Now()
	c.mu.Lock()
	if _, exists := c.entries[key]; !exists && len(c.entries) >= c.max {
		c.evictLocked(now)
	}
	c.entries[key] = entry[V]{value: value, expires: now.Add(c.ttl), at: now}
	c.mu.Unlock()
}

func (c *Cache[V]) evictLocked(now time.Time) {
	for k, e := range c.entries {
		if !now.Before(e.expires) {
			delete(c.entries, k)
		}
	}
	if len(c.entries) < c.max {
		return
	}
	var oldestKey string
	var oldest time.Time
	for k, e := range c.entries {
		if oldestKey == "" || e.at.Before(oldest) {
			oldestKey, oldest = k, e.at
		}
	}
	if oldestKey != "" {
		delete(c.entries, oldestKey)
	}
}

// GetOrLoad returns a cached value or loads it once for all concurrent callers.
// Failed loads are not cached.
func (c *Cache[V]) GetOrLoad(ctx context.Context, key string, load func(context.Context) (V, error)) (V, error) {
	if value, ok := c.Get(key); ok {
		return value, nil
	}
	return c.group.Do(ctx, key, func(ctx context.Context) (V, error) {
		if value, ok := c.Get(key); ok {
			return value, nil
		}
		value, err := load(ctx)
		if err == nil {
			c.Set(key, value)
		}
		return value, err
	})
}

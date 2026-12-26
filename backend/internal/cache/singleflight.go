// Package cache provides bounded TTL caches and request coalescing.
package cache

import (
	"context"
	"sync"
)

type call[V any] struct {
	done  chan struct{}
	value V
	err   error
}

// Group runs at most one call per key at a time; concurrent callers wait for
// the in-flight result instead of repeating the work.
type Group[V any] struct {
	mu    sync.Mutex
	calls map[string]*call[V]
}

func (g *Group[V]) Do(ctx context.Context, key string, fn func(context.Context) (V, error)) (V, error) {
	g.mu.Lock()
	if g.calls == nil {
		g.calls = make(map[string]*call[V])
	}
	if c, ok := g.calls[key]; ok {
		g.mu.Unlock()
		select {
		case <-c.done:
			return c.value, c.err
		case <-ctx.Done():
			var zero V
			return zero, ctx.Err()
		}
	}
	c := &call[V]{done: make(chan struct{})}
	g.calls[key] = c
	g.mu.Unlock()

	c.value, c.err = fn(ctx)
	close(c.done)
	g.mu.Lock()
	delete(g.calls, key)
	g.mu.Unlock()
	return c.value, c.err
}

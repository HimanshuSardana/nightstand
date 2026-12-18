package main

import (
	"flag"
	"fmt"
	"os"
	"path/filepath"
	"time"

	"github.com/gdamore/tcell/v2"
)

func envOr(key, fallback string) string {
	if v := os.Getenv(key); v != "" {
		return v
	}
	return fallback
}

func resolveServerURL(flagValue string, cfg Config) string {
	if flagValue != "" {
		return flagValue
	}
	if env := os.Getenv("NIGHTSTAND_URL"); env != "" {
		return env
	}
	if cfg.ServerURL != "" {
		return cfg.ServerURL
	}
	return defaultServerURL()
}

func main() {
	defaultConfig := filepath.Join(defaultConfigDir(), "config.json")
	defaultCache := defaultCacheDir()
	defaultZathura := envOr("NIGHTSTAND_ZATHURA", "zathura")

	serverFlag := flag.String("server", "", "Nightstand server URL (default: $NIGHTSTAND_URL, config, or http://127.0.0.1:8000)")
	configFlag := flag.String("config", defaultConfig, "path to the TUI config file")
	cacheFlag := flag.String("cache", defaultCache, "directory for downloaded books, chapters, papers, and articles")
	zathuraFlag := flag.String("zathura", defaultZathura, "zathura executable (default: $NIGHTSTAND_ZATHURA or zathura)")
	flag.Usage = func() {
		fmt.Fprintf(flag.CommandLine.Output(), "nightstand-tui — a terminal reader that hands EPUB, PDF, manga, papers, and feed articles to zathura\n\n")
		fmt.Fprintf(flag.CommandLine.Output(), "Usage: %s [flags]\n\n", os.Args[0])
		flag.PrintDefaults()
	}
	flag.Parse()

	cfg, err := loadConfig(*configFlag)
	if err != nil {
		fmt.Fprintln(os.Stderr, "nightstand-tui:", err)
		os.Exit(1)
	}
	serverURL := resolveServerURL(*serverFlag, cfg)
	client := NewClient(serverURL)

	screen, err := tcell.NewScreen()
	if err != nil {
		fmt.Fprintln(os.Stderr, "nightstand-tui: cannot open terminal:", err)
		os.Exit(1)
	}
	if err := screen.Init(); err != nil {
		fmt.Fprintln(os.Stderr, "nightstand-tui: cannot initialise terminal:", err)
		os.Exit(1)
	}
	app := NewApp(client, cfg, *configFlag, *cacheFlag, *zathuraFlag)
	app.screen = screen
	defer func() {
		close(app.done)
		screen.Fini()
	}()

	eventCh := make(chan tcell.Event, 32)
	go func() {
		for {
			ev := screen.PollEvent()
			if ev == nil {
				return
			}
			select {
			case eventCh <- ev:
			case <-app.done:
				return
			}
		}
	}()

	app.start()
	app.draw()

	ticker := time.NewTicker(110 * time.Millisecond)
	defer ticker.Stop()

	for {
		select {
		case ev := <-eventCh:
			switch e := ev.(type) {
			case *tcell.EventResize:
				screen.Sync()
				app.draw()
			case *tcell.EventKey:
				if !app.handleKey(e) {
					return
				}
				app.draw()
			}
		case fn := <-app.updates:
			if fn != nil {
				fn()
			}
			app.draw()
		case <-ticker.C:
			if app.busy {
				app.tick++
				app.draw()
			}
		}
	}
}

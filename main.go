package main

import (
	"context"
	"embed"
	"errors"
	"flag"
	"io/fs"
	"log"
	"net/http"
	"os"
	"os/signal"
	"syscall"
	"time"

	"nightstand/internal/api"
	"nightstand/internal/store"
)

//go:embed all:web
var embeddedWeb embed.FS

func main() {
	addr := flag.String("addr", ":8000", "address to listen on")
	dataDir := flag.String("data", "./data", "directory for the database and book files")
	maxUploadMB := flag.Int64("max-upload-mb", 200, "maximum upload size in megabytes")
	flag.Parse()

	web, err := fs.Sub(embeddedWeb, "web")
	if err != nil {
		log.Fatal(err)
	}
	st, err := store.Open(*dataDir)
	if err != nil {
		log.Fatalf("open store: %v", err)
	}
	defer func() { _ = st.Close() }()

	srv := &http.Server{
		Addr:              *addr,
		Handler:           api.New(st, web, *maxUploadMB<<20),
		ReadHeaderTimeout: 10 * time.Second,
	}

	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()

	go func() {
		log.Printf("nightstand listening on http://localhost%s", *addr)
		if err := srv.ListenAndServe(); err != nil && !errors.Is(err, http.ErrServerClosed) {
			log.Fatalf("listen: %v", err)
		}
	}()

	<-ctx.Done()
	shutdownCtx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	if err := srv.Shutdown(shutdownCtx); err != nil {
		log.Printf("shutdown: %v", err)
	}
}

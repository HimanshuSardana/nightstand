package main

import (
	"context"
	"errors"
	"flag"
	"io/fs"
	"log"
	"net/http"
	"os"
	"os/signal"
	"path/filepath"
	"syscall"
	"time"

	"nightstand/internal/api"
	"nightstand/internal/store"
	"nightstand/internal/web"
)

func envDefaults() (addr, data, db string) {
	port := os.Getenv("PORT")
	if port == "" {
		port = "8000"
	}
	addr = ":" + port
	data = "./data"
	if db = os.Getenv("DB"); db != "" {
		data = filepath.Dir(db)
	}
	if v := os.Getenv("NIGHTSTAND_ADDR"); v != "" {
		addr = v
	}
	if v := os.Getenv("NIGHTSTAND_DATA"); v != "" {
		data = v
	}
	return addr, data, db
}

func main() {
	// PORT and DB are what a test harness (Exact's) hands a server; the flags win
	// when a person names them.
	defAddr, defData, defDB := envDefaults()
	addr := flag.String("addr", defAddr, "address to listen on")
	dataDir := flag.String("data", defData, "directory for the database and book files")
	dbPath := flag.String("db", defDB, "sqlite database file (default <data>/nightstand.db)")
	maxUploadMB := flag.Int64("max-upload-mb", 200, "maximum upload size in megabytes")
	flag.Parse()

	assets, err := fs.Sub(web.Assets, "assets")
	if err != nil {
		log.Fatal(err)
	}
	st, err := store.OpenPath(*dataDir, *dbPath)
	if err != nil {
		log.Fatalf("open store: %v", err)
	}
	defer func() { _ = st.Close() }()

	srv := &http.Server{
		Addr:              *addr,
		Handler:           api.New(st, assets, *maxUploadMB<<20),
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

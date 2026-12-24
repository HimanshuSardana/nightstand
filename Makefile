BIN := nightstand

.PHONY: build test release tui bench

# Debuggable: keep the symbols, since pprof and panic traces read them.
build:
	CGO_ENABLED=0 go build -trimpath -o $(BIN) ./backend

test:
	go test ./...

bench:
	go test ./backend/internal/api -run '^$$' -bench . -benchmem -cpu=1 -count=3

# Stripped, then UPX-packed: 13.6 MB down to about 4.4 MB, at the cost of
# ~20 MB resident instead of 13 MB and a `go version -m` that no longer reads
# the shipped file (unpack it with `upx -d` first).
release:
	CGO_ENABLED=0 go build -trimpath -ldflags="-s -w" -o $(BIN) ./backend
	upx -9 --lzma -q $(BIN)

tui:
	go build -o $(BIN)-tui ./tui

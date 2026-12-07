// Package frontend embeds the static app the api serves: the library page, the
// PDF and EPUB readers, and the vendored pdf.js and epub.js builds.
package frontend

import "embed"

//go:embed index.html app.js app.css reader.html reader.js highlights.js style.css vendor
var Assets embed.FS

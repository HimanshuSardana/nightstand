// Package web embeds the static files the server serves: the pdf.js page the
// app opens in a frame, and the pdf.js build it loads.
package web

import "embed"

//go:embed all:assets
var Assets embed.FS

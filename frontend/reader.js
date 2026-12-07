import { createHighlight, listHighlights, openPanel, openSheet, showToast, tint } from "./highlights.js";

const bookId = new URLSearchParams(location.search).get("id");
const viewer = document.querySelector("#viewer");
const titleEl = document.querySelector("#title");
const posEl = document.querySelector("#pos");
const progressEl = document.querySelector("#progress");
const prevBtn = document.querySelector("#prev");
const nextBtn = document.querySelector("#next");
const tocBtn = document.querySelector("#toc-toggle");
const highlightsBtn = document.querySelector("#highlights");
const prefersDark = window.matchMedia("(prefers-color-scheme: dark)");

let book = null;
let highlights = [];
let pendingProgress = null;
let saveTimer = 0;
let goPrev = () => {};
let goNext = () => {};
// Set by whichever renderer is open: where a highlight lives, and how to redraw
// or erase its mark when it changes.
const hooks = { jump: () => {}, redraw: () => {}, undraw: () => {} };

async function flushProgress() {
  clearTimeout(saveTimer);
  const body = pendingProgress;
  pendingProgress = null;
  if (!body || !bookId) return;
  try {
    await fetch(`/api/books/${encodeURIComponent(bookId)}/progress`, {
      method: "PUT",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(body),
      keepalive: true,
    });
  } catch (err) {
    console.warn("could not save reading progress", err);
  }
}

function notifyShell(percent) {
  if (window === window.parent || !bookId) return;
  window.parent.postMessage({ source: "nightstand-reader", bookId, percent }, "*");
}

function saveProgress(location, percent) {
  pendingProgress = { location, percent };
  progressEl.value = percent || 0;
  notifyShell(percent);
  clearTimeout(saveTimer);
  saveTimer = setTimeout(flushProgress, 800);
}

function fail(message) {
  viewer.replaceChildren(Object.assign(document.createElement("p"), { className: "note", textContent: message }));
  titleEl.textContent = "nightstand";
}

function setPosition(label, percent) {
  posEl.textContent = label;
  progressEl.value = Math.max(0, Math.min(1, percent || 0));
}

function highlightByID(id) {
  return highlights.find((h) => h.id === id);
}

function editHighlight(highlight) {
  openSheet(highlight, {
    onChange: (updated) => {
      const index = highlights.findIndex((h) => h.id === updated.id);
      if (index >= 0) highlights[index] = updated;
      hooks.redraw(updated);
    },
    onDelete: (deleted) => {
      highlights = highlights.filter((h) => h.id !== deleted.id);
      hooks.undraw(deleted);
    },
  });
}

prevBtn.addEventListener("click", () => goPrev());
nextBtn.addEventListener("click", () => goNext());
highlightsBtn.addEventListener("click", () => {
  openPanel(highlights, {
    onJump: (highlight) => hooks.jump(highlight),
    onDelete: (deleted) => {
      highlights = highlights.filter((h) => h.id !== deleted.id);
      hooks.undraw(deleted);
    },
  });
});
document.addEventListener("keydown", (event) => {
  if (event.target.closest("input, textarea, select")) return;
  if (event.key === "ArrowLeft" || event.key === "PageUp") goPrev();
  if (event.key === "ArrowRight" || event.key === "PageDown" || event.key === " ") {
    event.preventDefault();
    goNext();
  }
});
document.addEventListener("visibilitychange", () => {
  if (document.hidden) flushProgress();
});
window.addEventListener("pagehide", flushProgress);

function savedLocation() {
  return book?.progress?.location ?? null;
}

// Page anchors are rectangles as fractions of the page, so they survive a
// resize or a different zoom.
function clampRect([x, y, width, height]) {
  const left = Math.min(Math.max(x, 0), 1);
  const top = Math.min(Math.max(y, 0), 1);
  return [
    left,
    top,
    Math.min(Math.max(width, 0.001), 1 - left),
    Math.min(Math.max(height, 0.001), 1 - top),
  ];
}

async function openPDF(pdfjsLib) {
  pdfjsLib.GlobalWorkerOptions.workerSrc = "/vendor/pdfjs/pdf.worker.min.mjs";
  const doc = await pdfjsLib.getDocument({ url: book.fileUrl, isEvalSupported: false }).promise;
  const startPage = Math.min(Math.max(Number(savedLocation()?.page) || 1, 1), doc.numPages);
  let page = startPage;
  let renderToken = 0;

  const pageEl = document.createElement("div");
  pageEl.className = "pdf-page";
  const canvas = document.createElement("canvas");
  const textLayerEl = document.createElement("div");
  textLayerEl.className = "textLayer";
  const hlLayerEl = document.createElement("div");
  hlLayerEl.className = "hl-layer";
  pageEl.append(canvas, hlLayerEl, textLayerEl);
  viewer.replaceChildren(pageEl);

  const ctx = canvas.getContext("2d");

  // Renders are serialized: pdf.js forbids drawing to a canvas that is still
  // busy, and the token drops pages that were turned past while queued.
  let queue = Promise.resolve();

  function render() {
    const token = ++renderToken;
    queue = queue.then(() => renderNow(token));
    return queue;
  }

  function drawHighlights() {
    hlLayerEl.replaceChildren();
    for (const highlight of highlights) {
      if (highlight.anchor?.page !== page) continue;
      for (const raw of highlight.anchor.rects || []) {
        const rect = clampRect(raw);
        const mark = document.createElement("button");
        mark.type = "button";
        mark.className = "hl";
        mark.style.left = `${rect[0] * 100}%`;
        mark.style.top = `${rect[1] * 100}%`;
        mark.style.width = `${rect[2] * 100}%`;
        mark.style.height = `${rect[3] * 100}%`;
        mark.style.background = tint(highlight.color);
        mark.setAttribute("aria-label", `Highlight: ${highlight.text || ""}`);
        mark.addEventListener("click", () => editHighlight(highlight));
        hlLayerEl.append(mark);
      }
    }
  }

  async function renderNow(token) {
    if (token !== renderToken) return;
    const pdfPage = await doc.getPage(page);
    if (token !== renderToken) return;
    const unscaled = pdfPage.getViewport({ scale: 1 });
    const availableWidth = Math.max(viewer.clientWidth - 32, 240);
    const availableHeight = Math.max(viewer.clientHeight - 32, 240);
    let scale = Math.min(availableWidth / unscaled.width, availableHeight / unscaled.height, 2.5);
    if (scale < 0.5) scale = Math.min(availableWidth / unscaled.width, 2.5);
    const viewport = pdfPage.getViewport({ scale });
    const dpr = Math.min(window.devicePixelRatio || 1, 2);
    canvas.width = Math.floor(viewport.width * dpr);
    canvas.height = Math.floor(viewport.height * dpr);
    canvas.style.width = `${Math.floor(viewport.width)}px`;
    pageEl.style.width = `${Math.floor(viewport.width)}px`;
    pageEl.style.height = `${Math.floor(viewport.height)}px`;
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    await pdfPage.render({ canvasContext: ctx, viewport }).promise;
    if (token !== renderToken) return;

    // The text layer is what makes the page selectable: transparent spans laid
    // exactly over the canvas.
    textLayerEl.replaceChildren();
    textLayerEl.style.setProperty("--scale-factor", String(viewport.scale));
    try {
      const layer = new pdfjsLib.TextLayer({
        textContentSource: await pdfPage.getTextContent(),
        container: textLayerEl,
        viewport,
      });
      await layer.render();
    } catch (err) {
      console.warn("no text layer for this page", err);
    }
    if (token !== renderToken) return;

    drawHighlights();
    const percent = page / doc.numPages;
    setPosition(`${page} / ${doc.numPages}`, percent);
    saveProgress({ page }, percent);
  }

  function turn(delta) {
    const target = Math.min(Math.max(page + delta, 1), doc.numPages);
    if (target === page) return;
    page = target;
    viewer.scrollTop = 0;
    render();
  }

  // Selecting text in the layer stores a highlight straight away, in yellow.
  pageEl.addEventListener("mouseup", async () => {
    await new Promise((resolve) => setTimeout(resolve, 0));
    const selection = window.getSelection();
    if (!selection || selection.isCollapsed || !selection.rangeCount) return;
    const range = selection.getRangeAt(0);
    if (!textLayerEl.contains(range.startContainer) || !textLayerEl.contains(range.endContainer)) return;
    const text = selection.toString().replace(/\s+/g, " ").trim();
    if (!text) return;
    const box = pageEl.getBoundingClientRect();
    const rects = [];
    for (const rect of range.getClientRects()) {
      if (rect.width < 1 || rect.height < 1) continue;
      if (rect.bottom < box.top || rect.top > box.bottom) continue;
      rects.push(clampRect([
        (rect.left - box.left) / box.width,
        (rect.top - box.top) / box.height,
        rect.width / box.width,
        rect.height / box.height,
      ]));
    }
    if (!rects.length) return;
    try {
      const created = await createHighlight(bookId, { page, rects }, text);
      highlights.push(created);
      drawHighlights();
      selection.removeAllRanges();
    } catch (err) {
      showToast(err.message);
    }
  });

  hooks.jump = (highlight) => {
    const target = Number(highlight.anchor?.page);
    if (!target || target === page) return;
    page = Math.min(Math.max(target, 1), doc.numPages);
    render();
  };
  hooks.redraw = () => drawHighlights();
  hooks.undraw = () => drawHighlights();

  goPrev = () => turn(-1);
  goNext = () => turn(1);

  let resizeTimer = 0;
  window.addEventListener("resize", () => {
    clearTimeout(resizeTimer);
    resizeTimer = setTimeout(render, 150);
  });

  await render();
}

async function openEPUB() {
  const column = document.createElement("div");
  column.className = "epub-page";
  viewer.replaceChildren(column);
  const epubBook = window.ePub(book.fileUrl);
  const rendition = epubBook.renderTo(column, {
    width: "100%",
    height: "100%",
    flow: "paginated",
    spread: "none",
    allowScriptedContent: false,
  });

  // A book ships its own colours; keep them legible on this host's page.
  const dark = prefersDark.matches;
  rendition.themes.register("nightstand", {
    body: { color: dark ? "#ebe6d9" : "#211f1b", background: "transparent" },
    a: { color: dark ? "#d98a6c" : "#9a3f2b" },
    "h1, h2, h3, h4, h5, h6": { color: dark ? "#f4efe3" : "#17150f" },
  });
  rendition.themes.select("nightstand");

  // epub.js draws a mark on a rendered view, so a mark is painted into every
  // view that can resolve its CFI (normally exactly one).
  function views() {
    const list = [];
    rendition.views()?.forEach?.((view) => list.push(view));
    return list;
  }

  function paintInto(view, highlight) {
    const cfi = highlight.anchor?.cfi;
    if (!cfi || !view.contents) return;
    try {
      if (!view.contents.range(cfi)) return;
      view.highlight(cfi, { id: highlight.id }, () => editHighlight(highlight), "nightstand-hl", {
        fill: tint(highlight.color),
        "fill-opacity": "0.35",
        "mix-blend-mode": prefersDark.matches ? "screen" : "multiply",
      });
    } catch (err) {
      console.warn("could not draw highlight", err);
    }
  }

  function paint(highlight) {
    for (const view of views()) paintInto(view, highlight);
  }

  function unpaint(highlight) {
    const cfi = highlight.anchor?.cfi;
    if (!cfi) return;
    for (const view of views()) {
      try {
        view.unhighlight(cfi);
      } catch (err) {
        console.warn("could not remove highlight", err);
      }
    }
  }

  // A section rendered later gets the marks that belong to it, and repainting
  // one that is already drawn replaces it rather than stacking a second copy.
  rendition.hooks.content.register(() => {
    for (const highlight of highlights) {
      if (highlight.anchor?.cfi) unpaint(highlight);
    }
    for (const highlight of highlights) paint(highlight);
  });

  rendition.on("markClicked", (cfiRange, data) => {
    const highlight = highlightByID(data?.id);
    if (highlight) editHighlight(highlight);
  });

  hooks.jump = (highlight) => {
    if (highlight.anchor?.cfi) rendition.display(highlight.anchor.cfi);
  };
  hooks.redraw = (highlight) => {
    unpaint(highlight);
    paint(highlight);
  };
  hooks.undraw = unpaint;

  // A selection is stored as soon as it is made; the server refuses a range
  // that drags into the next chapter.
  rendition.on("selected", async (cfiRange) => {
    const text = (rendition.getRange(cfiRange)?.toString() || "").replace(/\s+/g, " ").trim();
    if (!text) return;
    try {
      const created = await createHighlight(bookId, { cfi: cfiRange }, text);
      highlights.push(created);
      paint(created);
      window.getSelection()?.removeAllRanges();
    } catch (err) {
      showToast(err.message);
    }
  });

  let locationsReady = false;
  let lastLocation = null;

  epubBook.ready
    .then(() => epubBook.locations.generate(1600))
    .then(() => {
      locationsReady = true;
      if (lastLocation) updatePosition(lastLocation);
    })
    .catch(() => {});

  function percentFor(location) {
    const cfi = location?.start?.cfi;
    if (locationsReady && cfi) {
      const percent = epubBook.locations.percentageFromCfi(cfi);
      if (Number.isFinite(percent)) return percent;
    }
    const spineIndex = location?.start?.index ?? 0;
    const total = epubBook.spine?.length || 1;
    return Math.min(Math.max((spineIndex + 1) / total, 0), 1);
  }

  function updatePosition(location) {
    lastLocation = location;
    setPosition(`${Math.round(percentFor(location) * 100)}%`, percentFor(location));
    saveProgress({ cfi: location.start.cfi }, percentFor(location));
  }

  rendition.on("relocated", updatePosition);

  goPrev = () => rendition.prev();
  goNext = () => rendition.next();

  const start = savedLocation()?.cfi;
  await rendition.display(start || undefined);


  epubBook.loaded.navigation
    .then((navigation) => {
      const toc = document.createElement("nav");
      toc.className = "toc";
      toc.hidden = true;
      toc.append(Object.assign(document.createElement("h2"), { textContent: "Contents" }));
      const list = document.createElement("ol");

      const addItems = (items, parent) => {
        for (const item of items) {
          const entry = document.createElement("li");
          const link = Object.assign(document.createElement("a"), { href: "#", textContent: item.label?.trim() || "Untitled" });
          link.addEventListener("click", (event) => {
            event.preventDefault();
            rendition.display(item.href);
            toc.hidden = true;
          });
          entry.append(link);
          parent.append(entry);
          if (item.subitems?.length) {
            const sublist = document.createElement("ol");
            entry.append(sublist);
            addItems(item.subitems, sublist);
          }
        }
      };

      addItems(navigation.toc || [], list);
      toc.append(list);
      viewer.append(toc);
      tocBtn.hidden = !navigation.toc?.length;
      tocBtn.addEventListener("click", () => {
        toc.hidden = !toc.hidden;
      });
    })
    .catch(() => {});

  document.addEventListener("visibilitychange", () => {
    if (document.hidden) epubBook.locations.save?.();
  });
}

async function init() {
  if (!bookId) {
    fail("No book selected.");
    return;
  }
  const response = await fetch(`/api/books/${encodeURIComponent(bookId)}`);
  if (!response.ok) {
    fail("This book could not be loaded.");
    return;
  }
  book = await response.json();
  notifyShell(book.progress?.percent ?? 0);
  titleEl.textContent = book.title;
  titleEl.title = book.author ? `${book.title} — ${book.author}` : book.title;
  document.title = `${book.title} · nightstand`;
  progressEl.value = book.progress?.percent ?? 0;

  try {
    highlights = await listHighlights(bookId);
  } catch (err) {
    console.warn("could not load highlights", err);
    highlights = [];
  }
  highlightsBtn.hidden = false;

  try {
    if (book.format === "pdf") {
      const pdfjsLib = await import("/vendor/pdfjs/pdf.min.mjs");
      await openPDF(pdfjsLib);
    } else {
      if (!window.ePub) throw new Error("reader failed to load");
      await openEPUB();
    }
  } catch (err) {
    console.error(err);
    fail(`Could not open this ${book.format.toUpperCase()}: ${err.message}`);
  }
}

init();

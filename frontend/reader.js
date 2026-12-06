const bookId = new URLSearchParams(location.search).get("id");
const viewer = document.querySelector("#viewer");
const titleEl = document.querySelector("#title");
const posEl = document.querySelector("#pos");
const progressEl = document.querySelector("#progress");
const prevBtn = document.querySelector("#prev");
const nextBtn = document.querySelector("#next");
const tocBtn = document.querySelector("#toc-toggle");

let book = null;
let pendingProgress = null;
let saveTimer = 0;
let goPrev = () => {};
let goNext = () => {};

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

prevBtn.addEventListener("click", () => goPrev());
nextBtn.addEventListener("click", () => goNext());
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

async function openPDF(pdfjsLib) {
  pdfjsLib.GlobalWorkerOptions.workerSrc = "/vendor/pdfjs/pdf.worker.min.mjs";
  const doc = await pdfjsLib.getDocument({ url: book.fileUrl, isEvalSupported: false }).promise;
  const startPage = Math.min(Math.max(Number(savedLocation()?.page) || 1, 1), doc.numPages);
  let page = startPage;
  let renderToken = 0;

  const canvas = document.createElement("canvas");
  const ctx = canvas.getContext("2d");
  viewer.replaceChildren(canvas);

  // Renders are serialized: pdf.js forbids drawing to a canvas that is still
  // busy, and the token drops pages that were turned past while queued.
  let queue = Promise.resolve();

  function render() {
    const token = ++renderToken;
    queue = queue.then(() => renderNow(token));
    return queue;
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
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    await pdfPage.render({ canvasContext: ctx, viewport }).promise;
    if (token !== renderToken) return;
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
  const dark = window.matchMedia("(prefers-color-scheme: dark)").matches;
  rendition.themes.register("nightstand", {
    body: { color: dark ? "#ebe6d9" : "#211f1b", background: "transparent" },
    a: { color: dark ? "#d98a6c" : "#9a3f2b" },
    "h1, h2, h3, h4, h5, h6": { color: dark ? "#f4efe3" : "#17150f" },
  });
  rendition.themes.select("nightstand");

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

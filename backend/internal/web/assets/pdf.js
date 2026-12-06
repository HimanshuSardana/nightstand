// The pdf.js page: the app opens it in a frame because a PDF needs a browser's
// layout engine. It reads and writes the same progress the library shows.
const bookId = new URLSearchParams(location.search).get("id");
const viewer = document.querySelector("#viewer");
const titleEl = document.querySelector("#title");
const posEl = document.querySelector("#pos");
const progressEl = document.querySelector("#progress");

let pendingProgress = null;
let saveTimer = 0;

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

function saveProgress(location, percent) {
  pendingProgress = { location, percent };
  progressEl.value = Math.min(Math.max(percent || 0, 0), 1);
  clearTimeout(saveTimer);
  saveTimer = setTimeout(flushProgress, 800);
}

function fail(message) {
  viewer.replaceChildren(Object.assign(document.createElement("p"), { className: "note", textContent: message }));
}

document.addEventListener("visibilitychange", () => {
  if (document.hidden) flushProgress();
});
window.addEventListener("pagehide", flushProgress);

async function main() {
  if (!bookId) {
    fail("No book selected.");
    return;
  }
  const response = await fetch(`/api/books/${encodeURIComponent(bookId)}`);
  if (!response.ok) {
    fail("This book could not be loaded.");
    return;
  }
  const book = await response.json();
  titleEl.textContent = book.title;
  document.title = `${book.title} · nightstand`;

  const pdfjsLib = await import("/vendor/pdfjs/pdf.min.mjs");
  pdfjsLib.GlobalWorkerOptions.workerSrc = "/vendor/pdfjs/pdf.worker.min.mjs";
  const doc = await pdfjsLib.getDocument({ url: book.fileUrl, isEvalSupported: false }).promise;

  let page = Math.min(Math.max(Number(book.progress?.location?.page) || 1, 1), doc.numPages);
  let renderToken = 0;
  let queue = Promise.resolve();

  const canvas = document.createElement("canvas");
  const ctx = canvas.getContext("2d");
  viewer.replaceChildren(canvas);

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
    posEl.textContent = `${page} / ${doc.numPages}`;
    saveProgress({ page }, percent);
  }

  function render() {
    const token = ++renderToken;
    queue = queue.then(() => renderNow(token));
  }

  function turn(delta) {
    const target = Math.min(Math.max(page + delta, 1), doc.numPages);
    if (target === page) return;
    page = target;
    viewer.scrollTop = 0;
    render();
  }

  document.querySelector("#prev").addEventListener("click", () => turn(-1));
  document.querySelector("#next").addEventListener("click", () => turn(1));
  document.addEventListener("keydown", (event) => {
    if (event.target.closest("input, textarea, select")) return;
    if (event.key === "ArrowLeft" || event.key === "PageUp") turn(-1);
    if (event.key === "ArrowRight" || event.key === "PageDown" || event.key === " ") {
      event.preventDefault();
      turn(1);
    }
  });

  let resizeTimer = 0;
  window.addEventListener("resize", () => {
    clearTimeout(resizeTimer);
    resizeTimer = setTimeout(render, 150);
  });

  render();
}

main().catch((err) => {
  console.error(err);
  fail(`Could not open this PDF: ${err.message}`);
});

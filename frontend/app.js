// The app shell: a rail of sections on the left, a strip of tabs on top, and a
// pane per open book. A book opens as a tab; the tab holds the reader page in a
// frame, so switching tabs keeps its place.
const UI_KEY = "nightstand.ui.v1";
const LIBRARY = "library";

const rail = document.querySelector("#rail");
const tabsEl = document.querySelector("#tabs");
const panesEl = document.querySelector("#panes");
const libraryEl = document.querySelector("#library");
const sectionTitleEl = document.querySelector("#section-title");
const statusEl = document.querySelector("#status");
const fileInput = document.querySelector("#file");
const editDialog = document.querySelector("#edit-dialog");
const editForm = document.querySelector("#edit-form");
const settingsDialog = document.querySelector("#settings-dialog");
const openRailButton = document.querySelector("#open-rail");

const state = {
  tabs: [{ key: LIBRARY }],
  active: LIBRARY,
  rail: true,
  section: "all",
};

const panes = new Map();
let books = [];
let editingId = null;

const saved = loadUi();
if (saved.tabs) {
  state.tabs = [{ key: LIBRARY }];
  for (const key of saved.tabs) {
    if (typeof key === "string" && key !== LIBRARY && !state.tabs.some((t) => t.key === key)) {
      state.tabs.push({ key });
    }
  }
}
if (typeof saved.active === "string") state.active = saved.active;
if (typeof saved.rail === "boolean") state.rail = saved.rail;
if (["all", "reading", "finished"].includes(saved.section)) state.section = saved.section;

function loadUi() {
  try {
    const raw = JSON.parse(localStorage.getItem(UI_KEY) ?? "{}");
    return raw && typeof raw === "object" ? raw : {};
  } catch {
    return {};
  }
}

function saveUi() {
  try {
    localStorage.setItem(
      UI_KEY,
      JSON.stringify({
        tabs: state.tabs.map((t) => t.key),
        active: state.active,
        rail: state.rail,
        section: state.section,
      }),
    );
  } catch {
    /* storage full or blocked: the app still works for this visit */
  }
}

function h(tag, attrs = {}, children = []) {
  const node = document.createElement(tag);
  for (const [key, value] of Object.entries(attrs)) {
    if (value === undefined || value === null || value === false) continue;
    if (key === "class") node.className = value;
    else if (key.startsWith("on")) node[key] = value;
    else node.setAttribute(key, value === true ? "" : value);
  }
  for (const child of [].concat(children)) {
    if (child === null || child === undefined) continue;
    node.append(child.nodeType ? child : document.createTextNode(String(child)));
  }
  return node;
}

function icon(name) {
  const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
  svg.setAttribute("class", "icon");
  const use = document.createElementNS("http://www.w3.org/2000/svg", "use");
  use.setAttribute("href", `#${name}`);
  svg.append(use);
  return svg;
}

function setStatus(message, isError = false) {
  statusEl.textContent = message ?? "";
  statusEl.hidden = !message;
  statusEl.classList.toggle("error", isError);
}

async function api(path, options) {
  const res = await fetch(path, options);
  if (res.status === 204) return null;
  const body = await res.json().catch(() => null);
  if (!res.ok) throw new Error(body?.error || `request failed (${res.status})`);
  return body;
}

function bookById(id) {
  return books.find((b) => b.id === id);
}

function tabKeyFor(bookId) {
  return `book:${bookId}`;
}

function bookIdOf(key) {
  return key.startsWith("book:") ? key.slice(5) : "";
}

/* sections */

const sections = {
  all: { title: "Library", match: () => true },
  reading: { title: "Reading", match: (b) => b.progress.percent > 0 && b.progress.percent < 1 },
  finished: { title: "Finished", match: (b) => b.progress.percent >= 1 },
};

function sectionBooks() {
  return books.filter(sections[state.section].match);
}

/* rendering */

function renderRail() {
  rail.hidden = !state.rail;
  openRailButton.hidden = state.rail;
  for (const button of rail.querySelectorAll("[data-section]")) {
    button.setAttribute("aria-current", button.dataset.section === state.section ? "true" : "false");
  }
}

function renderTabs() {
  tabsEl.replaceChildren();
  for (const tab of state.tabs) {
    const book = bookById(bookIdOf(tab.key));
    const isLibrary = tab.key === LIBRARY;
    const label = isLibrary ? "Library" : (book?.title ?? "Gone");
    const id = isLibrary ? "tab-library" : `tab-${bookIdOf(tab.key)}`;

    const button = h(
      "button",
      {
        type: "button",
        class: "tab",
        role: "tab",
        id,
        "aria-selected": state.active === tab.key ? "true" : "false",
        "aria-controls": isLibrary ? "pane-library" : `pane-${bookIdOf(tab.key)}`,
        title: label,
        onclick: () => activate(tab.key),
      },
      [icon(isLibrary ? "i-library" : "i-book"), h("span", { class: "label" }, label)],
    );

    if (!isLibrary) {
      button.append(
        h(
          "span",
          {
            class: "close",
            role: "button",
            "aria-label": `Close ${label}`,
            tabindex: "0",
            onclick: (event) => {
              event.stopPropagation();
              closeTab(tab.key);
            },
            onkeydown: (event) => {
              if (event.key === "Enter" || event.key === " ") {
                event.preventDefault();
                event.stopPropagation();
                closeTab(tab.key);
              }
            },
          },
          [icon("i-close")],
        ),
      );
    }
    tabsEl.append(button);
  }
}

function progressLabel(percent) {
  const value = Math.round((percent ?? 0) * 100);
  return value ? `${value}% read` : "Not started";
}

function bookCard(book) {
  return h("article", { class: "card" }, [
    h(
      "button",
      {
        type: "button",
        class: "cover",
        onclick: () => openBook(book.id),
        title: book.description || book.title,
      },
      [
        book.coverUrl
          ? h("img", { src: book.coverUrl, alt: "", loading: "lazy" })
          : h("div", { class: "placeholder" }, book.title),
        h("span", { class: "format" }, book.format),
      ],
    ),
    h("h2", {}, [h("button", { type: "button", class: "title-link", onclick: () => openBook(book.id) }, book.title)]),
    h("p", { class: "author" }, book.author || "Unknown author"),
    h("div", { class: "bar" }, [h("span", { style: `width:${Math.round((book.progress.percent ?? 0) * 100)}%` })]),
    h("p", { class: "stats" }, [h("span", {}, progressLabel(book.progress.percent)), h("span", {}, book.sizeText ?? "")]),
    h("div", { class: "actions" }, [
      h("button", { type: "button", onclick: () => openEdit(book) }, "Edit"),
      h("button", { type: "button", class: "danger", onclick: () => removeBook(book) }, "Delete"),
    ]),
  ]);
}

function renderLibrary() {
  const section = sections[state.section];
  const shown = sectionBooks();
  sectionTitleEl.textContent = section.title;
  libraryEl.replaceChildren();

  if (!books.length) {
    libraryEl.append(
      h("p", { class: "empty" }, [
        "No books yet. ",
        h("button", { type: "button", class: "link-ish", onclick: () => fileInput.click() }, "Add a book"),
        " to get started.",
      ]),
    );
    return;
  }
  if (!shown.length) {
    libraryEl.append(h("p", { class: "empty" }, `Nothing in ${section.title} yet.`));
    return;
  }
  for (const book of shown) libraryEl.append(bookCard(book));
}

function render() {
  renderRail();
  renderTabs();
  renderLibrary();
  showActive();
}

/* panes and tabs */

function ensurePane(key) {
  if (panes.has(key)) return panes.get(key);
  if (key === LIBRARY) {
    const pane = document.querySelector("#pane-library");
    panes.set(key, pane);
    return pane;
  }
  const bookId = bookIdOf(key);
  const pane = h("section", {
    class: "pane",
    id: `pane-${bookId}`,
    role: "tabpanel",
    "aria-labelledby": `tab-${bookId}`,
  });
  pane.append(
    h("iframe", {
      src: `/reader.html?id=${encodeURIComponent(bookId)}&embed=1`,
      title: bookById(bookId)?.title ?? "Book",
      allow: "fullscreen",
    }),
  );
  panesEl.append(pane);
  panes.set(key, pane);
  return pane;
}

function showActive() {
  const active = ensurePane(state.active);
  for (const [key, pane] of panes) {
    if (!pane.isConnected) panes.delete(key);
    else pane.classList.toggle("active", pane === active);
  }
  active.classList.add("active");
  const book = bookById(bookIdOf(state.active));
  document.title = book ? `${book.title} · Nightstand` : "Nightstand";
}

function activate(key) {
  if (!state.tabs.some((tab) => tab.key === key)) return;
  const wasLibrary = state.active === LIBRARY;
  state.active = key;
  saveUi();
  renderTabs();
  showActive();
  if (key === LIBRARY && !wasLibrary) refresh();
}

function openBook(id) {
  const key = tabKeyFor(id);
  if (!state.tabs.some((tab) => tab.key === key)) state.tabs.push({ key });
  activate(key);
}

function closeTab(key) {
  if (key === LIBRARY) return;
  const index = state.tabs.findIndex((tab) => tab.key === key);
  if (index < 0) return;
  state.tabs.splice(index, 1);
  const pane = panes.get(key);
  if (pane) {
    pane.remove();
    panes.delete(key);
  }
  if (state.active === key) {
    const next = state.tabs[Math.min(index, state.tabs.length - 1)] ?? { key: LIBRARY };
    state.active = next.key;
  }
  saveUi();
  render();
}

/* data */

async function refresh() {
  try {
    const list = await api("/api/books");
    books = list.map((book) => ({ ...book, sizeText: sizeText(book.size) }));
    pruneTabs();
    render();
  } catch (err) {
    setStatus(err.message, true);
    libraryEl.replaceChildren(h("p", { class: "empty" }, "The library could not be loaded."));
  }
}

function pruneTabs() {
  state.tabs = [{ key: LIBRARY }, ...state.tabs.filter((tab) => tab.key !== LIBRARY && bookById(bookIdOf(tab.key)))];
  for (const [key, pane] of panes) {
    if (key !== LIBRARY && !bookById(bookIdOf(key))) {
      pane.remove();
      panes.delete(key);
    }
  }
  if (!state.tabs.some((tab) => tab.key === state.active)) state.active = LIBRARY;
  saveUi();
}

function sizeText(bytes) {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${Math.round(bytes / 1024)} KB`;
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`;
}

/* upload */

async function uploadFiles(fileList) {
  const files = [...fileList];
  if (!files.length) return;
  fileInput.value = "";
  let index = 0;
  for (const file of files) {
    index += 1;
    setStatus(`Uploading ${file.name} (${index}/${files.length})…`);
    const form = new FormData();
    form.append("file", file);
    try {
      const book = await api("/api/books", { method: "POST", body: form });
      if (files.length === 1) setStatus(`Added “${book.title}”.`);
    } catch (err) {
      setStatus(`${file.name}: ${err.message}`, true);
      await refresh();
      return;
    }
  }
  if (files.length > 1) setStatus(`${files.length} books added.`);
  await refresh();
}

/* edit and delete */

function openEdit(book) {
  editingId = book.id;
  const fields = editForm.elements;
  fields.title.value = book.title;
  fields.author.value = book.author || "";
  fields.description.value = book.description || "";
  editDialog.showModal();
  fields.title.focus();
  fields.title.select();
}

async function saveEdit() {
  const fields = editForm.elements;
  const payload = {
    title: fields.title.value.trim(),
    author: fields.author.value.trim(),
    description: fields.description.value.trim(),
  };
  try {
    await api(`/api/books/${encodeURIComponent(editingId)}`, {
      method: "PATCH",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(payload),
    });
    editDialog.close();
    setStatus("Details saved.");
    await refresh();
  } catch (err) {
    setStatus(err.message, true);
  }
}

async function removeBook(book) {
  if (!confirm(`Delete "${book.title}"? This removes the file and its progress.`)) return;
  try {
    await api(`/api/books/${encodeURIComponent(book.id)}`, { method: "DELETE" });
    closeTab(tabKeyFor(book.id));
    setStatus(`Deleted “${book.title}”.`);
    await refresh();
  } catch (err) {
    setStatus(err.message, true);
  }
}

/* wiring */

fileInput.addEventListener("change", () => uploadFiles(fileInput.files));
document.querySelector("#add-book").addEventListener("click", () => fileInput.click());
document.querySelector("#new-tab").addEventListener("click", () => activate(LIBRARY));

for (const button of rail.querySelectorAll("[data-section]")) {
  button.addEventListener("click", () => {
    state.section = button.dataset.section;
    if (state.active !== LIBRARY) activate(LIBRARY);
    else {
      saveUi();
      render();
    }
  });
}

document.querySelector("#collapse-rail").addEventListener("click", () => {
  state.rail = false;
  saveUi();
  renderRail();
});
openRailButton.addEventListener("click", () => {
  state.rail = true;
  saveUi();
  renderRail();
});

document.querySelector("#open-settings").addEventListener("click", () => {
  document.querySelector("#settings-server").textContent = `Serving from ${location.origin}`;
  settingsDialog.showModal();
});

editForm.addEventListener("submit", (event) => {
  event.preventDefault();
  saveEdit();
});
document.querySelector("#edit-cancel").addEventListener("click", () => editDialog.close());

window.addEventListener("message", (event) => {
  const data = event.data;
  if (!data || data.source !== "nightstand-reader" || typeof data.bookId !== "string") return;
  const book = bookById(data.bookId);
  if (!book || typeof data.percent !== "number") return;
  book.progress = { ...book.progress, percent: data.percent };
  if (state.active === tabKeyFor(data.bookId) || state.active === LIBRARY) renderLibrary();
});

refresh();

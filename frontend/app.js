const library = document.querySelector("#library");
const statusEl = document.querySelector("#status");
const fileInput = document.querySelector("#file");
const uploadLabel = document.querySelector("#upload-label");
const editDialog = document.querySelector("#edit-dialog");
const editForm = document.querySelector("#edit-form");

let books = [];
let editingId = null;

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

function formatSize(bytes) {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${Math.round(bytes / 1024)} KB`;
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`;
}

function bookCard(book) {
  const percent = Math.round((book.progress?.percent ?? 0) * 100);
  const cover = book.coverUrl
    ? h("img", { src: book.coverUrl, alt: "", loading: "lazy" })
    : h("div", { class: "placeholder" }, book.title);

  return h("article", { class: "card" }, [
    h("a", { class: "cover", href: `/reader.html?id=${encodeURIComponent(book.id)}`, title: book.description || book.title }, [
      cover,
      h("span", { class: "format" }, book.format),
    ]),
    h("h2", {}, [h("a", { href: `/reader.html?id=${encodeURIComponent(book.id)}`, style: "text-decoration:none" }, book.title)]),
    h("p", { class: "author" }, book.author || "Unknown author"),
    h("div", { class: "bar" }, [h("span", { style: `width:${percent}%` })]),
    h("p", { class: "stats" }, [
      h("span", {}, percent ? `${percent}% read` : "Not started"),
      h("span", {}, formatSize(book.size)),
    ]),
    h("div", { class: "actions" }, [
      h("button", { type: "button", onclick: () => openEdit(book) }, "Edit"),
      h("button", { type: "button", class: "danger", onclick: () => removeBook(book) }, "Delete"),
    ]),
  ]);
}

function render() {
  library.replaceChildren();
  if (!books.length) {
    library.append(h("p", { class: "empty" }, "No books yet. Upload a PDF or EPUB to get started."));
    return;
  }
  for (const book of books) library.append(bookCard(book));
}

async function refresh() {
  try {
    books = await api("/api/books");
    render();
  } catch (err) {
    setStatus(err.message, true);
  }
}

async function uploadFiles(fileList) {
  const files = [...fileList];
  if (!files.length) return;
  fileInput.value = "";
  uploadLabel.setAttribute("aria-busy", "true");
  let index = 0;
  for (const file of files) {
    index += 1;
    setStatus(`Uploading ${file.name} (${index}/${files.length})…`);
    const form = new FormData();
    form.append("file", file);
    try {
      await api("/api/books", { method: "POST", body: form });
    } catch (err) {
      setStatus(`${file.name}: ${err.message}`, true);
      uploadLabel.removeAttribute("aria-busy");
      await refresh();
      return;
    }
  }
  uploadLabel.removeAttribute("aria-busy");
  setStatus(files.length === 1 ? "Book added." : `${files.length} books added.`);
  await refresh();
}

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

async function removeBook(book) {
  if (!confirm(`Delete "${book.title}"? This removes the file and its progress.`)) return;
  try {
    await api(`/api/books/${encodeURIComponent(book.id)}`, { method: "DELETE" });
    setStatus(`Deleted "${book.title}".`);
    await refresh();
  } catch (err) {
    setStatus(err.message, true);
  }
}

fileInput.addEventListener("change", () => uploadFiles(fileInput.files));

editForm.addEventListener("submit", async (event) => {
  event.preventDefault();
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
});

document.querySelector("#edit-cancel").addEventListener("click", () => editDialog.close());

refresh();

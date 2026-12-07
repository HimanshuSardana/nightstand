// Highlights, shared by the EPUB and PDF readers: the api calls, the sheet that
// edits one, and the panel that lists a book's.

export const PALETTE = ["yellow", "green", "blue", "pink", "purple"];

async function api(path, options) {
  const response = await fetch(path, options);
  if (response.status === 204) return null;
  const body = await response.json().catch(() => null);
  if (!response.ok) throw new Error(body?.error || `request failed (${response.status})`);
  return body;
}

export function listHighlights(bookId) {
  return api(`/api/books/${encodeURIComponent(bookId)}/highlights`);
}

export function createHighlight(bookId, anchor, text, color = "yellow") {
  return api(`/api/books/${encodeURIComponent(bookId)}/highlights`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ anchor, text, color }),
  });
}

export function updateHighlight(id, changes) {
  return api(`/api/highlights/${encodeURIComponent(id)}`, {
    method: "PATCH",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(changes),
  });
}

export function deleteHighlight(id) {
  return api(`/api/highlights/${encodeURIComponent(id)}`, { method: "DELETE" });
}

// The tint for a palette name, read from the stylesheet so light and dark each
// get their own shade.
export function tint(color) {
  const value = getComputedStyle(document.documentElement).getPropertyValue(`--hl-${color}`).trim();
  return value || "#f2d16b";
}

export function showToast(message) {
  let toast = document.querySelector(".toast");
  if (!toast) {
    toast = document.createElement("p");
    toast.className = "toast";
    toast.setAttribute("role", "status");
    document.body.append(toast);
  }
  toast.textContent = message;
  toast.classList.add("shown");
  clearTimeout(showToast.timer);
  showToast.timer = setTimeout(() => toast.classList.remove("shown"), 4000);
}

// openSheet edits one highlight in place: colour changes save at once, the note
// saves when the sheet closes.
export function openSheet(highlight, { onChange, onDelete }) {
  const dialog = ensure("hl-sheet", `
    <h2>Highlight</h2>
    <p class="sheet-quote"></p>
    <div class="swatches" role="radiogroup" aria-label="Highlight colour"></div>
    <label class="sheet-note">Note
      <textarea rows="3" maxlength="4000" placeholder="Optional"></textarea>
    </label>
    <menu>
      <button type="button" class="danger" data-role="delete">Delete</button>
      <button type="button" class="primary" data-role="done">Done</button>
    </menu>`);
  const quote = dialog.querySelector(".sheet-quote");
  const swatches = dialog.querySelector(".swatches");
  const note = dialog.querySelector(".sheet-note textarea");

  let current = highlight;
  quote.textContent = current.text || "This highlight";
  note.value = current.note || "";

  swatches.replaceChildren();
  for (const color of PALETTE) {
    const swatch = document.createElement("button");
    swatch.type = "button";
    swatch.className = "swatch";
    swatch.style.background = tint(color);
    swatch.setAttribute("aria-label", color);
    swatch.setAttribute("aria-pressed", String(color === current.color));
    swatch.addEventListener("click", async () => {
      try {
        current = await updateHighlight(current.id, { color });
        for (const other of swatches.children) other.setAttribute("aria-pressed", "false");
        swatch.setAttribute("aria-pressed", "true");
        onChange?.(current);
      } catch (err) {
        showToast(err.message);
      }
    });
    swatches.append(swatch);
  }

  const close = () => {
    dialog.close();
    dialog.onclose = null;
  };

  dialog.querySelector('[data-role="done"]').onclick = async () => {
    const value = note.value.trim();
    if (value !== (current.note || "")) {
      try {
        current = await updateHighlight(current.id, { note: value });
        onChange?.(current);
      } catch (err) {
        showToast(err.message);
      }
    }
    close();
  };

  dialog.querySelector('[data-role="delete"]').onclick = async () => {
    try {
      await deleteHighlight(current.id);
      onDelete?.(current);
      close();
    } catch (err) {
      showToast(err.message);
    }
  };

  dialog.showModal();
}

// openPanel lists a book's highlights; a row jumps to it, its cross deletes it.
export function openPanel(highlights, { onJump, onDelete }) {
  const dialog = ensure("hl-panel", `
    <h2>Highlights</h2>
    <ol class="hl-list"></ol>
    <menu><button type="button" class="primary" data-role="done">Done</button></menu>`);
  const list = dialog.querySelector(".hl-list");
  list.replaceChildren();

  if (!highlights.length) {
    const empty = document.createElement("li");
    empty.className = "hl-empty";
    empty.textContent = "Select text in a book to keep it here.";
    list.append(empty);
  }

  for (const highlight of highlights) {
    const row = document.createElement("li");
    row.className = "hl-row";

    const jump = document.createElement("button");
    jump.type = "button";
    jump.className = "hl-jump";
    const dot = document.createElement("span");
    dot.className = "hl-dot";
    dot.style.background = tint(highlight.color);
    const body = document.createElement("span");
    body.className = "hl-text";
    body.textContent = highlight.text || "Highlight";
    jump.append(dot, body);
    if (highlight.note) {
      const note = document.createElement("span");
      note.className = "hl-note";
      note.textContent = highlight.note;
      body.append(note);
    }
    jump.addEventListener("click", () => {
      dialog.close();
      onJump?.(highlight);
    });

    const remove = document.createElement("button");
    remove.type = "button";
    remove.className = "hl-delete";
    remove.setAttribute("aria-label", "Delete highlight");
    remove.textContent = "×";
    remove.addEventListener("click", async () => {
      try {
        await deleteHighlight(highlight.id);
        row.remove();
        onDelete?.(highlight);
      } catch (err) {
        showToast(err.message);
      }
    });

    row.append(jump, remove);
    list.append(row);
  }

  dialog.querySelector('[data-role="done"]').onclick = () => dialog.close();
  dialog.showModal();
}

// ensure builds a dialog once and hands back the same element afterwards.
function ensure(id, html) {
  let dialog = document.getElementById(id);
  if (!dialog) {
    dialog = document.createElement("dialog");
    dialog.id = id;
    dialog.className = "sheet";
    dialog.innerHTML = html;
    document.body.append(dialog);
  }
  return dialog;
}

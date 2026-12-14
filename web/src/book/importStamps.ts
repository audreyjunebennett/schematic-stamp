import { zipSync } from "fflate";

export function mountImport(search: HTMLInputElement, store: string, known: Set<string>): void {
  const row = document.createElement("div");
  row.className = "stamp-import-row";
  search.before(row);
  const button = document.createElement("button");
  button.type = "button";
  button.textContent = "+ Import";
  row.append(search, button);
  const update = document.createElement("button");
  update.type = "button";
  update.className = "stamp-update";
  update.hidden = true;
  row.after(update);
  async function checkCatalog() {
    if (document.hidden || dialog.open) return;
    try {
      const response = await fetch("/catalog.json", {cache: "no-store"});
      const catalog = await response.json();
      const fresh = catalog.stamps.filter((s: {id: string}) => !known.has(s.id));
      if (!fresh.length) return;
      update.hidden = false;
      update.textContent = fresh.length === 1 ? "Open new stamp · " + fresh[0].name : "Open new stamps (" + fresh.length + ")";
      update.onclick = () => openStamp(fresh[0]);
    } catch {
      // A rebuild or local server restart may be in progress.
    }
  }
  function openStamp(stamp: {category: string, id: string}) {
    const state = JSON.parse(localStorage.getItem(store) || "{}");
    localStorage.setItem(store, JSON.stringify({...state, search: "", tab: stamp.category, selectedId: stamp.id}));
    history.replaceState(null, "", "#/" + stamp.category + "/" + stamp.id);
    location.reload();
  }
  window.setInterval(checkCatalog, 10000);
  window.addEventListener("focus", checkCatalog);
  const dialog = document.createElement("dialog");
  dialog.className = "stamp-import";
  dialog.innerHTML = `
    <h2>Import schematics</h2>
    <p>Choose trusted files from your computer. Originals stay in place.</p>
    <label>Category <select><option value="others">Others</option><option value="redstone">Redstone</option></select></label>
    <input type="file" accept=".litematic,.schem,.zip" multiple>
    <p role="status">Litematica, Sponge v2 or ZIP · up to 128 MiB</p>
    <footer><button type="button">Cancel</button><button type="button" disabled>Import</button></footer>`;
  document.body.append(dialog);
  const input = dialog.querySelector("input")!;
  const category = dialog.querySelector("select")!;
  const status = dialog.querySelector<HTMLElement>("[role=status]")!;
  const [cancel, submit] = Array.from(dialog.querySelectorAll("button"));
  button.onclick = () => dialog.showModal();
  cancel.onclick = () => dialog.close();
  dialog.oncancel = e => { if (input.disabled) e.preventDefault(); };
  input.onchange = () => { submit.disabled = !input.files?.length; };
  submit.onclick = async () => {
    input.disabled = category.disabled = cancel.disabled = submit.disabled = true;
    status.textContent = "Importing and rebuilding the library…";
    try {
      const files = Array.from(input.files ?? []);
      if (files.length > 100 || files.reduce((n, f) => n + f.size, 0) > 128 * 1024 ** 2)
        throw new Error("Select up to 100 files and 128 MiB at a time.");
      const batch: Record<string, Uint8Array> = {};
      for (const [i, file] of files.entries()) batch[i + "/" + file.name] = new Uint8Array(await file.arrayBuffer());
      const upload = (base: string) => fetch(base + "/import/" + category.value, {
        method: "POST", headers: { "X-Stamp-Import": "1" },
        body: new Blob([zipSync(batch, {level: 0}) as Uint8Array<ArrayBuffer>]),
      });
      let response = await upload("");
      // An already-running static launcher only knows GET until the next login.
      if (response.status === 501 && location.origin === "http://127.0.0.1:5187") {
        response = await upload("http://127.0.0.1:5188");
      }
      const result = await response.json().catch(() => null);
      if (!response.ok || !result?.id) throw new Error(result?.error ?? "Import unavailable. Try the desktop shortcut.");
      status.textContent = `Added ${result.added} · Already in library ${result.skipped}. Opening…`;
      setTimeout(() => openStamp(result), 850);
    } catch (error) {
      status.textContent = String(error);
      input.disabled = category.disabled = cancel.disabled = submit.disabled = false;
    }
  };
}

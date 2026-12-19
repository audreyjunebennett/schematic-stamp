/**
 * The Book: the stamps shown full screen, a page at a time, with the stamp you are on open large on the
 * facing page. It browses whatever the stamps panel shows (a category, Favorites, a collection, a search
 * or block filter), so it is a bigger way to look, not a second place to keep in step.
 *
 * Arrows move, Page Up / Page Down turn pages, Enter opens the stamp in 3D, Esc goes back.
 */
import { icon } from "../icons/icons";
import type { Stamp } from "./stampBook";

export type BookLayout = "pictures" | "list";

export type BookPlace = { tab: string; label: string; count: number };

/** What the book reads from, and asks of, the stamp book. */
export type BookSource = {
  /** The stamps to page through, in the panel's order. */
  stamps: () => Stamp[];
  /** Where the panel is ("Redstone", "Castle build", "All stamps"), for the head. */
  place: () => string;
  /** Places to jump to: everything, Favorites, each collection, each category. */
  places: () => BookPlace[];
  tab: () => string;
  goTo: (tab: string) => void;
  search: () => string;
  setSearch: (text: string) => void;
  /** Block filter chips, as HTML (the panel draws them the same way). */
  filtersHtml: () => string;
  /** A click inside the filter chips (add or remove a block). */
  onFilterClick: (target: HTMLElement) => boolean;
  selectedId: () => string;
  open: (stamp: Stamp) => void;
  isStarred: (id: string) => boolean;
  toggleStar: (id: string) => void;
  /** Names of the collections the stamp is in. */
  collectionsOf: (id: string) => string[];
  openCollections: (anchor: HTMLElement, id: string) => void;
  /** One line under the name in the list layout. */
  describe: (stamp: Stamp) => string;
  /** The stamp's facts table rows (dt/dd HTML), "" when it has none. */
  facts: (stamp: Stamp) => string;
  licence: (stamp: Stamp) => { short: string; title: string; kind: string };
  /** Fetch the stamp's materials (fills stamp.materials, author, source). */
  details: (stamp: Stamp) => Promise<void>;
  /** Paint item icon canvases inside an element. */
  paintIcons: (el: HTMLElement) => void;
  iconHtml: (itemId: string) => string;
  label: (category: string) => string;
};

export type BookView = {
  open: () => void;
  close: () => void;
  isOpen: () => boolean;
  /** The panel's stamps or filters changed: redraw if open. */
  refresh: () => void;
};

const LAYOUT_KEY = "stamp-book:book-layout";
const TILE_MIN = 168;
const TILE_LABEL = 40;
const ROW_HEIGHT = 92;
const GAP = 12;

function esc(value: string): string {
  return String(value).replace(/[&<>"']/g, (ch) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[ch]!);
}

/** Columns and rows of tiles that fit the page area without scrolling. */
export function pageShape(layout: BookLayout, width: number, height: number): { columns: number; rows: number } {
  if (layout === "list") {
    const columns = width >= 640 ? 2 : 1;
    return { columns, rows: Math.max(1, Math.floor((height + GAP) / (ROW_HEIGHT + GAP))) };
  }
  const columns = Math.max(2, Math.floor((width + GAP) / (TILE_MIN + GAP)));
  const tile = (width - GAP * (columns - 1)) / columns;
  return { columns, rows: Math.max(1, Math.floor((height + GAP) / (tile + TILE_LABEL + GAP))) };
}

/** Where a key moves the focus on a paged grid, or null if it does not move. */
export function bookStep(index: number, count: number, key: string, columns: number, perPage: number): number | null {
  if (count <= 0) return null;
  if (index < 0) return 0;
  const page = Math.floor(index / perPage);
  let next: number;
  switch (key) {
    case "ArrowLeft": next = index - 1; break;
    case "ArrowRight": next = index + 1; break;
    case "ArrowUp": next = index - columns; break;
    case "ArrowDown": next = index + columns; break;
    case "PageDown": next = Math.min(count - 1, (page + 1) * perPage + (index % perPage)); break;
    case "PageUp": next = page > 0 ? (page - 1) * perPage + (index % perPage) : 0; break;
    case "Home": next = 0; break;
    case "End": next = count - 1; break;
    default: return null;
  }
  if (next < 0 || next >= count || next === index) return null;
  return next;
}

export function mountBookView(source: BookSource): BookView {
  let layout: BookLayout = (() => {
    try {
      return localStorage.getItem(LAYOUT_KEY) === "list" ? "list" : "pictures";
    } catch {
      return "pictures";
    }
  })();
  let el: HTMLElement | null = null;
  let stamps: Stamp[] = [];
  let focus = 0;
  let shownPage = -1;
  let preview = 0;
  let shape = { columns: 4, rows: 3 };
  const perPage = () => shape.columns * shape.rows;

  function build(): HTMLElement {
    const node = document.createElement("section");
    node.className = "book-view";
    node.setAttribute("role", "dialog");
    node.setAttribute("aria-modal", "true");
    node.setAttribute("aria-label", "Stamp book, full screen");
    node.innerHTML = `
      <header class="book-head">
        <button type="button" class="book-close" data-close title="Back to the 3D view (Esc)" aria-label="Back to the 3D view">${icon("bookOpen", 18)}<span>3D view</span></button>
        <select class="book-place" aria-label="Browse"></select>
        <input class="book-search" type="search" placeholder="Search names or blocks" autocomplete="off" aria-label="Search">
        <span class="book-layout" role="group" aria-label="Show as">
          <button type="button" data-book-layout="pictures" title="Big pictures (B switches)">▦ Pictures</button>
          <button type="button" data-book-layout="list" title="Two columns with descriptions (B switches)">☰ List</button>
        </span>
        <span class="book-pager">
          <button type="button" data-turn="-1" title="Previous page (Page Up)" aria-label="Previous page">‹</button>
          <span class="book-page-no" aria-live="polite"></span>
          <button type="button" data-turn="1" title="Next page (Page Down)" aria-label="Next page">›</button>
        </span>
      </header>
      <div class="book-filters"></div>
      <div class="book-body">
        <div class="book-pages"><div class="book-grid"></div></div>
        <article class="book-facing" aria-live="polite"></article>
      </div>`;
    node.addEventListener("click", onClick);
    node.addEventListener("dblclick", (event) => {
      const tile = (event.target as HTMLElement).closest<HTMLElement>("[data-index]");
      if (tile) openStamp(Number(tile.dataset.index));
    });
    node.querySelector(".book-place")!.addEventListener("change", (event) => {
      source.goTo((event.target as HTMLSelectElement).value);
      focus = 0;
      refresh();
    });
    const search = node.querySelector<HTMLInputElement>(".book-search")!;
    search.addEventListener("input", () => {
      source.setSearch(search.value);
      focus = 0;
      refresh();
    });
    // Pictures fade in as they arrive; the small thumbnail behind shows meanwhile.
    node.addEventListener("load", (event) => (event.target as HTMLElement).classList?.add("loaded"), true);
    return node;
  }

  function onClick(event: MouseEvent): void {
    const target = event.target as HTMLElement;
    if (target.closest("[data-close]")) return close();
    const layoutBtn = target.closest<HTMLElement>("[data-book-layout]");
    if (layoutBtn) return setLayout(layoutBtn.dataset.bookLayout as BookLayout);
    const turn = target.closest<HTMLElement>("[data-turn]");
    if (turn) return move(Number(turn.dataset.turn) > 0 ? "PageDown" : "PageUp");
    if (target.closest(".book-filters") && source.onFilterClick(target)) {
      focus = 0;
      return refresh();
    }
    const tile = target.closest<HTMLElement>("[data-index]");
    if (tile) return setFocus(Number(tile.dataset.index));
    const pic = target.closest<HTMLElement>("[data-preview]");
    if (pic) {
      preview = Number(pic.dataset.preview);
      return renderFacing();
    }
    if (target.closest("[data-open]")) return openStamp(focus);
    if (target.closest("[data-star]")) {
      const stamp = stamps[focus];
      if (stamp) source.toggleStar(stamp.id);
      return renderAll(false);
    }
    const collect = target.closest<HTMLElement>("[data-collect]");
    if (collect && stamps[focus]) return source.openCollections(collect, stamps[focus].id);
  }

  function setLayout(next: BookLayout): void {
    layout = next;
    try {
      localStorage.setItem(LAYOUT_KEY, next);
    } catch {
      /* this visit only */
    }
    shownPage = -1;
    renderAll(true);
  }

  function measure(): void {
    const area = el!.querySelector<HTMLElement>(".book-pages")!;
    shape = pageShape(layout, area.clientWidth, area.clientHeight);
    const grid = el!.querySelector<HTMLElement>(".book-grid")!;
    grid.style.gridTemplateColumns = `repeat(${shape.columns}, minmax(0, 1fr))`;
    grid.classList.toggle("as-list", layout === "list");
  }

  function tileHtml(stamp: Stamp, index: number): string {
    const big = stamp.previews[0] ?? stamp.thumb ?? "";
    const back = stamp.thumb ? ` style="background-image:url('${esc(stamp.thumb)}')"` : "";
    const pic = `<span class="book-pic"${back}><img src="${esc(big)}" alt="" decoding="async" draggable="false"></span>`;
    const star = source.isStarred(stamp.id) ? `<span class="book-star" title="In Favorites">★</span>` : "";
    const facts = [stamp.fit ? stamp.fit.join("×") : stamp.size, stamp.blocks ? `${stamp.blocks} blocks` : ""].filter(Boolean).join(" · ");
    const on = index === focus ? " focus" : "";
    if (layout === "list") {
      return `<button type="button" class="book-row${on}" data-index="${index}" title="${esc(stamp.name)}">${pic}<span class="book-row-text"><b>${esc(stamp.name)}</b><span class="book-row-line">${esc(source.describe(stamp))}</span><small>${esc(source.label(stamp.category))}${facts ? ` · ${esc(facts)}` : ""}</small></span>${star}</button>`;
    }
    return `<button type="button" class="book-tile${on}" data-index="${index}" title="${esc(stamp.name)}">${pic}<span class="book-name">${esc(stamp.name)}</span><small class="book-facts">${esc(facts)}</small>${star}</button>`;
  }

  /** Draw the page holding the focus; slide it in from the side it was turned to. */
  function renderPage(force: boolean): void {
    const grid = el!.querySelector<HTMLElement>(".book-grid")!;
    const page = Math.floor(focus / perPage());
    const pages = Math.max(1, Math.ceil(stamps.length / perPage()));
    el!.querySelector(".book-page-no")!.textContent = stamps.length
      ? `Page ${page + 1} of ${pages} · ${stamps.length} ${stamps.length === 1 ? "stamp" : "stamps"}`
      : "No stamps";
    el!.querySelector<HTMLButtonElement>('[data-turn="-1"]')!.disabled = page <= 0;
    el!.querySelector<HTMLButtonElement>('[data-turn="1"]')!.disabled = page >= pages - 1;
    if (!force && page === shownPage) {
      grid.querySelector(".focus")?.classList.remove("focus");
      grid.querySelector(`[data-index="${focus}"]`)?.classList.add("focus");
      return;
    }
    const direction = shownPage < 0 ? 0 : Math.sign(page - shownPage);
    shownPage = page;
    const start = page * perPage();
    grid.innerHTML = stamps.length
      ? stamps.slice(start, start + perPage()).map((stamp, i) => tileHtml(stamp, start + i)).join("")
      : `<p class="book-empty">No stamps here. Try another place or clear the search.</p>`;
    for (const img of grid.querySelectorAll("img")) if (img.complete && img.naturalWidth) img.classList.add("loaded");
    if (direction && !window.matchMedia("(prefers-reduced-motion: reduce)").matches) {
      grid.animate(
        [{ transform: `translateX(${direction * 48}px)`, opacity: 0 }, { transform: "translateX(0)", opacity: 1 }],
        { duration: 240, easing: "cubic-bezier(0.16, 1, 0.3, 1)" },
      );
    }
  }

  function renderFacing(): void {
    const facing = el!.querySelector<HTMLElement>(".book-facing")!;
    const stamp = stamps[focus];
    if (!stamp) {
      facing.innerHTML = "";
      return;
    }
    const shots = stamp.previews.slice(0, 4);
    const big = shots[Math.min(preview, shots.length - 1)] ?? stamp.thumb ?? "";
    const starred = source.isStarred(stamp.id);
    const lic = source.licence(stamp);
    const facts = [
      source.label(stamp.category),
      stamp.fit ? `${stamp.fit.join(" × ")} blocks across` : stamp.size,
      stamp.blocks ? `${stamp.blocks} blocks` : "",
      stamp.kinds ? `${stamp.kinds} kinds` : "",
    ].filter(Boolean);
    const inCols = source.collectionsOf(stamp.id);
    const materials = (stamp.materials ?? []).slice().sort((a, b) => b.count - a.count).slice(0, 8);
    const by = [stamp.author ? `By ${esc(stamp.author)}` : "", `<span class="lic lic-${esc(lic.kind)}" title="${esc(lic.title)}">${esc(lic.short)}</span>`]
      .filter(Boolean)
      .join(" · ");
    facing.innerHTML = `
      <div class="book-shot" style="background-image:url('${esc(stamp.thumb ?? "")}')"><img src="${esc(big)}" alt="${esc(stamp.name)}" decoding="async"></div>
      <div class="book-shots">${shots.map((src, i) => `<button type="button" data-preview="${i}" class="${i === preview ? "on" : ""}" aria-label="Picture ${i + 1}"><img src="${esc(src)}" alt="" loading="lazy"></button>`).join("")}</div>
      <h2>${esc(stamp.name)}</h2>
      <p class="book-meta">${facts.map((fact) => esc(fact ?? "")).join(" · ")}</p>
      ${stamp.summary ? `<p class="book-summary">${esc(stamp.summary)}</p>` : ""}
      ${stamp.facts?.length ? `<dl class="stamp-facts">${source.facts(stamp)}</dl>` : ""}
      <p class="book-meta">${by}</p>
      ${inCols.length ? `<p class="book-in">In ${inCols.map((name) => `<span>${esc(name)}</span>`).join("")}</p>` : ""}
      <div class="book-actions">
        <button type="button" class="primary" data-open title="Open it in the 3D view (Enter)">Open in 3D</button>
        <button type="button" data-star class="${starred ? "on" : ""}" aria-pressed="${starred}" title="${starred ? "Remove from" : "Add to"} Favorites (F)">${icon("star", 16)}</button>
        <button type="button" data-collect title="Add to a collection (C)">${icon("folderPlus", 16)}<span>Collect</span></button>
      </div>
      ${materials.length ? `<ol class="book-materials">${materials.map((row) => `<li>${source.iconHtml(row.id)}<span class="count">${row.count}</span><span>${esc(row.name)}</span></li>`).join("")}</ol>` : `<p class="book-meta book-loading">Loading the shopping list…</p>`}`;
    for (const img of facing.querySelectorAll("img")) if (img.complete && img.naturalWidth) img.classList.add("loaded");
    source.paintIcons(facing);
    if (!stamp.materials?.length) {
      const id = stamp.id;
      void source.details(stamp).then(() => {
        if (el && stamps[focus]?.id === id) {
          if (stamp.materials?.length) renderFacing();
          else facing.querySelector(".book-loading")?.remove();
        }
      });
    }
  }

  function renderHead(): void {
    const select = el!.querySelector<HTMLSelectElement>(".book-place")!;
    const tab = source.tab();
    select.innerHTML = source
      .places()
      .map((place) => `<option value="${esc(place.tab)}"${place.tab === tab ? " selected" : ""}>${esc(place.label)} (${place.count})</option>`)
      .join("");
    const search = el!.querySelector<HTMLInputElement>(".book-search")!;
    if (document.activeElement !== search) search.value = source.search();
    for (const btn of el!.querySelectorAll<HTMLElement>("[data-book-layout]")) btn.setAttribute("aria-pressed", String(btn.dataset.bookLayout === layout));
    const filters = el!.querySelector<HTMLElement>(".book-filters")!;
    filters.innerHTML = source.filtersHtml();
    filters.hidden = !filters.innerHTML.trim();
    source.paintIcons(filters);
  }

  function renderAll(force: boolean): void {
    if (!el) return;
    renderHead();
    measure();
    renderPage(force);
    renderFacing();
  }

  function setFocus(index: number): void {
    if (index === focus) return;
    focus = index;
    preview = 0;
    renderPage(false);
    renderFacing();
    el!.querySelector<HTMLElement>(`[data-index="${focus}"]`)?.focus({ preventScroll: true });
  }

  function move(key: string): void {
    const next = bookStep(focus, stamps.length, key, shape.columns, perPage());
    if (next !== null) setFocus(next);
  }

  function openStamp(index: number): void {
    const stamp = stamps[index];
    if (!stamp) return;
    close();
    source.open(stamp);
  }

  function onKey(event: KeyboardEvent): void {
    if (!el || event.ctrlKey || event.altKey || event.metaKey) return;
    if (document.querySelector(".collect-menu")) return;
    const typing = (event.target as HTMLElement)?.tagName === "INPUT" || (event.target as HTMLElement)?.tagName === "SELECT";
    // The 3D view's own shortcuts wait while the book is open.
    event.stopPropagation();
    if (event.key === "Escape") {
      event.preventDefault();
      if (typing) (event.target as HTMLElement).blur();
      else close();
      return;
    }
    if (typing) {
      if (event.key === "Enter" || event.key === "ArrowDown") {
        event.preventDefault();
        (event.target as HTMLElement).blur();
      }
      return;
    }
    const key = event.key.length === 1 ? event.key.toLowerCase() : event.key;
    if (key === "Enter") {
      event.preventDefault();
      return openStamp(focus);
    }
    if (key === "f" && stamps[focus]) {
      source.toggleStar(stamps[focus].id);
      return renderAll(false);
    }
    if (key === "c" && stamps[focus]) {
      event.preventDefault();
      return source.openCollections(el.querySelector<HTMLElement>("[data-collect]") ?? el, stamps[focus].id);
    }
    if (key === "b") return setLayout(layout === "list" ? "pictures" : "list");
    if (key === "/") {
      event.preventDefault();
      el.querySelector<HTMLInputElement>(".book-search")!.focus();
      return;
    }
    if (bookStep(focus, stamps.length, event.key, shape.columns, perPage()) !== null || /^(Arrow|Page|Home|End)/.test(event.key)) {
      event.preventDefault();
      move(event.key);
    }
  }

  const onResize = () => {
    if (!el) return;
    const before = perPage();
    measure();
    if (perPage() !== before) renderPage(true);
  };

  function refresh(): void {
    if (!el) return;
    const current = stamps[focus]?.id;
    stamps = source.stamps();
    const kept = current ? stamps.findIndex((stamp) => stamp.id === current) : -1;
    focus = kept >= 0 ? kept : Math.min(focus, Math.max(0, stamps.length - 1));
    renderAll(true);
  }

  function open(): void {
    if (el) return;
    el = build();
    document.body.append(el);
    stamps = source.stamps();
    const at = stamps.findIndex((stamp) => stamp.id === source.selectedId());
    focus = Math.max(0, at);
    shownPage = -1;
    preview = 0;
    renderAll(true);
    window.addEventListener("keydown", onKey, true);
    window.addEventListener("resize", onResize);
    if (!window.matchMedia("(prefers-reduced-motion: reduce)").matches) {
      el.animate([{ opacity: 0, transform: "scale(0.985)" }, { opacity: 1, transform: "none" }], { duration: 220, easing: "cubic-bezier(0.16, 1, 0.3, 1)" });
    }
    el.querySelector<HTMLElement>(`[data-index="${focus}"]`)?.focus({ preventScroll: true });
  }

  function close(): void {
    if (!el) return;
    const node = el;
    el = null;
    window.removeEventListener("keydown", onKey, true);
    window.removeEventListener("resize", onResize);
    document.querySelector(".collect-menu")?.remove();
    if (window.matchMedia("(prefers-reduced-motion: reduce)").matches) return node.remove();
    node.style.pointerEvents = "none";
    node.animate([{ opacity: 1 }, { opacity: 0, transform: "scale(0.985)" }], { duration: 160, easing: "ease-in" }).finished.then(
      () => node.remove(),
      () => node.remove(),
    );
  }

  return { open, close, isOpen: () => !!el, refresh };
}

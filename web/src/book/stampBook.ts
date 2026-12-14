import { mountImport } from './importStamps';
import { ITEM_ICON_DISPLAY, loadItemAtlas, loadItemSheet, paintItemIcon, type ItemAtlas } from "./itemIcons";
import { createThumbLoader } from "./thumbLoader";
import { makeCollapsible } from "../viewer/collapsible";
import type { SettingsRow, StampBlockNote } from "../schem/blockSettings";
import { createVirtualGrid, type VirtualGrid } from "./virtualGrid";

/** How strictly a block must match: absent means exactly this block. */
export type MaterialRole = "power" | "any";

export type MaterialRow = { id: string; name: string; count: number; role?: MaterialRole };

export const ROLE_HEADINGS: Record<MaterialRole, { title: string; hint: string }> = {
  power: {
    title: "Any solid block: carries power",
    hint: "Use any full, solid block. Not glass, slabs, stairs or leaves: redstone runs through these.",
  },
  any: {
    title: "Any solid block",
    hint: "Use any full block you like; these only give the build its shape.",
  },
};

/** Exact blocks first, then each interchangeable group in a fixed order; a group keeps row order. */
export function groupMaterials(rows: MaterialRow[]): { role?: MaterialRole; rows: MaterialRow[] }[] {
  const order: (MaterialRole | undefined)[] = [undefined, "power", "any"];
  return order
    .map((role) => ({ role, rows: rows.filter((row) => row.role === role) }))
    .filter((group) => group.rows.length > 0);
}

export type Stamp = {
  id: string;
  category: string;
  name: string;
  tags?: string[];
  size?: string;
  previews: string[];
  /** Small grid thumbnail (thumb.webp, 128px). */
  thumb?: string;
  schem: string;
  materials: MaterialRow[];
  /** Steps before the build works (load, prime, tune), from stamp.json. */
  setup?: string[];
  /** Notes on single blocks: stamp.json blockNotes plus circuit port descriptions. */
  blockNotes?: StampBlockNote[];
  /** Non-default block settings counted from the loaded schematic. */
  settings?: SettingsRow[];
  /** Who made the build and where it came from, from stamp.json. */
  author?: string;
  source?: string;
  /** List view details from catalog.json: total blocks, the three most used, a one-line summary. */
  blocks?: number;
  main?: string[];
  summary?: string;
};

type StampJson = {
  author?: unknown;
  source?: unknown;
  setup?: unknown;
  blockNotes?: { x: number; y: number; z: number; note: string }[];
  circuit?: { ports?: { name: string; x: number; y: number; z: number; description?: string }[] };
};

/** Setup lines and per-block notes from a stamp's stamp.json. */
export function stampInfo(data: StampJson): Pick<Stamp, "setup" | "blockNotes" | "author" | "source"> {
  const setup = Array.isArray(data.setup) ? data.setup.filter((line): line is string => typeof line === "string") : [];
  const notes: StampBlockNote[] = (data.blockNotes ?? []).filter((n) => typeof n.note === "string");
  for (const port of data.circuit?.ports ?? []) {
    if (port.description) notes.push({ x: port.x, y: port.y, z: port.z, note: `Port ${port.name}: ${port.description}` });
  }
  const text = (value: unknown) => (typeof value === "string" && value.trim() ? value.trim() : undefined);
  return { setup, blockNotes: notes, author: text(data.author), source: text(data.source) };
}

export type Catalog = {
  categories: string[];
  stamps: Stamp[];
};

/** Slim index entry as written to catalog.json. */
export type CatalogEntry = Pick<Stamp, "id" | "category" | "name" | "tags" | "size" | "blocks" | "main" | "summary">;

export const PREVIEW_COUNT = 4;

/** Rebuild library URLs from category + id; materials are fetched on select. */
export function hydrateCatalog(raw: { categories: string[]; stamps: CatalogEntry[] }): Catalog {
  return {
    categories: raw.categories,
    stamps: raw.stamps.map((entry) => {
      const base = `/library/${encodeURIComponent(entry.category)}/${encodeURIComponent(entry.id)}`;
      return {
        ...entry,
        tags: entry.tags ?? [entry.category],
        previews: Array.from({ length: PREVIEW_COUNT }, (_, i) => `${base}/preview_${i}.png`),
        thumb: `${base}/thumb.webp`,
        schem: `${base}/schematic.schem`,
        materials: [],
      };
    }),
  };
}

const materialRequests = new Map<string, Promise<void>>();

/** Fetch a stamp's materials.json once and fill stamp.materials in place. */
export function loadMaterials(stamp: Stamp): Promise<void> {
  let pending = materialRequests.get(stamp.id);
  if (!pending) {
    const url = stamp.schem.replace(/schematic\.schem$/, "materials.json");
    pending = fetch(url, { priority: "high" } as RequestInit)
      .then((res) => (res.ok ? res.json() : { items: [] }))
      .then((data: { items?: MaterialRow[] } | MaterialRow[]) => {
        // Older stamps store a bare list; newer ones wrap it in { items }.
        stamp.materials = Array.isArray(data) ? data : data.items ?? [];
      })
      .then(() => fetch(stamp.schem.replace(/schematic\.schem$/, "stamp.json")))
      .then((res) => (res.ok ? res.json() : {}))
      .then((data: StampJson) => {
        Object.assign(stamp, stampInfo(data));
      })
      .catch(() => {
        materialRequests.delete(stamp.id);
      });
    materialRequests.set(stamp.id, pending);
  }
  return pending;
}

/** How many of an item fit in one inventory slot, by item id; most items stack to 64. */
export function stackSize(itemId: string): number {
  const id = itemId.replace(/^minecraft:/, "");
  if (/(_sword|_pickaxe|_axe|_shovel|_hoe|_helmet|_chestplate|_leggings|_boots|_bed|_boat|_raft|minecart|potion|_bucket|_horse_armor)$/.test(id)) return 1;
  if (/^(bow|crossbow|trident|shield|elytra|saddle|cake|totem_of_undying|flint_and_steel|shears|fishing_rod|writable_book|written_book|enchanted_book|music_disc_.*)$/.test(id)) return 1;
  if (/(_sign|_hanging_sign|_banner)$/.test(id)) return 16;
  if (/^(bucket|ender_pearl|snowball|egg|honey_bottle|armor_stand)$/.test(id)) return 16;
  return 64;
}

/** "2 stacks + 5" for a count that fills at least one slot, else "". */
export function stackText(count: number, size: number): string {
  if (size <= 1 || count < size) return "";
  const stacks = Math.floor(count / size);
  const rest = count % size;
  return `${stacks} stack${stacks === 1 ? "" : "s"}${rest ? ` + ${rest}` : ""}`;
}

export type ListView = "shopping" | "settings";

/** A shopping-list or settings row under the pointer. */
export type ListRowHover = { kind: "material"; itemId: string } | { kind: "setting"; label: string };

const LIST_VIEW_KEY = "stamp-book:list-view";
const BUILDS_KEY = "stamp-book:builds";
const GATHERED_KEY = "stamp-book:gathered";

function readMap<T>(key: string): Record<string, T> {
  try {
    const value = JSON.parse(localStorage.getItem(key) || "{}");
    return value && typeof value === "object" ? value : {};
  } catch {
    return {};
  }
}

function writeMap(key: string, value: Record<string, unknown>): void {
  try {
    localStorage.setItem(key, JSON.stringify(value));
  } catch {
    /* keeps it for this visit */
  }
}

function storedListView(): ListView {
  try {
    return localStorage.getItem(LIST_VIEW_KEY) === "settings" ? "settings" : "shopping";
  } catch {
    return "shopping";
  }
}

export type StampHudHandle = {
  select: (stampId?: string) => void;
  selected: () => Stamp | null;
  /** Mark the hovered block's row in the materials list and its rows (labels) in the settings list. */
  highlightMaterial: (itemId: string | null, settingLabels?: string[]) => void;
  /** Show the non-default block settings counted from a loaded schematic. */
  setSettings: (stampId: string, rows: SettingsRow[]) => void;
  /** Select and load a stamp in the current list, as a click would. */
  pick: (stampId: string) => boolean;
  /** Ids in the current tab/search, in grid order. */
  visibleIds: () => string[];
  /** Put the cursor in the library search box. */
  focusSearch: () => void;
  /** Switch the stamps between pictures and a list with names. */
  toggleLayout: () => void;
  /** Leave the open category for the category list; false when already there. */
  back: () => boolean;
  /** Star or unstar the open stamp. */
  toggleStar: () => void;
  /** Switch the right panel between the shopping list and the settings list. */
  toggleListView: () => void;
  /** The list showing now. */
  listView: () => ListView;
  /** Fill the Block info panel (HTML built by the caller); null keeps the last block shown. */
  showBlockInfo: (html: string | null) => void;
};

export type LibraryLayout = "grid" | "list";

type HudState = {
  tab: string;
  search: string;
  selectedId: string;
  favorites: string[];
  layout: LibraryLayout;
};

const STORE = "schematic-stamp-book";
export const LIBRARY_COLUMNS = 4;
/** List view row height in px (thumbnail plus two lines of text), kept in step with .hud-row in styles.css. */
export const LIST_ROW_HEIGHT = 64;

const ARROW_KEYS = new Set(["ArrowLeft", "ArrowRight", "ArrowUp", "ArrowDown"]);

function esc(value: string): string {
  return String(value).replace(/[&<>"']/g, (ch) => ({
    "&": "&amp;",
    "<": "&lt;",
    ">": "&gt;",
    '"': "&quot;",
    "'": "&#39;",
  }[ch]!));
}

/**
 * Stamps shown for a place in the navigation: "" is the top level (every category), otherwise one
 * category or "favorites". The search only looks inside that place.
 */
export function filterStamps(stamps: Stamp[], tab: string, search: string, favorites: string[]): Stamp[] {
  const q = search.trim().toLowerCase();
  return stamps.filter((stamp) => {
    if (tab === "favorites") {
      if (!favorites.includes(stamp.id)) return false;
    } else if (tab && stamp.category !== tab) {
      return false;
    }
    if (!q) return true;
    const hay = `${stamp.name} ${stamp.id} ${stamp.category.replaceAll("_", " ")} ${(stamp.tags || []).join(" ")}`.toLowerCase();
    return hay.includes(q);
  });
}

export function label(tab: string): string {
  if (tab === "favorites") return "Favorites";
  return tab.replaceAll("_", " ").replace(/\b\w/g, (c) => c.toUpperCase());
}

/** Second line of a list row: the stamp's summary, else its size, block count and main materials. */
export function rowDetail(stamp: Stamp): string {
  const facts = [stamp.size, stamp.blocks ? `${stamp.blocks} blocks` : ""].filter(Boolean).join(" · ");
  if (stamp.summary) return stamp.summary;
  const main = stamp.main?.length ? stamp.main.join(", ") : "";
  return [facts, main].filter(Boolean).join(" · ");
}

/** Next index in the library grid (or a one-column list), or null if the key does not move. */
export function nextLibraryIndex(index: number, count: number, key: string, columns = LIBRARY_COLUMNS): number | null {
  if (count <= 0 || !ARROW_KEYS.has(key)) return null;
  if (index < 0) {
    if (key === "ArrowRight" || key === "ArrowDown") return 0;
    return count - 1;
  }
  let next = index;
  if (key === "ArrowLeft") next = index - 1;
  else if (key === "ArrowRight") next = index + 1;
  else if (key === "ArrowUp") next = index - columns;
  else next = index + columns;
  if (next < 0 || next >= count || next === index) return null;
  return next;
}

export function mountStampHud(
  root: HTMLElement,
  catalog: Catalog,
  onSelect: (stamp: Stamp) => void,
  onRowHover: (row: ListRowHover | null) => void = () => {},
  onListView: (view: ListView) => void = () => {},
): StampHudHandle {
  let itemAtlas: ItemAtlas | null = null;
  let itemSheet: HTMLImageElement | null = null;
  let hoveredItemId = "";
  let hoveredSettings: string[] = [];
  let listView: ListView = storedListView();
  /** The top-level search, put back when returning from a category. */
  let homeSearch = "";
  /** Copies of each stamp to gather for, by stamp id (absent means 1). */
  const builds = readMap<number>(BUILDS_KEY);
  /** Rows ticked off as gathered or set, by stamp id: "m:<item id>" and "s:<setting>". */
  const gathered = readMap<string[]>(GATHERED_KEY);
  const buildsOf = (stamp: Stamp) => Math.max(1, Math.min(99, Math.floor(builds[stamp.id] || 1)));
  const isDone = (stamp: Stamp, key: string) => (gathered[stamp.id] ?? []).includes(key);
  const state: HudState = {
    tab: "",
    search: "",
    selectedId: "",
    favorites: [],
    layout: "grid",
  };

  try {
    Object.assign(state, JSON.parse(localStorage.getItem(STORE) || "{}"));
  } catch {
    /* ignore */
  }
  if (state.layout !== "list") state.layout = "grid";

  function save(): void {
    localStorage.setItem(
      STORE,
      JSON.stringify({
        tab: state.tab,
        search: state.search,
        selectedId: state.selectedId,
        favorites: state.favorites,
        layout: state.layout,
      }),
    );
    const hash = state.selectedId
      ? `#/${encodeURIComponent(state.tab)}/${encodeURIComponent(state.selectedId)}`
      : `#/${encodeURIComponent(state.tab)}`;
    if (location.hash !== hash) history.replaceState(null, "", hash);
  }

  /** The category list shows at the top level until something is typed in the search box. */
  function showingCategories(): boolean {
    return !state.tab && !state.search.trim();
  }

  function visibleStamps(): Stamp[] {
    if (showingCategories()) return [];
    return filterStamps(catalog.stamps, state.tab, state.search, state.favorites);
  }

  function selectedStamp(): Stamp | null {
    return catalog.stamps.find((stamp) => stamp.id === state.selectedId) || null;
  }

  function pickStamp(stamp: Stamp): void {
    state.selectedId = stamp.id;
    render();
    onSelect(stamp);
  }

  function openCategory(tab: string): void {
    homeSearch = state.search;
    state.tab = tab;
    state.search = "";
    searchBox().value = "";
    render();
    scroller().scrollTop = 0;
  }

  function goBack(): boolean {
    if (!state.tab) return false;
    state.tab = "";
    state.search = homeSearch;
    homeSearch = "";
    searchBox().value = state.search;
    render();
    return true;
  }

  const searchBox = () => root.querySelector("#hud-search") as HTMLInputElement;
  const scroller = () => root.querySelector(".hud-library-scroll") as HTMLElement;

  /** Head (back button, place, count, search hint) and, at the top level, the category list. */
  function renderNav(): void {
    const back = root.querySelector("#hud-back") as HTMLButtonElement;
    back.hidden = !state.tab;
    (root.querySelector("#hud-library-title") as HTMLElement).textContent = state.tab ? label(state.tab) : "Stamps";
    searchBox().placeholder = state.tab ? `Search ${label(state.tab)}` : "Search all stamps";
    const nav = root.querySelector("#hud-categories") as HTMLElement;
    const q = state.search.trim().toLowerCase();
    (root.querySelector("#hud-library-grid") as HTMLElement).hidden = showingCategories();
    if (state.tab) {
      nav.hidden = true;
      return;
    }
    const counts: Record<string, number> = {};
    const firsts: Record<string, Stamp> = {};
    for (const stamp of catalog.stamps) {
      counts[stamp.category] = (counts[stamp.category] || 0) + 1;
      firsts[stamp.category] ??= stamp;
    }
    const favFirst = catalog.stamps.find((stamp) => state.favorites.includes(stamp.id));
    const tabs = ["favorites", ...catalog.categories].filter((tab) => !q || label(tab).toLowerCase().includes(q));
    nav.hidden = !tabs.length;
    nav.innerHTML = tabs
      .map((tab) => {
        const count = tab === "favorites" ? state.favorites.length : counts[tab] || 0;
        const first = tab === "favorites" ? favFirst : firsts[tab];
        const thumb = first?.thumb
          ? `<img class="hud-cat-thumb" src="${esc(first.thumb)}" alt="" loading="lazy" decoding="async">`
          : `<span class="hud-cat-thumb hud-cat-thumb-empty">${tab === "favorites" ? "★" : ""}</span>`;
        const holds = selectedStamp() && (tab === "favorites" ? state.favorites.includes(state.selectedId) : selectedStamp()!.category === tab);
        return `<button type="button" class="hud-cat${holds ? " active" : ""}" data-tab="${esc(tab)}" title="Open ${esc(label(tab))}">${thumb}<span class="hud-cat-name">${esc(label(tab))}</span><span class="hud-cat-count">${count}</span><span class="hud-cat-go" aria-hidden="true">›</span></button>`;
      })
      .join("");
  }

  // The grid only holds the rows near the viewport (see virtualGrid.ts); the
  // list is recomputed only when the tab, search or favorites change.
  let gridKey = "";
  let gridStamps: Stamp[] = [];
  let lastRevealedId = "";
  const thumbLoader = createThumbLoader();
  let vgrid: VirtualGrid | null = null;

  function tileHtml(start: number, end: number): string {
    if (!gridStamps.length) {
      const why = state.search.trim() ? `No stamps match “${esc(state.search.trim())}”` : "No stamps here yet";
      return `<p class="hud-empty">${why}</p>`;
    }
    let html = "";
    for (let i = start; i < end; i++) {
      const stamp = gridStamps[i];
      const src = stamp.thumb || (stamp.previews && stamp.previews[0]) || "";
      const selected = stamp.id === state.selectedId ? " selected" : "";
      const where = state.tab === stamp.category ? "" : ` · ${label(stamp.category)}`;
      if (state.layout === "list") {
        const detail = rowDetail(stamp);
        const tail = where ? `<span class="hud-row-cat">${esc(label(stamp.category))}</span>` : "";
        html += `<button type="button" class="hud-thumb hud-row${selected}" data-id="${esc(stamp.id)}" title="${esc(stamp.name + where)}"><img data-src="${esc(src)}" alt="" decoding="async"><span class="hud-row-text"><span class="hud-row-name">${esc(stamp.name)}${tail}</span><span class="hud-row-detail">${esc(detail)}</span></span></button>`;
        continue;
      }
      html += `<button type="button" class="hud-thumb${selected}" data-id="${esc(stamp.id)}" title="${esc(stamp.name + where)}"><img data-src="${esc(src)}" alt="${esc(stamp.name)}" decoding="async"></button>`;
    }
    return html;
  }

  const libraryColumns = () => (state.layout === "list" ? 1 : LIBRARY_COLUMNS);

  /** Switch the stamps between thumbnails and a list with names; the scroll stays on the selection. */
  function setLayout(layout: LibraryLayout): void {
    state.layout = layout;
    save();
    applyLayout();
    const index = state.selectedId ? gridStamps.findIndex((s) => s.id === state.selectedId) : -1;
    if (index >= 0) libraryGrid().reveal(index);
    else libraryGrid().refresh();
  }

  function applyLayout(): void {
    const grid = root.querySelector("#hud-library-grid") as HTMLElement;
    grid.classList.toggle("as-list", state.layout === "list");
    for (const btn of root.querySelectorAll<HTMLButtonElement>(".hud-layout [data-layout]")) {
      btn.setAttribute("aria-pressed", String(btn.dataset.layout === state.layout));
    }
  }

  function libraryGrid(): VirtualGrid {
    if (!vgrid) {
      const grid = root.querySelector("#hud-library-grid") as HTMLElement;
      const scroller = root.querySelector(".hud-library-scroll") as HTMLElement;
      vgrid = createVirtualGrid(scroller, grid, libraryColumns, tileHtml, () => thumbLoader.watch(grid), 3,
        () => (state.layout === "list" ? LIST_ROW_HEIGHT : null));
    }
    return vgrid;
  }

  function renderLibrary(): void {
    const grid = libraryGrid();
    const favKey = state.tab === "favorites" ? state.favorites.join(",") : "";
    const key = `${state.tab}\n${state.search}\n${favKey}`;
    if (key !== gridKey) {
      gridKey = key;
      gridStamps = visibleStamps();
      lastRevealedId = "";
      const count = root.querySelector("#hud-library-count") as HTMLElement;
      count.textContent = showingCategories()
        ? `${catalog.categories.length} categories`
        : state.search.trim() ? `${gridStamps.length} found` : String(gridStamps.length);
      grid.setItems(gridStamps.length);
    }
    const index = state.selectedId ? gridStamps.findIndex((s) => s.id === state.selectedId) : -1;
    if (index >= 0 && state.selectedId !== lastRevealedId) {
      lastRevealedId = state.selectedId;
      grid.reveal(index);
      return;
    }
    // Same window: just move the highlight.
    const el = root.querySelector("#hud-library-grid") as HTMLElement;
    el.querySelector(".hud-thumb.selected")?.classList.remove("selected");
    if (state.selectedId) {
      el.querySelector(`.hud-thumb[data-id="${CSS.escape(state.selectedId)}"]`)?.classList.add("selected");
    }
  }

  function bindLibraryClicks(): void {
    const grid = root.querySelector("#hud-library-grid") as HTMLElement;
    grid.addEventListener("click", (event) => {
      const btn = (event.target as HTMLElement).closest<HTMLButtonElement>(".hud-thumb[data-id]");
      if (!btn) return;
      const stamp = catalog.stamps.find((item) => item.id === btn.dataset.id);
      if (stamp) pickStamp(stamp);
    });
  }

  function renderMaterials(): void {
    const panel = root.querySelector("#hud-materials") as HTMLElement;
    const stamp = selectedStamp();
    const title = root.querySelector("#hud-materials-title") as HTMLElement;
    const meta = root.querySelector("#hud-materials-meta") as HTMLElement;
    const list = root.querySelector("#hud-materials-list") as HTMLElement;
    const star = root.querySelector("#hud-star") as HTMLButtonElement;
    if (!stamp) {
      panel.hidden = true;
      return;
    }
    panel.hidden = false;
    title.textContent = stamp.name;
    if (!materialRequests.has(stamp.id)) {
      void loadMaterials(stamp).then(() => {
        if (state.selectedId === stamp.id) renderMaterials();
      });
    }
    const copies = buildsOf(stamp);
    const total = (stamp.materials || []).reduce((sum, row) => sum + (row.count || 0), 0);
    meta.textContent = stamp.size ? `Size ${stamp.size} · ${total} items` : `${total} items`;
    const starred = state.favorites.includes(stamp.id);
    star.classList.toggle("active", starred);
    star.textContent = starred ? "Starred" : "Star";
    star.title = starred ? "Remove from Favorites (F)" : "Add to Favorites (F)";
    const credit = root.querySelector("#hud-materials-credit") as HTMLElement;
    const by = stamp.author ? `By ${esc(stamp.author)}` : "";
    const from = stamp.source && /^https?:\/\//.test(stamp.source)
      ? `<a href="${esc(stamp.source)}" target="_blank" rel="noopener noreferrer">source</a>`
      : stamp.source ? esc(stamp.source) : "";
    credit.innerHTML = [by, from].filter(Boolean).join(" · ");
    credit.hidden = !by && !from;
    star.onclick = () => {
      if (starred) state.favorites = state.favorites.filter((id) => id !== stamp.id);
      else state.favorites = [...state.favorites, stamp.id];
      render();
    };
    const materialRow = (row: MaterialRow) => {
      const iconHtml = itemAtlas && itemAtlas.icons[row.id]
        ? `<canvas class="item-icon" data-item-icon="${esc(row.id)}" title="${esc(row.id)}" width="${ITEM_ICON_DISPLAY}" height="${ITEM_ICON_DISPLAY}"></canvas>`
        : `<span class="item-icon item-icon-missing" title="${esc(row.id)}"></span>`;
      const hover = row.id === hoveredItemId ? " hovered" : "";
      const done = isDone(stamp, `m:${row.id}`) ? " done" : "";
      const asBuilt = row.role ? `<span class="as-built">as built</span>` : "";
      const count = row.count * copies;
      const stacks = stackText(count, stackSize(row.id));
      const stackHtml = stacks ? `<small class="stacks">${stacks}</small>` : "";
      return `<li class="${hover}${done}" data-item="${esc(row.id)}" title="Click to tick off">${iconHtml}<span class="count">${count}</span><span class="item-name">${esc(row.name)}${asBuilt}${stackHtml}</span><span class="tick" aria-hidden="true"></span></li>`;
    };
    const rows = groupMaterials(stamp.materials || [])
      .map(({ role, rows: group }) => {
        const heading = role && ROLE_HEADINGS[role];
        if (!heading) return group.map(materialRow).join("");
        const count = group.reduce((sum, row) => sum + row.count, 0) * copies;
        return `<li class="role-head"><strong>${esc(heading.title)}</strong><span class="count">${count}</span><span class="meta">${esc(heading.hint)}</span></li>${group.map(materialRow).join("")}`;
      })
      .join("");
    list.innerHTML = rows || "<li>No materials</li>";
    renderSettings(stamp);
    renderListTools(stamp);
    paintMaterialIcons();
    applyMaterialHover();
  }

  function itemIconHtml(itemId: string): string {
    return itemAtlas && itemAtlas.icons[itemId]
      ? `<canvas class="item-icon" data-item-icon="${esc(itemId)}" title="${esc(itemId)}" width="${ITEM_ICON_DISPLAY}" height="${ITEM_ICON_DISPLAY}"></canvas>`
      : `<span class="item-icon item-icon-missing" title="${esc(itemId)}"></span>`;
  }

  /** "Block: detail" as the block's name over its setting. */
  function settingName(label: string): string {
    const cut = label.indexOf(": ");
    if (cut < 0) return `<span class="item-name">${esc(label)}</span>`;
    return `<span class="item-name setting-name"><b>${esc(label.slice(0, cut))}</b><small>${esc(label.slice(cut + 2))}</small></span>`;
  }

  /** Hand settings counted from the schematic, then the stamp's setup steps; its tab is off when there are none. */
  function renderSettings(stamp: Stamp): void {
    const list = root.querySelector("#hud-settings-list") as HTMLElement;
    const setup = stamp.setup ?? [];
    const settings = stamp.settings ?? [];
    const blocks = settings.reduce((sum, row) => sum + row.count, 0);
    const total = (stamp.materials || []).reduce((sum, row) => sum + (row.count || 0), 0);
    const shopTab = root.querySelector<HTMLButtonElement>('[data-list="shopping"]')!;
    const setTab = root.querySelector<HTMLButtonElement>('[data-list="settings"]')!;
    shopTab.querySelector(".tab-count")!.textContent = String(total * buildsOf(stamp));
    setTab.querySelector(".tab-count")!.textContent = String(blocks + setup.length);
    setTab.disabled = !setup.length && !settings.length;
    setTab.title = setTab.disabled
      ? "This stamp has nothing to set by hand"
      : `${blocks} blocks to set by hand, ${setup.length} setup steps (L switches)`;
    applyListView();
    list.innerHTML =
      settings
        .map((row) => {
          const done = isDone(stamp, `s:${row.label}`) ? " done" : "";
          return `<li class="setting${done}" data-setting="${esc(row.label)}" title="Click to tick off">${itemIconHtml(row.itemId)}<span class="count">${row.count * buildsOf(stamp)}</span>${settingName(row.label)}<span class="tick" aria-hidden="true"></span></li>`;
        })
        .join("") +
      (setup.length
        ? `<li class="role-head"><strong>Before it works</strong></li>` +
          setup.map((line) => `<li class="setting setup-step"><span class="item-name">${esc(line)}</span></li>`).join("")
        : "");
  }

  /** Builds counter and how much of the open list is ticked off. */
  function renderListTools(stamp: Stamp): void {
    const tools = root.querySelector("#hud-list-tools") as HTMLElement;
    const view = currentListView();
    const keys = view === "shopping"
      ? (stamp.materials || []).map((row) => `m:${row.id}`)
      : (stamp.settings || []).map((row) => `s:${row.label}`);
    const done = keys.filter((key) => isDone(stamp, key)).length;
    const copies = buildsOf(stamp);
    tools.innerHTML = `
      <span class="builds" title="Gather enough for this many copies">
        <button type="button" data-builds="-1" aria-label="One fewer build" ${copies <= 1 ? "disabled" : ""}>−</button>
        <b>${copies}</b> ${copies === 1 ? "build" : "builds"}
        <button type="button" data-builds="1" aria-label="One more build">+</button>
      </span>
      <span class="ticked">${done} of ${keys.length} ${view === "shopping" ? "gathered" : "set"}</span>
      ${done ? `<button type="button" class="link" data-clear>Clear ticks</button>` : ""}`;
  }

  function toggleDone(key: string): void {
    const stamp = selectedStamp();
    if (!stamp) return;
    const list = gathered[stamp.id] ?? [];
    gathered[stamp.id] = list.includes(key) ? list.filter((k) => k !== key) : [...list, key];
    if (!gathered[stamp.id].length) delete gathered[stamp.id];
    writeMap(GATHERED_KEY, gathered);
    renderMaterials();
  }

  function paintMaterialIcons(): void {
    const atlas = itemAtlas;
    const sheet = itemSheet;
    if (!atlas || !sheet) return;
    root.querySelectorAll<HTMLCanvasElement>("canvas[data-item-icon]").forEach((canvas) => {
      const itemId = canvas.dataset.itemIcon;
      if (itemId) paintItemIcon(canvas, sheet, atlas, itemId);
    });
  }

  /** The list showing: settings only when the open stamp has any. */
  function currentListView(): ListView {
    const settingsOff = root.querySelector<HTMLButtonElement>('[data-list="settings"]')!.disabled;
    return settingsOff ? "shopping" : listView;
  }

  let reportedView: ListView | null = null;

  function applyListView(): void {
    const view = currentListView();
    if (view !== reportedView) {
      reportedView = view;
      queueMicrotask(() => onListView(view));
    }
    root.querySelectorAll<HTMLButtonElement>("[data-list]").forEach((tab) => {
      const on = tab.dataset.list === view;
      tab.classList.toggle("active", on);
      tab.setAttribute("aria-selected", String(on));
    });
    (root.querySelector("#hud-materials-list") as HTMLElement).hidden = view !== "shopping";
    (root.querySelector("#hud-settings-list") as HTMLElement).hidden = view !== "settings";
  }

  function setListView(view: ListView): void {
    listView = view;
    try {
      localStorage.setItem(LIST_VIEW_KEY, view);
    } catch {
      /* keeps the view for this visit */
    }
    applyListView();
    const stamp = selectedStamp();
    if (stamp) renderListTools(stamp);
    applyMaterialHover();
  }

  function applyMaterialHover(): void {
    root.querySelectorAll("#hud-materials-list li.hovered, #hud-settings-list li.hovered").forEach((row) => row.classList.remove("hovered"));
    const marks = [
      hoveredItemId && root.querySelector<HTMLElement>(`#hud-materials-list li[data-item="${CSS.escape(hoveredItemId)}"]`),
      ...hoveredSettings.map((label) => root.querySelector<HTMLElement>(`#hud-settings-list li[data-setting="${CSS.escape(label)}"]`)),
    ];
    for (const row of marks) {
      if (!row) continue;
      row.classList.add("hovered");
      if (!row.closest("ol")?.hidden) row.scrollIntoView({ block: "nearest" });
    }
  }

  function render(): void {
    renderNav();
    renderLibrary();
    renderMaterials();
    save();
  }

  root.innerHTML = `
    <div class="hud-col hud-col-left">
    <aside class="hud-library" aria-label="Stamps">
      <div class="hud-library-head">
        <div class="hud-nav">
          <button type="button" class="hud-back" id="hud-back" hidden title="Back to all categories (Backspace)" aria-label="Back to all categories">‹</button>
          <h2 id="hud-library-title">Stamps</h2>
          <span class="hud-nav-count" id="hud-library-count"></span>
          <span class="hud-layout" role="group" aria-label="Show stamps as">
            <button type="button" data-layout="grid" title="Pictures (B switches)" aria-label="Show as pictures">▦</button>
            <button type="button" data-layout="list" title="List with names (B switches)" aria-label="Show as a list">☰</button>
          </span>
        </div>
        <input id="hud-search" type="search" placeholder="Search all stamps" autocomplete="off">
      </div>
      <div class="hud-library-scroll">
        <nav id="hud-categories" class="hud-cat-list" aria-label="Categories"></nav>
        <div id="hud-library-grid" class="hud-library-grid"></div>
      </div>
    </aside>
    </div>
    <div class="hud-col hud-col-right">
    <aside class="hud-materials" id="hud-materials" hidden aria-label="Stamp lists">
      <div class="hud-materials-head">
        <div>
          <h2 id="hud-materials-title">Select a stamp</h2>
          <p class="meta" id="hud-materials-meta"></p>
          <p class="meta credit" id="hud-materials-credit" hidden></p>
        </div>
        <button type="button" class="star" id="hud-star">Star</button>
      </div>
      <div class="list-tabs" role="tablist" aria-label="List">
        <button type="button" role="tab" data-list="shopping" title="Everything to gather before you build (L switches)">Shopping list <span class="tab-count"></span></button>
        <button type="button" role="tab" data-list="settings">Settings <span class="tab-count"></span></button>
      </div>
      <div class="list-tools" id="hud-list-tools"></div>
      <ol id="hud-materials-list"></ol>
      <ol id="hud-settings-list" hidden></ol>
    </aside>
    <aside class="hud-info" id="hud-info" hidden aria-label="Block info" aria-live="polite">
      <h2 class="hud-info-head">Block</h2>
      <div id="hud-info-body"><p class="meta">Hover a block in the view, or a row in a list.</p></div>
    </aside>
    </div>
  `;

  const fold = (panel: string, head: string, key: string, name: string) =>
    makeCollapsible(root.querySelector(panel) as HTMLElement, root.querySelector(head) as HTMLElement, key, name);
  fold(".hud-library", ".hud-library-head", "library", "stamps");
  root.querySelector("#hud-back")!.addEventListener("click", () => goBack());
  root.querySelector(".hud-layout")!.addEventListener("click", (event) => {
    const btn = (event.target as HTMLElement).closest<HTMLButtonElement>("[data-layout]");
    if (btn) setLayout(btn.dataset.layout as LibraryLayout);
  });
  applyLayout();
  root.querySelector("#hud-categories")!.addEventListener("click", (event) => {
    const btn = (event.target as HTMLElement).closest<HTMLButtonElement>(".hud-cat[data-tab]");
    if (btn) openCategory(btn.dataset.tab!);
  });
  fold(".hud-materials", ".hud-materials-head", "materials", "materials");
  fold(".hud-info", ".hud-info-head", "block-info", "block info");
  root.querySelectorAll<HTMLButtonElement>("[data-list]").forEach((tab) =>
    tab.addEventListener("click", () => setListView(tab.dataset.list as ListView)),
  );
  const listsPanel = root.querySelector("#hud-materials") as HTMLElement;
  let rowKey = "";
  const emitRow = (row: ListRowHover | null) => {
    const key = row ? `${row.kind}|${row.kind === "material" ? row.itemId : row.label}` : "";
    if (key === rowKey) return;
    rowKey = key;
    onRowHover(row);
  };
  listsPanel.addEventListener("pointerover", (event) => {
    const li = (event.target as HTMLElement).closest<HTMLElement>("li[data-item], li[data-setting]");
    if (!li) return emitRow(null);
    if (li.dataset.item) emitRow({ kind: "material", itemId: li.dataset.item });
    else emitRow({ kind: "setting", label: li.dataset.setting! });
  });
  listsPanel.addEventListener("pointerleave", () => emitRow(null));
  listsPanel.addEventListener("click", (event) => {
    const target = event.target as HTMLElement;
    const stamp = selectedStamp();
    if (!stamp) return;
    const step = target.closest<HTMLButtonElement>("[data-builds]");
    if (step) {
      builds[stamp.id] = Math.max(1, Math.min(99, buildsOf(stamp) + Number(step.dataset.builds)));
      if (builds[stamp.id] === 1) delete builds[stamp.id];
      writeMap(BUILDS_KEY, builds);
      renderMaterials();
      return;
    }
    if (target.closest("[data-clear]")) {
      const prefix = currentListView() === "shopping" ? "m:" : "s:";
      gathered[stamp.id] = (gathered[stamp.id] ?? []).filter((key) => !key.startsWith(prefix));
      if (!gathered[stamp.id].length) delete gathered[stamp.id];
      writeMap(GATHERED_KEY, gathered);
      renderMaterials();
      return;
    }
    const li = target.closest<HTMLElement>("li[data-item], li[data-setting]");
    if (li) toggleDone(li.dataset.item ? `m:${li.dataset.item}` : `s:${li.dataset.setting}`);
  });

  const hash = location.hash.replace(/^#\/?/, "");
  if (hash) {
    const [tab, id] = hash.split("/");
    state.tab = tab ? decodeURIComponent(tab) : "";
    if (id) state.selectedId = decodeURIComponent(id);
  }

  bindLibraryClicks();
  const search = root.querySelector("#hud-search") as HTMLInputElement;
  mountImport(search, STORE, new Set(catalog.stamps.map(s => s.id)));
  search.value = state.search || "";
  search.addEventListener("input", (event) => {
    state.search = (event.target as HTMLInputElement).value;
    render();
  });

  document.addEventListener("keydown", (event) => {
    if (!ARROW_KEYS.has(event.key) || event.altKey || event.ctrlKey || event.metaKey) return;
    const target = event.target as HTMLElement | null;
    if (target && (target.tagName === "INPUT" || target.tagName === "TEXTAREA" || target.tagName === "SELECT")) {
      return;
    }
    const stamps = gridStamps;
    const current = stamps.findIndex((stamp) => stamp.id === state.selectedId);
    const next = nextLibraryIndex(current, stamps.length, event.key, libraryColumns());
    if (next === null) return;
    event.preventDefault();
    pickStamp(stamps[next]);
  });

  void Promise.all([loadItemAtlas(), loadItemSheet()]).then(([atlas, sheet]) => {
    itemAtlas = atlas;
    itemSheet = sheet;
    renderMaterials();
  });

  render();

  const initial = selectedStamp();
  if (initial) onSelect(initial);

  return {
    select(stampId) {
      if (stampId) {
        const stamp = catalog.stamps.find((item) => item.id === stampId);
        if (stamp) {
          state.selectedId = stamp.id;
          if (!gridStamps.some((item) => item.id === stamp.id)) state.tab = stamp.category;
        }
      }
      render();
    },
    selected: selectedStamp,
    pick(stampId) {
      const stamp = gridStamps.find((item) => item.id === stampId);
      if (!stamp) return false;
      pickStamp(stamp);
      return true;
    },
    visibleIds: () => gridStamps.map((stamp) => stamp.id),
    toggleLayout() {
      setLayout(state.layout === "list" ? "grid" : "list");
    },
    focusSearch() {
      const library = root.querySelector<HTMLElement>(".hud-library");
      if (library?.classList.contains("collapsed")) library.querySelector<HTMLButtonElement>(".panel-fold")?.click();
      search.focus();
      search.select();
    },
    back: goBack,
    listView: currentListView,
    toggleListView() {
      setListView(listView === "shopping" ? "settings" : "shopping");
    },
    showBlockInfo(html) {
      const panel = root.querySelector("#hud-info") as HTMLElement;
      panel.hidden = !selectedStamp();
      if (html === null) return;
      (root.querySelector("#hud-info-body") as HTMLElement).innerHTML = html;
      paintMaterialIcons();
    },
    toggleStar() {
      const stamp = selectedStamp();
      if (!stamp) return;
      state.favorites = state.favorites.includes(stamp.id)
        ? state.favorites.filter((id) => id !== stamp.id)
        : [...state.favorites, stamp.id];
      render();
    },
    setSettings(stampId, rows) {
      const stamp = catalog.stamps.find((item) => item.id === stampId);
      if (!stamp) return;
      stamp.settings = rows;
      if (state.selectedId === stampId) renderMaterials();
    },
    highlightMaterial(itemId, settingLabels = []) {
      const next = itemId || "";
      if (next === hoveredItemId && settingLabels.join("\n") === hoveredSettings.join("\n")) return;
      hoveredItemId = next;
      hoveredSettings = settingLabels;
      applyMaterialHover();
    },
  };
}

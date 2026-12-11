/**
 * Player-set details of a block that its item alone does not give: non-default block state
 * (a repeater's delay, a comparator in subtract mode, an open trapdoor) and what a block
 * entity holds (container slots, sign text, a lectern's book).
 */

export type ContainerSlot = { slot: number; id: string; count: number };

export type BlockContents = {
  items?: ContainerSlot[];
  text?: string[];
  /** Item id of a lectern's book, e.g. writable_book (book and quill). */
  book?: string;
  page?: number;
  pages?: number;
};

const BOOK_NAMES: Record<string, string> = { writable_book: "Book and quill", written_book: "Written book" };

export type ItemNamer = (itemId: string) => string;

export function titleCaseId(itemId: string): string {
  const path = itemId.includes(":") ? itemId.slice(itemId.indexOf(":") + 1) : itemId;
  return path.replaceAll("_", " ").replace(/\b\w/g, (ch) => ch.toUpperCase());
}

export function stateProps(state: string): { base: string; props: Record<string, string> } {
  const open = state.indexOf("[");
  const base = (open < 0 ? state : state.slice(0, open)).replace(/^minecraft:/, "");
  const props: Record<string, string> = {};
  if (open >= 0) {
    for (const part of state.slice(open + 1, state.lastIndexOf("]")).split(",")) {
      const eq = part.indexOf("=");
      if (eq > 0) props[part.slice(0, eq).trim()] = part.slice(eq + 1).trim();
    }
  }
  return { base, props };
}

const clicks = (n: number) => (n === 1 ? "right-click once" : `right-click ${n} times`);

/** Non-default settings a builder must make by hand, each as a short instruction. */
export function stateSettings(state: string, name: ItemNamer = titleCaseId): string[] {
  const { base, props } = stateProps(state);
  const out: string[] = [];
  if (base === "repeater" && props.delay && props.delay !== "1") {
    const delay = Number(props.delay);
    out.push(`Delay ${delay} ticks (${clicks(delay - 1)} after placing)`);
  }
  if (base === "comparator" && props.mode === "subtract") out.push("Subtract mode (right-click once; front torch lit)");
  if (base === "note_block" && props.note && props.note !== "0") {
    out.push(`Note ${props.note} (${clicks(Number(props.note))})`);
  }
  if (base === "daylight_detector" && props.inverted === "true") out.push("Inverted (right-click once)");
  if (/(_trapdoor|_door|fence_gate)$/.test(base) && props.open === "true") out.push("Open");
  if (base === "lever" && props.powered === "true") out.push("Switched on");
  if (props.waterlogged === "true") out.push("Waterlogged (pour a water bucket into it)");
  if (/item_frame$/.test(base) && props.item) out.push(`Shows ${name(props.item)}`);
  if (/candle/.test(base) && props.lit === "true") out.push("Lit");
  if (/campfire$/.test(base) && props.lit === "false") out.push("Put out");
  return out;
}

/** What a block entity holds, as lines; slots are numbered from 1 as players count them. */
export function contentsLines(contents: BlockContents | undefined, name: ItemNamer = titleCaseId): string[] {
  if (!contents) return [];
  const out: string[] = [];
  const items = (contents.items ?? []).filter((item) => item.count > 0).sort((a, b) => a.slot - b.slot);
  if (items.length) {
    out.push("Holds " + items.map((item) => `${item.count} ${name(item.id)} in slot ${item.slot + 1}`).join(", "));
  }
  const text = (contents.text ?? []).filter((line) => line.trim());
  if (text.length) out.push(`Reads "${text.join(" ")}"`);
  if (contents.book) {
    const book = BOOK_NAMES[contents.book] ?? name(contents.book);
    const pages = contents.pages ? `${contents.pages} pages, turned to page ${(contents.page ?? 0) + 1}` : "no pages";
    out.push(`${book} on it: ${pages}`);
  }
  return out;
}

export type StampBlockNote = { x: number; y: number; z: number; note: string };

export type SettingsRow = {
  label: string;
  count: number;
  itemId: string;
  /** Block indices (x + z*width + y*width*length) of every block with this setting. */
  cells: number[];
};

/**
 * The Settings-list labels for one block: its non-default state, then what it holds, each prefixed by the block's
 * name, e.g. "Redstone Repeater: Delay 4 ticks (right-click 3 times after placing)".
 */
export function blockSettingLabels(state: string, held: BlockContents | undefined, name: ItemNamer = titleCaseId): string[] {
  const block = name(stateProps(state).base);
  const labels: string[] = [];
  const settings = stateSettings(state, name);
  if (settings.length) labels.push(`${block}: ${settings.join("; ")}`);
  const lines = contentsLines(held, name);
  if (lines.length) labels.push(`${block}: ${lines.join("; ")}`);
  return labels;
}

/**
 * Every distinct non-default setting and filled block entity (lectern book, container slots, sign text) in a volume,
 * with how many blocks need it and the item that block is placed from.
 */
export function settingsSummary(
  blocks: Uint16Array,
  palette: string[],
  name: ItemNamer = titleCaseId,
  contents?: Map<number, BlockContents>,
  itemOf: (state: string) => string = (state) => `minecraft:${stateProps(state).base}`,
): SettingsRow[] {
  const perPalette = palette.map((state) => blockSettingLabels(state, undefined, name)[0] ?? "");
  const rows = new Map<string, SettingsRow>();
  const add = (label: string, state: string, cell: number) => {
    const row = rows.get(label);
    if (row) {
      row.count++;
      row.cells.push(cell);
    } else rows.set(label, { label, count: 1, itemId: itemOf(state), cells: [cell] });
  };
  blocks.forEach((index, cell) => {
    if (perPalette[index]) add(perPalette[index], palette[index], cell);
  });
  for (const [cell, held] of contents ?? []) {
    const state = palette[blocks[cell]] ?? "";
    const lines = contentsLines(held, name);
    if (lines.length) add(`${name(stateProps(state).base)}: ${lines.join("; ")}`, state, cell);
  }
  return [...rows.values()].sort((a, b) => a.label.localeCompare(b.label));
}

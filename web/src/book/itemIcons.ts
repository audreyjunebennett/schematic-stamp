export const ITEM_ICON_DISPLAY = 64;

export type ItemAtlas = {
  cell: number;
  atlas: string;
  width: number;
  height: number;
  icons: Record<string, [number, number]>;
};

let sheetPromise: Promise<HTMLImageElement> | null = null;

export async function loadItemAtlas(): Promise<ItemAtlas | null> {
  const res = await fetch("/mc-assets/items.json");
  if (!res.ok) return null;
  return (await res.json()) as ItemAtlas;
}

export function loadItemSheet(src = "/mc-assets/items.png"): Promise<HTMLImageElement> {
  if (!sheetPromise) {
    sheetPromise = new Promise((resolve, reject) => {
      const img = new Image();
      img.onload = () => resolve(img);
      img.onerror = () => reject(new Error(`Failed to load ${src}`));
      img.src = src;
    });
  }
  return sheetPromise;
}

export function itemIconCell(atlas: ItemAtlas | null, itemId: string): [number, number] | null {
  if (!atlas) return null;
  const pos = atlas.icons[itemId];
  return pos ? [pos[0], pos[1]] : null;
}

export function paintItemIcon(
  canvas: HTMLCanvasElement,
  sheet: HTMLImageElement,
  atlas: ItemAtlas,
  itemId: string,
): boolean {
  const pos = itemIconCell(atlas, itemId);
  if (!pos) return false;
  const dpr = typeof window !== "undefined" ? window.devicePixelRatio || 1 : 1;
  const dest = Math.max(1, Math.round(ITEM_ICON_DISPLAY * dpr));
  canvas.style.width = `${ITEM_ICON_DISPLAY}px`;
  canvas.style.height = `${ITEM_ICON_DISPLAY}px`;
  if (canvas.width !== dest) canvas.width = dest;
  if (canvas.height !== dest) canvas.height = dest;
  const ctx = canvas.getContext("2d", { alpha: true });
  if (!ctx) return false;
  ctx.imageSmoothingEnabled = false;
  ctx.clearRect(0, 0, dest, dest);
  ctx.drawImage(sheet, pos[0], pos[1], atlas.cell, atlas.cell, 0, 0, dest, dest);
  return true;
}

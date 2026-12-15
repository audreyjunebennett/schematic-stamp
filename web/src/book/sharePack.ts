import { zip, type Zippable } from "fflate";

/** How a stamp's source lets you use it; written to catalog.json by tools/stamp_origin.py. */
export type LicenceKind = "bought" | "ours" | "private" | "unlicensed";

export type SourceInfo = { name: string; licence: string; kind: LicenceKind };

export const LICENCE_LABELS: Record<LicenceKind | "unknown", { short: string; long: string }> = {
  bought: { short: "Bought", long: "Paid for: licensed to you for your own use" },
  ours: { short: "Ours", long: "Drawn in this repository: free for anyone" },
  private: { short: "Private", long: "Someone's own save, shared with you privately" },
  unlicensed: { short: "No licence", long: "Free to download, but no licence stated: the maker keeps all rights" },
  unknown: { short: "Unknown", long: "Source not recorded" },
};

export function licenceOf(src: string | undefined, sources: Record<string, SourceInfo> | undefined): {
  kind: LicenceKind | "unknown";
  short: string;
  title: string;
} {
  const source = src ? sources?.[src] : undefined;
  const kind = source?.kind ?? "unknown";
  const text = LICENCE_LABELS[kind];
  const title = source ? `${text.long}. ${source.name}${source.licence ? ` (${source.licence})` : ""}` : text.long;
  return { kind, short: text.short, title };
}

/** Counts by licence kind, for the Share bar. */
export function licenceMix(srcs: (string | undefined)[], sources: Record<string, SourceInfo> | undefined): Map<string, number> {
  const counts = new Map<string, number>();
  for (const src of srcs) {
    const { short } = licenceOf(src, sources);
    counts.set(short, (counts.get(short) ?? 0) + 1);
  }
  return counts;
}

const BLUEPRINT = [22, 70, 140];

/**
 * A blueprint look from a picture: white edge lines on blueprint blue with a faint grid.
 * The background is the colour of the picture's corner.
 */
export function blueprintFrom(image: CanvasImageSource, size = 128): string {
  const canvas = document.createElement("canvas");
  canvas.width = canvas.height = size;
  const ctx = canvas.getContext("2d", { willReadFrequently: true })!;
  ctx.drawImage(image, 0, 0, size, size);
  const src = ctx.getImageData(0, 0, size, size).data;
  const lum = new Float32Array(size * size);
  const solid = new Uint8Array(size * size);
  const [br, bg, bb] = [src[0], src[1], src[2]];
  for (let i = 0; i < size * size; i++) {
    const r = src[i * 4], g = src[i * 4 + 1], b = src[i * 4 + 2], a = src[i * 4 + 3];
    lum[i] = 0.299 * r + 0.587 * g + 0.114 * b;
    const far = Math.abs(r - br) + Math.abs(g - bg) + Math.abs(b - bb);
    solid[i] = a > 40 && far > 45 ? 1 : 0;
  }
  const out = ctx.createImageData(size, size);
  const px = out.data;
  for (let y = 0; y < size; y++) {
    for (let x = 0; x < size; x++) {
      const i = y * size + x;
      const at = (dx: number, dy: number) => {
        const xx = Math.min(size - 1, Math.max(0, x + dx));
        const yy = Math.min(size - 1, Math.max(0, y + dy));
        return lum[yy * size + xx] + solid[yy * size + xx] * 90;
      };
      const gx = at(1, -1) + 2 * at(1, 0) + at(1, 1) - at(-1, -1) - 2 * at(-1, 0) - at(-1, 1);
      const gy = at(-1, 1) + 2 * at(0, 1) + at(1, 1) - at(-1, -1) - 2 * at(0, -1) - at(1, -1);
      const edge = Math.min(1, Math.max(0, (Math.hypot(gx, gy) - 40) / 120));
      const grid = x % 16 === 0 || y % 16 === 0 ? 0.13 : x % 4 === 0 || y % 4 === 0 ? 0.04 : 0;
      const shade = 1 - 0.18 * Math.hypot(x - size / 2, y - size / 2) / size;
      const white = Math.max(edge * 0.95, solid[i] ? 0.07 : 0, grid);
      for (let c = 0; c < 3; c++) px[i * 4 + c] = BLUEPRINT[c] * shade * (1 - white) + 245 * white;
      px[i * 4 + 3] = 255;
    }
  }
  ctx.putImageData(out, 0, 0);
  return canvas.toDataURL("image/png");
}

export type PackStamp = { id: string; category: string; name: string; schem: string; src?: string };

function credits(stamps: PackStamp[], sources: Record<string, SourceInfo> | undefined, infos: Map<string, any>): string {
  const lines = [
    "Stamp pack from Schematic Stamp",
    `${stamps.length} stamps, ${new Date().toISOString().slice(0, 10)}`,
    "",
    "Each stamp: its folder, who made it, where it came from and on what terms.",
    "",
  ];
  for (const stamp of stamps) {
    const info = infos.get(stamp.id) ?? {};
    const licence = licenceOf(stamp.src, sources);
    lines.push(`${stamp.category}/${stamp.id}  ${stamp.name}`);
    if (info.author) lines.push(`  by ${info.author}`);
    if (info.source) lines.push(`  from ${info.source}`);
    lines.push(`  ${licence.short}: ${licence.title}`, "");
  }
  return lines.join("\n");
}

/** Zip each stamp's schematic.schem and stamp.json with a credits file; onProgress gets (done, total). */
export async function buildPack(
  stamps: PackStamp[],
  sources: Record<string, SourceInfo> | undefined,
  onProgress: (done: number, total: number) => void = () => {},
): Promise<Blob> {
  const files: Zippable = {};
  const infos = new Map<string, any>();
  let done = 0;
  const queue = [...stamps];
  const worker = async () => {
    for (let stamp = queue.shift(); stamp; stamp = queue.shift()) {
      const dir = `stamps/${stamp.category}/${stamp.id}`;
      const [schem, json] = await Promise.all([
        fetch(stamp.schem).then((res) => (res.ok ? res.arrayBuffer() : null)),
        fetch(stamp.schem.replace(/schematic\.schem$/, "stamp.json")).then((res) => (res.ok ? res.text() : null)),
      ]);
      if (schem) files[`${dir}/schematic.schem`] = [new Uint8Array(schem), { level: 0 }];
      if (json) {
        files[`${dir}/stamp.json`] = new TextEncoder().encode(json);
        try {
          infos.set(stamp.id, JSON.parse(json));
        } catch {
          /* credits without author */
        }
      }
      onProgress(++done, stamps.length);
    }
  };
  await Promise.all(Array.from({ length: 6 }, worker));
  files["CREDITS.txt"] = new TextEncoder().encode(credits(stamps, sources, infos));
  const data = await new Promise<Uint8Array>((resolve, reject) =>
    zip(files, { level: 6 }, (error, out) => (error ? reject(error) : resolve(out))),
  );
  return new Blob([data as Uint8Array<ArrayBuffer>], { type: "application/zip" });
}

export function download(blob: Blob, name: string): void {
  const url = URL.createObjectURL(blob);
  const a = Object.assign(document.createElement("a"), { href: url, download: name });
  document.body.append(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 10_000);
}

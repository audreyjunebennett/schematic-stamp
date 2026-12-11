export type Quad = {
  verts: number[][];
  uvs: number[][];
  shade: number;
  tint: number[];
  cull?: string;
};

export type BakedState = {
  opaque: boolean;
  quads: Quad[];
};

export type McAssets = {
  empty: string[];
  atlas: string;
  states: Record<string, BakedState>;
};

export type MeshArrays = {
  positions: Float32Array;
  uvs: Float32Array;
  colors: Float32Array;
  center: [number, number, number];
  min: [number, number, number];
  max: [number, number, number];
  extent: number;
};

const CULL_DELTA: Record<string, [number, number, number]> = {
  east: [1, 0, 0],
  west: [-1, 0, 0],
  up: [0, 1, 0],
  down: [0, -1, 0],
  south: [0, 0, 1],
  north: [0, 0, -1],
};

const TRIANGLES: Array<[number, number, number]> = [
  [0, 1, 2],
  [0, 2, 3],
];

export function baseName(state: string): string {
  const bracket = state.indexOf("[");
  return bracket === -1 ? state : state.slice(0, bracket);
}

export function idxXyz(x: number, y: number, z: number, width: number, length: number): number {
  return x + z * width + y * width * length;
}

export type VoxelHidden = (x: number, y: number, z: number) => boolean;

function isEmpty(state: string, empty: Set<string>, x: number, y: number, z: number, hidden?: VoxelHidden): boolean {
  if (hidden?.(x, y, z)) return true;
  return empty.has(baseName(state));
}

function neighborOk(
  face: string | undefined,
  x: number,
  y: number,
  z: number,
  width: number,
  height: number,
  length: number,
  stateAt: (x: number, y: number, z: number) => string,
  assets: McAssets,
  empty: Set<string>,
  hidden?: VoxelHidden,
): boolean {
  if (!face || !(face in CULL_DELTA)) return true;
  const [dx, dy, dz] = CULL_DELTA[face];
  const nx = x + dx;
  const ny = y + dy;
  const nz = z + dz;
  if (nx < 0 || ny < 0 || nz < 0 || nx >= width || ny >= height || nz >= length) return true;
  const neighbor = stateAt(nx, ny, nz);
  if (isEmpty(neighbor, empty, nx, ny, nz, hidden)) return true;
  return !assets.states[neighbor]?.opaque;
}

export function buildSchematicMesh(
  width: number,
  height: number,
  length: number,
  blocks: Uint16Array,
  palette: string[],
  assets: McAssets,
  hidden?: VoxelHidden,
): MeshArrays {
  const empty = new Set(assets.empty);
  const positions: number[] = [];
  const uvs: number[] = [];
  const colors: number[] = [];
  const stateAt = (x: number, y: number, z: number): string =>
    palette[blocks[idxXyz(x, y, z, width, length)]] ?? "minecraft:air";

  for (let z = 0; z < length; z++) {
    for (let y = 0; y < height; y++) {
      for (let x = 0; x < width; x++) {
        const state = stateAt(x, y, z);
        if (isEmpty(state, empty, x, y, z, hidden)) continue;
        const baked = assets.states[state];
        if (!baked) continue;
        for (const quad of baked.quads) {
          if (quad.cull && !neighborOk(quad.cull, x, y, z, width, height, length, stateAt, assets, empty, hidden)) {
            continue;
          }
          const [tr, tg, tb] = quad.tint;
          const color = [tr * quad.shade, tg * quad.shade, tb * quad.shade];
          for (const [a, b, c] of TRIANGLES) {
            for (const k of [a, b, c]) {
              const [px, py, pz] = quad.verts[k];
              positions.push(px + x, py + y, pz + z);
              uvs.push(quad.uvs[k][0], quad.uvs[k][1]);
              colors.push(color[0], color[1], color[2]);
            }
          }
        }
      }
    }
  }

  if (positions.length === 0) {
    return {
      positions: new Float32Array(),
      uvs: new Float32Array(),
      colors: new Float32Array(),
      center: [width / 2, height / 2, length / 2],
      min: [0, 0, 0],
      max: [width, height, length],
      extent: 1,
    };
  }

  let minX = Infinity;
  let minY = Infinity;
  let minZ = Infinity;
  let maxX = -Infinity;
  let maxY = -Infinity;
  let maxZ = -Infinity;
  for (let i = 0; i < positions.length; i += 3) {
    minX = Math.min(minX, positions[i]);
    maxX = Math.max(maxX, positions[i]);
    minY = Math.min(minY, positions[i + 1]);
    maxY = Math.max(maxY, positions[i + 1]);
    minZ = Math.min(minZ, positions[i + 2]);
    maxZ = Math.max(maxZ, positions[i + 2]);
  }
  const min: [number, number, number] = [minX, minY, minZ];
  const max: [number, number, number] = [maxX, maxY, maxZ];
  const center: [number, number, number] = [(minX + maxX) / 2, (minY + maxY) / 2, (minZ + maxZ) / 2];
  const extent = Math.hypot(maxX - minX, maxY - minY, maxZ - minZ) || 1;
  return {
    positions: new Float32Array(positions),
    uvs: new Float32Array(uvs),
    colors: new Float32Array(colors),
    center,
    min,
    max,
    extent,
  };
}

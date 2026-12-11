import type { SchematicVolume } from "../schem/parseSchem";
import { baseName, idxXyz } from "../schem/meshBuild";

export type VoxelHit = {
  x: number;
  y: number;
  z: number;
  state: string;
};

function intersectAabb(
  ox: number,
  oy: number,
  oz: number,
  dx: number,
  dy: number,
  dz: number,
  maxX: number,
  maxY: number,
  maxZ: number,
): number | null {
  const tmin = [
    dx !== 0 ? (0 - ox) / dx : ox >= 0 && ox < maxX ? 0 : Infinity,
    dy !== 0 ? (0 - oy) / dy : oy >= 0 && oy < maxY ? 0 : Infinity,
    dz !== 0 ? (0 - oz) / dz : oz >= 0 && oz < maxZ ? 0 : Infinity,
  ];
  const tmax = [
    dx !== 0 ? (maxX - ox) / dx : ox >= 0 && ox < maxX ? Infinity : -Infinity,
    dy !== 0 ? (maxY - oy) / dy : oy >= 0 && oy < maxY ? Infinity : -Infinity,
    dz !== 0 ? (maxZ - oz) / dz : oz >= 0 && oz < maxZ ? Infinity : -Infinity,
  ];
  let enter = 0;
  let leave = Infinity;
  for (let i = 0; i < 3; i++) {
    const a = Math.min(tmin[i], tmax[i]);
    const b = Math.max(tmin[i], tmax[i]);
    enter = Math.max(enter, a);
    leave = Math.min(leave, b);
  }
  if (leave < enter || leave < 0) return null;
  return Math.max(0, enter);
}

/** First non-empty voxel along a ray in schematic grid space. */
export function pickVoxel(
  volume: SchematicVolume,
  empty: Set<string>,
  ox: number,
  oy: number,
  oz: number,
  dx: number,
  dy: number,
  dz: number,
  hidden?: (x: number, y: number, z: number) => boolean,
): VoxelHit | null {
  const { width, height, length, blocks, palette } = volume;
  const tEnter = intersectAabb(ox, oy, oz, dx, dy, dz, width, height, length);
  if (tEnter === null) return null;
  let x = ox + dx * (tEnter + 1e-6);
  let y = oy + dy * (tEnter + 1e-6);
  let z = oz + dz * (tEnter + 1e-6);
  let ix = Math.floor(x);
  let iy = Math.floor(y);
  let iz = Math.floor(z);
  const stepX = dx > 0 ? 1 : dx < 0 ? -1 : 0;
  const stepY = dy > 0 ? 1 : dy < 0 ? -1 : 0;
  const stepZ = dz > 0 ? 1 : dz < 0 ? -1 : 0;
  const tDeltaX = stepX !== 0 ? Math.abs(1 / dx) : Infinity;
  const tDeltaY = stepY !== 0 ? Math.abs(1 / dy) : Infinity;
  const tDeltaZ = stepZ !== 0 ? Math.abs(1 / dz) : Infinity;
  let tMaxX = stepX !== 0 ? Math.abs((ix + (stepX > 0 ? 1 : 0) - x) / dx) : Infinity;
  let tMaxY = stepY !== 0 ? Math.abs((iy + (stepY > 0 ? 1 : 0) - y) / dy) : Infinity;
  let tMaxZ = stepZ !== 0 ? Math.abs((iz + (stepZ > 0 ? 1 : 0) - z) / dz) : Infinity;
  const limit = width + height + length + 4;
  for (let i = 0; i < limit; i++) {
    if (ix >= 0 && iy >= 0 && iz >= 0 && ix < width && iy < height && iz < length) {
      const state = palette[blocks[idxXyz(ix, iy, iz, width, length)]] ?? "minecraft:air";
      if (!empty.has(baseName(state)) && !hidden?.(ix, iy, iz)) return { x: ix, y: iy, z: iz, state };
    } else if (i > 0) {
      return null;
    }
    if (tMaxX < tMaxY && tMaxX < tMaxZ) {
      ix += stepX;
      tMaxX += tDeltaX;
    } else if (tMaxY < tMaxZ) {
      iy += stepY;
      tMaxY += tDeltaY;
    } else {
      iz += stepZ;
      tMaxZ += tDeltaZ;
    }
  }
  return null;
}

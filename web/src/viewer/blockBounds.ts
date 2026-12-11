export type Vec3 = [number, number, number];

export type Aabb = {
  min: Vec3;
  max: Vec3;
};

export const UNIT_CUBE: Aabb = {
  min: [0, 0, 0],
  max: [1, 1, 1],
};

const PIXEL = 16;

function copyAabb(aabb: Aabb): Aabb {
  return { min: [...aabb.min], max: [...aabb.max] };
}

/** Visual AABB of baked block quads, or a unit cube when the model has no verts. */
export function blockAabb(quads: Array<{ verts: number[][] }>): Aabb {
  let minX = Infinity;
  let minY = Infinity;
  let minZ = Infinity;
  let maxX = -Infinity;
  let maxY = -Infinity;
  let maxZ = -Infinity;
  for (const quad of quads) {
    for (const vert of quad.verts) {
      minX = Math.min(minX, vert[0]);
      minY = Math.min(minY, vert[1]);
      minZ = Math.min(minZ, vert[2]);
      maxX = Math.max(maxX, vert[0]);
      maxY = Math.max(maxY, vert[1]);
      maxZ = Math.max(maxZ, vert[2]);
    }
  }
  if (!Number.isFinite(minX)) return copyAabb(UNIT_CUBE);
  return { min: [minX, minY, minZ], max: [maxX, maxY, maxZ] };
}

export function expandAabb(aabb: Aabb, pad: number): Aabb {
  return {
    min: [aabb.min[0] - pad, aabb.min[1] - pad, aabb.min[2] - pad],
    max: [aabb.max[0] + pad, aabb.max[1] + pad, aabb.max[2] + pad],
  };
}

/** Twelve edges of an AABB as packed line pairs (xyz, xyz, …). */
export function aabbEdges(aabb: Aabb): number[] {
  const [x0, y0, z0] = aabb.min;
  const [x1, y1, z1] = aabb.max;
  return [
    x0, y0, z0, x1, y0, z0,
    x1, y0, z0, x1, y0, z1,
    x1, y0, z1, x0, y0, z1,
    x0, y0, z1, x0, y0, z0,
    x0, y1, z0, x1, y1, z0,
    x1, y1, z0, x1, y1, z1,
    x1, y1, z1, x0, y1, z1,
    x0, y1, z1, x0, y1, z0,
    x0, y0, z0, x0, y1, z0,
    x1, y0, z0, x1, y1, z0,
    x1, y0, z1, x1, y1, z1,
    x0, y0, z1, x0, y1, z1,
  ];
}

function quantize(value: number): number {
  return Math.round(value * PIXEL);
}

function edgeKey(a: number[], b: number[]): string {
  const ka = `${quantize(a[0])},${quantize(a[1])},${quantize(a[2])}`;
  const kb = `${quantize(b[0])},${quantize(b[1])},${quantize(b[2])}`;
  return ka < kb ? `${ka}|${kb}` : `${kb}|${ka}`;
}

/** Unique outer edges of baked quads, packed as line pairs. */
export function blockShapeEdges(quads: Array<{ verts: number[][] }>): number[] {
  const seen = new Set<string>();
  const out: number[] = [];
  for (const quad of quads) {
    const verts = quad.verts;
    const count = verts.length;
    if (count < 2) continue;
    for (let i = 0; i < count; i++) {
      const a = verts[i];
      const b = verts[(i + 1) % count];
      const key = edgeKey(a, b);
      if (seen.has(key)) continue;
      seen.add(key);
      out.push(a[0], a[1], a[2], b[0], b[1], b[2]);
    }
  }
  return out;
}

/** Grow packed line verts from the AABB center so they sit just outside the mesh. */
export function scaleEdgesFromCenter(positions: number[], aabb: Aabb, scale: number): number[] {
  const cx = (aabb.min[0] + aabb.max[0]) / 2;
  const cy = (aabb.min[1] + aabb.max[1]) / 2;
  const cz = (aabb.min[2] + aabb.max[2]) / 2;
  const out = new Array<number>(positions.length);
  for (let i = 0; i < positions.length; i += 3) {
    out[i] = cx + (positions[i] - cx) * scale;
    out[i + 1] = cy + (positions[i + 1] - cy) * scale;
    out[i + 2] = cz + (positions[i + 2] - cz) * scale;
  }
  return out;
}

/** World-space origin of a voxel after the schematic mesh is centered on the ground. */
export function voxelWorldOrigin(
  x: number,
  y: number,
  z: number,
  mesh: { center: [number, number, number]; min: [number, number, number] },
): Vec3 {
  return [x - mesh.center[0], y - mesh.min[1], z - mesh.center[2]];
}

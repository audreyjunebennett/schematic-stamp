import * as THREE from "three";
import { LineMaterial } from "three/examples/jsm/lines/LineMaterial.js";
import { LineSegments2 } from "three/examples/jsm/lines/LineSegments2.js";
import { LineSegmentsGeometry } from "three/examples/jsm/lines/LineSegmentsGeometry.js";
import { baseName, idxXyz } from "../schem/meshBuild";
import type { SchematicVolume } from "../schem/parseSchem";

const GRID_COLOR = 0x111111;

export type GridBox = {
  minX: number;
  minY: number;
  minZ: number;
  maxX: number;
  maxY: number;
  maxZ: number;
};

export type BlockGrid = {
  set(
    volume: SchematicVolume | null,
    mesh: { center: [number, number, number]; min: [number, number, number] } | null,
    empty: Set<string>,
    hidden?: (x: number, y: number, z: number) => boolean,
  ): void;
  setEnabled(on: boolean): void;
  enabled(): boolean;
  dispose(): void;
};

export function volumeGridEdgeCount(width: number, height: number, length: number): number {
  return (
    width * (height + 1) * (length + 1) +
    height * (width + 1) * (length + 1) +
    length * (width + 1) * (height + 1)
  );
}

/** Inclusive voxel bounds of solid blocks, or the schematic size if the volume is empty. */
export function schematicGridBox(volume: SchematicVolume, empty: Set<string>): GridBox {
  const { width, height, length, blocks, palette } = volume;
  let minX = width;
  let minY = height;
  let minZ = length;
  let maxX = -1;
  let maxY = -1;
  let maxZ = -1;
  for (let z = 0; z < length; z++) {
    for (let y = 0; y < height; y++) {
      for (let x = 0; x < width; x++) {
        const state = palette[blocks[idxXyz(x, y, z, width, length)]] ?? "minecraft:air";
        if (empty.has(baseName(state))) continue;
        minX = Math.min(minX, x);
        minY = Math.min(minY, y);
        minZ = Math.min(minZ, z);
        maxX = Math.max(maxX, x);
        maxY = Math.max(maxY, y);
        maxZ = Math.max(maxZ, z);
      }
    }
  }
  if (maxX < minX) {
    return { minX: 0, minY: 0, minZ: 0, maxX: width - 1, maxY: height - 1, maxZ: length - 1 };
  }
  return { minX, minY, minZ, maxX, maxY, maxZ };
}

/** Lattice from the first solid to the last on each axis — empty cells inside stay, nothing past the schematic. */
export function buildBlockGridEdges(volume: SchematicVolume, empty: Set<string>): number[] {
  const box = schematicGridBox(volume, empty);
  const x0 = box.minX;
  const y0 = box.minY;
  const z0 = box.minZ;
  const x1 = box.maxX + 1;
  const y1 = box.maxY + 1;
  const z1 = box.maxZ + 1;
  const out: number[] = [];
  for (let y = y0; y <= y1; y++) {
    for (let z = z0; z <= z1; z++) {
      for (let x = x0; x < x1; x++) {
        out.push(x, y, z, x + 1, y, z);
      }
    }
  }
  for (let x = x0; x <= x1; x++) {
    for (let z = z0; z <= z1; z++) {
      for (let y = y0; y < y1; y++) {
        out.push(x, y, z, x, y + 1, z);
      }
    }
  }
  for (let x = x0; x <= x1; x++) {
    for (let y = y0; y <= y1; y++) {
      for (let z = z0; z < z1; z++) {
        out.push(x, y, z, x, y, z + 1);
      }
    }
  }
  return out;
}

export function offsetGridEdges(
  edges: number[],
  mesh: { center: [number, number, number]; min: [number, number, number] },
): number[] {
  const ox = -mesh.center[0];
  const oy = -mesh.min[1];
  const oz = -mesh.center[2];
  const out = new Array<number>(edges.length);
  for (let i = 0; i < edges.length; i += 3) {
    out[i] = edges[i] + ox;
    out[i + 1] = edges[i + 1] + oy;
    out[i + 2] = edges[i + 2] + oz;
  }
  return out;
}

export function createBlockGrid(scene: THREE.Scene, renderer: THREE.WebGLRenderer): BlockGrid {
  const geometry = new LineSegmentsGeometry();
  geometry.setPositions([0, 0, 0, 0, 0, 0]);
  const material = new LineMaterial({
    color: GRID_COLOR,
    linewidth: 1.15,
    transparent: false,
    depthTest: true,
    depthWrite: false,
    worldUnits: false,
    toneMapped: false,
  });
  const lines = new LineSegments2(geometry, material);
  lines.name = "block-grid";
  lines.frustumCulled = false;
  lines.renderOrder = 7;
  lines.visible = false;
  scene.add(lines);

  let on = false;
  let hasLines = false;

  const syncResolution = (): void => {
    material.resolution.set(renderer.domElement.clientWidth, renderer.domElement.clientHeight);
  };
  syncResolution();
  window.addEventListener("resize", syncResolution);

  const applyVisible = (): void => {
    lines.visible = on && hasLines;
  };

  return {
    set(volume, mesh, empty) {
      if (!volume || !mesh) {
        hasLines = false;
        applyVisible();
        return;
      }
      const edges = offsetGridEdges(buildBlockGridEdges(volume, empty), mesh);
      const next = new LineSegmentsGeometry();
      hasLines = edges.length >= 6;
      next.setPositions(hasLines ? edges : [0, 0, 0, 0, 0, 0]);
      lines.geometry.dispose();
      lines.geometry = next;
      syncResolution();
      applyVisible();
    },
    setEnabled(next) {
      on = next;
      applyVisible();
    },
    enabled: () => on,
    dispose() {
      window.removeEventListener("resize", syncResolution);
      scene.remove(lines);
      lines.geometry.dispose();
      lines.material.dispose();
    },
  };
}

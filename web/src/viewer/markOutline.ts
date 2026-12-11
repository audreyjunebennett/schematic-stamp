/**
 * Outlines many blocks at once, seen through other blocks: every block of a hovered shopping-list or settings row.
 */
import * as THREE from "three";
import { LineMaterial } from "three/examples/jsm/lines/LineMaterial.js";
import { LineSegments2 } from "three/examples/jsm/lines/LineSegments2.js";
import { LineSegmentsGeometry } from "three/examples/jsm/lines/LineSegmentsGeometry.js";
import type { McAssets, MeshArrays } from "../schem/meshBuild";
import type { SchematicVolume } from "../schem/parseSchem";
import { aabbEdges, blockAabb, expandAabb, voxelWorldOrigin } from "./blockBounds";

const MAX_MARKS = 4000;
const PAD = 0.06;

export type MarkOutline = {
  /** Outline these block indices; an empty list clears the marks. */
  set(cells: number[], volume: SchematicVolume | null, assets: McAssets | null, mesh: MeshArrays | null): void;
};

/** x, y, z of a block index in a volume. */
export function cellXyz(cell: number, width: number, length: number): [number, number, number] {
  const layer = width * length;
  const y = Math.floor(cell / layer);
  const rest = cell - y * layer;
  const z = Math.floor(rest / width);
  return [rest - z * width, y, z];
}

export function createMarkOutline(
  scene: THREE.Scene,
  renderer: THREE.WebGLRenderer,
  color = 0x5fd4ff,
  opacity = 0.9,
  renderOrder = 10,
): MarkOutline {
  const material = new LineMaterial({
    color,
    linewidth: 2,
    transparent: true,
    opacity,
    depthTest: false,
    depthWrite: false,
    worldUnits: false,
  });
  const lines = new LineSegments2(new LineSegmentsGeometry(), material);
  lines.frustumCulled = false;
  lines.renderOrder = renderOrder;
  lines.visible = false;
  scene.add(lines);
  let lastKey = "";

  const syncResolution = () => material.resolution.set(renderer.domElement.clientWidth, renderer.domElement.clientHeight);
  window.addEventListener("resize", syncResolution);

  return {
    set(cells, volume, assets, mesh) {
      const key = cells.length && volume ? `${volume.blocks.length}|${cells.slice(0, MAX_MARKS).join(",")}` : "";
      if (key === lastKey) return;
      lastKey = key;
      if (!key || !volume || !mesh) {
        lines.visible = false;
        return;
      }
      const positions: number[] = [];
      for (const cell of cells.slice(0, MAX_MARKS)) {
        const [x, y, z] = cellXyz(cell, volume.width, volume.length);
        const state = volume.palette[volume.blocks[cell]];
        const edges = aabbEdges(expandAabb(blockAabb(assets?.states[state]?.quads ?? []), PAD));
        const [ox, oy, oz] = voxelWorldOrigin(x, y, z, mesh);
        for (let i = 0; i < edges.length; i += 3) positions.push(edges[i] + ox, edges[i + 1] + oy, edges[i + 2] + oz);
      }
      const geometry = new LineSegmentsGeometry();
      geometry.setPositions(positions);
      lines.geometry.dispose();
      lines.geometry = geometry;
      lines.visible = true;
      syncResolution();
    },
  };
}

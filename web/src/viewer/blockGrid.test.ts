import assert from "node:assert/strict";
import { describe, it } from "node:test";
import { idxXyz } from "../schem/meshBuild";
import type { SchematicVolume } from "../schem/parseSchem";
import {
  buildBlockGridEdges,
  offsetGridEdges,
  schematicGridBox,
  volumeGridEdgeCount,
} from "./blockGrid";

const empty = new Set(["minecraft:air"]);

function volume(width: number, height: number, length: number, blocks: number[], palette: string[]): SchematicVolume {
  return {
    width,
    height,
    length,
    blocks: Uint16Array.from(blocks),
    palette,
  };
}

describe("schematicGridBox", () => {
  it("uses the farthest solid voxels on each axis", () => {
    const schem = volume(5, 3, 4, new Array(5 * 3 * 4).fill(0), ["minecraft:air", "minecraft:oak_planks"]);
    schem.blocks[idxXyz(1, 0, 2, 5, 4)] = 1;
    schem.blocks[idxXyz(3, 2, 2, 5, 4)] = 1;
    assert.deepEqual(schematicGridBox(schem, empty), {
      minX: 1,
      minY: 0,
      minZ: 2,
      maxX: 3,
      maxY: 2,
      maxZ: 2,
    });
  });

  it("falls back to the schematic size when there are no solids", () => {
    const schem = volume(2, 1, 3, [0, 0, 0, 0, 0, 0], ["minecraft:air"]);
    assert.deepEqual(schematicGridBox(schem, empty), {
      minX: 0,
      minY: 0,
      minZ: 0,
      maxX: 1,
      maxY: 0,
      maxZ: 2,
    });
  });
});

describe("buildBlockGridEdges", () => {
  it("stops at the last occupied cell and still fills holes inside", () => {
    const schem = volume(4, 1, 1, [0, 1, 0, 1], ["minecraft:air", "minecraft:oak_planks"]);
    const edges = buildBlockGridEdges(schem, empty);
    assert.equal(edges.length / 6, volumeGridEdgeCount(3, 1, 1));
    for (let i = 0; i < edges.length; i += 3) {
      assert.ok(edges[i] >= 1 && edges[i] <= 4);
      assert.ok(edges[i + 1] >= 0 && edges[i + 1] <= 1);
      assert.ok(edges[i + 2] >= 0 && edges[i + 2] <= 1);
    }
  });
});

describe("offsetGridEdges", () => {
  it("applies the schematic mesh translation", () => {
    const moved = offsetGridEdges([3, 2, 5], { center: [4, 1, 6], min: [0, 1, 0] });
    assert.deepEqual(moved, [-1, 1, -1]);
  });
});

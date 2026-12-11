import assert from "node:assert/strict";
import { describe, it } from "node:test";
import { pickVoxel } from "./blockPick";
import type { SchematicVolume } from "../schem/parseSchem";

describe("pickVoxel", () => {
  const volume: SchematicVolume = {
    width: 3,
    height: 1,
    length: 1,
    blocks: Uint16Array.from([0, 1, 0]),
    palette: ["minecraft:air", "minecraft:decorated_pot"],
  };
  const empty = new Set(["minecraft:air"]);

  it("hits the first solid voxel along the ray", () => {
    const hit = pickVoxel(volume, empty, -1, 0.5, 0.5, 1, 0, 0);
    assert.ok(hit);
    assert.equal(hit.x, 1);
    assert.equal(hit.state, "minecraft:decorated_pot");
  });

  it("returns null when the ray misses", () => {
    assert.equal(pickVoxel(volume, empty, 0.5, 3, 0.5, 0, 1, 0), null);
  });

  it("skips hidden voxels and continues the ray", () => {
    const stacked: SchematicVolume = {
      width: 1,
      height: 1,
      length: 3,
      blocks: Uint16Array.from([1, 1, 1]),
      palette: ["minecraft:air", "minecraft:decorated_pot"],
    };
    const hit = pickVoxel(stacked, empty, 0.5, 0.5, -1, 0, 0, 1, (_x, _y, z) => z === 0);
    assert.ok(hit);
    assert.equal(hit.z, 1);
  });
});

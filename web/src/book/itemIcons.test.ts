import assert from "node:assert/strict";
import { describe, it } from "node:test";
import { itemIconCell, type ItemAtlas } from "./itemIcons";

describe("itemIcons", () => {
  const atlas: ItemAtlas = {
    cell: 32,
    atlas: "items.png",
    width: 64,
    height: 32,
    icons: { "minecraft:oak_planks": [32, 0] },
  };

  it("returns the atlas cell for a known item", () => {
    assert.deepEqual(itemIconCell(atlas, "minecraft:oak_planks"), [32, 0]);
    assert.equal(itemIconCell(atlas, "minecraft:missing"), null);
    assert.equal(itemIconCell(null, "minecraft:oak_planks"), null);
  });
});

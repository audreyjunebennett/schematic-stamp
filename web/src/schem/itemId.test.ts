import assert from "node:assert/strict";
import { describe, it } from "node:test";
import { itemIdFromState, toItemId } from "./itemId";

describe("itemId", () => {
  it("maps wall variants to the inventory item", () => {
    assert.equal(toItemId("minecraft:white_wall_banner"), "minecraft:white_banner");
    assert.equal(toItemId("minecraft:oak_wall_sign"), "minecraft:oak_sign");
    assert.equal(toItemId("minecraft:wall_torch"), "minecraft:torch");
    assert.equal(toItemId("minecraft:decorated_pot"), "minecraft:decorated_pot");
  });

  it("strips blockstate properties", () => {
    assert.equal(
      itemIdFromState("minecraft:decorated_pot[cracked=false,facing=north,waterlogged=false]"),
      "minecraft:decorated_pot",
    );
  });
});

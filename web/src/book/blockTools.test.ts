import assert from "node:assert/strict";
import { test } from "node:test";
import { hasWords } from "./blockTools";

test("a block filter finds every word typed, in any order, in the name or the id", () => {
  assert.ok(hasWords("Oxidized Cut Copper Stairs minecraft:oxidized_cut_copper_stairs", "sta COP"));
  assert.ok(hasWords("Lime Wool minecraft:lime_wool", "lime_w"));
  assert.ok(!hasWords("Lime Wool minecraft:lime_wool", "lime stairs"));
  assert.ok(hasWords("Lime Wool", ""));
});

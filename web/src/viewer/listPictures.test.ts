import assert from "node:assert/strict";
import { test } from "node:test";
import { usualState } from "./listPictures";

const joined = (value: string) => ({ east: value, north: value, west: value });
const assets = {
  blocks: [
    ["minecraft:stone", "minecraft:stone", "Stone", "solid"],
    ["minecraft:torch_item", "minecraft:torch", "Torch", "torch"],
    ["minecraft:oak_fence", "minecraft:oak_fence", "Oak Fence", "fence"],
    ["minecraft:mud_brick_wall", "minecraft:mud_brick_wall", "Mud Brick Wall", "wall"],
    ["minecraft:wheat_seeds", "minecraft:wheat", "Wheat Crops", "wheat"],
  ] as [string, string, string, string][],
  families: { solid: { props: {}, usual: {} }, torch: { props: {}, usual: { lit: "true" } }, fence: { props: {}, usual: joined("false") }, wall: { props: {}, usual: joined("none") } },
};

test("a list shows a block as it usually looks, by its item or its block", () => {
  assert.equal(usualState(assets, "minecraft:stone"), "minecraft:stone");
  for (const id of ["minecraft:torch_item", "minecraft:torch"]) assert.equal(usualState(assets, id), "minecraft:torch[lit=true]");
});

test("fences and walls are joined on two sides", () => {
  assert.equal(usualState(assets, "minecraft:oak_fence"), "minecraft:oak_fence[east=true,north=false,west=true]");
  assert.equal(usualState(assets, "minecraft:mud_brick_wall"), "minecraft:mud_brick_wall[east=low,north=none,west=low]");
});

test("what is no block, and crops, keep their icon", () => {
  assert.equal(usualState(assets, "minecraft:water_bucket"), null);
  assert.equal(usualState(assets, "minecraft:wheat_seeds"), null);
  assert.equal(usualState({}, "minecraft:stone"), null);
});
